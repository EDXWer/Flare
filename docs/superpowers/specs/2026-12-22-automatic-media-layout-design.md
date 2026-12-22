# 媒体布局「自动（Auto）」模式设计

日期：2026-12-22
状态：已确认（Approved）

---

## 1. 背景与意图（Intent & Why）

Flare 当前的媒体布局（`TimelineMediaLayout`）仅支持 `Grid`（网格）与 `Carousel`（平铺）两种模式，既可全局配置也可按单时间线覆写。在**混合时间线**（聚合多个不同平台账号的时间线）场景下，不同平台原生客户端的多图排版习惯存在明显差异（例如 X、Pixiv 更适合横向平铺，微博九宫格以及 Mastodon / Bluesky / Misskey 等更适合网格），强制统一为网格或平铺都无法兼顾混合时间线的阅读体验。

本次设计为 `TimelineMediaLayout` 新增 **`Auto`（自动）** 模式，并将其设为全局默认布局：
- 当时间线外观设置为 **`Auto`** 时，每条帖子使用写入在 `UiTimelineV2.Post` 上的 **`preferredMediaLayout`** 进行展示（不同平台、甚至插件单帖可各自表达最合适的默认布局）。
- 当时间线外观显式设置为 **`Grid`** 或 **`Carousel`** 时，强制覆盖所有帖子的 `preferredMediaLayout`，保持原有行为不变。

---

## 2. 目标、非目标与反目标（Goals, Non-Goals, Anti-Goals）

### Goals
1. **新增 `Auto` 模式并设为默认**：`TimelineMediaLayout` 新增 `Auto`，`AppearanceKeys.MediaLayout` 默认值由 `Grid` 改为 `Auto`；同时保证已有用户的持久化偏好（`Grid` / `Carousel`）升级后无损兼容、不发生错位。
2. **帖子级 `preferredMediaLayout` 与平台级默认声明**：
   - 新增独立二值枚举 `PostMediaLayout`（`Grid` / `Carousel`），作为 `UiTimelineV2.Post.preferredMediaLayout`（默认 `PostMediaLayout.Grid`）与 `PlatformSpec.defaultMediaLayout`（默认 `PostMediaLayout.Grid`）的类型。
   - 8 个内置平台的默认映射：
     - **平铺（`Carousel`）**：**X（`xQt`）**、**Pixiv**
     - **网格（`Grid`）**：**VVo（微博）**、**Bluesky**、**Mastodon**、**Misskey**、**Nostr**、**FANBOX**
3. **外部插件双粒度协议支持**：
   - **平台级**：`PluginPlatformManifestV1` 新增可选 `mediaLayout`（`"grid"` / `"carousel"`），作为该插件所有帖子的默认布局（未声明时兜底 `Grid`）。
   - **单帖级**：`PostV1` 新增可选 `preferredMediaLayout`（`"grid"` / `"carousel"`），优先级高于平台级 `mediaLayout`，解析顺序为 `post.preferredMediaLayout ?: platform.mediaLayout ?: Grid`。
   - 同步更新插件 JSON Schema、Schema 测试夹具、TypeScript 类型定义与 SDK 文档。
4. **缓存数据库升级清理**：将 `CACHE_DATABASE_VERSION` 从 `59` 升级至 `60`，通过既有破坏性重建策略清理旧缓存帖子，避免旧缓存缺少 `preferredMediaLayout` 导致升级后 X / Pixiv 帖子短暂错位。
5. **四端统一解析与设置 UI**：覆盖 Android（`app` + `compose-ui`）、Desktop（`desktopApp` + `compose-ui`）、iOS（`appleApp/ios` UIKit + SwiftUI + `FlareAppleUI`）、macOS（`appleApp/macos` + `FlareAppleUI`）：
   - 全局设置与单时间线外观编辑器的选项顺序统一为：**自动 / 网格 / 平铺**（`Auto` / `Grid` / `Carousel`）。
   - 「媒体网格最多显示 9 项（`LimitMediaGridToNine`）」在 `Auto` 和 `Grid` 模式下均显示（仅在 `Carousel` 模式下隐藏）。
   - 主帖、引用贴、内联父帖、回复预览以及帖子详情页均各自独立按自身 `preferredMediaLayout` 解析。
   - 静态分享截图卡片（`StatusShareContent`）显式强制 `mediaLayout = Grid`，避免静态长图截断横向平铺媒体。

### Non-Goals
- **Web 端（`web/`）**：Web 端 `PostMediaGrid.svelte` 当前仅有网格实现、无平铺组件，本次不改造 Web UI（仅保证 `shared` 的 WasmJS 与 `@WebPresenter` 正常编译）。
- **按平台自定义布局设置页**：不向用户暴露「逐平台配置网格/平铺」的二级设置界面；用户仍可通过「单时间线外观覆写」为特定时间线固定为网格或平铺。
- **RSS 卡片（`UiTimelineV2.Feed`）**：RSS 时间线卡片仅展示单张预览图，不涉及多图布局切换。
- **单图尺寸与平铺比例算法**：`TimelineSingleMediaLayout`、`expandMediaSize`、`limitSingleMediaHeight` 及 `TimelineCarouselLayout` 均保持不变。

### Anti-Goals
- **禁止破坏既有外观设置 ProtoBuf 序号**：不得将 `Auto` 插入 `TimelineMediaLayout` 的第 0 位，否则老用户持久化在 `AppearanceBag` 中的 `Grid`（0）/ `Carousel`（1）会发生静默错位。
- **禁止将未解析的 `Auto` 传入底层媒体视图或帖子模型**：`UiTimelineV2.Post`、`PlatformSpec`、插件协议以及 iOS UIKit 的 `StatusUIKitMedia` 均只接受具体的二值类型（`Grid` / `Carousel`），从类型层杜绝非法状态。
- **不引入额外的全局外观字段或 UI 环境透传**：不改动 `TimelineAppearance` 属性列表（避免牵动 Apple 端多处 `doCopy(...)` 与 Web 导出类型），也不改动 `EnvironmentSettingsPresenter`。

---

## 3. 约束（Constraints）

1. **外观设置 ProtoBuf 向后兼容**：`AppearanceSynthesizer` 使用 `ProtoBuf.encodeToHexString` 按枚举序号序列化 `TimelineMediaLayout`（当前 `Grid = 0`、`Carousel = 1`）。新增 `Auto` 必须声明在末尾（序号 `2`），确保升级前显式保存了 `Grid` 或 `Carousel` 的配置反序列化完全不变；而未保存过该键的账户/时间线会自动读取新默认值 `Auto`。
2. **缓存数据库破坏性升级**：`ProvideDatabase.kt` 已配置 `.fallbackToDestructiveMigration(dropAllTables = true)`。将 `CACHE_DATABASE_VERSION` 从 `59` 升级至 `60` 时，旧的 `CacheDatabase.MIGRATION_57_59` 不再覆盖 `59 -> 60`（且本次预期统一清理旧帖子缓存），需移除 `MIGRATION_57_59` 注册并同步更新 `CacheDatabaseDestructiveMigrationTest`。
3. **iOS UIKit 渲染与高度缓存一致性**：`UiTimelineV2.Post.renderHash` 与 `UiTimelineV2.Post.renderSummaryHash()` 必须纳入 `preferredMediaLayout`，以确保 `StatusUIKitView.ConfigureSignature` 在帖子首选布局变化时正确失效并重算高度。
4. **`allowsMediaCarousel` 守卫与静态分享卡片处理**：
   - 时间线列表、帖子详情页以及图库/漫画详情下的评论列表均通过 `UiTimelineComponent` / `TimelineView` / `TimelineUIView` 渲染，保持既有 `allowsMediaCarousel = true` 机制不变，在 `Auto` 下与时间线一致按帖子 `preferredMediaLayout` 解析。
   - 静态分享截图卡片（`StatusShareContent.kt` / `StatusShareContent.swift`）因无法横向滑动，需在 `shareAppearance` / `withSharePreviewDefaults` 中显式覆盖 `mediaLayout = TimelineMediaLayout.Grid`（与既有强制展开 CW、关闭视频自动播放一致）。
   - 其余 `allowsMediaCarousel == false` 的嵌入式场景（如 `AgentChatView`、私信中的引用帖等）继续保持强制 `Grid`。
5. **插件 API 版本约束**（设计方决策）：参照 `recommendedOrigins` / `allowCustomOrigin` / `guest.origin` 的既有规则，`PluginPlatformManifestV1.mediaLayout` 仅在 `apiVersion >= 2` 允许声明（`apiVersion == 1` 若声明非空 `mediaLayout` 则校验拒绝），同时 `manifest.schema.json` 同步约束；而 `PostV1.preferredMediaLayout` 作为可选 wire 字段，参照 `PostV1.mediaClickPolicy` 的做法不限制 `apiVersion`（缺省为 `null`）。

---

## 4. 方案对比与选型（Approaches）

| 方案 | 核心做法 | 主要取舍 |
|------|----------|----------|
| **方案 A** | `EnvironmentSettingsPresenter` 订阅 `PlatformRegistry.platforms`，通过独立环境值（`LocalPlatformMediaLayouts` / `@Environment(\.platformMediaLayouts)` / `StatusUIKitAppearance`）向四端下发平台映射表 | 插件热更新即刻响应、无需清缓存；但需要在四端根容器和 iOS 3 处 UIKit 桥接点新增透传，且粒度固定在平台级、不支持单帖指定。 |
| **方案 B** | 将平台布局映射表直接作为字段合并进 `TimelineAppearance` | 渲染点无需新环境值；但修改 `TimelineAppearance` 字段会导致 Apple 侧约 11 处 `doCopy(...)` 同步改签并影响 Web 导出类型，且将用户偏好与平台元数据混在同一对象中。 |
| **方案 C（已选）** | 在 `UiTimelineV2.Post` 上直接写入 `preferredMediaLayout: PostMediaLayout`，由内置平台 mapper 与插件 `PluginWireMapperV1` 填充（支持平台默认 + 插件单帖覆写），升级 `CACHE_DATABASE_VERSION` 清理旧缓存 | UI 侧零额外环境透传、不动 `TimelineAppearance` 与 `EnvironmentSettingsPresenter`、天然支持单帖粒度、UIKit 通过 `renderHash` 自动同步刷新；代价是升级时清理一次 `cache.db`（用户已明确可接受）。 |

用户已明确选定 **方案 C**，并确认缓存库可直接升级清理、插件同时支持平台级默认与单帖级覆写。

---

## 5. 详细设计

### 5.1 共享数据模型与解析规则（`shared`）

1. **`AppearanceSettings.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/data/model/AppearanceSettings.kt`）
   - 新增独立二值枚举 `PostMediaLayout`（标记 `@Serializable`）：
     ```kotlin
     @Serializable
     public enum class PostMediaLayout {
         Grid,
         Carousel,
     }
     ```
   - 扩展 `TimelineMediaLayout`，**保持 `Grid`（0）、`Carousel`（1）顺序不变，`Auto` 追加在末尾（2）**，并提供共享解析方法：
     ```kotlin
     @Serializable
     public enum class TimelineMediaLayout {
         Grid,
         Carousel,
         Auto,
         ;

         public fun resolve(preferred: PostMediaLayout): PostMediaLayout =
             when (this) {
                 Grid -> PostMediaLayout.Grid
                 Carousel -> PostMediaLayout.Carousel
                 Auto -> preferred
             }
     }
     ```
     - Kotlin/Swift 统一调用 `mediaLayout.resolve(preferred: post.preferredMediaLayout)`（Swift 中参数标签为 `preferred:`，返回值非空 `.grid` / `.carousel`）。
     - 同步提供辅助判断或由调用方判断 `mediaLayout != TimelineMediaLayout.Carousel` 以控制「媒体网格最多显示 9 项」开关显隐（设计方决策：保留简洁的 `mediaLayout != TimelineMediaLayout.Carousel` 或在 `TimelineMediaLayout` 上提供 `val allowsGrid: Boolean get() = this != Carousel`）。

2. **`AppearanceKeys.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/data/model/appearance/AppearanceKeys.kt`）
   - `AppearanceKeys.MediaLayout` 默认值由 `AppearanceTimelineMediaLayout.Grid` 改为 `AppearanceTimelineMediaLayout.Auto`。
   - `TimelineAppearance.Default.mediaLayout` 自动随之变为 `TimelineMediaLayout.Auto`。

3. **`PlatformSpec.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/model/PlatformSpec.kt`）
   - 新增属性：
     ```kotlin
     public val defaultMediaLayout: PostMediaLayout
         get() = PostMediaLayout.Grid
     ```

4. **`UiTimelineV2.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiTimelineV2.kt`）
   - 在 `UiTimelineV2.Post` 主构造函数中新增序列化字段 `val preferredMediaLayout: PostMediaLayout = PostMediaLayout.Grid`（紧接 `communityNote` 之后、位于 `@Transient` 字段之前）。
   - 次构造函数（兼容性重载）默认传入 `preferredMediaLayout = PostMediaLayout.Grid`。
   - `UiTimelineV2.Post.renderHash` 与 `UiTimelineV2.Post.renderSummaryHash()` 均加入 `.add(preferredMediaLayout)`。

5. **缓存库升级（`CacaheDatabase.kt`、`ProvideDatabase.kt`）**
   - `CACHE_DATABASE_VERSION` 从 `59` 升级至 `60`。
   - 移除 `CacheDatabase.MIGRATION_57_59` 及其在 `ProvideDatabase.kt` 的注册，使 v59 及更早版本在升级到 v60 时均触发 `fallbackToDestructiveMigration(dropAllTables = true)` 自动重建缓存库。
   - 更新 `CacheDatabaseDestructiveMigrationTest`（将 v57、v58、v59 均纳入重建验证）。

### 5.2 内置平台声明与映射（`social/*`）

- **`social/xqt`**：
  - `XqtPlatformSpec` 覆写 `override val defaultMediaLayout: PostMediaLayout = PostMediaLayout.Carousel`。
  - `XQT.kt` 中构建 `UiTimelineV2.Post` 的统一入口传入 `preferredMediaLayout = XqtPlatformSpec.defaultMediaLayout`（同时覆盖主帖、引用贴、内联父帖、回复）。
- **`social/pixiv`**：
  - `PixivPlatformSpec` 覆写 `override val defaultMediaLayout: PostMediaLayout = PostMediaLayout.Carousel`。
  - `PixivMapper.kt` 中 `PixivIllust.toUiTimeline` 与 `PixivComment.toUiTimeline` 传入 `preferredMediaLayout = PixivPlatformSpec.defaultMediaLayout`（设计方决策：评论虽最多只有单张贴图，统一按平台默认写入保持一致）。
- **其余 6 个内置平台**（`Bluesky`、`Mastodon`、`Misskey`、`Nostr`、`VVo`、`FANBOX`）：
  - 继承 `PlatformSpec.defaultMediaLayout = PostMediaLayout.Grid` 与 `UiTimelineV2.Post` 默认值 `PostMediaLayout.Grid`，无需逐个重复赋值。

### 5.3 插件协议、Manifest 与 SDK（`feature/plugin`）

1. **枚举定义（`WireCoreV1.kt`）**：
   ```kotlin
   @Serializable
   public enum class MediaLayoutV1 {
       @SerialName("grid")
       Grid,

       @SerialName("carousel")
       Carousel,
   }
   ```
   提供内部转换 `MediaLayoutV1.toHost(): PostMediaLayout`。

2. **平台 Manifest（`PluginManifestV1.kt`、`PluginManifestValidatorV1.kt`、`PluginPlatformSpecSourceV1.kt`）**：
   - `PluginPlatformManifestV1` 新增 `val mediaLayout: MediaLayoutV1? = null`。
   - `PluginManifestValidatorV1`：当 `platform.mediaLayout != null` 时校验 `apiVersion >= 2`（错误码 `mediaLayout.version`，路径 `platform.mediaLayout`）。
   - `PluginPlatformSpecV1` 覆写 `override val defaultMediaLayout: PostMediaLayout = platform.mediaLayout?.toHost() ?: PostMediaLayout.Grid`。

3. **帖子 Wire 模型与映射（`WireCoreV1.kt`、`PluginDataSourceV1.kt`、`PluginWireMapperV1.kt`）**：
   - `PostV1` 新增 `val preferredMediaLayout: MediaLayoutV1? = null`。
   - `PluginWireMapperV1` 构造参数新增 `private val defaultMediaLayout: PostMediaLayout = PostMediaLayout.Grid`，由 `PluginDataSourceV1` 传入 `plugin.installed.manifest.socialPlatform.mediaLayout?.toHost() ?: PostMediaLayout.Grid`。
   - `PostV1.toUiPost()` 写入：
     ```kotlin
     preferredMediaLayout = preferredMediaLayout?.toHost() ?: defaultMediaLayout
     ```
     从而同时覆盖主帖、引用贴、内联父帖、转发贴、回复预览以及图库/漫画封面贴，且保证「单帖 > 平台 > 网格兜底」的优先级。

4. **SDK Schema、类型与文档同步**：
   - `feature/plugin/sdk/skill/flare-plugin/manifest.schema.json`：在 `platform.properties` 添加 `mediaLayout`（`enum: ["grid", "carousel"]`），在 `apiVersion == 1` 分支禁止非空值。
   - `feature/plugin/sdk/scripts/fixtures/manifest-schema.json`：补充 API v2 合法用例（`grid` / `carousel`）与 API v1 拒绝用例。
   - `feature/plugin/sdk/skill/flare-plugin/flare-plugin.d.ts`：在 `PlatformManifest` 添加 `mediaLayout?: "grid" | "carousel"`，在 `Post` 添加 `preferredMediaLayout?: "grid" | "carousel"`。
   - `feature/plugin/sdk/skill/flare-plugin/references/manifest.md`、`references/wire-data.md`、`ABI.md`：记录字段含义、API 版本要求及「单帖优先于平台默认」的优先级规则。

### 5.4 多端渲染解析

| 端 / 模块 | 文件 | 变更要点 |
|-----------|------|----------|
| Compose（Android & Desktop） | `compose-ui/.../CommonStatusComponent.kt` | `usesSideAvatarCarousel` 的布局条件改为 `appearanceSettings.mediaLayout.resolve(item.preferredMediaLayout) == PostMediaLayout.Carousel` |
| Compose（Android & Desktop） | `compose-ui/.../StatusMediaComponent.kt` | `usesCarousel` 的布局条件改为 `appearanceSettings.mediaLayout.resolve(post.preferredMediaLayout) == PostMediaLayout.Carousel` |
| Compose（Android & Desktop） | `compose-ui/.../StatusShareContent.kt` | `shareAppearance` 中显式覆盖 `mediaLayout = TimelineMediaLayout.Grid`，确保静态分享截图始终以网格展示全部媒体 |
| Apple SwiftUI（iOS & macOS） | `FlareAppleUI/TimelineItem/StatusShareContent.swift` | `withSharePreviewDefaults` 中显式覆盖 `mediaLayout: .grid`，确保静态分享截图始终以网格展示全部媒体 |
| Apple SwiftUI（iOS & macOS） | `FlareAppleUI/TimelineItem/StatusView.swift` | `usesSideAvatarCarousel` 改为 `mediaLayout.resolve(preferred: data.preferredMediaLayout) == .carousel` |
| Apple SwiftUI（iOS & macOS） | `FlareAppleUI/TimelineItem/StatusMediaView.swift` | `usesCarousel` 改为 `allowsCarousel && mediaLayout.resolve(preferred: post.preferredMediaLayout) == .carousel && data.count > 1` |
| iOS UIKit | `appleApp/ios/UI/Component/Status/StatusUIKitView.swift` | 传给 `mediaView.configure(...)` 的 `appearanceMediaLayout` 改为 `allowsMediaCarousel ? appearance.mediaLayout.resolve(preferred: data.preferredMediaLayout) : .grid` |
| iOS UIKit | `appleApp/ios/UI/Component/Status/StatusUIKitMedia.swift` | 内部及接口参数类型从 `TimelineMediaLayout` 收窄为 `PostMediaLayout`（仅 `.grid` / `.carousel`），杜绝 `.auto` 流入底层网格/平铺组件 |
| iOS UIKit | `appleApp/ios/UI/Component/TimelineCells.swift` | 同步 `StatusUIKitMedia` 参数类型为 `PostMediaLayout`（`.grid`） |

- `StatusView` / `CommonStatusComponent` / `StatusUIKitView` 对引用贴（`quotes`）、内联父帖（`inlineParents`）和回复预览（`replyPreview`）均为递归/独立渲染，因此每条嵌套帖子都会按自身 `preferredMediaLayout` 独立解析。
- 帖子详情页与图库/漫画详情评论列表保持既有 `allowsMediaCarousel = true` 机制不变，在 `Auto` 下跟随帖子 `preferredMediaLayout`；静态分享截图卡片（`StatusShareContent`）显式覆写为 `Grid`；`AgentChatView` 等 `allowsMediaCarousel == false` 的场景继续以 `Grid` 展示。

### 5.5 设置页与单时间线编辑器 UI 及本地化

需要同步更新以下 **6 处 UI 入口**：
1. Android 全局设置：`app/src/main/java/dev/dimension/flare/ui/screen/settings/AppearanceMediaScreen.kt`
2. Android 单时间线编辑器：`app/src/main/java/dev/dimension/flare/ui/screen/settings/TimelinePresentationEditor.kt`
3. Desktop 全局设置：`desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/SettingsScreen.kt`
4. Desktop 单时间线编辑器：`desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/TimelinePresentationEditor.kt`
5. Apple 全局设置（iOS + macOS）：`appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/AppearanceSettingsSections.swift`
6. Apple 单时间线编辑器：`appleApp/ios/UI/Component/TimelinePresentationEditor.swift` 与 `appleApp/macos/App/MacSidebarAppearanceOverrideGroups.swift`

每处均做两项统一调整：
- **选项列表顺序**：`Auto`（自动） → `Grid`（网格） → `Carousel`（平铺）。
- **「媒体网格最多显示 9 项」显隐条件**：从 `mediaLayout == Grid` 改为 `mediaLayout != Carousel`（即 `Auto` 与 `Grid` 均可见，仅 `Carousel` 隐藏）。

**本地化文案**（设计方决策：保留现有 `media_layout_description` 不改动，新增 `Auto` 选项文案）：
- Android（`app/src/main/res/values*/strings.xml`）与 Desktop（`desktopApp/src/main/composeResources/values*/strings.xml`）：
  - 新增 `settings_appearance_media_layout_auto`：`en` = `Auto`，`zh-rCN` = `自动`，`zh-rTW` = `自動`。
- Apple（`appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings`）：
  - 新增 `appearance_media_layout_auto`：`en` = `Auto`，`zh-Hans` = `自动`，`zh-Hant` = `自動`。

---

## 6. 留给实现者自行决定的细节（Left to the Builder）

- 是否在 `TimelineMediaLayout` 上增加便捷属性（如 `val allowsGrid: Boolean get() = this != Carousel`）以及具体的扩展函数组织位置。
- Swift 测试/调试文件中 `UiTimelineV2.Post(...)` 直接调用主构造函数的参数补齐方式（如补全 `preferredMediaLayout: .grid` 或补充适配构造器）。
- 各模块单元测试与 UI 测试的具体用例编排，至少应覆盖：
  - `TimelineMediaLayout.resolve` 全组合（`Auto`/`Grid`/`Carousel` × `Grid`/`Carousel`）及 ProtoBuf 序号向后兼容（旧序号 0/1 仍分别解为 `Grid`/`Carousel`，空 patch 默认为 `Auto`）；
  - `CacheDatabaseDestructiveMigrationTest`（v57/v58/v59 → v60 破坏性重建）；
  - `XQT` 与 `Pixiv` mapper 写入 `PostMediaLayout.Carousel`；
  - `PluginManifestV1Test`（API v2 接受 / API v1 拒绝）与 `PluginWireMapperV1Test`（`PostV1.preferredMediaLayout` 优先于 `manifest.platform.mediaLayout` 优先于 `Grid`）及 SDK schema 校验脚本；
  - Compose 与 Apple（SwiftUI + UIKit）在 `Auto` 模式下对 `preferredMediaLayout = Carousel` 与 `Grid` 的渲染分流、引用贴独立解析、以及 `Grid`/`Carousel` 强制覆写；
  - 静态分享截图卡片（`StatusShareContent` / `StatusShareTests`）在默认 `Auto` + `preferredMediaLayout = Carousel` 时仍强制渲染为 `Grid`。
