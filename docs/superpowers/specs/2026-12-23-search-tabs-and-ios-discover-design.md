# 多数据源自定义搜索 Tab、实时搜索建议与 iOS Discover / 搜索页面重构设计

日期：2026-12-23
状态：已确认（Approved）

---

## 1. 背景与意图（Intent & Why）

当前 Flare 的搜索与 Discover 存在两层彼此交织的问题：

1. **搜索能力单一、结果组织僵硬**：
   - `MicroblogDataSource` 仅暴露 `searchStatus(query)` 和 `searchUser(query)` 两个固定接口；各端把少量用户结果塞在顶部一条横向滚动条里，下方再平铺帖子列表。
   - 平台原生支持的高价值搜索维度无法暴露（例如 X 的热门 / 最新 / 媒体 / 用户、Bluesky 的热门 / 最新 / 用户、Pixiv 的插画瀑布流与排序、Mastodon 的话题标签搜索、第三方插件的自定义搜索分类）。
   - 搜索建议区目前只有全局平铺的关键词历史，既没有「当前账号最近搜索过的账号」快捷入口，也不支持键入时的 debounce 实时联想（用户 / 话题标签），且缺少一键清空历史。
2. **iOS 端 Discover 与搜索页面质感粗糙、与主时间线割裂**：
   - `DiscoverScreen` 和 `Route.search` 此前将 `timelineListRenderer` 置为 `nil` 回退到 SwiftUI `List`，导致无法复用主时间线的 UIKit 渲染引擎（失去 iPad 多列、Plain/Card 模式背景与样式统一、顺滑滚动与视频自动播放）。
   - 现有 `List` 视图存在多处明显粗糙点：加载态 `SearchSectionProgress` 和错误态 `ListErrorView` 暴露默认行背景与分割线；横向推荐用户卡因外层 `.padding(.horizontal)` 导致边缘硬裁切，32pt 大圆角包裹矮内容显得臃肿且缺少简介预览；热门标签仅显示 8pt 圆角小块且忽略 `UiHashtag.description`（如 Pixiv 译名）；提交搜索后 `isSearchPresented = false` 与异步回写 `searchText` 相互冲突；底部悬浮的大尺寸 `AskAiSearchAccessory` 会遮挡建议列表。

本次设计的目标是**一步到位完成全栈与全端升级**：
- 在 `shared` 与插件系统中引入类似 `ProfileTab` + `PostDetailTabs` 的**数据源自定义搜索 Tab（`SearchTab`）**及**搜索建议（`SearchSuggestions`）**架构，并适配全部 8 个内置数据源与第三方插件；
- 一次性切齐 **iOS / macOS / Android / Desktop / Web** 五端的搜索结果多 Tab 与实时建议体验；
- 将 **iOS Discover 与搜索页面**彻底重构到与 Home / Profile / Notification 一致的原生视觉与 UIKit 底座上。

---

## 2. 目标、非目标与反目标（Goals, Non-Goals, Anti-Goals）

### Goals
1. **数据源声明式 `SearchTab` 架构**：
   - 每个数据源（内置 8 平台 + 第三方插件）均可声明自己支持的搜索 Tab 列表，Tab 内容形态支持 `Timeline`（帖子流）、`Gallery`（帖子级瀑布流卡片：每条帖子展示首图 + 作者信息）、`Users`（完整分页用户列表）、`Hashtags`（话题标签列表），并支持每个 Tab 最多一组可选的二级筛选/排序（单维度 `SearchTabFilter`）。
   - 未显式实现 `searchTabs` 的数据源或旧版插件自动按既有 `searchOperations` 回退生成基础 Tab（帖子 / 用户），零破坏性升级。
2. **插件自定义 `searchTabs` 与可选实时建议**：
   - 扩展 `PluginManifestV1`、`PluginAbiV1`（`flare.datasource.search/v1`）、wire 协议与校验器，使插件既可声明静态 `searchTabs` + `searchPage` 分页操作，也可声明可选的 `suggest` 实时联想操作；旧插件继续通过 `posts` / `profiles` 自动兼容。
3. **搜索建议升级（最近搜过的账号 + 全局历史词 + 300ms Debounce 联想）**：
   - 空输入态：展示**当前账号隔离的「最近搜索的账号」**（仅记录在搜索建议或搜索结果中点击进入主页的用户，支持单删与清空）+ **全局「最近搜索」关键词**（支持单删与一键清空）+ 开启 AI 时的内联「向 AI 提问」入口。
   - 输入态：0ms 立即出本地匹配的历史词与已搜账号；停顿约 300ms 触发远端 `searchSuggestions(query)`（新输入自动取消旧请求），展示匹配的话题标签与用户，点击用户直接跳转主页并记入「最近搜索的账号」，点击标签直接提交搜索。
4. **iOS Discover（方案 A）与搜索页质感全面对齐主时间线**：
   - **Discover 保持聚合浏览页**（推荐用户 + 热门话题 + 推荐内容），**保留右上角现有账号切换按钮样式不变**；修复边缘裁切、卡片圆角与简介预览、双行标签胶囊（支持 `description` 副标题）、骨架态与错误态，并接回 `UITimelineCollectionView`（统一 Plain/Card 背景与 iPad 多列，补齐 Tab 点按回顶/双击刷新）。
   - **搜索激活态**采用完整可控的自定义搜索建议层（摆脱受限的系统 `.searchSuggestions` 列表与悬浮大 AI 按钮）。
   - **搜索结果态**采用与 `ProfileTabBar` / `StatusDetailScreen` 同款的 `FlareTabBarStyle` 胶囊/下划线 Tab 栏 + 右侧筛选菜单，内容区按 Tab 形态原生接入 `UITimelineCollectionView`（帖子/用户）、`UIGalleryTimelinePagingView`（画廊）和分组卡片列表（话题标签）。
5. **五端一步到位切换**：
   - iOS、macOS、Android、Desktop、Web 全部移除旧的「顶部横滑用户条 + 下方帖子列表」搜索拼装逻辑，统一消费新的 `SearchPresenter` 与 `SearchSuggestionsPresenter`。

### Non-Goals
- **Discover 页面不改造成数据源自定义 Tab**：Discover 继续保持“推荐用户 + 热门话题 + 推荐内容”的聚合浏览结构（已与用户确认方案 A）。
- **iOS Discover / 搜索页右上角账号切换控件不改版**：保持现有 `Avatar + handle + chevronDown` 菜单样式不变（用户明确要求先不动）。
- **关键词搜索历史不改造成按账号隔离**：`AppDatabase` 中的 `DbSearchHistory` 保持全局共用与现有 `AppDatabaseExport` 备份格式完全兼容。
- **不移除 `MicroblogDataSource.searchStatus` / `searchUser`**：保留二者供 Agent 工具（`StatusInsightTools`）和列表成员选择（`EditListMemberPresenter`）继续直接调用，以及供未重写 `searchTabs` 的数据源兜底。
- **不做搜索结果多 Tab 的跨页实时手势预渲染 Pager**：不提前预加载相邻未访问 Tab，避免并发请求触发平台限流。

### Anti-Goals
- **禁止在一次搜索提交时并发拉取全部 Tab**：必须按需懒加载当前选中 Tab；未点开的 Tab 不发网络请求，防止 X / Pixiv / Weibo 限流。
- **禁止把平时刷时间线点开的用户主页混入「最近搜索的账号」**：必须独立记录，仅在搜索建议或搜索结果中点击用户时写入，避免污染搜索快捷栏。
- **禁止破坏现有插件兼容与 `AppDatabaseExport` 导入导出格式**。
- **禁止对 `CacheDatabase` 仅靠破坏性删库升级**：新增表必须提供正规 `Migration`，避免用户升级时丢失既有缓存与阅读记录。

---

## 3. 约束（Constraints）

1. **`@WebPresenter` 代码生成约束**：
   - `web-presenter-processor` 的 `PagingStateCodec` 要求 `PagingState<T>` 必须是 `@WebPresenter` State 接口上的**顶层属性**（不能嵌套在 sealed class、子对象或 `Map` 中）。因此 `SearchState` 必须以顶层属性暴露激活 Tab 的 `PagingState`（`selectedTimeline`、`selectedUsers`、`selectedHashtags`），并用 `selectedTabKind` 指明当前激活通道。
   - `web-presenter-processor` 会递归为非 `@WebIgnore` action 入参中的复杂 sealed 字段生成解码器（`UiProfile` 内含不受支持的 `SerializableImmutableMap` 等类型会导致编译失败）。因此沿用代码库既有惯例：所有接收 `UiProfile` 的 action 均标记 `@WebIgnore`，同时提供仅收 `MicroBlogKey` 的 Web 友好 action（`recordSearchedProfileByKey` / `recordSelectedUserByKey`），无需改动 KSP 编译器。
2. **iOS `.searchable` 与 `UITimelineCollectionView` 交互隔离**：
   - 此前 `bacaf6159` 与 `a1b534d0e` 曾因 UIKit 列表与 SwiftUI `.searchable` / 滚动 inset 冲突回退到 SwiftUI `List`。本次重构必须把搜索建议层与 Discover/结果列表清晰分层，避免 `.searchable` 建议弹窗或重复绑定与 `UICollectionView` 抢夺滚动控制权，同时彻底消除 `DispatchQueue.main.async` 回写 `searchText` 的状态竞争。
3. **跨平台 Room3（含 `wasmJsMain`）兼容**：
   - `AppDatabase` 与 `CacheDatabase` 在 Android、JVM、Apple、WasmJs 全平台运行。`DbSearchProfileHistory` 放在 `CacheDatabase`（version 59 → 60，`MIGRATION_59_60`），并在账号登出（`AccountRepository`）与访客插件清理（`CacheDatabase.clearGuestPluginData`）时同步清除对应 `accountType` 记录，读取时必须还原 `ProxyRef.forAccountType(accountType)` 以保证代理环境下的头像加载。
4. **插件 ABI 向后兼容与 `apiVersion` 门控**：
   - 沿用现有 `PluginAbiV1.supportedApiVersions = setOf(1, 2)`，不引入新 `apiVersion = 3`。
   - 对齐既有的 `contextTabs`/`contextPage`、`recommendedOrigins` 门控规则：`platform.searchTabs`、`flare.datasource.search/v1` 下的 `searchPage` 与 `suggest` 均要求 `apiVersion >= 2`；未声明时走旧 `posts`/`profiles` 自动回退。
   - 若插件仅声明了 `searchTabs` + `searchPage` 而未声明旧 `posts`/`profiles`，`PluginDataSourceV1` 自动将第一个 `Timeline`/`Gallery` Tab 桥接给 `searchStatus`、将第一个 `Users` Tab 桥接给 `searchUser`（并相应开放 `SearchOperation.Posts` / `SearchOperation.Profiles`），确保 AI Agent（`StatusInsightTools`）和列表选人（`EditListMemberPresenter`）照常可用。
5. **序列化与枚举兼容**：
   - `UiStrings` 新增枚举项必须**严格追加在枚举末尾**，不得修改已有枚举顺序或删除旧值（详见 `UiStrings.kt` 顶部注释）。

---

## 4. 方案对比与选型（Approaches）

### 4.1 整体架构选型

| 方案 | 核心做法 | 主要取舍 |
|------|----------|----------|
| **方案 1（已选）** | **单 Presenter 懒加载多 Tab（`StatusContextPresenter` 风格）+ 独立 `SearchSuggestionsPresenter` + iOS 独立视图接回 UIKit 底座** | `@WebPresenter` 零嵌套桥接复杂度，五端消费同一平铺状态；按 Tab 懒加载并缓存已访问结果，天然防限流；iOS Discover/搜索与主时间线 100% 视觉与性能一致。代价是 iOS/macOS 各自维护一份轻量壳视图，需要把 `.searchable` 与 UIKit 列表衔接测透。 |
| **方案 2** | 单 Presenter 懒加载多 Tab + Apple 端继续在 `FlareAppleUI` 共用纯 SwiftUI `ScrollView` 重写 | 改动更小、macOS 同步获得全部 SwiftUI 样式改进、无 UIKit 桥接成本；但 iOS 帖子列表仍走 SwiftUI 渲染，帧率、自动播放与细节质感和主时间线仍有落差。 |
| **方案 3** | 嵌套子 Presenter 多页 Pager（`ProfilePresenter` 风格）+ iOS `ProfileTimelinePagerViewController` | 左右手势滑页预渲染最接近 Profile 页；但五端都需要复杂子 Presenter 生命周期桥接（尤其 Web 与 Swift），且预加载相邻页易在 X / Pixiv 触发限流。 |

### 4.2 其余已定设计选择
- **Discover 定位**：选 **方案 A（聚合浏览页）**，仅搜索结果走数据源声明 Tab；排除方案 B（Discover 也拆 Tab），保证进入 Discover 一眼能同时看到推荐用户、热搜标签与推荐内容。
- **Discover 视觉方向（iOS）**：选 **方案 A（轻盈原生卡片流）**，**但保留右上角现有账号切换按钮样式不变**。
- **搜索 Gallery 形态**：选 **方案 A（帖子级瀑布流卡片）**——一贴一卡展示首图与作者行（iOS `UIGalleryTimelinePagingView`、macOS `TimelineGalleryItemView`、Android/Desktop `GalleryTimelineItem`、Web 新增轻量瀑布流网格），不引入 `ProfileMedia` 纯图平铺墙，移除无用的 `showAllImagesInGallery` 字段。
- **搜索 Tab 筛选维度**：选 **方案 A（单维度筛选）**——每个 Tab 最多一组筛选菜单（对齐 `PostDetailTab.filter`），Pixiv 插画 Tab 暴露排序（最新 / 热门 / 旧到新），不把匹配模式塞进 `UiStrings` 与多组筛选协议。
- **历史记录隔离**：选 **方案 A**——「最近搜索的账号」按当前 `accountType` 隔离（存于 `CacheDatabase` 新表，仅记录从搜索建议或搜索结果进入主页的用户），「最近搜索关键词」保持现有全局共用（`AppDatabase.DbSearchHistory` 结构和备份格式不动）。

---

## 5. 详细设计

### 5.1 数据源搜索契约（`shared`）

新增 `shared/src/commonMain/kotlin/dev/dimension/flare/data/datasource/microblog/SearchTab.kt`：

```kotlin
@Immutable
public enum class SearchTabKind {
    Timeline, // UiTimelineV2 时间线列表
    Gallery,  // UiTimelineV2 帖子级瀑布流卡片（首图 + 作者信息）
    Users,    // UiProfile 分页列表
    Hashtags, // UiHashtag 分页列表
}

@Immutable
public data class SearchTabFilterOption(
    public val id: String,
    public val title: UiText,
)

@Immutable
public data class SearchTabFilter(
    public val options: ImmutableList<SearchTabFilterOption>,
    public val defaultOptionId: String,
)

@Immutable
public data class SearchTab(
    public val id: String,
    public val title: UiText,
    public val kind: SearchTabKind,
    public val filter: SearchTabFilter? = null,
    public val timelineLoader: ((filterId: String?) -> RemoteLoader<UiTimelineV2>)? = null,
    public val userLoader: ((filterId: String?) -> RemoteLoader<UiProfile>)? = null,
    public val hashtagLoader: ((filterId: String?) -> RemoteLoader<UiHashtag>)? = null,
)

@Immutable
public data class SearchSuggestions(
    public val users: ImmutableList<UiProfile> = persistentListOf(),
    public val hashtags: ImmutableList<UiHashtag> = persistentListOf(),
)
```

> 说明：由 `SearchTab` 构造辅助方法（`SearchTab.timeline(...)`、`SearchTab.gallery(...)`、`SearchTab.users(...)`、`SearchTab.hashtags(...)`）约束 `kind` 与对应 loader 一一匹配，避免运行时错配。

在 `MicroblogDataSource` 与 `SearchCapability` 中新增：
- `public fun searchTabs(query: String): ImmutableList<SearchTab>`:
  - 默认实现根据 `searchOperations` 生成：若包含 `SearchOperation.Posts` 则追加 `Timeline` Tab（id `"posts"`, title `UiStrings.Posts`），若包含 `SearchOperation.Profiles` 则追加 `Users` Tab（id `"users"`, title `UiStrings.Users`）。
  - `SearchCapability.canSearch` 扩展为：`supports(SearchOperation.Posts) || supports(SearchOperation.Profiles) || hasDeclaredSearchTabs`（对插件或仅支持自定义 Tab/Hashtags 的数据源也能正常启用搜索）。
- `public val supportsRemoteSearchSuggestions: Boolean get() = true` 与 `public suspend fun searchSuggestions(query: String): SearchSuggestions? = null`：
  - **显式区分 `null` 与空 `SearchSuggestions()`**：
    - 返回 `null`：表示交由 `SearchSuggestionsPresenter` 执行统一兜底逻辑（仅当 `supportsRemoteSearchSuggestions == true` 时，从 `searchTabs(query)` 中优先取第一个 `Users` Tab 与第一个 `Hashtags` Tab，各以 `pageSize = 5` 拉取首屏 `PagingRequest.Refresh` 并容错合并）。
    - 返回非空 `SearchSuggestions`（包括空 `SearchSuggestions()`）：表示数据源已自行接管联想结果，**不再触发通用兜底**（用于 X 等限流平台防止 typeahead 失败时意外退回打重型 GraphQL 搜索）。
  - 当 `supportsRemoteSearchSuggestions == false`（如 VVO / Nostr）时，`SearchSuggestionsPresenter` 仅执行 0ms 本地历史/已搜账号过滤，不发远端 debounce 请求且 `canSuggest = false`（不显示远端加载指示）。

在 `UiStrings.kt` 末尾仅追加本次实际用到的本地化枚举（如 `Users`, `Hashtags`, `Top`, `Latest`, `Creators`, `Realtime`, `SortDateDesc`, `SortDateAsc`, `SortPopular` 等，**不**追加未使用的匹配模式枚举，按各端已有字符串资源复用或补齐）。

---

### 5.2 八个内置数据源的搜索 Tab 与实时建议映射

| 平台 | `searchTabs(query)` 声明 | `searchSuggestions(query)` 实现 |
|------|--------------------------|----------------------------------|
| **X (`social/xqt`)** | 1. **热门**（`id="top"`, `Timeline`, `product="Top"`）<br>2. **最新**（`id="latest"`, `Timeline`, `product="Latest"`）<br>3. **用户**（`id="users"`, `Users`, `product="People"`）<br>4. **媒体**（`id="media"`, `Gallery`, `product="Media"`） | 重写：补齐 [V11GetApi.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_ios_search_discover/social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/network/xqt/api/V11GetApi.kt#L62-L63) 的 `1.1/search/typeahead.json` 响应 DTO（替换现有 `Response<Unit>` 占位），调用 `resultType="events,users,topics"` 解析前 5 位 `users` 与前 5 条 `topics`（映射为 `UiHashtag`）。**接口失败或空结果时返回空 `SearchSuggestions()`（而非 `null`），绝不降级打限流严格的 GraphQL `SearchTimeline`**（且单独捕获非取消异常避免 403/215 影响输入体验）。 |
| **Bluesky (`social/bluesky`)** | 1. **热门**（`id="top"`, `Timeline`, `sort="top"`）<br>2. **最新**（`id="latest"`, `Timeline`, `sort="latest"`）<br>3. **用户**（`id="users"`, `Users`, `searchActors`） | 默认兜底（调用 `searchActors(limit=5)`；如 lexicon 已含 `searchActorsTypeahead` 也可优先使用）。 |
| **Pixiv (`social/pixiv`)** | 1. **插画**（`id="illusts"`, `Gallery`），带单维度排序筛选 `filter`：`最新`（`date_desc`，默认）/ `热门`（`popular`：读取 `PixivCredential.userIsPremium`，会员走分页 `searchIllusts(sort=PopularDesc)`，非会员走 `popularPreviewIllusts`）/ `旧到新`（`date_asc`）<br>2. **用户**（`id="users"`, `Users`） | 重写：在 `PixivAppResources` 补 `v2/search/autocomplete` 并行拉取前 5 个标签补全 + 前 5 位 `searchUsers`；任一路失败则容错保留另一路结果。 |
| **Mastodon & GuestMastodon (`social/mastodon`)** | 1. **帖子**（`id="posts"`, `Timeline`）<br>2. **用户**（`id="users"`, `Users`）<br>3. **话题标签**（`id="hashtags"`, `Hashtags`, `searchV2(type="hashtags")`） | 重写：单次调用 `searchV2(query=query, type=null, limit=5)` 同时取出 `accounts` 与 `hashtags`；失败返回空 `SearchSuggestions()`。 |
| **Misskey (`social/misskey`)** | 1. **帖子**（`id="posts"`, `Timeline`）<br>2. **用户**（`id="users"`, `Users`） | 默认兜底（前 5 位用户）。 |
| **Weibo / VVO (`social/vvo`)** | 1. **综合**（`id="all"`, `Timeline`, `type=1`）<br>2. **实时**（`id="realtime"`, `Timeline`, `type=61`）<br>3. **用户**（`id="users"`, `Users`, `type=3`） | `supportsRemoteSearchSuggestions = false`（仅 0ms 本地历史/已搜账号匹配，避免每 300ms 触发 `service.config()` + `getContainerIndex` 双请求被微博风控）。 |
| **Fanbox (`social/fanbox`)** | 1. **帖子**（`id="posts"`, `Timeline`）<br>2. **创作者**（`id="creators"`, `Users`） | 默认兜底（前 5 位创作者）。 |
| **Nostr (`social/nostr`)** | 1. **帖子**（`id="posts"`, `Timeline`）<br>2. **用户**（`id="users"`, `Users`） | `supportsRemoteSearchSuggestions = false`（仅 0ms 本地历史/已搜账号匹配，避免每 300ms 反复向 NIP-50 中继发 WebSocket 查询）。 |

> 注意（由实现者核实）：Bluesky 的 `SearchPostsQueryParams` 需核对生成模型中 `sort` 参数的类型与取值；VVO 的 `type=61` 需在实现时对照现有 `getContainerIndex` 卡片解析逻辑（与 `type=1` 一致解析 `card.mblog` / `cardGroup`）。

---

### 5.3 插件系统扩展（`feature/plugin`）

参考 `ProfileTabManifestV1` 与 `PostContextTabsV2` 的既有规范，向后兼容扩展 `feature/plugin`：

1. **Manifest（[PluginManifestV1.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_ios_search_discover/feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestV1.kt)）**：
   在 `PluginPlatformManifestV1` 新增可选字段（默认 `emptyList()`）：
   ```kotlin
   val searchTabs: List<SearchTabManifestV1> = emptyList(),
   ```
   ```kotlin
   @Serializable
   public enum class SearchTabKindV1 {
       @SerialName("timeline") Timeline,
       @SerialName("gallery") Gallery,
       @SerialName("users") Users,
       @SerialName("hashtags") Hashtags,
   }

   @Serializable
   public data class SearchTabFilterOptionManifestV1(
       val id: String,
       val title: PluginTextV1,
   )

   @Serializable
   public data class SearchTabFilterManifestV1(
       val options: List<SearchTabFilterOptionManifestV1>,
       val defaultOptionId: String,
   )

   @Serializable
   public data class SearchTabManifestV1(
       val id: String,
       val title: PluginTextV1,
       val kind: SearchTabKindV1 = SearchTabKindV1.Timeline,
       val filter: SearchTabFilterManifestV1? = null,
       val parameters: Map<String, String> = emptyMap(),
   )
   ```
2. **ABI 操作（[PluginAbiV1.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_ios_search_discover/feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/abi/PluginAbiV1.kt)）**：
   在 `Capabilities.SEARCH`（`"flare.datasource.search/v1"`）的 `knownCapabilityOperations` 中新增两个可选操作（均门控在 `apiVersion >= 2`，沿用 `supportedApiVersions = setOf(1, 2)`）：
   - `"searchPage"`：用于拉取 `searchTabs` 声明的任意 Tab 分页结果。
   - `"suggest"`：用于插件返回实时搜索建议。
3. **Wire 协议（`WireOperationsV1.kt` / 新文件 `WireSearchV1.kt`）**：
   ```kotlin
   @Serializable
   public data class SearchPageRequestV1(
       val query: String,
       val tabId: String,
       val page: PageRequestV1,
       val filterId: String? = null,
       val parameters: Map<String, String> = emptyMap(),
   )

   @Serializable
   public data class SearchSuggestionsV1(
       val users: List<ProfileV1> = emptyList(),
       val hashtags: List<HashtagV1> = emptyList(),
   )
   ```
   - `searchPage` 的响应类型随 `SearchTabKindV1` 确定：`Timeline`/`Gallery` → `PageV1<TimelineItemV1>`；`Users` → `PageV1<ProfileV1>`；`Hashtags` → `PageV1<HashtagV1>`。
   - `suggest` 请求使用轻量 `SearchSuggestRequestV1(query: String, limit: Int = 5)`，返回 `SearchSuggestionsV1`。
4. **校验器（`PluginManifestValidatorV1` & `PluginPackageValidator`）**：
   - `apiVersion >= 2` 门控：若声明了 `platform.searchTabs` 非空，或在 `flare.datasource.search/v1` 中声明了 `"searchPage"` / `"suggest"`，必须满足 `apiVersion >= 2`（与 `contextTabs`/`contextPage` 保持一致）。
   - 校验 `platform.searchTabs` 的 `id` 唯一非空、`title` 本地化键合法；若声明了 `filter`，校验 `options` 非空、`id` 唯一且 `defaultOptionId` 存在于 `options` 中。
   - 配对校验：`platform.searchTabs` 非空与 `flare.datasource.search/v1` 声明 `"searchPage"` 必须成对出现（一方声明则另一方必填）。
5. **适配器（[PluginDataSourceV1.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_ios_search_discover/feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginDataSourceV1.kt)）**：
   - 若 manifest 声明了 `searchTabs` 且 capability 支持 `searchPage`，`searchTabs(query)` 映射 manifest 中的每个 Tab 并绑定到 `searchPage`；否则回退到父类默认逻辑（基于既有 `posts` / `profiles` 生成默认 Tab）。
   - **向后桥接**：当插件声明了 `searchTabs` + `searchPage` 但未声明旧 `"posts"` / `"profiles"` 操作时，`PluginDataSourceV1` 自动将第一个 `Timeline`/`Gallery` Tab（使用默认筛选）桥接给 `searchStatus(query)`、将第一个 `Users` Tab 桥接给 `searchUser(query)`，并在 `searchOperations` 中相应包含 `SearchOperation.Posts` / `SearchOperation.Profiles`，确保 AI Agent 和列表选人无缝工作。
   - 若 capability 支持 `suggest`，`searchSuggestions(query)` 调用 `suggest` 并映射 `SearchSuggestionsV1`（调用失败返回空 `SearchSuggestions()` 不再重复触发 `searchPage`）；未声明 `suggest` 时返回 `null` 走 Presenter 通用兜底。
   - 同步更新 `feature/plugin/sdk` 中的 TypeScript 类型定义、`manifest.schema.json` 与作者文档（`AI_AUTHORING.md` / `manifest.md`）以及插件单测。

---

### 5.4 搜索历史与最近搜过的账号持久化（`shared`）

1. **关键词历史（`AppDatabase` 保持向后兼容）**：
   - `DbSearchHistory`（表结构与 `AppDatabaseExport` 导入导出格式完全不变）。
   - `SearchHistoryRepository` 已有 `deleteAllSearchHistory()`，在 Presenter 侧直接暴露 `clearSearchHistory()` 供全端「清空」按钮调用。
2. **最近搜索的账号（`CacheDatabase` v59 → v60）**：
   - 在 `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/model/DbSearchProfileHistory.kt` 新增实体：
     ```kotlin
     @Entity(
         indices = [
             Index(value = ["accountType", "userKey"], unique = true),
             Index(value = ["accountType", "searchedAt"]),
         ],
     )
     internal data class DbSearchProfileHistory(
         val accountType: DbAccountType,
         val userKey: MicroBlogKey,
         val profile: UiProfile,
         val searchedAt: Long,
         @PrimaryKey
         val _id: String = "$accountType-$userKey",
     )
     ```
   - 提供 `CacheDatabase.MIGRATION_59_60`（创建 `DbSearchProfileHistory` 表与两条索引），并在 `ProvideDatabase.kt` 注册，保证非破坏性升级。
   - 新增 `SearchProfileHistoryDao`（按 `accountType` 查询按 `searchedAt DESC` 排序、上限保留最近 20 条，支持 upsert、按 `(accountType, userKey)` 单删、按 `accountType` 全清）。
   - 在 `AccountRepository` 删除账号和 `CacheDatabase.clearGuestPluginData` 清理访客插件时，同步调用 `deleteByAccountType`。
   - 读取时统一对每个 `UiProfile` 执行 `.withProxy(ProxyRef.forAccountType(accountType))`（与 `LocalCacheRepository` 一致）。
   - **写入时机**：仅当用户在**搜索建议**（本地/远端用户联想或最近搜过用户本身）或**搜索结果的 `Users` Tab** 中点击某个用户进入主页时，调用 `recordSearchedProfile(profile)` 写入/刷新 `searchedAt`。

---

### 5.5 Presenter 层（`shared`）

#### 1) `SearchPresenter`（`@WebPresenter("search")`）
重构为**单 Presenter 懒加载多 Tab** 模型：

```kotlin
@Immutable
public data class SearchTabDescriptor(
    public val id: String,
    public val title: UiText,
    public val kind: SearchTabKind,
    public val filters: ImmutableList<SearchTabFilterOption> = persistentListOf(),
    public val selectedFilterId: String? = null,
)

@Immutable
public interface SearchState {
    public val query: String
    public val searching: Boolean
    public val tabs: ImmutableList<SearchTabDescriptor>
    public val selectedTabId: String?
    public val selectedTabKind: SearchTabKind?
    public val selectedTabFilters: ImmutableList<SearchTabFilterOption>
    public val selectedFilterId: String?

    // 顶层 PagingState（兼容 @WebPresenter PagingStateCodec）
    public val selectedTimeline: PagingState<UiTimelineV2>
    public val selectedUsers: PagingState<UiProfile>
    public val selectedHashtags: PagingState<UiHashtag>

    public val isSearchUnavailable: Boolean
    public val isSelectedTabEmpty: Boolean
    public val isRefreshing: Boolean
    public val accounts: UiState<ImmutableList<UiProfile>>
    public val defaultAccountType: UiState<AccountType>
    public val selectedAccount: UiProfile?
    public val selectedAccountType: AccountType

    public fun search(query: String)
    public fun selectTab(tabId: String)
    public fun selectFilter(filterId: String)
    public suspend fun refreshSuspend()
    @WebIgnore public fun setAccount(profile: UiProfile)
    public fun setAccountKey(key: MicroBlogKey)
    public fun recordSelectedUserByKey(userKey: MicroBlogKey)
}
```

关键行为规则：
- **懒加载与缓存**：在 `(dataSource, query)` 作用域内维护已访问过的 `(tabId, filterId)` → `Pager/Flow` 缓存集合。初始仅激活第一个 Tab（`tabs.firstOrNull()?.id`）；只有当某个 `(tabId, filterId)` 被选中过时才创建其 `Pager` 并在该作用域内保留，切回已访问 Tab 直接复用已加载结果不重拉。未选中渠道的 `PagingState` 返回 `PagingState.Empty {}`。
- **切号 / 改词重置**：`dataSource` 或 `query` 变化时，清空上一轮分页缓存；若新数据源恰好存在同名 `selectedTabId` 则保留选中，否则回到第一个 Tab；每个 Tab 的 `selectedFilterId` 默认为其 `filter.defaultOptionId`。
- **刷新**：`refreshSuspend()` 仅刷新当前激活 Tab 对应的 `PagingState`。
- **服务错误**：若 `serviceState` 为 `UiState.Error`，按当前激活渠道（默认 `selectedTimeline`）暴露 `PagingState.Error(throwable, retryService)`。
- **Discover 内联复用**：更新 `rememberDiscoverSearchState(discover)`（或由 UI 直接同步 `selectedAccountType`），确保切换 Discover 账号时在搜索状态下无缝重搜。

#### 2) `SearchSuggestionsPresenter`（`@WebPresenter("searchSuggestions")`）
替代原 `SearchHistoryPresenter`（原 `SearchHistoryPresenter` 若已无外部调用则清理，或作为薄封装废弃），统一托管**搜索建议全状态**：

```kotlin
@Immutable
public interface SearchSuggestionsState {
    public val draftQuery: String
    public val recentProfiles: ImmutableList<UiProfile>
    public val recentKeywords: ImmutableList<UiSearchHistory>
    public val suggestedUsers: ImmutableList<UiProfile>
    public val suggestedHashtags: ImmutableList<UiHashtag>
    public val isLoadingSuggestions: Boolean
    public val canSuggest: Boolean

    public fun updateDraftQuery(query: String)
    public fun updateAccountType(accountType: AccountType)
    public fun recordKeyword(keyword: String)
    public fun deleteKeyword(keyword: String)
    public fun clearKeywords()
    @WebIgnore public fun recordSearchedProfile(profile: UiProfile)
    public fun recordSearchedProfileByKey(userKey: MicroBlogKey)
    public fun deleteSearchedProfile(userKey: MicroBlogKey)
    public fun clearSearchedProfiles()
}
```

> 说明：`recordSearchedProfileByKey(userKey)` 供 Web 端在点击 `suggestedUsers` / `recentProfiles` 时记录最近搜索用户；`SearchState.recordSelectedUserByKey(userKey)` 供 Web 端在点击 `selectedUsers` 结果时从当前分页快照查出 `UiProfile` 并写入同一仓储，两者均避开 `WebPresenterProcessor` 的 `UiProfile` 入参限制。Apple/Compose 端直接调 `@WebIgnore` 的 `recordSearchedProfile(profile)`。

关键行为规则：
- **0ms 本地过滤**：
  - `draftQuery` 为空白时：`recentProfiles` 展示当前账号全部最近搜索用户（最多 10–20 个），`recentKeywords` 展示全部最近搜索词，`suggestedUsers` / `suggestedHashtags` 为空，`isLoadingSuggestions = false`。
  - `draftQuery` 非空时：`recentKeywords` 与 `recentProfiles` 立即在内存按 `localizedCaseInsensitiveContains` 过滤（匹配名称或 handle），0ms 响应。
- **300ms Debounce + 自动取消**：
  - 对 `(accountType, draftQuery.trim())` 流做 `distinctUntilChanged()` + `debounce(300.milliseconds)` + `flatMapLatest`：
  - 若 trimmed query 长度 `< 1`（空白），直接清空远端建议；否则标记 `isLoadingSuggestions = true`，调用当前 `dataSource.searchSuggestions(query)`（为 `null` 时走 5.1 统一兜底，并行取前 5 个用户 + 前 5 个标签），去重掉已在匹配结果中出现的项，出错时静默降级为空列表（不阻断用户按回车直接搜索）。
  - 切换 `accountType` 时立即切换 `recentProfiles` 查询并取消旧账号的在途联想请求。

#### 3) `DiscoverPresenter`
保持核心结构不变，补充一项：
- 暴露 `canSearch: Boolean`（基于 `search?.canSearch == true`，不仅限于 `Posts`，供 UI 判断点击标签或提交搜索是否可用），原有 `canSearchPosts` 可保留或等价对齐。

---

### 5.6 iOS Discover & Search 重构（核心视觉与交互升级）

把 iOS 端的 Discover 与 Search 从 `FlareAppleUI` 共用的大文件中独立出来（位于 `appleApp/ios/UI/Screen/DiscoverScreen.swift` 和 `appleApp/ios/UI/Screen/SearchScreen.swift`，可抽若干共享的轻量纯展示子组件到 `appleApp/ios/UI/Component/Search/`），`DiscoverContentScreen` 与 `FlareAppleUI/SearchScreen` 仅服务 macOS（或重构为清晰分平台实现）。

#### A. iOS `DiscoverScreen`（方案 A）
1. **顶部导航栏**：
   - 大标题 `discover_title`，**右上角账号切换保持现有 `AvatarView + handle + chevronDown` Menu 样式不变**。
2. **主体列表（接回 UIKit `UITimelineCollectionView`）**：
   - 使用 `UITimelineCollectionView`（配合 `TimelineListBackground(columnPolicy: .adaptive)`），根据 `TimelineColumnPolicy.adaptive` 自动在 iPad 上多列排版，自动遵循 `timelineDisplayMode`（Card / Plain）背景和分割线规范。
   - **推荐用户区（accessory item）**：
     - 标题行使用统一小节标题样式（`.subheadline.weight(.semibold)` + `.flareSecondaryText()`，与卡片边缘对齐）。
     - Edge-to-edge 横向 `ScrollView(.horizontal)`（`.padding(.horizontal, ...)` 放在内部 `LazyHStack` 上而非外层，彻底消除左右硬裁切！）。
     - 每张用户卡片宽度固定约 `240–260pt`、圆角 `18pt`（`style: .continuous`），填充 `Color.flareSecondarySystemGroupedBackground`（Plain 模式下带细描边），内含：头像 + 显示名（含 `UiProfile.Mark` 认证/Bot/锁图标）+ `@handle` + **最多 2 行 `description` 简介预览**（无简介时展示粉丝数或优雅收紧），高度协调。
     - 加载态展示 3 张同尺寸骨架占位卡（不再是裸白行 `ProgressView`）。
   - **热门话题区（accessory item）**：
     - 使用 `HFlow(spacing: 8)`，内边距与页面卡片对齐。
     - 每枚胶囊圆角 `12pt`（与卡片体系协调），显示 `#hashtag` 主标题；当 `item.description` 非空且与主标题不同时，在下方以 `.caption2` + `.flareSecondaryText()` 显示副标题（如 Pixiv 中文译名）。
     - 加载态展示若干不同宽度的圆角胶囊骨架占位。
   - **推荐内容区**：
     - 直接由 `UITimelineCollectionView` 渲染 `presenter.state.status`（Pixiv 等视觉为主的平台仍可正常复用其现有 `UiTimelineV2` 渲染）。
     - 任一区块报错时，使用透明背景的无框错误提示卡片并带重试按钮（绝不出现带分割线的默认白行）。
   - **Tab 栏交互**：接入 `tabBarNotificationCenter`，支持单点 Tab 回顶、顶部双击 Tab 触发触感反馈并刷新（对齐 `NotificationScreen`）。

#### B. iOS 搜索流与搜索建议层（统一 Discover 内搜索与独立 `Route.search`）
1. **清晰的状态机（消除 `.searchable` 状态打架）**：
   - 明确区分 3 个视图阶段（`DiscoverViewPhase`）：
     1. `.discover`：未聚焦搜索框且无已提交搜索词 → 显示上述 Discover UIKit 列表。
     2. `.suggestions`：搜索框处于编辑聚焦态（`isSearchPresented == true`）且用户正在输入或尚未提交当前词 → 显示全屏自定义 `IOSSearchSuggestionsView`。
     3. `.results(query)`：用户提交搜索词或点击 Discover 热门话题/建议标签 → 显示 `IOSSearchResultsView`（带多 Tab 与筛选）。
   - **不再使用受限的 `.searchSuggestions` 修饰符**，也不再在 `onChange(of: searchText)` 里用 `DispatchQueue.main.async` 强行回写 `searchText`。
   - **提交搜索 / 点击 Discover 热门话题的导航方式（我的建议，见第 6 节标注）**：
     - 在 Discover 中点击热门话题或提交搜索时，**原地切入 `.results(query)`**（配合 `Tab(..., role: .search)` 的 iOS 原生搜索体验），并在导航栏/顶部清晰呈现当前搜索词，点击搜索框内的清除或「取消」可一键回到 Discover；同时在帖子中点击 `#hashtag` 深链进入的 `Route.search(accountType, query)` 复用同一套 `IOSSearchResultsView` + `IOSSearchSuggestionsView`。
2. **自定义 `IOSSearchSuggestionsView`**：
   - 使用标准可滚动 `ScrollView` + `Color.flareSystemGroupedBackground`（与 Card/Plain 同步），支持 `.scrollDismissesKeyboard(.interactively)`。
   - **空输入态**：
     - 「最近搜索的账号」小节（有数据时显示，右侧「清空」按钮）：edge-to-edge 横向头像列（44pt 圆头像 + 名称 + `@handle` + 右上角小 `✕` 删除按钮）；点击直接打开用户主页并刷新记录。
     - 「最近搜索」小节（有数据时显示，右侧「清空」按钮）：圆角分组卡片内列出历史关键词，每行支持点击直接搜索、右侧 `✕` 或左滑删除。
     - 若开启 `agentEnabled`：底部以一张精致分组卡片呈现「向 AI 提问」（不再使用遮挡底部的悬浮大蓝按钮 `AskAiSearchAccessory`）。
   - **输入态（`draftQuery` 非空）**：
     - 顶部快捷操作分组卡：「搜索 “`<query>`”」+（开启 AI 时）「向 AI 提问 “`<query>`”」。
     - 匹配的「最近搜索」词与「最近搜索的账号」（0ms 立即展示，若有匹配）。
     - 「话题标签」分组卡（标题右侧在 `isLoadingSuggestions` 时展示小号 inline `ProgressView`）：`#` 图标 + 标签名 + 可选 `description` 副标题；点击直接提交搜索。
     - 「用户」分组卡：头像 + 名称/认证标 + `@handle` + 粉丝数（非 0 时）；点击直接打开用户主页并调用 `recordSearchedProfile(user)`。
3. **`IOSSearchResultsView`（多 Tab 搜索结果）**：
   - 顶部紧接导航栏固定展示 `SearchTabBar`：完全复用 `FlareTabBarStyle`（Card/Gallery 模式为胶囊滑动指示器，Plain 模式为下划线 + 细分割线，参考 [StatusDetailScreen.swift](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_ios_search_discover/appleApp/ios/UI/Screen/StatusDetailScreen.swift#L132-L212)），当激活 Tab 存在 `selectedTabFilters`（如 Pixiv 排序）时，在 Tab 栏最右侧展示下拉 `Menu`（当前筛选项 + `chevron.down`）。仅 1 个 Tab 且无筛选时隐藏 Tab 栏。
   - 下方内容区按 `selectedTabKind` 原生渲染，且共享 `.refreshable` 与 Tab 回顶：
     - `.timeline` → `UITimelineCollectionView(data: selectedTimeline, ...)`（iPad 自动多列、Plain/Card 统一）。
     - `.gallery` → `UIGalleryTimelinePagingView(data: selectedTimeline)`（原生瀑布流网格）。
     - `.users` → `UITimelineCollectionView(userData: selectedUsers, ...)`（升级用户行卡片支持展示 1–2 行简介与粉丝数，点击用户打开主页的同时回调 `recordSearchedProfile(user)`）。
     - `.hashtags` → 分组卡片列表（支持加载骨架、分页追加、错误重试、空状态），点击标签即刻以此标签发起新搜索。
   - 底部/空态与不可用态：根据 `isSearchUnavailable` / `isSelectedTabEmpty` 展示统一 `ListEmptyView`。

---

### 5.7 其余四端同步切换

所有四端统一接入 `SearchPresenter` 与 `SearchSuggestionsPresenter`，彻底移除旧的 `searchState.users` + `searchState.status` 拼装视图：

1. **macOS（`appleApp/macos` + `FlareAppleUI`）**：
   - `DiscoverContentScreen` 与 `SearchScreen` 专供 macOS（或抽共享组件）：保留 macOS 顶栏的 `AskAiSearchToolbarButton`、刷新按钮和账号 Popover。
   - 搜索结果上方新增 Tab 切换栏（`.segmented` 或横向胶囊按钮行，多 Tab 时横向滚动）+ 右侧筛选 `Picker`/菜单；内容区按 `selectedTabKind` 分别渲染时间线列表、瀑布流/网格画廊（复用 `TimelineGalleryItemView`）、完整用户分页列表（点击记入最近搜过的账号）和话题标签列表。
   - 搜索建议支持展示「最近搜索的账号」+「最近搜索（含清空）」+ 300ms debounce 远端用户与话题联想。
2. **Android（`app/`）**：
   - `SearchBar` 展开后的全屏建议页升级：空态上方增加横向「最近搜索的账号」头像行（可单删/清空）+「最近搜索（带清空按钮）」；输入时展示本地匹配 + debounce 远端话题标签与用户行（点击用户进主页并记录，点击标签直接搜）；保留底部 `ExtendedFloatingActionButton` 或统一内联「问 AI」入口。
   - `searchContent` 重构为多 Tab 视图：上方使用 Material 3 `SecondaryScrollableTabRow`（或 `FilterChip` 行）+ 右侧可选筛选 `DropdownMenu`；内容区根据 `selectedTabKind` 渲染帖子流（`LazyStatusVerticalStaggeredGrid`）、Gallery 网格（复用现有 Gallery 帖子卡片）、完整 `Users` 分页列表（含简介预览，点击记录）和 `Hashtags` 分页列表。
3. **Desktop（`desktopApp/`）**：
   - `DiscoverScreen` 与 `SearchScreen` 的 `AutoSuggestionBox` 下拉浮层升级为分区建议：空态显示「最近搜索的账号」与「最近搜索（含清空）」；输入态显示 debounce 联想的话题标签与用户。
   - `SearchScreen` 账号切换下方增加 Fluent `LiteFilter` / `PillButton` Tab 切换栏 + 可选筛选下拉，按 `selectedTabKind` 渲染帖子流、Gallery 网格、完整用户网格/列表和话题标签列表。
4. **Web（`web/`）**：
   - 重新运行 `web/scripts/generate-presenters.mjs`（或对应 Gradle/pnpm 生成任务）生成新版 `search.svelte` 与新增 `searchSuggestions.svelte` 绑定。
   - `/search` 路由 URL 参数扩展支持 `?account=...&q=...&tab=...&filter=...`（保留前进后退与分享直达能力）。
   - 搜索框聚焦/输入时展示下拉建议面板（最近搜过的账号头像条 + 最近搜索含清空 + debounce 远端用户/标签）。
   - 搜索结果区上方渲染 Tab 栏 + 可选筛选下拉，下方按 `selectedTabKind` 渲染：`Timeline` 复用 `TimelineList`，`Gallery` 新增轻量**帖子级瀑布流卡片网格**（展示首图 + 作者头像/昵称），`Users` 渲染完整用户列表（点击跳转主页并调 `recordSelectedUserByKey`），`Hashtags` 渲染可点击话题列表。

---

## 6. 交由实现者决定的细节与默认拍板（What's Left to the Builder）

### 我先替你拍板的默认细节（审阅时如有异议可直接推翻）
1. **Discover 提交搜索 / 点热门标签的交互**：在 iOS Discover 中提交搜索或点击热门话题后，**在当前 Tab 内原地切入多 Tab 搜索结果**（顶部清晰展示搜索词与返回/取消回到 Discover），而不是在 Discover 上再 Push 一层带重复搜索框的页面；从帖子中点 `#hashtag` 深链进入的 `Route.search` 复用同一套搜索结果组件。
2. **iOS 搜索结果 Tab 切换动效**：以点击 Tab 切换 + 轻过渡动画为主（不预加载相邻 Tab），后续如需手势滑动可在点击切换稳定后再叠加，优先保证绝不误触发限流。
3. **插件 `apiVersion` 门控与旧接口桥接**：`platform.searchTabs`、`searchPage`、`suggest` 沿用 `apiVersion >= 2`（不升 v3），与 `contextTabs`/`contextPage` 一致；插件仅实现 `searchTabs` + `searchPage` 时，`PluginDataSourceV1` 自动桥接第一个帖子/用户 Tab 给 `searchStatus`/`searchUser`，让 AI Agent 和列表选人无缝工作。
4. **Web 端记录最近搜过的账号**：沿用现有 `@WebIgnore` 惯例不改 KSP 编译器，通过 `SearchSuggestionsState.recordSearchedProfileByKey(userKey)` 与 `SearchState.recordSelectedUserByKey(userKey)` 写入同一份仓储。
5. **高限流/重型平台的 Debounce 远端联想保护**：约定 `searchSuggestions(query)` 返回 `null` 才走通用兜底，返回空 `SearchSuggestions()` 表示显式抑制兜底；X 的 `typeahead.json` 失败或空结果时返回空 `SearchSuggestions()`（绝不降级打 GraphQL）；Weibo (VVO) 与 Nostr 关闭远端 debounce（`supportsRemoteSearchSuggestions = false`，仅 0ms 本地历史匹配）。
6. **最近搜索账号上限与防抖参数**：每个 `accountType` 本地保留最近 **20** 条最近搜索用户；远端建议防抖 **300ms**，每类（用户 / 话题标签）默认最多展示 **5** 条。

### 留给实现者自行决定的细节
- 具体 UI 间距、字体字号微调、骨架闪烁动画细节及暗黑/高对比度配色适配（需遵循各端现有主题 token）。
- 内部私有 helper 类、DAO 方法命名、Swift/Kotlin 文件拆分粒度。
- 单元测试、数据库迁移测试、插件校验测试与 UI 交互测试的具体用例编排（需覆盖：`SearchPresenter` 懒加载与缓存、`SearchSuggestionsPresenter` debounce 取消与按账号隔离、`CacheDatabase` 59→60 迁移、`PluginManifestValidatorV1` 与 `PluginDataSourceV1` 新老插件兼容、Web presenter 生成与各端编译验证）。
