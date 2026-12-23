# 插件市场 Pager + RemoteMediator 重构设计

日期：2026-12-22
状态：已确认（Approved）

---

## 1. 背景与意图（Intent & Why）

当前插件市场（`PluginMarketplace`）没有接入 Flare 通用的 Paging 管线，而是由 `PluginManagementPresenterV1` 手工维护 `marketplaceJob` 和 `PluginMarketplaceStateV1`，并由四端页面分别通过 `LaunchedEffect` / `.task` 调用 `loadMarketplace(forceRefresh = false)` 触发加载。这套手工机制导致三个问题：

1. **进页不会自动刷新**：`PluginMarketplace.load(forceRefresh = false)` 硬编码了 1 小时 TTL；只要本地缓存距上次拉取不足 1 小时，重新打开市场（甚至重启应用）都不会发网络请求，用户必须手动下拉或点击刷新按钮才能看到新发布的插件或版本更新。
2. **macOS 单窗口常驻不刷新**：macOS 市场使用单实例 `Window("plugin_marketplace")`，窗口留在后台后再切回或重新点击「插件市场」唤回时，`.task` 不会重新执行。
3. **与其他列表页架构割裂**：项目其余列表（`AllListPresenter`、`DMListPresenter`、`TimelinePresenter`、`NodeInfoPresenter` 等）均基于 `PresenterBase` + AndroidX `Pager` / `RemoteMediator` + `PagingState`，天然具备「先展示本地缓存 + `LAUNCH_INITIAL_REFRESH` 自动后台刷新 + 统一 `refreshSuspend()` / `isRefreshing` / `PagingView`」能力；而市场页独自维护了另一套状态机和刷新并发逻辑（且在已有加载任务时调用 `refreshMarketplace()` 还会静默跳过强制刷新）。

本次重构的目标是参照项目现有 `Pager + RemoteMediator + PresenterBase + PagingState` 模式彻底重做插件市场的数据加载与展示层：打开即展示缓存并自动后台刷新，同时在所有平台统一到与 `AllList` / `DMList` 一致的 Paging 交互语义。

---

## 2. 目标、非目标与反目标（Goals, Non-Goals, Anti-Goals）

### Goals
1. **标准 `Pager + RemoteMediator` 架构**：
   - 使用 `PluginMarketplaceRemoteMediator`（`initialize()` 返回 `InitializeAction.LAUNCH_INITIAL_REFRESH`）与文件缓存驱动的 `PluginMarketplacePagingSource`，每次打开市场自动执行 Stale-While-Revalidate（先展示本地缓存，同时后台拉取最新目录并无感更新）。
2. **HTTP 条件请求（`ETag` / `Last-Modified` → `304 Not Modified`）**：
   - `https://flareapp.moe/plugins/index.json` 托管于 GitHub Pages，请求时携带已保存的验证头；目录未变时收到 `304` 零解析、不触发多余列表重刷，目录一更新即可立刻拉到新版。
3. **纯 `PagingState` 错误与状态语义（方案 2B）**：
   - 与 `AllList` / `Timeline` 保持一致：有缓存条目时，后台或手动刷新失败静默保留现有缓存列表，不展示顶部失败横幅；仅当本地无有效缓存条目且刷新失败时进入 `PagingState.Error` 并提供重试。
4. **独立 Molecule Presenter 与安装复用**：
   - 新增 `PluginMarketplacePresenter : PresenterBase<PluginMarketplacePresenter.State>`，四端市场页面统一消费该 Presenter；内部复用 `PluginManagementPresenterV1` 的安装审查、大仓库下载确认与安装归属校验逻辑，不再在 `PluginManagementPresenterV1` / `PluginAppleFacadeV1` 中混杂市场列表状态。
5. **macOS 单窗口重新激活自动补刷**：
   - macOS 独立市场窗口在重新成为 key window（含切回前台、从设置再次点开市场）时，若距上次成功校验已超过短冷却时间（30 秒），自动触发一次 `refresh()`。
6. **四端覆盖与测试更新**：
   - 同步更新共享层（`shared` 极小可见性调整 + `feature/plugin`）、Android（`app`）、Desktop（`desktopApp`）、iOS / macOS（`appleApp`）及相关单测与界面测试。

### Non-Goals
- **不改服务端目录格式与分页协议**：目录仍为 `https://flareapp.moe/plugins/index.json`（`schemaVersion = 1`，单文件最多 500 条）；`RemoteMediator` 对 `PREPEND` / `APPEND` 返回 `endOfPaginationReached = true`，仅保留未来接入服务端分页的结构扩展性。
- **不改插件安装安全边界**：GitHub 仓库解析、ID/版本/commitPin 校验、大仓库确认、权限审查弹窗、图标格式与尺寸校验（`raw.githubusercontent.com` + SHA-256 缓存）均保持原有规则不变。
- **不改已安装插件管理页的加载逻辑**：已安装插件页（`InstalledPluginsScreen` / `PluginManagementView`）仍使用 `PluginManagementPresenterV1` / `PluginAppleFacadeV1` 和原有的 `checkUpdates` 机制。
- **不涉及 Web 端**：`feature/plugin` 未启用 `wasmJs` 目标。
- **不做定时后台轮询**：市场页属于按需访问的目录页，不需要像首页时间线那样开启 `delay(...)` 定时轮询循环。

### Anti-Goals
- **不向 `shared` 的 Room `CacheDatabase` 增加表或 schema 迁移**：不破坏 `feature/plugin` 的存储隔离，不让「清理时间线缓存」误清插件市场缓存，也不让 `feature/plugin` 单测被迫依赖 Room/SQLite。
- **不在用户输入搜索词时重建 `Pager` 或重复发起网络刷新**：搜索过滤必须位于 `Pager.flow.cachedIn(scope)` 下游（同 `NodeInfoPresenter`）。
- **不在离线搜索无匹配时误报加载失败**：已有缓存条目时即使后台刷新失败，搜索无结果仍必须展示搜索空态（`PagingState.Empty`），而不是跳到 `PagingState.Error`。

---

## 3. 约束（Constraints）

1. **模块可见性与依赖边界**：
   - `shared` 通过 `api(libs.paging.common)` 和 `api(libs.paging.compose)` 暴露 AndroidX Paging，并公开 `PagingState`、`PagingItems`、`collectAsPagingItems()`、`toPagingState()`、`BasePagingSource`、`PresenterBase`、`PlatformDispatchers` 与 `tryRun(...)`。
   - `PagingItems.refreshSuspend()` 当前在 `shared` 中为 `internal`（因为此前所有 `RemoteMediator` Presenter 都位于 `shared` 内）。本次将其调整为 `public`（所属类 `PagingItems` 已带 `@HiddenFromObjC`，不影响 Swift/ObjC 导出，也不改变任何既有 `PagingState` 或其他页面的行为），以便 `feature/plugin` 跨模块在 `Success`/`Empty`/`Error` 任意状态下挂起等待刷新完成。（*设计方裁定*）
   - `CacheDatabase`、`BaseRemoteMediator`、`DebugRepository`、`PagingState.Empty` / `Loading` / `Error` 构造器继续保持 `shared` 的 `internal` 不变；`feature/plugin` 直接继承 `androidx.paging.RemoteMediator` 与 `androidx.paging.PagingSource`，错误日志通过已公开的 `tryRun` 记录（并重抛 `CancellationException`），通过 `PagingItems.toPagingState()` 产出 `PagingState`。
2. **Apple / SKIE 互操作约束**：
   - `apple-shared` 导出 `projects.feature.plugin` 且启用了 `DefaultArgumentInterop.Enabled(false)`（[apple-shared/build.gradle.kts](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/plugin_store_auto_refresh/apple-shared/build.gradle.kts#L113)）。
   - `PluginMarketplacePresenter` 必须提供公开无参主/次构造器供 Swift 调用；带测试依赖（`PluginSubsystemV1`、`PluginMarketplace`、`CoroutineDispatcher` 等 `@HiddenFromObjC` 类型）的构造器必须标记 `@HiddenFromObjC`。
   - `PluginMarketplacePresenter.State` 中会抛异常的 `suspend` 方法（如 `inspectMarketplace`、`confirmInstall` 等）必须标记 `@Throws(Exception::class)`，避免 Kotlin/Native 未捕获异常导致 Swift 端崩溃。
   - `PresenterBase` 在 Apple 端通过 `KotlinPresenter` 包装并在 `deinit` 时调用 `presenter.close()` 取消 Molecule `CoroutineScope`；任何子资源（内部 `PluginManagementPresenterV1`）必须在 `body()` 内惰性创建并通过 `DisposableEffect` 释放，保证未订阅的 Presenter 不启动任何后台协程。
3. **缓存文件向后兼容**：
   - 用户设备上已有旧版 `plugin-marketplace-v1/catalog.json`（只包含 `fetchedAt` 和 `catalog`）。`CachedCatalog` 新增的 `etag`、`lastModified` 字段必须为可空且默认 `null`，保证无缝反序列化。
4. **测试确定性与零外网依赖**：
   - `PluginMarketplacePagingSource` 和 `PluginMarketplaceRemoteMediator` 必须支持注入 `CoroutineDispatcher`（默认 `PlatformDispatchers.IO`），让 `runTest` + `StandardTestDispatcher` 100% 确定性运行。
   - `DesktopPluginManagementScreenTest` 不能依赖 1 小时缓存规避外网请求，必须注入 mock `PluginMarketplace` 或 mock 状态。

---

## 4. 方案对比与选型（Approaches）

我们讨论了两层设计选择，用户已明确选定 **Pager + RemoteMediator + 方案 1A + 方案 2B**：

### 顶层架构对比
| 方案 | 做法 | 取舍 |
|------|------|------|
| **保留现有手写状态 + 去掉 1 小时 TTL** | 保留 `PluginManagementPresenterV1.loadMarketplace` 与 `PluginMarketplaceStateV1`，仅去掉 1 小时拦截 | 改动小，但继续与项目其他列表页的 Paging 体系割裂，四端仍各自维护 `LaunchedEffect` / `.task` 和两套列表渲染模式 |
| **Pager + RemoteMediator 重构（已选）** | 接入标准 `Pager` + `RemoteMediator(LAUNCH_INITIAL_REFRESH)` + Molecule `PresenterBase` + `PagingState` | 与 `AllList` / `DMList` / `NodeInfo` 完全统一，四端统一使用 `PagingState` / `PagingView`，并为未来服务端分页留好接口 |
| **复用 `Cacheable` / `CacheData`** | 套用 `shared` 的 `Cacheable` 单对象缓存抽象 | 缺 `refreshSuspend()` 和并发去重，且不能复用 `PagingView` / `itemsIndexed(PagingState)` |

### 缓存存储载体对比
| 方案 | 做法 | 取舍 |
|------|------|------|
| **方案 1A（已选）** | 保留 `feature/plugin` 独立的 `plugin-marketplace-v1/catalog.json` 原子文件缓存 + 订阅修订号失效的轻量 `PagingSource` | 模块边界清晰、零 Room 迁移、清理时间线缓存不影响插件市场、单测轻量无 SQLite 依赖 |
| **方案 1B** | 在 `shared` 的 Room `CacheDatabase` 新增表与 DAO，使用 Room 自动生成的 `PagingSource` | 打破 `feature/plugin` 隔离、需做 Room v59→60 迁移、清缓存会清空市场列表、测试变重 |

### 有缓存时刷新失败策略对比
| 方案 | 做法 | 取舍 |
|------|------|------|
| **方案 2A** | 在 `PluginMarketplaceState` 旁路暴露 `refreshError: String?`，有缓存时仍显示顶部警告条 | 保留旧版离线提示，但引入 `PagingState` 之外的旁路错误状态，与项目其他 Paging 页面不一致 |
| **方案 2B（已选）** | 纯 `PagingState` 语义：有缓存条目时刷新失败静默保留缓存；仅无缓存首刷失败才展示 `PagingState.Error` + 重试 | 与 `AllList` / `Timeline` 体验完全统一，无旁路状态，且不会在离线搜索无结果时误切错误页 |

---

## 5. 详细设计

### 5.1 `PluginMarketplace` 数据层（`feature/plugin/.../marketplace/PluginMarketplace.kt`）

保留现有域名/体积/重定向/超时/JSON 校验与图标缓存逻辑，调整缓存与刷新契约：

1. **缓存模型向后兼容扩展**：
   ```kotlin
   @Serializable
   private data class CachedCatalog(
       val fetchedAt: Long,
       val catalog: PluginMarketplaceCatalogV1,
       val etag: String? = null,
       val lastModified: String? = null,
   )
   ```
   - 新增头部清洗函数：仅接受非空、长度 ≤ 512 且不含 ISO 控制字符的 `ETag` / `Last-Modified` 值。

2. **双锁分离与修订号流（避免网络请求阻塞缓存读取）**：
   - 拆分为两把锁（*设计方裁定*）：
     - `cacheMutex`：仅保护快速的内存/磁盘缓存读取、原子写入与 `catalogRevision` 更新，**绝不跨越网络 I/O 持有**。
     - `refreshMutex`：仅串行化远端 HTTP 刷新请求（`refresh()`），保证并发刷新按序执行且保持标准结构化并发取消语义（单个调用方取消只取消自身请求并释放 `refreshMutex`）。
   - 原因：AndroidX Paging 的 `LAUNCH_INITIAL_REFRESH` 会先启动 `RemoteMediator.load(REFRESH)`，随后立即调用 `PagingSource.load()`。若网络请求占用 `cacheMutex`，`PagingSource` 读取缓存会被阻塞长达 20 秒，直接破坏 Stale-While-Revalidate。双锁分离后，`cachedCatalog()`、`isStale()` 与 `PluginManagementPresenterV1.packageUpdateDate()` 在刷新期间始终无阻塞返回。
   - `internal val catalogRevision: StateFlow<Long>`（`MutableStateFlow(0L)`）：仅当写入的新目录相对旧缓存发生变化（`previous == null || catalog != previous.catalog`）时在 `cacheMutex` 内递增。
   - `public suspend fun cachedCatalog(): PluginMarketplaceCatalogV1?`：在 `cacheMutex` 内懒读磁盘缓存并校验。
   - `internal suspend fun isStale(minInterval: Duration): Boolean`：在 `cacheMutex` 内读取 `previous = readCache()`；当 `previous == null` 或 `now() - previous.fetchedAt !in 0 until minInterval.inWholeMilliseconds` 时返回 `true`（供 macOS 单窗口激活时的短冷却判断复用，无额外时钟源）。
   - `public fun PluginMarketplaceEntryV1.matchesQuery(query: String): Boolean`：将原 `PluginMarketplaceStateV1.search()` 中的单条目匹配逻辑（匹配 `name` / `description` / `id` / `searchableSource`，忽略大小写与首尾空白）抽为可复用的公开扩展或成员函数。

3. **远端刷新方法 `refresh()`（替代原带 1 小时 TTL 的 `load(forceRefresh)`）**：
   ```kotlin
   public suspend fun refresh(): PluginMarketplaceCatalogV1 =
       refreshMutex.withLock {
           val previous = cacheMutex.withLock { readCache() }
           // 网络请求在 cacheMutex 之外执行，不阻塞 PagingSource / isStale 读取缓存
           when (val response = requestCatalog(previous?.etag, previous?.lastModified)) {
               is CatalogResponse.NotModified -> {
                   cacheMutex.withLock {
                       val current = readCache()
                       val existing = requireNotNull(current) { "Plugin marketplace returned HTTP 304 without cached catalog" }
                       val nextEtag = response.etag ?: existing.etag
                       val nextLastModified = response.lastModified ?: existing.lastModified
                       val updated = existing.copy(fetchedAt = now(), etag = nextEtag, lastModified = nextLastModified)
                       if (nextEtag != existing.etag || nextLastModified != existing.lastModified) {
                           write(cachePath, json.encodeToString(updated).encodeToByteArray())
                       }
                       cached = updated
                       existing.catalog
                   }
               }
               is CatalogResponse.Updated -> {
                   val catalog = decode(response.bytes)
                   cacheMutex.withLock {
                       val current = readCache()
                       val replacement = CachedCatalog(now(), catalog, response.etag, response.lastModified)
                       write(cachePath, json.encodeToString(replacement).encodeToByteArray())
                       cached = replacement
                       if (current == null || catalog != current.catalog) {
                           mutableCatalogRevision.update { it + 1 }
                       }
                       catalog
                   }
               }
           }
       }
   ```
   - **条件请求头发送规则**：仅当 `previous != null` 时发送 `If-None-Match`（若 `etag != null`）和 `If-Modified-Since`（若 `lastModified != null`）。
   - **状态码处理**：`200` 按原 `MAX_CATALOG_BYTES` 上限读取并解码校验；`304` 仅允许在 `previous != null` 时生效；其余状态码（含 3xx 重定向，保持 `followRedirects = false`）一律抛错且不覆盖本地有效缓存。
   - **并发互斥**：所有刷新请求在 `refreshMutex` 内串行执行；调用方 `CancellationException` 仍正常向上传播，且不会阻塞并发的 `cachedCatalog()` / `isStale()` 读取。
   - 移除 `PluginMarketplaceStateV1`（已由 `PluginMarketplacePresenter.State` + `PagingState` 取代）。

---

### 5.2 `PluginMarketplacePagingSource` 与 `PluginMarketplaceRemoteMediator`

放在 `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/marketplace/`（例如 `PluginMarketplacePaging.kt`）：

#### `PluginMarketplacePagingSource`
```kotlin
internal class PluginMarketplacePagingSource(
    private val marketplace: PluginMarketplace,
    scope: CoroutineScope,
    private val dispatcher: CoroutineDispatcher = PlatformDispatchers.IO,
) : PagingSource<Int, PluginMarketplaceEntryV1>()
```
- **无竞态的修订号失效机制**：
  - 在 `init` 块中**同步**捕获 `val baselineRevision = marketplace.catalogRevision.value`。
  - 在传入的 `scope` 上启动轻量观察协程：`marketplace.catalogRevision.first { it != baselineRevision }`，一旦变化立即调用 `invalidate()`。
  - 在 `registerInvalidatedCallback { observerJob.cancel() }` 中取消观察协程，防止旧 `PagingSource` 泄漏协程。
  - 因为 `StateFlow` 始终保存最新值，即使 `RemoteMediator` 在 `init` 与观察协程真正启动之间推进了 `catalogRevision`，协程开始收集时会立刻读到 `value != baselineRevision` 并触发失效，不存在漏失效窗口。
- **`load(params)`**：
  - 在 `withContext(dispatcher)` 中调用 `marketplace.cachedCatalog()?.plugins.orEmpty()`，返回 `LoadResult.Page(data = plugins, prevKey = null, nextKey = null)`。
  - 捕获非 `CancellationException` 异常并转为 `LoadResult.Error(e)`（`CancellationException` 必须重抛）。
- **`getRefreshKey(state)`**：返回 `null`（单页全量目录）。

#### `PluginMarketplaceRemoteMediator`
```kotlin
@OptIn(ExperimentalPagingApi::class)
internal class PluginMarketplaceRemoteMediator(
    private val marketplace: PluginMarketplace,
    private val dispatcher: CoroutineDispatcher = PlatformDispatchers.IO,
) : RemoteMediator<Int, PluginMarketplaceEntryV1>()
```
- **`initialize()`**：固定返回 `InitializeAction.LAUNCH_INITIAL_REFRESH`，确保每次进入市场页（新建 `Pager`）都在展示本地缓存的同时自动发起远端校验。
- **`load(loadType, state)`**：
  - `LoadType.PREPEND` / `LoadType.APPEND`：直接返回 `MediatorResult.Success(endOfPaginationReached = true)`。
  - `LoadType.REFRESH`：在 `withContext(dispatcher)` 中通过 `tryRun { marketplace.refresh() }` 执行（自动向 `DebugRepository` 记录非取消错误）：
    - 成功：返回 `MediatorResult.Success(endOfPaginationReached = true)`。
    - 失败且异常为 `CancellationException` 或非 `Exception`（如 `Error`）：直接重抛。
    - 失败且为其他 `Exception`：执行 **方案 2B** 判定：
      - 若 `marketplace.cachedCatalog()?.plugins?.isNotEmpty() == true`：返回 `MediatorResult.Success(endOfPaginationReached = true)`——静默保留本地缓存，不触发错误态，也不影响离线本地搜索返回「无搜索结果（`PagingState.Empty`）」。
      - 否则（本地无缓存，或本地仅缓存了空列表）：返回 `MediatorResult.Error(error)`——使 `PagingItems.toPagingState()` 进入 `PagingState.Error(error, onRetry)`，展示加载失败与重试按钮。

#### `PagingConfig`
- `PagingConfig(pageSize = 50, prefetchDistance = 1, enablePlaceholders = false, initialLoadSize = 50)`：显式禁用 placeholder，避免渲染层出现 `null` 占位项。

---

### 5.3 `PluginMarketplacePresenter` 与 `PluginManagementPresenterV1` 职责拆分

#### 新增 `PluginMarketplacePresenter`
路径：`feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/management/PluginMarketplacePresenter.kt`（与 `PluginManagementPresenterV1` 同包，便于共享 internal 安装逻辑与 Swift 导出）。

```kotlin
public class PluginMarketplacePresenter @HiddenFromObjC constructor(
    private val subsystem: PluginSubsystemV1,
    private val appScope: CoroutineScope,
    private val operationDispatcher: CoroutineDispatcher = PlatformDispatchers.IO,
    private val github: GitHubPluginClient = subsystem.github,
    private val marketplace: PluginMarketplace = subsystem.marketplace,
    registry: () -> PlatformRegistry = { koinGet() },
    accounts: () -> AccountService = { koinGet() },
    addGuestPluginDefaultTabs: suspend (String) -> Unit = { ... },
) : PresenterBase<PluginMarketplacePresenter.State>() {
    public constructor() : this(
        subsystem = koinGet<PluginSubsystemV1>(),
        appScope = koinGet<CoroutineScope>(),
    )
}
```

**`State` 接口契约**：
```kotlin
@Immutable
public interface State {
    public val items: PagingState<PluginMarketplaceEntryV1>
    public val isRefreshing: Boolean
    public val query: String
    public val busy: Boolean
    public val error: String?
    public val pendingInstall: PluginInstallReviewV1?
    public val needsRepositoryDownloadConfirmation: Boolean
    public val canInstall: Boolean

    public fun isInstalled(pluginId: String): Boolean
    public fun isManaged(pluginId: String): Boolean
    public fun setQuery(query: String)
    public fun refresh()
    public fun refreshIfStale()

    @Throws(Exception::class)
    public suspend fun refreshSuspend()

    @Throws(Exception::class)
    public suspend fun inspectMarketplace(entry: PluginMarketplaceEntryV1)

    @Throws(Exception::class)
    public suspend fun confirmInstall(addDefaultTabs: Boolean = true)

    @Throws(Exception::class)
    public suspend fun cancelInstall()

    @Throws(Exception::class)
    public suspend fun confirmRepositoryDownload()

    @Throws(Exception::class)
    public suspend fun cancelRepositoryDownload()

    @Throws(Exception::class)
    public suspend fun icon(entry: PluginMarketplaceEntryV1): String?
}
```

**`body()` 核心实现逻辑**：
1. **复用安装管理逻辑**：
   - 在 `body()` 内通过 `remember` 创建内部 `PluginManagementPresenterV1`（使用 `appScope`，确保安装切换的平台运行时长于市场页生命周期），并用 `DisposableEffect(management) { onDispose { management.close() } }` 绑定释放。
   - 收集 `val managementState by management.state.collectAsState()`，导出 `busy`、`error`、`pendingInstall`、`needsRepositoryDownloadConfirmation`、`isInstalled()`、`isManaged()`、`canInstall = !managementState.busy && managementState.gitHubInstall == null && managementState.pendingInstall == null && !managementState.needsRepositoryDownloadConfirmation`。
2. **Paging 与本地搜索**：
   - 维护 `var query by remember { mutableStateOf("") }` 与 `queryFlow = remember { snapshotFlow { query } }`（即时过滤，不加 debounce）。
   - 创建 `Pager` 并 `cachedIn(scope)`：
     ```kotlin
     val pages = remember(marketplace, scope, operationDispatcher) {
         Pager(
             config = marketplacePagingConfig,
             remoteMediator = PluginMarketplaceRemoteMediator(marketplace, operationDispatcher),
             pagingSourceFactory = { PluginMarketplacePagingSource(marketplace, scope, operationDispatcher) },
         ).flow.cachedIn(scope)
     }
     val items = remember(pages, queryFlow) {
         combine(pages, queryFlow) { pagingData, currentQuery ->
             val term = currentQuery.trim()
             if (term.isEmpty()) pagingData else pagingData.filter { it.matchesQuery(term) }
         }
     }.collectAsPagingItems()
     val listState = items.toPagingState()
     ```
   - `isRefreshing`：采用 `listState.isRefreshing`（即 `listState is PagingState.Success && listState.isRefreshing`），与 `AllListPresenter` / `DMListPresenter` 一致——首次空缓存加载时展示 `PagingState.Loading` 占位而非叠加顶部刷新圈，有缓存刷新时显示非阻塞刷新指示器。
3. **刷新方法**：
   - `refreshSuspend()`：直接调用 `items.refreshSuspend()`（不经过 `PagingState.refreshSuspend()` 扩展），保证无论当前是 `Success`、`Empty` 还是 `Error`，挂起都会等待本轮 `RemoteMediator` 结束。
   - `refresh()`：`scope.launch { items.refreshSuspend() }`。
   - `refreshIfStale()`（主要供 macOS 独立窗口重新激活时调用）：在 `scope.launch` 中判断当前未在刷新/首屏加载（`!listState.isRefreshing && !listState.isLoading`）且 `marketplace.isStale(WINDOW_REACTIVATE_COOLDOWN)`（默认 `30.seconds`）时触发 `items.refreshSuspend()`。
4. **安装与图标**：
   - `inspectMarketplace(entry)`：委托 `management.inspectMarketplace(entry)`（直接传入已点击的 `PluginMarketplaceEntryV1`，避免从已移除的 `PluginManagementStateV1.marketplace` 二次查找，也消除刷新期间按 ID 查找的竞态）。
   - `icon(entry)`：`withContext(operationDispatcher) { marketplace.icon(entry) }`。

#### 清理 `PluginManagementPresenterV1` 与 `PluginAppleFacadeV1`
- 从 `PluginManagementStateV1` 移除 `marketplace: PluginMarketplaceStateV1` 与 `canInstallFromMarketplace`。
- 从 `PluginManagementPresenterV1` 移除 `marketplaceJob`、`loadMarketplace()`、`refreshMarketplace()`、`marketplaceIcon()`。
- 将 `PluginManagementPresenterV1.inspectMarketplace(entry: PluginMarketplaceEntryV1)` 改为直接接收 `PluginMarketplaceEntryV1`（保留 `packageUpdateDate()` 对 `marketplace.cachedCatalog()` 的只读复用，供已安装插件补全更新日期）。
- 从 `PluginAppleFacadeV1` 移除 `loadMarketplace`、`refreshMarketplace`、`inspectMarketplace`、`marketplaceIcon`。

---

### 5.4 四端 UI 集成

四端全部删除手动 `LaunchedEffect` / `.task { loadMarketplace() }`、删除有缓存时的顶部失败横幅（按 2B 策略），统一改为消费 `PluginMarketplacePresenter` 与 `PagingState`：

1. **Android（`app/.../AndroidPluginManagementScreen.kt` & `SettingsSelectEntryBuilder.kt`）**：
   - `Route.Settings.PluginMarketplace` 改为直接进入独立的 `AndroidPluginMarketplaceScreen(onBack)`，移除 `AndroidPluginManagementScreen` 的 `marketplace: Boolean` 分支参数。
   - `AndroidPluginMarketplaceScreen` 使用 `val state by producePresenter("plugin_marketplace") { remember { PluginMarketplacePresenter() }.invoke() }`。
   - `SearchBar` / `ExpandedFullScreenSearchBar` 保持现有交互，通过 `LaunchedEffect(queryTextFieldState) { snapshotFlow { queryTextFieldState.text.toString() }.collect(state::setQuery) }` 同步搜索词，刷新期间保持输入不变。
   - `PluginMarketplaceList` 使用 `RefreshContainer(isRefreshing = state.isRefreshing, onRefresh = state::refresh)` 包裹 `LazyColumn`，列表主体改用 `compose-ui` 既有的 `itemsIndexed(state.items, key = { it.id }, ...)`：
     - `itemContent`: 沿用 `PluginListRow` + `ListItemDefaults.segmentedShapes2(index, itemCount)`；
     - `loadingContent`: 骨架占位或加载项（`loadingCount` 合理取值如 3 或居中 `CircularProgressIndicator`，由实现方对齐现有列表页风格）；
     - `errorContent`: 显示 `plugin_marketplace_failed` + 重试按钮（调用 `PagingState.Error.onRetry`）；
     - `emptyContent`: 按 `state.query.isBlank()` 区分 `plugin_marketplace_empty` 与 `empty_search_results`；
     - 社区提示卡片在 `state.query.isBlank() && state.items.isSuccess()` 时显示在列表顶部。
   - 安装审查弹窗、大仓库确认弹窗与 `state.busy` 遮罩保持原逻辑。

2. **Desktop（`desktopApp/.../DesktopPluginManagementScreen.kt` & `Router.kt`）**：
   - `Route.PluginMarketplace` 改为直接进入独立的 `DesktopPluginMarketplaceScreen(onBack)`，移除 `DesktopPluginManagementScreen` 的 `marketplace: Boolean` 分支。
   - 使用 `producePresenter("plugin_marketplace") { remember { PluginMarketplacePresenter() }.invoke() }`。
   - 顶部工具栏保留刷新按钮（`onClick = state::refresh`，`disabled = state.isRefreshing || state.items.isLoading`），顶部 `ProgressBar` 跟随 `state.isRefreshing` 显示（与 `desktopApp/.../AllListScreen.kt` 一致）。
   - 搜索框通过 `snapshotFlow { marketplaceSearch.text.toString() }.collect(state::setQuery)` 同步。
   - `LazyColumn` 使用 `items(state.items, key = { it.id }, ...)`：
     - `errorContent` 使用 `InfoBar(severity = Warning, title = plugin_marketplace_failed, action = Retry -> onRetry())`（仅无缓存首刷失败出现）；
     - `emptyContent` 按 `state.query.isBlank()` 区分 `plugin_marketplace_empty` 与 `search_empty`；
     - 社区提示 `InfoBar` 在 `state.query.isBlank() && state.items.isSuccess()` 时展示。

3. **iOS & macOS（`appleApp/.../PluginManagementView.swift`）**：
   - `PluginMarketplaceView` 改用 `@State private var presenter = KotlinPresenter(presenter: PluginMarketplacePresenter())`，彻底移除内部 `PluginAppleFacadeV1` 与 `.task { facade.loadMarketplace(forceRefresh: false) }`。
   - `.searchable(text: $marketplaceQuery, ...)` 通过 `.onChange(of: marketplaceQuery) { _, newValue in presenter.state.setQuery(query: newValue) }` 同步搜索词。
   - `.refreshable { try? await presenter.state.refreshSuspend() }`。
   - 列表渲染：
     - **iOS**：`List` 内按 `state.query.isBlank() && state.items is PagingStateSuccess` 展示社区提示 `Section`，安装错误 `state.error` 单独 `Section`，主体用 `PagingView(data: presenter.state.items, id: { $0.id }, ...)` 渲染 `PluginMarketplaceRow`、加载占位 `UiListPlaceholder()`、无缓存错误（`plugin_marketplace_failed` + 重试调用 `onRetry`）和空态（区分空白查询与搜索无结果）。
     - **macOS**：
       - 工具栏刷新按钮调 `presenter.state.refresh()`，禁用条件为 `presenter.state.isRefreshing || presenter.state.items.isLoading || presenter.state.busy`；
       - 监听 `@Environment(\.controlActiveState) private var controlActiveState`，在 `.onChange(of: controlActiveState)` 变为 `.key` 时调用 `presenter.state.refreshIfStale()`；
       - 通过 `switch onEnum(of: presenter.state.items)` 对 `.loading`（居中 `ProgressView("plugin_marketplace_loading")`）、`.error`（居中 `ContentUnavailableView` + Retry）、`.empty`（区分 `ListEmptyView` 与 `ContentUnavailableView.search`）提供原生 macOS 空/错/加载全屏布局，`.success` 时在 `List` 中渲染社区提示 + `PagingView`。
   - 将 `PluginInstallPresentationModifier` 改为接收通用的状态与回调闭包（不再耦合 `PluginAppleFacadeV1`），让 `PluginManagementView` 和 `PluginMarketplaceView` 继续共用同一套安装审查与大仓库确认弹窗。

4. **文案与资源清理**：
   - 2B 策略移除有缓存刷新失败提示后，`plugin_marketplace_cached` 和 `plugin_marketplace_refresh_failed` 若已无任何引用，可由实现方确认后决定是否清理或暂留以避免多语言词条大面积无关 diff（推荐暂留多语言资源文件或单独清理，保持本次 PR diff 聚焦）。

---

### 5.5 测试策略

1. **共享 JVM 单测（`feature/plugin/src/jvmTest`）**：
   - `PluginMarketplaceTest`：
     - 替换原 1 小时 TTL 测试，新增测试覆盖：`ETag` / `If-None-Match` 与 `Last-Modified` / `If-Modified-Since` 发送与 `304 Not Modified` 复用缓存且不递增 `catalogRevision`、`200 OK` 内容变化时原子更新并递增 `catalogRevision`、`200 OK` 内容未变化时不递增 `catalogRevision`、无缓存时收到 `304` 报错、非法/坏响应保持旧缓存不变、`isStale()` 时间边界、以及 **刷新挂起期间 `cachedCatalog()` / `isStale()` 无阻塞立即返回**（验证双锁分离）。
     - 保留 `matchesQuery()` 搜索匹配与校验/图标/超时/取消边界测试。
   - `PluginMarketplacePresenterTest`（或扩展 `PluginManagementPresenterV1Test`）：
     - 覆盖 `Pager + RemoteMediator` 全生命周期（使用 `StandardTestDispatcher` + `moleculeFlow`）：
       - 首次打开（无缓存）：`Loading` → 远端返回 → `Success`；
       - 首次打开（无缓存 + 网络失败/超时）：`Loading` → `Error` → `onRetry()` 成功后恢复 `Success`；
       - 再次打开（已有磁盘缓存）：立即呈现旧缓存（`Success`），同时 `LAUNCH_INITIAL_REFRESH` 在后台拉取新目录并自动更新列表；
       - 已有缓存 + 后台刷新失败（方案 2B）：静默保留缓存列表，且搜索无匹配时进入 `Empty` 而非 `Error`；
       - 已有缓存 + `304 Not Modified`：`refreshSuspend()` 正常结束且列表不变；
       - 搜索过滤不重复发起网络请求，清空搜索恢复完整目录；
       - `refreshIfStale()` 在冷却期内跳过、超过冷却期后触发刷新；
       - 未收集的 `PluginMarketplacePresenter` 不启动观察协程，取消收集/关闭后清理内部 `PluginManagementPresenterV1` 及其未确认安装预览。
   - `PluginGitHubManagementTest`：适配 `inspectMarketplace(entry)` 与 `PluginMarketplacePresenter` 的调用。
2. **Desktop 界面测试（`desktopApp/src/test/.../DesktopPluginManagementScreenTest.kt`）**：
   - `marketplaceLoadsTheSavedCatalogAndKeepsRepositoryLinksExternal` 改为使用 mock `PluginMarketplace` / `PluginMarketplacePresenter`（避免真实外网请求），验证进页自动展示缓存并刷新、搜索、安装/管理/仓库链接。
   - 适配 `PluginMarketplaceList` 新入参（消费 `PluginMarketplacePresenter.State` / `PagingState`）。
3. **Android 界面测试（`app/src/androidTest/.../PluginMarketplaceScreenTest.kt`）**：
   - 适配 `PluginMarketplaceScreen` 新入参（用 `collectPagingState()` 构造 `PagingState`）；
   - 将原「有缓存刷新失败显示 `plugin_marketplace_cached`」测试调整为覆盖：无缓存首刷失败显示 `plugin_marketplace_failed` + 重试按钮，以及有缓存且刷新失败时继续保留列表（2B 语义）。
4. **Apple 测试（`appleApp/macosTests/PluginMarketplaceViewTests.swift` & `appleApp/iosControllerTests/PluginMarketplaceLayoutTests.swift`）**：
   - 保持并验证现有行布局、路由、搜索提示显隐测试编译与通过，构建 `FlareAppleUI`（iOS Simulator + macOS arm64）确认 SKIE 桥接与 Swift 视图无误。

---

## 6. 实现阶段留给构建者的自由裁量点

以下细节不改变用户可见行为或架构契约，构建者可直接按代码库惯例决策：
- Android / Desktop 在 `PagingState.Loading`（首次无缓存加载）时的具体占位样式（骨架条数或居中进度指示器）。
- 多语言字符串资源中不再被引用的 `plugin_marketplace_cached` / `plugin_marketplace_refresh_failed` 是本次一并删除还是留作后续清理（建议不改 30 多个 `values-*` 文件以保持 PR 干净，除非 lint 报错）。
- `PluginMarketplacePresenter` 内部辅助方法与测试夹具的具体文件拆分。
