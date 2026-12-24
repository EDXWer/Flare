# 画廊（Gallery）模式文字内容显示自定义设计

日期：2026-12-24
状态：已确认（Approved）

---

## 1. 背景与意图（Intent & Why）

当前 Flare 的画廊（Gallery）模式在 Android / Desktop / iOS / macOS 均采用「图/文二选一」的卡片排版：带媒体的帖子（以及带封面图的 RSS 卡片）仅展示首图/视频缩略图与底部作者栏，完全不展示文字；只有无图帖子（或关闭「显示媒体」）时才会降级展示正文。

这一设计适合插画、摄影类画廊（如 Pixiv），但在**视频类第三方插件**场景下存在明显缺口：插件使用 Gallery 模式展示视频瀑布流时，卡片上没有任何位置展示视频标题，用户只能看到封面和作者名，无法辨认视频内容。

本次设计为画廊模式新增**「画廊显示文字内容（`GalleryContentDisplay`）」**自定义选项，并支持**插件声明默认值 + 用户全局/单时间线覆盖**：
- 采用三态配置：**自动（`Auto`，默认） / 显示（`Show`） / 隐藏（`Hide`）**，与项目现有的 `TimelineMediaLayout`（`Auto / Grid / Carousel`）保持一致的架构与心智模型。
- 在 **`Auto`** 模式下，每条卡片读取写入在 `UiTimelineV2.Post` / `UiTimelineV2.Feed` 上的 **`preferredShowGalleryContent`**（由插件平台级默认与单条覆写共同决定，内置平台及未声明的插件默认 `false`），让视频插件在首页时间线、混合时间线、搜索 Gallery Tab 及详情页推荐列表中**开箱即显标题**，同时不影响 Pixiv 等纯图画廊。
- 当用户显式设为 **`Show`** 或 **`Hide`**（全局设置或单时间线外观覆写）时，强制覆盖插件/平台声明。

---

## 2. 目标、非目标与反目标（Goals, Non-Goals, Anti-Goals）

### Goals
1. **三态外观配置与解析**：
   - 新增 `GalleryContentDisplay` 枚举（`Auto` / `Show` / `Hide`）与共享解析方法 `resolve(preferred: Boolean): Boolean`。
   - 新增 `AppearanceKeys.GalleryContentDisplay`（`"timeline.gallery_content_display"`，默认 `Auto`），接入 `TimelineAppearance`、`SettingsPresenter`、`TimelinePresentationAppearancePatchHelper`，并在 Web `HomeTabSettingsPresenter` 中透传保留。
2. **条目级 `preferredShowGalleryContent` 与平台默认声明**：
   - `PlatformSpec` 新增 `defaultShowGalleryContent: Boolean`（默认 `false`；8 个内置平台均继承 `false`）。
   - `UiTimelineV2.Post` 与 `UiTimelineV2.Feed` 新增序列化字段 `preferredShowGalleryContent: Boolean = false`，并纳入 `renderHash` 与 `renderSummaryHash()`。
3. **插件双粒度协议支持（API v2）**：
   - **平台级**：`PluginPlatformManifestV1` 新增可选 `showGalleryContent: Boolean? = null`（仅 `apiVersion >= 2` 允许非空），作为该插件所有 `Post` 与 `Feed` 的默认画廊文字偏好（未声明兜底 `false`）。
   - **单条级**：`PostV1` 与 `FeedV1` 新增可选 `showGalleryContent: Boolean? = null`（不限 `apiVersion`），优先级高于平台级：`item.showGalleryContent ?: platform.showGalleryContent ?: false`。
   - 同步更新插件 JSON Schema、Schema 测试夹具、TypeScript 类型定义与 SDK 文档。
4. **全端一致的画廊卡片渲染**：
   - 覆盖 Android & Desktop（`compose-ui`）、iOS UIKit（`GalleryTimelinePagingView.swift` + `UIKitAppearance.swift`）、macOS / Apple SwiftUI（`FlareAppleUI/TimelinePagingView.swift` + `appleApp/macos/UI/Component/TimelinePagingView.swift`）以及 Web 搜索画廊（`SearchGalleryGrid.svelte`）。
   - 当带媒体卡片解析结果为「显示文字」时，在媒体与作者/来源栏之间展示紧凑文字区（最多 2 行截断）；点击媒体仍触发原媒体交互，点击文字区或作者栏触发帖子/条目点击跳转。
5. **设置页与单时间线编辑器接入**：
   - 在 Android、Desktop、iOS、macOS 及 Web 的**全局布局设置**中常驻展示「画廊显示文字内容」选项（位于「时间轴显示模式」下方），便于全局为 Plain/Card 但使用 Pixiv/插件画廊或搜索画廊的用户配置。
   - 在 Android、Desktop、iOS、macOS 的**单时间线外观编辑器**的「布局」覆写组中，当该时间线处于 `Gallery` 模式时展示该选项。

### Non-Goals
- **不为 `PostV1` / `UiTimelineV2.Post` 新增独立 `title` 字段**：视频/画廊帖子沿用现有 `content`（及 `Feed.title`）承载标题或正文。
- **不在 `TimelineManifestV1` / `TimelineDescriptorV1` / `SearchTabManifestV1` 重复增加 Tab 级开关**：纯视频插件通过 `platform.showGalleryContent: true` 一次配置即可覆盖全部时间线/搜索/推荐；同时包含视频与纯图内容的插件可通过单条 `PostV1.showGalleryContent` / `FeedV1.showGalleryContent` 精细控制。
- **不改动个人主页媒体墙（`ProfileTab.DisplayType.Gallery` / `ProfileMediaTab`）**：该视图是纯媒体图片墙，不属于帖子画廊卡片。
- **不在 Web `TimelineList.svelte` 补全时间线级画廊视图**：Web 时间线画廊目前为空占位，本次仅在 Web 接入布局设置项与已有 `SearchGalleryGrid.svelte` 的显隐控制，并保证 `@WebPresenter` 与 WasmJS 正常编译。

### Anti-Goals
- **不破坏性重建 `CacheDatabase`**：8 个内置平台与存量插件的默认行为均为 `false`，新字段追加在 ProtoBuf 序列化字段末尾且默认 `false`，老缓存无缝向后兼容，不升 `CACHE_DATABASE_VERSION`、不清空用户缓存。
- **不得让无图卡片变成空壳**：对于无媒体帖子、无封面图 RSS，或在 `showMedia == false` 时的卡片，无论 `GalleryContentDisplay` 设为 `Auto`、`Show` 还是 `Hide`，都必须保留现有的纯文降级渲染（`Post` 5 行正文 / `Feed` 标题+摘要）。
- **不得在画廊模式下绕过内容警告（CW）**：若帖子存在非空 `contentWarning` 且用户未开启 `expandContentWarning`，画廊媒体下方展示 `contentWarning` 而非直接泄露被折叠的正文。

---

## 3. 约束（Constraints）

1. **ProtoBuf 向后兼容（`UiTimelineV2` 与 `AppearanceBag`）**：
   - `DbStatus` 使用 `kotlinx.serialization.protobuf` 序列化 `UiTimelineV2`。`preferredShowGalleryContent: Boolean = false` 必须追加在所有现有可序列化属性之后、`@Transient` 属性之前：
     - `UiTimelineV2.Post`：紧接 `preferredMediaLayout` 之后、`pluginWidgets` 之前；同时保留旧次构造函数并默认传入 `preferredShowGalleryContent = false`。
     - `UiTimelineV2.Feed`：紧接 `pluginId` 之后、`translationBar` 之前。
   - `GalleryContentDisplay` 是新枚举且挂在新 `AppearanceKey` 下，序号顺序定为 `Auto(0)`、`Show(1)`、`Hide(2)`；未保存过该键的旧配置自动取默认值 `Auto`。
2. **iOS UIKit 渲染刷新与高度缓存一致性**：
   - `UiTimelineV2.Post.renderHash`、`UiTimelineV2.Post.renderSummaryHash()` 与 `UiTimelineV2.Feed.renderHash` 必须加入 `.add(preferredShowGalleryContent)`。
   - `GalleryUIKitAppearance` 必须纳入 `galleryContentDisplay`（及其 `name`）和 `expandContentWarning`。
   - `UIGalleryTimelineController.heightCacheKey` 必须纳入 `galleryContentDisplayID`、`expandContentWarning`、`postLineSpacing`、`showOriginalWithTranslation`，确保切换显示选项、CW 展开、行距或双语翻译配置时瀑布流高度缓存彻底失效并重排。
3. **macOS 瀑布流分列高度估算**：
   - `MacTimelineMasonryColumnBuilder.galleryEstimatedHeight`（`appleApp/macos/UI/Component/TimelinePagingView.swift`）需根据 `galleryContentDisplay.resolve(preferred: ...)` 与 `expandContentWarning` 计入有媒体卡片的额外文字高度，防止双列/多列分列失衡。
4. **Apple 端 `TimelineAppearance.doCopy(...)` 签名同步**：
   - 新增 `TimelineAppearance.galleryContentDisplay` 后，必须同步更新 Apple 端所有直接调用 `TimelineAppearance.doCopy(...)` 的生产与测试文件（当前包括 `ios/UI/FlareTheme.swift`、`macos/UI/FlareTheme.swift`、`ios/UI/Screen/GalleryDetailScreen.swift`、`ios/UI/Screen/MangaDetailScreen.swift`、`ios/UI/Screen/PostActionLayoutScreen.swift`、`FlareAppleUI/AgentChatView.swift`、`FlareAppleUI/PostActionLayoutSupport.swift`、`FlareAppleUI/TimelineItem/StatusShareContent.swift` 及相关测试文件）。
5. **Web `HomeTabSettingsPresenter` 保留原生偏好**：
   - Web 端 Tab 编辑页（`web/src/routes/tabs/+page.svelte`）不暴露该项时，`HomeTabSettingsPresenter.kt` 的 `buildAppearancePatch` 必须像保留 `AppearanceKeys.LimitSingleMediaHeight` 一样，保留 `existingPatch` 中已有的 `AppearanceKeys.GalleryContentDisplay`（在 `layoutEnabled == true` 时保留原值、`layoutEnabled == false` 时清除），避免 Web 编辑 Tab 意外抹掉原生端的单时间线覆写。
6. **插件 API 版本门控**：
   - 参照 `platform.mediaLayout` 的既有约束，`PluginPlatformManifestV1.showGalleryContent` 仅允许在 `apiVersion >= 2` 声明非空值（`apiVersion == 1` 若为 `true` 或 `false` 均校验拒绝，`null` 或省略允许）。
   - `PostV1.showGalleryContent` 与 `FeedV1.showGalleryContent` 作为可选 wire 字段不限制 `apiVersion`（缺省 `null`）。

---

## 4. 方案对比与选型（Approaches）

| 方案 | 核心做法 | 主要取舍 |
|------|----------|----------|
| **方案 1（已选）** | **三态外观键 `GalleryContentDisplay`（`Auto / Show / Hide`，默认 `Auto`）+ 插件平台级默认（`platform.showGalleryContent`）与单条覆写（`PostV1` / `FeedV1.showGalleryContent`）写入 `UiTimelineV2`** | 一处解析覆盖全部画廊入口（首页时间线、已钉选老 Tab、混合时间线、搜索 Gallery Tab、图库/漫画详情推荐）；插件升级即刻生效；用户全局 `Show`/`Hide` 拥有真正覆盖权；与 `TimelineMediaLayout.Auto` 一致。代价是设置项为三选一，且需在 `UiTimelineV2` 追加字段与同步 `TimelineAppearance.doCopy`。 |
| **方案 2** | 二态布尔开关 `ShowGalleryContent`（默认 `false`）+ 插件在 `TimelineManifestV1` / `TimelineDescriptorV1` / `SearchTabManifestV1` 声明预设，建 Tab 时写入 `galleryCandidate` 的 `appearancePatch` | 不动 `UiTimelineV2`，UI 为最简单开关。但已钉选老 Tab 升级插件后不生效，混合时间线不能按条目区分，详情推荐页无 Tab 预设可依，且全局关闭无法覆盖插件已写入单 Tab patch 的开启状态。 |

用户已明确选定 **方案 1**。

---

## 5. 详细设计

### 5.1 共享数据模型与外观系统（`shared`）

1. **`AppearanceSettings.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/data/model/AppearanceSettings.kt`）
   - 新增可序列化三态枚举：
     ```kotlin
     @Serializable
     public enum class GalleryContentDisplay {
         Auto,
         Show,
         Hide,
         ;

         public fun resolve(preferred: Boolean): Boolean =
             when (this) {
                 Auto -> preferred
                 Show -> true
                 Hide -> false
             }
     }
     ```
2. **`AppearanceKeys.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/data/model/appearance/AppearanceKeys.kt`）
   - 新增每时间线键并加入 `AppearanceKeys.all`：
     ```kotlin
     public object GalleryContentDisplay : PerTimeline<AppearanceGalleryContentDisplay>(
         "timeline.gallery_content_display",
         AppearanceGalleryContentDisplay.Auto,
         AppearanceGalleryContentDisplay.serializer(),
     )
     ```
3. **`AppearanceModels.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/data/model/appearance/AppearanceModels.kt`）
   - `TimelineAppearance` 新增 `val galleryContentDisplay: GalleryContentDisplay = AppearanceKeys.GalleryContentDisplay.default`。
   - 同步接入 `toTimelineAppearance(override)` 与 `withPatch(patch)`。
4. **`SettingsPresenter.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/SettingsPresenter.kt`）
   - `State` 与实现新增 `fun updateGalleryContentDisplay(value: GalleryContentDisplay) = update(AppearanceKeys.GalleryContentDisplay, value)`（保持对 Web 导出，供 Apple 与 Web 设置页调用）。
5. **`TimelinePresentationAppearancePatchHelper.kt`**（`shared/src/appleMain/kotlin/dev/dimension/flare/data/model/appearance/TimelinePresentationAppearancePatchHelper.kt`）
   - 将 `AppearanceKeys.GalleryContentDisplay` 加入 `layoutOverridesEnabled`、`enableLayoutOverrides`、`disableLayoutOverrides`。
   - 新增 `fun setGalleryContentDisplay(patch: AppearancePatch, value: GalleryContentDisplay): AppearancePatch = patch.set(AppearanceKeys.GalleryContentDisplay, value)`。
6. **`HomeTabSettingsPresenter.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/HomeTabSettingsPresenter.kt`）
   - `hasLayoutAppearanceOverride` 加入 `AppearanceKeys.GalleryContentDisplay`。
   - `buildAppearancePatch` 在 `layoutEnabled == true` 且 `existingPatch?.contains(AppearanceKeys.GalleryContentDisplay) == true` 时原样保留该键值（`layoutEnabled == false` 时随布局覆写一并清除）。
7. **`PlatformSpec.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/model/PlatformSpec.kt`）
   - 新增默认属性：
     ```kotlin
     public val defaultShowGalleryContent: Boolean
         get() = false
     ```
   - 8 个内置平台均继承 `false`。
8. **`UiTimelineV2.kt`**（`shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiTimelineV2.kt`）
   - `UiTimelineV2.Post`：主构造函数在 `preferredMediaLayout` 之后、`@Transient` 之前追加 `val preferredShowGalleryContent: Boolean = false`；兼容性次构造函数默认传 `false`；`renderHash` 与 `renderSummaryHash()` 均追加 `.add(preferredShowGalleryContent)`。
   - `UiTimelineV2.Feed`：主构造函数在 `pluginId` 之后、`@Transient` 之前追加 `val preferredShowGalleryContent: Boolean = false`；`renderHash` 追加 `.add(preferredShowGalleryContent)`。

### 5.2 插件协议、Manifest 与 SDK（`feature/plugin`）

1. **Manifest（`PluginManifestV1.kt`、`PluginManifestValidatorV1.kt`、`PluginPlatformSpecSourceV1.kt`）**
   - `PluginPlatformManifestV1` 新增 `val showGalleryContent: Boolean? = null`。
   - `PluginManifestValidatorV1`：若 `platform.showGalleryContent != null`，校验 `apiVersion >= 2`（错误码 `showGalleryContent.version`，路径 `platform.showGalleryContent`）。
   - `PluginPlatformSpecV1` 覆写 `override val defaultShowGalleryContent: Boolean = platform.showGalleryContent ?: false`。
2. **Wire 模型与映射（`WireCoreV1.kt`、`WireTimelineV1.kt`、`PluginDataSourceV1.kt`、`PluginWireMapperV1.kt`）**
   - `PostV1` 与 `FeedV1` 分别新增可选字段 `val showGalleryContent: Boolean? = null`。
   - `PluginWireMapperV1` 新增构造参数 `private val defaultShowGalleryContent: Boolean = false`，由 `PluginDataSourceV1` 传入 `plugin.installed.manifest.socialPlatform.showGalleryContent ?: false`。
   - 映射逻辑：
     - `PostV1.toUiPost()`：`preferredShowGalleryContent = showGalleryContent ?: defaultShowGalleryContent`（自动覆盖主帖、转发贴、引用贴、内联父帖、回复预览等全部 `PostV1` 路径）。
     - `TimelineItemV1.Feed`：`preferredShowGalleryContent = feed.showGalleryContent ?: defaultShowGalleryContent`。
3. **SDK Schema、夹具、类型与文档同步**
   - `feature/plugin/sdk/skill/flare-plugin/manifest.schema.json`：
     - `platform.properties` 添加 `showGalleryContent`（`anyOf: [{ type: "boolean" }, { type: "null" }]`, `default: null`）。
     - `apiVersion == 1` 分支约束 `"showGalleryContent": { "type": "null" }`。
   - `feature/plugin/sdk/scripts/fixtures/manifest-schema.json`：补充 API v2 接受 `true` / `false`、API v2 拒绝非布尔字符串、API v1 拒绝 `true` / `false` 的用例。
   - `feature/plugin/sdk/skill/flare-plugin/flare-plugin.d.ts`：
     - `PlatformManifest` 添加 `showGalleryContent?: boolean;`
     - `PostV1` 与 `FeedV1` 添加 `showGalleryContent?: boolean;`
   - `feature/plugin/sdk/skill/flare-plugin/references/manifest.md`、`references/wire-data.md`、`ABI.md`：记录字段语义、API v2 要求与「单条 > 平台 > 默认 `false`」优先级规则。

### 5.3 画廊卡片渲染规格（五端统一）

#### 卡片布局与交互（带媒体卡片）

```text
解析为隐藏（现状不变）：         解析为显示（媒体 + 文字）：
┌─────────────────────┐        ┌─────────────────────┐
│    [封面 / 视频]     │        │    [封面 / 视频]     │
│                     │        │                     │
├─────────────────────┤        ├─────────────────────┤
│ (头像) 作者名        │        │ 帖子正文 / 标题……    │ ← 最多 2 行截断
└─────────────────────┘        │ (头像) 作者名        │
                               └─────────────────────┘
```

#### 文字选取与展示规则

1. **`UiTimelineV2.Post`**
   - **是否渲染媒体**：`hasMedia = post.images.isNotEmpty() && appearance.showMedia`（iOS UIKit 额外要求 `previewURL(for: firstMedia) != null`，与现状一致）。
   - **解析文字显示开关**：`showContentWithMedia = appearance.galleryContentDisplay.resolve(post.preferredShowGalleryContent)`。
   - **何时展示文字块**：`!hasMedia || showContentWithMedia`（无图卡片永远展示文字兜底）。
   - **文字内容来源**（设计方决策，供复核）：
     - 先按翻译态取得正文列表 `bodyTexts`（`Translated && translation != null` 时按 `showOriginalWithTranslation` 取 `[original, translation]` 或 `[translation]`；否则 `[original]`）及警告文本列表 `cwTexts`（当 `post.contentWarning != null` 时同规则解析）。
     - 若 `cwTexts` 存在非空文本，且（`!appearance.expandContentWarning` 或 `bodyTexts` 全为空）：展示 `cwTexts`（既避免画廊泄露被 CW 折叠的正文，也让 Pixiv 仅有标题无描述的插画在用户开启 `Show` 时能显示作品标题）。
     - 否则展示 `bodyTexts` 中的非空文本。
     - 若最终无任何非空文本，则不渲染文字块（也不增加多余间距）。
   - **行数与样式**（设计方决策，供复核）：
     - 无图降级卡片（`!hasMedia`）：保持现状 **最多 5 行**（双语时原文/译文各最多 5 行）。
     - 带媒体文字块（`hasMedia && showContentWithMedia`）：**最多 2 行**（`overflow = Ellipsis`；双语时原文/译文各最多 2 行，中间保留 `BilingualDivider`）。
     - 位置与间距：紧接媒体下方、作者栏上方；左右内边距对齐作者栏（Compose 为 `StatusComponentDefaults.horizontalPadding`，Apple 为 `8pt`），上边距 `8dp/8pt`，下边距 `4dp/4pt`（与作者栏既有 `top = 4dp/4pt, bottom = 8dp/8pt` 衔接自然）。
   - **点击行为**：点击媒体区域维持既有逻辑（打开媒体预览或按 `mediaClickPolicy` 跳转详情）；点击文字块与作者栏均触发 `post.onClicked`（打开帖子/视频详情）。

2. **`UiTimelineV2.Feed`**
   - **是否渲染媒体**：`hasMedia = feed.media != null && appearance.showMedia`。
   - **解析文字显示开关**：`showContentWithMedia = appearance.galleryContentDisplay.resolve(feed.preferredShowGalleryContent)`。
   - **无图降级（`!hasMedia`）**：保持现状（标题 + 摘要 + 来源栏）。
   - **带媒体显示文字（`hasMedia && showContentWithMedia`）**（设计方决策，供复核）：
     - 在封面图与来源栏之间展示标题（优先 `feed.visibleTitle(showOriginal)`，最多 2 行，SemiBold）；若标题为空则降级展示 `feed.visibleDescription(showOriginal)`（最多 2 行，caption 样式）。若均为空则不渲染文字区。

3. **各端具体落点**
   - **Compose（Android & Desktop）**：`compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/GalleryStatusItem.kt`
     - 将 `GalleryPostTile` 与 `GalleryFeedTile` 的 `if (hasMedia) { media } else { text }` 拆分为独立渲染媒体与按条件渲染文字块（`!hasMedia || showContentWithMedia`）。
     - 自动覆盖主页/单时间线画廊、Android/Desktop 搜索 Gallery Tab、以及图库/漫画详情页推荐列表。
   - **iOS UIKit**：
     - `appleApp/ios/UI/Component/UIKitAppearance.swift`：`GalleryUIKitAppearance` 新增 `galleryContentDisplay`（与 `galleryContentDisplayID`）和 `expandContentWarning`。
     - `appleApp/ios/UI/Component/GalleryTimelinePagingView.swift`：
       - `GalleryPostTileUIView` 与 `GalleryFeedTileUIView` 在 `hasMedia` 且 `resolve(...) == true` 时同时显示 `imageView` 与 `textContainer` / `textStack`，并动态切换 `lineLimit`（`2` vs `5`）与底部边距（媒体+文字时 `bottom = 4`）。
       - `UIGalleryTimelineController.heightCacheKey` 加入 `appearance.galleryContentDisplayID`、`appearance.expandContentWarning`、`appearance.postLineSpacing`、`appearance.showOriginalWithTranslation`。
   - **macOS & Apple SwiftUI**：
     - `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelinePagingView.swift`：`TimelineGalleryItemView` 读取 `@Environment(\.timelineAppearance.galleryContentDisplay)` 与 `expandContentWarning`，同步实现上述 `postTile` / `feedTile` 逻辑（覆盖 macOS 时间线画廊、macOS 搜索 Gallery Tab、iOS/macOS 图库与漫画详情推荐卡片）。
     - `appleApp/macos/UI/Component/TimelinePagingView.swift`：`MacGalleryTimelineMasonryView` 向 `MacTimelineMasonryColumnBuilder.makeGalleryColumns` / `galleryEstimatedHeight` 传入 `galleryContentDisplay` 与 `expandContentWarning`，当带媒体卡片解析为显示文字且有非空文字时加上对应估算高度（约 2 行文字高度 + 内边距）。
   - **Web（设计方决策：仅更新搜索画廊与全局布局设置）**：
     - `web/src/lib/components/UiTimeline/post/postUtils.ts`：`defaultTimelineAppearance` 补充 `galleryContentDisplay: 'Auto'`。
     - `web/src/lib/environment/environmentSettings.svelte.ts`：重导出 `GalleryContentDisplay` 类型。
     - `web/src/lib/components/search/SearchGalleryGrid.svelte`：媒体卡片下方原有无条件展示的 `gallery-caption` 改为按 `galleryContentDisplay` 解析（`Show` 显示、`Hide` 隐藏、`Auto` 跟随 `post.preferredShowGalleryContent`），并同步处理 CW 文本兜底。

### 5.4 设置页、单时间线编辑器与本地化

选项统一放在**「布局（Layout）」**分组的「时间轴显示模式」正下方，选项顺序统一为：**自动（`Auto`） / 显示（`Show`） / 隐藏（`Hide`）**。

- **全局布局设置（常驻显示）**：
  1. Android：`app/src/main/java/dev/dimension/flare/ui/screen/settings/AppearanceLayoutScreen.kt`（顶部布局分组最后一个选项，`TimelineDisplayMode` 改用 `ListItemDefaults.item()`，新项用 `ListItemDefaults.last()`）
  2. Desktop：`desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/SettingsScreen.kt`（布局 Expander 中紧接 `TimelineDisplayMode` 下方）
  3. Apple（iOS & macOS）：`appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/AppearanceSettingsSections.swift`（`AppearanceLayoutSettingsSection` 第一个 `Section` 中紧接 `TimelineDisplayMode` Picker 下方）
  4. Web：`web/src/lib/components/settings/AppearanceSettingsPage.svelte`（`kind === 'layout'` 中紧接 `TimelineDisplayMode` 下方）
- **单时间线外观编辑器（仅在 `timelineAppearance.timelineDisplayMode == TimelineDisplayMode.Gallery` 时显示）**：
  1. Android：`app/src/main/java/dev/dimension/flare/ui/screen/settings/TimelinePresentationEditor.kt`（Layout 覆写组纳入 `AppearanceKeys.GalleryContentDisplay`，`TimelineDisplayMode` 下方通过 `AnimatedVisibility` 展示）
  2. Desktop：`desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/TimelinePresentationEditor.kt`（同上）
  3. iOS：`appleApp/ios/UI/Component/TimelinePresentationEditor.swift`（`LayoutAppearanceOverrideGroup` 中 `if timelineAppearance.timelineDisplayMode == .gallery` 展示）
  4. macOS：`appleApp/macos/App/MacSidebarAppearanceOverrideGroups.swift`（`MacSidebarLayoutAppearanceOverrideGroup` 同上）

#### 本地化文案（设计方决策，供复核）

| 含义 | Android / Desktop Key | Apple Key | Web Key | English | 简体中文 | 繁體中文 |
|------|-----------------------|-----------|---------|---------|----------|----------|
| 标题 | `settings_appearance_gallery_content_display` | `appearance_gallery_content_display` | `settingsAppearanceGalleryContentDisplay` | Gallery text content | 画廊文字内容 | 畫廊文字內容 |
| 说明 | `settings_appearance_gallery_content_display_description` | `appearance_gallery_content_display_description` | `settingsAppearanceGalleryContentDisplayDescription` | Choose whether to show post text under media in gallery mode | 选择画廊模式下是否在媒体下方显示文字内容 | 選擇畫廊模式下是否在媒體下方顯示文字內容 |
| 自动 | `settings_appearance_gallery_content_display_auto` | `appearance_gallery_content_display_auto` | `settingsAppearanceGalleryContentDisplayAuto` | Auto | 自动 | 自動 |
| 显示 | `settings_appearance_gallery_content_display_show` | `appearance_gallery_content_display_show` | `settingsAppearanceGalleryContentDisplayShow` | Show | 显示 | 顯示 |
| 隐藏 | `settings_appearance_gallery_content_display_hide` | `appearance_gallery_content_display_hide` | `settingsAppearanceGalleryContentDisplayHide` | Hide | 隐藏 | 隱藏 |

---

## 6. 留给实现者自行决定的细节（Left to the Builder）

- 画廊卡片文本选择逻辑是否抽取为共享 helper（如在 `compose-ui`、`FlareAppleCore` 中抽出共享纯函数避免 iOS UIKit 与 SwiftUI 重复判断）。
- Swift 测试与调试构造中 `UiTimelineV2.Post(...)` / `UiTimelineV2.Feed(...)` 参数补齐的具体写法。
- 单元测试与 UI 测试的组织拆分，至少应覆盖：
  - `GalleryContentDisplay.resolve` 全组合、`AppearanceKeys.GalleryContentDisplay` 默认值与持久化/单时间线覆写解析、以及 `HomeTabSettingsPresenter.buildAppearancePatch` 保留逻辑；
  - `UiTimelineV2.Post` / `UiTimelineV2.Feed` 新增 `preferredShowGalleryContent` 的默认 `false`、ProtoBuf 旧字节流向后兼容解码、以及 `renderHash` / `renderSummaryHash()` 变化；
  - `PluginManifestV1Test`（API v2 接受 `true`/`false`、API v1 拒绝非空值）、`PluginWireMapperV1Test`（`PostV1`/`FeedV1.showGalleryContent` 优先于 `platform.showGalleryContent` 优先于 `false`）以及 SDK schema 校验脚本；
  - Compose 与 Apple（iOS UIKit 含高度缓存 + SwiftUI / macOS 瀑布流估算）在 `Auto`/`Show`/`Hide` 下对有图帖、无图帖、CW 帖、双语翻译帖及 RSS 卡片的渲染结果；
  - 设置页与单时间线编辑器（含非 Gallery 模式下单时间线隐藏该项、全局设置常驻显示）的交互行为。
