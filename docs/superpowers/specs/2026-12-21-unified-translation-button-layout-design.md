# 统一文本翻译按钮布局与状态设计

日期：2026-12-21
状态：已确认（Approved）

---

## 1. 背景与意图（Intent & Why）

目前 Flare 中各类可翻译文本的翻译入口在页面位置、视觉样式和底层管线上高度割裂：
- **帖子**：时间线里是顶栏非交互状态小图标（`TranslationDisplayBadge` / `TranslateStatusComponent` / `TranslateStatusStateView`）+ `...` 菜单（或自定义底栏）；进入帖子详情后，正文与投票下方又额外挂载了一套独立的 `TranslationComponent` / `StatusTranslateView` / `StatusTranslateUIView`（调用独立的 `TranslatePresenter` 并在下方重复追加译文），与时间线预翻译状态相互冲突。
- **个人简介（`UiProfile.description`）与 RSS 时间线卡片（`UiTimelineV2.Feed`）**：仅支持开启自动预翻译时显示状态小图标，没有手动点击翻译/切回原文的入口。
- **图库详情（`GalleryDetail`）**：Android/Desktop 放在作者卡片里，iOS/macOS 放在顶部导航栏（iOS Info Sheet 还有一份）。
- **文章（`ArticleScreen`）、RSS 详情（`RssDetailScreen` / `RssScreen`）、漫画详情（`MangaDetailScreen`）**：图标按钮分别散落在顶部导航栏或操作按钮行，而加载进度条与重试按钮又散落在正文各处。

本次设计的目标是参考 X（Twitter）当前的交互方式：在全应用（除纯图文瀑布流卡片及 Web 端外）所有可翻译文本区域**正文上方**统一放置一行轻量级的翻译操作/状态栏（`TranslationBar`），以一致的视觉、一致的 4 状态流转和一致的底层数据契约，彻底解决翻译入口混乱与状态割裂的问题。

---

## 2. 目标、非目标与反目标（Goals, Non-Goals, Anti-Goals）

### Goals
1. **统一组件与 4 状态交互**：在所有覆盖的文本区域上方展示统一的一行 `TranslationBar`：
   - **未翻译（`Idle`）**：显示「显示翻译」（EN: `Show translation`），点击触发翻译。
   - **翻译中（`Translating`）**：显示「翻译中」（EN: `Translating…`）+ 小型 inline loading 指示，期间禁用重复点击（no-op）。
   - **已翻译（`Translated`）**：显示「翻译自 xx」（EN: `Translated from %1$s` / `%@`），其中 `xx` 为按当前应用/系统语言本地化后的源语言名（如「日语」「英语」「Japanese」）；若确实无法获得源语言，降级显示「已翻译」（EN: `Translated`）。点击切回原文（回到 `Idle` /「显示翻译」）。若用户开启了「双语对照（`showOriginalWithTranslation`）」，已翻译态仍按现有逻辑同时展示原文与译文，点击「翻译自 xx」同样切回仅展示原文。
   - **失败（`Failed`）**：显示「翻译失败，点击重试」（EN: `Translation failed, tap to retry`），点击重试翻译。
2. **按语种自动显隐**：仅当文本包含可翻译自然语言、且源语言与当前目标语言不同时，未翻译状态下才自动显示「显示翻译」；已处于 `Translating` / `Translated` / `Failed` 状态时始终显示。**「自动翻译排除语种（`autoTranslateExcludedLanguages`）」仅控制跳过自动预翻译，不隐藏「显示翻译」按钮**，确保双语用户在需要时仍可一键手动翻译，且非帖子页面不会因此失去手动翻译入口。
3. **统一帖子详情与时间线管线**：删除帖子详情正文下方独立的翻译流程，统一接入 `PreTranslationService` + `DbTranslation` + `DeeplinkEvent.TranslationEvent`，保证时间线与详情共享同一份翻译缓存与显示模式。
4. **补齐手动翻译能力**：让 **个人简介**、**RSS 时间线卡片**、**访客账号帖子/Feed** 以及 **插件图库详情** 都支持点击 `TranslationBar` 手动触发翻译和切回原文。
5. **彻底清理旧入口**：移除各处分散的顶部栏图标、作者卡片图标、顶栏翻译状态小图标、详情底部翻译按钮、独立翻译进度条与独立重试按钮；仅保留帖子 `...` 菜单（及自定义底栏 `PostActionFamily.Translate`）作为短文本/混合语种漏判时的手动兜底。
6. **平台覆盖**：Android（`app` + `compose-ui`）、Desktop（`desktopApp` + `compose-ui`）、iOS（`appleApp/ios` UIKit + SwiftUI + `FlareAppleUI`）、macOS（`appleApp/macos` + `FlareAppleUI`），以及共享 KMP 层（`shared` + `feature/subscription`）。

### Non-Goals
- **Web 端（`web/`）**：明确不在本次改造范围内（仅需保证 `shared` 的 `wasmJsMain` `expect/actual` 编译通过）。
- **纯图文瀑布流卡片**：Gallery 展示模式下的网格卡片（`GalleryTimelineItem` / `GalleryPostTile` / `GalleryFeedTile` 及 Apple 端对应 Gallery 网格卡片）不显示 `TranslationBar`。
- **图片翻译**：`ImageTranslationPresenter`、`StatusMediaScreen`、`MangaReaderScreen` 的图片翻译按钮独立保留，不动。
- **AI TLDR 总结**：`AiTLDRPresenter` 不属于翻译；帖子详情中原先与底部翻译按钮并排的 TLDR 按钮拆出保留（当 `aiConfig.tldr && content.isLongText` 时继续在原位置显示），RSS 详情顶部栏的 TLDR 按钮保持不变。
- **分享截图卡片与非交互内嵌预览**：`StatusShareContent`、`ProfileShareContent`、`ProfileShareView`、`AgentChatView`（凡显式关闭 `showTranslateButton = false` / `showTranslate = false` 的场景）不显示 `TranslationBar`。
- **社区注释（`UiCommunityNote`）**：当前不参与翻译管线，本次不新增社区注释翻译。

### Anti-Goals
- **不引入重型或闭源第三方语种识别库**：禁止在 Android 引入 Google Play ML Kit（会破坏 `fdroid.properties` 对应的 F-Droid 开源构建），禁止引入数 MB～数十 MB 的 Lingua 依赖。
- **不在列表渲染阶段做异步语种检测**：避免时间线滚动时因异步结果返回造成 Compose/UIKit 行高二次跳动。
- **不做 Room 数据库 schema 升级迁移**：检测出的源语言随 `TranslationPayload` JSON 一起存入既有 `DbTranslation.payload` 字段，保持 `CACHE_DATABASE_VERSION` 不变，向后兼容已有缓存行。
- **不破坏自定义 AI 翻译提示词与插件翻译 ABI**：不要求 AI/IndexTranslate 或翻译插件修改 prompt/返回格式来强行吐出语种。

---

## 3. 约束（Constraints）

1. **多端同步测量性能**：iOS 时间线采用手写 frame 布局的 UIKit 视图（`StatusUIKitView`、`FeedUIView`、`ReplyPreviewUIView`）配合 `TimelineHeightProviding` 进行高度预计算；`TranslationBar` 的显隐与文案必须在数据映射阶段（`applyTranslation` / Presenter 状态构建）同步确定，且变更必须反映在 `UiTimelineV2.Post.renderHash` 与 `UiTimelineV2.Feed.renderHash` 中，以触发 UIKit cell 刷新。
2. **源语言元数据不完整**：
   - X、Mastodon、Bluesky、Misskey、VVO、部分 RSS（`document.lang`）、部分 Article/Manga 会提供 `sourceLanguages`。
   - Pixiv、Fanbox、Nostr、多数个人简介及部分 RSS 没有 `sourceLanguages`；X 等平台还可能返回 `"und"` / `"zxx"` / `"qme"` / `"qht"` / `"qam"` / `"art"` 等非语言占位符。
3. **已有 `showTranslateButton` / `showTranslate` 开关与设置**：
   - `TimelineAppearance.showTranslateButton`（Compose）与 `showTranslate`（Apple）已用于分享截图与 AgentChat 隐藏翻译控件，继续沿用该开关控制 `TranslationBar` 是否渲染。
   - `AppSettings.TranslateConfig` 中的 `preTranslate`、`autoTranslateExcludedLanguages`、`preferPlatformTranslation`、`showOriginalWithTranslation` 全部保持原有语义并完全兼容。
4. **点击事件防穿透**：在可点击容器（帖子卡片、引用贴、回复预览、RSS 时间线卡片）内部点击 `TranslationBar` 时，必须拦截事件，不得触发打开帖子或文章详情。
5. **序列化向后兼容**：`UiTimelineV2.Post`、`UiTimelineV2.Feed`、`UiProfile` 和 `TranslationPayload` 均存在 SQLite 持久化缓存，新增展示态字段必须标记 `@Transient`（或带默认值的可空序列化字段），不得导致旧缓存反序列化失败。

---

## 4. 方案对比与选型（Approaches）

我们评估了 3 个可行方案（并预先排除了 ML Kit / Lingua 重型库方案）：

| 方案 | 核心做法 | 主要取舍 |
|------|----------|----------|
| **方案 A（已选）** | 统一共享 `TranslationBarState` 契约 + 将帖子详情/个人简介/RSS 卡片/访客账号并入 `PreTranslationService` + **混合同步语种识别**（Apple 用已有 `NLLanguageRecognizer`，Android/Desktop 用零依赖纯 Kotlin 文字系统 + 紧凑拉丁语种特征表）+ **翻译引擎 `detectedSourceLanguage` 回传** | 全端状态与交互彻底统一、零额外依赖、不破 F-Droid、同步不跳高、常见拉丁与非拉丁语种均能准确识别与展示；代价是在 `shared` 维护一份几十 KB 的拉丁语种特征表，极短文本偶有误判（有 `...` 菜单兜底）。 |
| **方案 B** | 管线统一与引擎回传同方案 A，但本地检测仅靠 Unicode 文字系统，不做拉丁语种特征表 | 代码更精简；但英语/欧洲语界面用户在无语种元数据平台上无法在翻译前区分英文与法/德/西语，AI/插件翻译也更易降级成「已翻译」。 |
| **方案 C** | 仅统一 UI 组件位置，保留帖子详情独立 `TranslatePresenter` 与简介/RSS 卡片无手动翻译的现状 | 改动最小；但简介和 RSS 卡片仍无法点击「显示翻译」，且帖子详情与时间线继续存在两套状态打架，违背彻底统一的初衷。 |

用户已明确选择 **方案 A**。

---

## 5. 详细设计

### 5.1 统一状态模型（`shared`）

在 `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/TranslationBarState.kt` 新增不可变展示模型：

```kotlin
@Immutable
public data class TranslationBarState(
    public val status: Status,
    public val sourceLanguageCode: String? = null,
    public val sourceLanguageDisplayName: String? = null,
    public val clickEvent: ClickEvent = ClickEvent.Noop,
) {
    public enum class Status {
        Idle,        // 显示翻译
        Translating, // 翻译中
        Translated,  // 翻译自 xx（displayName 为空时降级为「已翻译」）
        Failed,      // 翻译失败，点击重试
    }
}
```

- `clickEvent` 用于数据驱动的列表/详情实体（`UiTimelineV2.Post`、`UiTimelineV2.Feed`、`UiProfile`、`GalleryDetail`）。
- 专用 Presenter（`ArticleTranslatePresenter`、`RssDetailTranslatePresenter`、`MangaTranslatePresenter`，以及插件图库在 `GalleryDetailPresenter` 中的按需翻译）同样暴露 `val translationBar: TranslationBarState?`，点击通过 Presenter 自身的 `toggleTranslation()` / `retry()` 驱动（`clickEvent` 留为 `ClickEvent.Noop`，由 UI 传入 `onClick` 回调统一触发）。
- 当 `translationBar == null` 时，UI 完全不渲染该行（不占高度）。

### 5.2 同步本地语种识别与语种名本地化（`shared`）

#### 1) `LanguageDetector`（`expect/actual`）
新增 `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/LanguageDetector.kt`：

```kotlin
public data class LanguageDetectionResult(
    public val languageCode: String?,      // 规范化语言码，如 "ja", "en", "zh-hans", "zh-hant", "fr"；不确定时为 null
    public val dominantScript: TextScript, // 主导文字系统，用于短文本跨文字系统判定
)

public enum class TextScript {
    Unknown,
    Latin,
    Han,
    JapaneseKana,
    Hangul,
    Cyrillic,
    Arabic,
    Hebrew,
    Thai,
    Devanagari,
    Greek,
    Other,
}
```

- **预处理（commonMain 共享）**：先剔除 URL、`@mention`、`#hashtag`、代码块、emoji、纯数字与标点（复用/共享 `PreTranslationContentRules` 中的正则与规则），避免英文 URL 或用户 handle 误导语种判断。
- **非语言占位码过滤**：过滤平台传入的 `"und"`、`"zxx"`、`"mul"`、`"qme"`、`"qht"`、`"qam"`、`"art"` 及空白字符串，视为无有效平台语种。
- **Apple（`appleMain`）**：优先调用已链接的 `platform.NaturalLanguage.NLLanguageRecognizer.dominantLanguageForString(cleaned)` 获取精确语种码（忽略 `"und"`），同时结合 commonMain 的文字系统统计得出 `dominantScript`。
- **Android / Desktop JVM（`androidJvmMain`）**：零依赖纯 Kotlin 同步实现：
  1. 先统计文字系统：
     - 含平假名/片假名 → `"ja"`（`JapaneseKana`）
     - 含韩文音节/字母 → `"ko"`（`Hangul`）
     - 主导为汉字（无假名/韩文）→ 用高频简繁独有字表区分 `"zh-hans"` / `"zh-hant"`，未命中独有字时返回 `"zh"`（`Han`）
     - 西里尔字母 → 依据特有字母区分 `"uk"` / `"sr"`，其余归 `"ru"`（`Cyrillic`）
     - 阿拉伯字母 → 依据波斯/乌尔都特有字母区分 `"fa"`，其余归 `"ar"`（`Arabic`）
     - 希伯来/泰文/天城文/希腊文等 → `"he"` / `"th"` / `"hi"` / `"el"` 等
  2. 主导为拉丁字母时：使用紧凑的纯 Kotlin 常见词 + 变音符号 + 字符 trigram 评分器，覆盖约 15–20 种常见拉丁语种（`en`, `es`, `fr`, `de`, `pt`, `it`, `nl`, `vi`, `id`, `tr`, `pl`, `sv`, `no`, `da`, `fi`, `cs`, `ro`, `ca`, `hu`）；若清洗后有效字母数不足或最高分与次高分差距过小，则 `languageCode = null`，但保留 `dominantScript = TextScript.Latin`。
- **WasmJs（`wasmJsMain`）**：复用 commonMain 文字系统基础实现以保证 KMP 全 target 编译通过。

#### 2) 语种显示名本地化（`Locale.displayLanguageName`）
在 `shared/src/commonMain/kotlin/dev/dimension/flare/common/Locale.kt` 扩展：

```kotlin
public expect object Locale {
    public val language: String
    public fun displayLanguageName(languageTag: String): String?
}
```

- 输入规范化：将 `"zh-hans"` → `"zh-Hans"`、`"zh-hant"` → `"zh-Hant"`，过滤无效/占位码（`"und"` 等返回 `null`）。
- **Android / Desktop JVM**：使用 `java.util.Locale.forLanguageTag(tag).getDisplayName(java.util.Locale.getDefault())`（确保非空且不等于原始无效 tag 时返回；中文简繁如 `zh-Hans` / `zh-Hant` 展示为本地化名称，单语种如 `ja` 展示为「日语」/「Japanese」）。
- **Apple**：使用 `NSLocale.currentLocale.localizedStringForIdentifier(tag) ?: NSLocale.currentLocale.localizedStringForLanguageCode(tag)`。
- **WasmJs**：返回 `tag` 占位实现。

### 5.3 自动显隐与源语种解析策略（`TranslationBarPolicy`）

在 `shared/src/commonMain/kotlin/dev/dimension/flare/data/translation/TranslationBarPolicy.kt` 统一收口所有页面的显隐判断与 `xx` 解析：

1. **短文本跨文字系统判定（关键细节）**：
   - 当文本为短拉丁文（如中文用户看到 `"cat"` 或 `"WIP"`），无平台语种且拉丁语种评分器因长度太短返回 `languageCode = null`，但其 `dominantScript == TextScript.Latin` 与目标语言 `zh` 对应的文字系统（`Han`）**明显不同** → 仍判定为「语种不同，应当显示『显示翻译』」；翻译前不做猜测性语种标记，待翻译完成后优先用翻译引擎返回的 `detectedSourceLanguage` 显示「翻译自 英语」，若引擎也未返回则降级显示「已翻译」。
   - 同理，当目标语言与文本处于同一文字系统且 `languageCode == null`（例如英文用户看到 2 个词的无标签拉丁文本），为避免母语时间线噪音，默认不自动显示按钮（帖子仍可通过 `...` 菜单手动翻译）。
2. **中文字体变体匹配规则**：
   - 沿用现有 `canonicalTranslationLanguage`：`"zh-cn"` → `"zh-hans"`，`"zh-tw"` / `"zh-hk"` → `"zh-hant"`，泛型 `"zh"` → `"zh"`。
   - **架构决策（Builder Call 记录）**：对于本地检测或平台给出的泛型 `"zh"`（无法区分简繁的共有汉字，如「今天天气不错」），当目标语言为 `"zh-hans"` 或 `"zh-hant"` 时，视为匹配目标语言以避免中文母语帖子误弹「显示翻译」；而明确的 `"zh-hant"` vs `"zh-hans"` 互为不同语种，可触发「显示翻译」。若现有 `PreTranslationContentRulesTest` 对泛型 `"zh"` 有特定断言，保持 `PreTranslationContentRules.shouldSkipForMatchingSourceLanguage` 原测试行为不变，并在 `TranslationBarPolicy` 内显式处理本地检测回退 `"zh"` 的情况。
3. **显隐状态表（`TranslationBarPolicy` 同时接收 `DbTranslation` 的 `status` 与 `statusReason`）**：
   - `displayState == Translating` → 返回 `TranslationBarState(Translating, ...)`（`clickEvent = ClickEvent.Noop`）。
   - `displayState == Translated` → 解析展示用 `sourceLang`（优先级：`有效平台 sourceLanguages` → `引擎 detectedSourceLanguage` → `本地检测 languageCode` → `null`），通过 `Locale.displayLanguageName` 格式化，返回 `TranslationBarState(Translated, sourceLang, displayName, showOriginalClickEvent)`。
   - `displayState == Failed` → 返回 `TranslationBarState(Failed, ..., retryClickEvent)`。
   - `displayState == Hidden`：
     - 若 `!canTriggerTranslation` 或 `!hasTranslatableContent`（为空或 `PreTranslationContentRules.isNonTranslatableOnly`）→ 返回 `null`。
     - **【我们的工程决策】** 若当前 `sourceHash` 已有缓存记录且 `status == TranslationStatus.Skipped`，且 `statusReason` 为 `SKIPPED_UNCHANGED_REASON` 或 `SKIPPED_AI_SAME_LANGUAGE_REASON`（说明翻译引擎已确认译文与原文一致或属同语种）→ 返回 `null`（隐藏翻译栏，避免短文本如 `"WIP"` 点击后退回「显示翻译」成为点不动的死按钮，也不误显示「翻译自 xx」）。
     - 若有效源语种匹配目标语言 → 返回 `null`。（**注意**：不因命中 `autoTranslateExcludedLanguages` 而隐藏「显示翻译」，该配置仅作用于自动预翻译跳过逻辑。）
     - 若有效源语种存在且与目标语言不同，**或** `languageCode == null` 但 `dominantScript` 与目标语言主文字系统明确不同 → 返回 `TranslationBarState(Idle, preDetectedLang, null, translateClickEvent)`。
     - 否则返回 `null`。

4. **【我们的工程决策】`LanguageDetector` 同步接入自动预翻译（`preTranslate = true`）的同语种/排除语种跳过逻辑**：
   - 当平台未提供有效 `sourceLanguages`（为空或 `"und"` 等占位符）时，`OnlinePreTranslationService.prepareCandidate` 以及 4 个详情页 Presenter（`ArticleTranslatePresenter`、`RssDetailTranslatePresenter`、`MangaTranslatePresenter`、插件图库按需翻译）在决定是否自动预翻译时，额外调用 `LanguageDetector`：
     - 仅当 `LanguageDetector` 给出明确的 `languageCode != null`、且该语种匹配目标语言或命中 `autoTranslateExcludedLanguages` 时，跳过自动翻译（避免无语种标签的母语帖子/简介/RSS 被 AI 改写并弹出「翻译自 中文/英语」）。
     - 若 `languageCode == null`（无法可靠判定具体语种，如极短文本），不强行跳过，保持现有自动翻译行为。
   - 手动点击翻译（`TranslationBar` 或 `...` 菜单）始终跳过 `autoTranslateExcludedLanguages` 与同语种检查，确保用户主动请求必能执行。

### 5.4 翻译引擎回传 `detectedSourceLanguage`（`shared`）

1. **DTO 扩展（向后兼容，无 DB 迁移）**：
   - `TranslationPayload`（`DbTranslation.kt`）：新增 `val detectedSourceLanguage: String? = null`（保存在现有 JSON 列内）。
   - `TranslationDocument`（`TranslationJson.kt`）：新增 `val detectedSourceLanguage: String? = null`。
   - `PreTranslationBatchItem`（`PreTranslationModels.kt`）：新增 `val detectedSourceLanguage: String? = null`。
   - **哈希稳定性**：`TranslationPayload.sourceHash` 仅基于源文本 payload（其 `detectedSourceLanguage` 始终为 `null`），已有缓存 `sourceHash` 完全不受影响。
2. **各引擎提取规则（`TranslationProvider.kt`）**：
   - **Google Web（`translate_a/single`）**：解析返回 JSON 数组索引 `2`（`response.getOrNull(2)?.jsonPrimitive?.contentOrNull`）；多段聚合时按最常出现/最长有效文本段取主导语种。
   - **DeepL（`/v2/translate`）**：在 `DeepLTranslation` 增加 `@SerialName("detected_source_language") val detectedSourceLanguage: String? = null`，小写化后写入文档/批量项。
   - **Google Cloud（`/language/translate/v2`）**：在 `GoogleCloudTranslation` 增加 `@SerialName("detectedSourceLanguage") val detectedSourceLanguage: String? = null`。
   - **LibreTranslate（`/translate`）**：解析 `detectedLanguage`（兼容单对象 `{language, confidence}` 与批量数组形式）。
   - **AI / IndexTranslate / Plugin**：保持返回 `detectedSourceLanguage = null`，不改 prompt 与插件 ABI，依赖平台 `sourceLanguages` 与本地 `LanguageDetector` 兜底。
   - **平台自带翻译（如 XQT Grok 翻译）**：优先从平台 post 的 `sourceLanguages`（`legacy?.lang`）获取，无需额外字段。
3. **传播链路**：
   - `PreTranslationService`：在 `applyBatchResult` 中将 `translatedItem.detectedSourceLanguage` 写入 `TranslationPayload.detectedSourceLanguage`。
   - `ArticleTranslationService`、`HtmlArticleTranslationService`、`MangaTranslatePresenter`（及插件图库按需翻译）：返回结果携带 `detectedSourceLanguage: String?`，供各自 Presenter 构建 `TranslationBarState`。

### 5.5 数据管线与事件统一（`shared` & `feature/subscription`）

#### 1) `DeeplinkEvent.TranslationEvent` 泛化
修改 `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/DeeplinkEvent.kt` 与 `DeepLinkPresenter.kt`：
- 允许 `DeeplinkEvent.accountKey` 在仅承载 `translationEvent` 时为可空（或由 `TranslationEvent` 自身携带目标标识），支持两类实体与任意 `AccountType`（含 `Guest`、`GuestHost`、`GuestPlugin`、`Specific`）：
  - `TranslateStatus(accountType: AccountType, statusKey: MicroBlogKey)`
  - `ShowOriginalStatus(accountType: AccountType, statusKey: MicroBlogKey)`
  - `RetryStatus(accountType: AccountType, statusKey: MicroBlogKey)`
  - `TranslateProfile(userKey: MicroBlogKey)`
  - `ShowOriginalProfile(userKey: MicroBlogKey)`
  - `RetryProfile(userKey: MicroBlogKey)`
- `PreTranslationService` 新增：
  - `retryProfile(userKey: MicroBlogKey)`（从 `database.userDao().findByKey(userKey)` 读取 `DbUser`，忽略 `preTranslate` 开关与 `autoTranslateExcludedLanguages`，将 `displayMode` 设为 `Translated` 并执行翻译）
  - `setProfileDisplayMode(userKey: MicroBlogKey, mode: TranslationDisplayMode)`
- `OnlinePreTranslationService.prepareRetryCandidates`（手动触发路径）：
  - 当用户手动点击翻译时，跳过 `autoTranslateExcludedLanguages` 与 `shouldSkipForMatchingSourceLanguage`（避免手动兜底点击被静默跳过），仅保留空文本 / 纯不可翻译内容检查；同时支持 `DbStatus` 中存储的 `Post` 和 `Feed` 以及任意 `DbAccountType`（含访客/RSS）。
  - 注意：`PreTranslationStoreSupport.shouldTranslate` 当已有缓存为 `Completed` 时直接切换 `displayMode = Translated` 即可秒显译文，无需重复发起网络请求（现有逻辑在 `retryStatus` 中先 `updateStatusDisplayMode(..., Translated)`，再检查 `shouldTranslate`，已满足缓存命中秒切！需确保点击「显示翻译」事件走此逻辑，而「翻译失败重试」会因 `status == Failed` 重新翻译）。

#### 2) `TranslationDisplayOptions` 与 `applyTranslation`
- `TranslationDisplayOptions` 新增：
  - `targetLanguage: String = Locale.language`
  - `showOriginalWithTranslation: Boolean = false`
- **`UiTimelineV2.Post`**：
  - 新增 `@Transient public val translationBar: TranslationBarState? = null`，纳入 `renderHash`。
  - `applyTranslation` 依据 `TranslationBarPolicy` 计算 `translationBar`；当 `options.translationEnabled == false`（如 `PostTranslationDisplay.Original`）时保持 `translationBar = null`。
  - `actions` 中保留 `PostActionFamily.Translate`（在 `...` 菜单或用户自定义的底栏中继续可用，且 `AccountType` 放开或保持现有逻辑；点击事件统一走新 `TranslationEvent`）。
  - **关键联动**：`TimelinePostItem` 内部的 `post`、`inlineParents`、`quotes`、`repost`、`replyPreview.items` 全部经由 `applyTranslation` 递归处理，因此主贴、引用贴、回复预览全部自动获得各自独立的 `translationBar` 与缓存切换能力！
- **`UiTimelineV2.Feed`**：
  - 修复当前 `applyTranslation` 忽略 `TranslationDisplayMode` 的问题：统一按 `Auto` / `Translated` / `Original` 控制是否展示译文，支持 `showOriginalWithTranslation`（双语展示标题与摘要），新增 `@Transient public val translationBar: TranslationBarState? = null` 并纳入 `renderHash`。
  - 注意：仅经由 `applyTranslation` 映射（即存在于 `CacheDatabase` 的时间线 Feed）才会生成 `translationBar`，历史记录等未进缓存数据库的 Feed 保持 `translationBar = null`，避免无效点击。
- **`UiProfile`**：
  - `UserHandler.translatedUserFlow` 移除 `if (!translationDisplayOptions.autoDisplayEnabled)` 的早退分支，始终订阅 `translationDao().find(TranslationEntityType.Profile, ...)`，使得关闭自动预翻译时也能手动翻译和切回原文。
  - `UiProfile` 新增 `@Transient public val descriptionTranslation: UiRichText? = null`（原 `description` 保持为原文，提供 `visibleDescriptions(showOriginal: Boolean): List<UiRichText>` 助手方法，与 `UiTranslatableText.visiblePostText` 保持一致）以及 `@Transient public val translationBar: TranslationBarState? = null`。
  - `UiProfile.applyTranslation` 尊重 `TranslationDisplayMode`（`Auto` / `Translated` / `Original`）并计算 `translationBar`。
- **`GalleryDetail` 与 `GalleryDetailPresenter`**：
  - `GalleryDetail` 补充 `sourceLanguages: SerializableImmutableList<String> = persistentListOf()`（Pixiv 从 `UiTimelineV2.Post.sourceLanguages` 透传），`GalleryDetail.Translation` 补充 `detectedSourceLanguage: String? = null`；新增 `@Transient public val translationBar: TranslationBarState? = null`（或由 `GalleryDetailPresenter` 在 `State` 中统一暴露 `translationBar: TranslationBarState?` + `onTranslationBarClick()`）。
  - **架构决策（Builder Call 记录）**：在 `GalleryDetailPresenter.State` 上统一暴露 `translationBar: TranslationBarState?` 与 `onToggleTranslation()` / `onRetryTranslation()`（内部对 Pixiv 等有 `detail.translation != null` 的走 `PreTranslationService` 缓存管线；对插件图库 `detail.translation == null` 的自动接管一份与 `MangaTranslatePresenter` 同构的按需翻译逻辑）。这样 Android/Desktop/iOS/macOS 的 `GalleryDetailScreen` 只需消费一套接口，Pixiv 与插件图库体验完全一致。
- **`ArticleTranslatePresenter` / `RssDetailTranslatePresenter` / `MangaTranslatePresenter`**：
  - 各自 `State` 暴露 `val translationBar: TranslationBarState?`，内部统一调用 `TranslationBarPolicy` 计算显隐与源语种（自动结合 `sourceLanguages`、本地 `LanguageDetector`、翻译引擎返回的 `detectedSourceLanguage`、`targetLanguage`；`autoTranslateExcludedLanguages` 仅影响 `autoTranslate` 是否自动触发，不隐藏 `translationBar`）。
  - 点击 `TranslationBar`：`Idle` / `Translated` 调用 `toggleTranslation()`，`Failed` 调用 `retry()`，`Translating` 为 no-op。
- **旧 `TranslatePresenter` 清理**：
  - 移除帖子详情 UI 对 `statusTranslatePresenter`、`TranslateResult.kt`、`TranslateTextView`、`StatusTranslateUIView` 中翻译部分的引用。
  - 若 `TranslatePresenter` 已无任何生产代码引用，评估删除（或若保留仅用于插件测试则视 `TranslatePresenterTest` 决定：可将该测试迁移至覆盖 `PreTranslationService` / `TranslationProvider` 插件翻译测试，或留给 builder 清理）。

---

### 5.6 跨端 UI 组件与各页面落点（Android / Desktop / iOS / macOS）

#### 1) 共享 `TranslationBar` 视觉与交互规范
参考 X 的正文上方翻译行样式，保持克制、紧凑、一眼可识别：
- **布局**：单行左对齐（`Row` / `HStack` / UIKit 手写布局），元素间距 4dp / 4pt。
- **状态外观**：
  - `Idle`：小尺寸语言图标（12–13dp/pt）+「显示翻译」，使用主强调色（Compose: `PlatformTheme.colorScheme.primary`；Apple: `.tint` / `tintColor`），文字样式为 `caption`（或正文小 2pt，单行省略）。
  - `Translating`：小尺寸循环进度指示（12dp/pt）+「翻译中」，使用次要文本色（`StatusComponentDefaults.secondaryColor` / `.secondary`），不可点击。
  - `Translated`：小尺寸语言图标 +「翻译自 xx」（或降级「已翻译」），使用主强调色（与 `Idle` 一致，提示可点击切回原文；或者用次要文本色 + 仅操作感——**架构决策**：统一采用主强调色并保持可点击，符合 X 样式且明确告知用户点击可切回原文）。
  - `Failed`：小尺寸警告图标 +「翻译失败，点击重试」，使用错误色或主强调色（**架构决策**：采用错误色 `error` / `.systemRed` 突出失败可点重试）。
- **点击热区与事件防穿透**：
  - 视觉保持紧凑单行（不增加额外卡片边框或大按钮背景），适度扩展垂直点击热区（如上下 2–4dp padding）。
  - 在 Compose 中为 `TranslationBar` 使用独立 `clickable(role = Role.Button)`（会自动消费点击不冒泡到父容器）；在 SwiftUI 中使用 `Button`（`.buttonStyle(.plain)` / `.borderless`）并避免触发外层 `.onTapGesture`；在 iOS UIKit（`StatusUIKitView`、`FeedUIView`、`ReplyPreviewUIView`）中将 `TranslationBarUIView` 加入点击命中忽略列表（与 `ReplyPreviewUIView` / 链接点击一致，使点击按钮不会触发 cell 跳转详情）。
- **无障碍**：
  - `Idle`：`Show translation` / `显示翻译`（Button role）
  - `Translating`：`Translating…` / `翻译中`（disabled）
  - `Translated`：`Translated from %@`（可配 hint「点击显示原文」）
  - `Failed`：`Translation failed, tap to retry` / `翻译失败，点击重试`（Button role）

#### 2) 各端共享组件文件
- **Compose（Android + Desktop 共用 `compose-ui`）**：
  - 新增 `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/TranslationBar.kt`
  - 移除 `TranslationButton.kt`、`GalleryTranslationButton.kt`、`TranslationDisplayBadge`、`TranslateResult.kt`、`StatusTranslatePresenter.kt` 中的翻译逻辑（保留 `statusTldrPresenter`）。
- **Apple SwiftUI（iOS + macOS 共用 `FlareAppleUI`）**：
  - 新增 `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TranslationBarView.swift`
  - 移除 `TranslateStatusComponent.swift`、`GalleryTranslationButton.swift`；将 `TranslateView.swift` 精简为纯 TLDR 视图（如 `StatusTldrView` + `TLDRTextView`）。
- **iOS UIKit 时间线（`appleApp/ios`）**：
  - 新增 `appleApp/ios/UI/Component/Status/TranslationBarUIView.swift`（遵循 `TimelineHeightProviding`，提供确定性 `timelineHeight(for:)`，无 AutoLayout 抖动）。
  - 移除 `StatusUIKitLeaves.swift` 中的 `TranslateStatusStateView`；将 `StatusTranslateUIView.swift` 精简为仅承担详情页 TLDR 的视图（无翻译按钮与翻译结果子视图）。

#### 3) 全页面落点清单（精确位置与旧入口清理）

| 页面 / 区域 | `TranslationBar` 放置位置 | 需移除的旧入口 | 特殊边界 |
|-------------|---------------------------|----------------|----------|
| **帖子（时间线 & 详情）**<br>`CommonStatusComponent` / `StatusView` / `StatusUIKitView` | 正文最上方（若有 `contentWarning` 则在 CW 上方；无 CW 则在正文 `RichText` 上方；在 `replyToHandle` 下方） | 1. 顶栏右侧 `TranslationDisplayBadge` / `TranslateStatusComponent` / `TranslateStatusStateView`<br>2. 详情页正文下方独立的翻译按钮与追加译文（保留可选 TLDR） | 1. `showTranslateButton == false` / `showTranslate == false`（分享卡、AgentChat）不显示<br>2. 保留 `...` 菜单及 `PostActionFamily.Translate` 兜底 |
| **引用贴（Quote）**<br>同上 `isQuote = true` | 引用贴正文最上方（逻辑与主贴完全一致） | 引用贴顶栏右侧的翻译小图标 | 遵守 `showTranslateButton` / `showTranslate` 开关 |
| **回复预览（ReplyPreview）**<br>`ReplyPreviewComponent` / `ReplyPreviewView` / `ReplyPreviewUIView` | 每条子回复的作者行下方、子回复正文上方 | 无旧按钮（原仅静默展示预翻译） | 点击拦截，不误触跳转子回复详情 |
| **RSS 时间线卡片**<br>`FeedComponent` / `FeedView` / `FeedUIView` | 来源/时间顶栏下方、标题与摘要上方 | 顶栏右侧 `TranslationDisplayBadge` / `TranslateStatusComponent` / `TranslateStatusStateView` | Gallery 模式的 `GalleryFeedTile` 不显示；点击拦截，不误触打开文章 |
| **个人简介（Profile Bio）**<br>`ProfileHeader`（Compose）/ `CommonProfileHeader`（SwiftUI） | 简介文本（`description`）正上方 | handle 行旁的 `TranslationDisplayBadge` / `TranslateStatusComponent` | `ProfileShareContent` / `ProfileShareView` 不显示；无 `description` 时不显示 |
| **图库详情（Gallery Detail）**<br>Android / Desktop / iOS / macOS | **方案 2**：信息卡片（`GalleryDetailInfoCard` / 信息区）内，元数据行下方、正文描述（`GalleryBody`）正上方 | 1. Android/Desktop 作者卡片里的 `GalleryTranslationButton`<br>2. iOS/macOS 导航栏和 iOS Info Sheet 顶部栏里的 `GalleryTranslationButton` | 若图库没有正文描述（`detail.content == null`）但标题需翻译，仍在信息卡片元数据行下方渲染 `TranslationBar` 以便翻译标题 |
| **文章详情（Article）**<br>Android / Desktop / iOS / macOS | **方案 2**：头部标题+作者+分隔线下方、正文第一个 Block 正上方 | 顶部栏 `TranslationButton`、正文顶部的独立 `LinearProgressIndicator` / `ProgressView` 与 `TranslationRetryButton` | 点击同时翻译标题与正文块（既有逻辑不变） |
| **RSS 详情**<br>Android / Desktop / iOS / macOS | **方案 2**：<br>• Android / Desktop / iOS：头部标题+来源+分隔线下方（若有展开的 TLDR 卡片，放在 TLDR 卡片下方）、正文 HTML 正上方<br>• **macOS（`RssScreen.swift`）**：注入到 `MacRssHtmlWebView` 正文 HTML 最顶部（样式对齐 `TranslationBarView`，适配浅/深色与本地化文案，通过自定义 URL scheme 如 `flare-translate://toggle` 与 `flare-translate://retry` 回调到 `Coordinator`，复用现有 `flare-media-image://` 拦截模式），随正文自然滚动且保留工具栏下方的沉浸滚动效果 | 顶部栏 `TranslationButton`（含 macOS 工具栏图标）、正文顶部的独立进度条（含 macOS `.overlay` 进度条与重试按钮）与正文底部的 `TranslationRetryButton` | 保留顶部栏 TLDR 按钮；点击同时翻译标题与正文 HTML |
| **漫画详情（Manga Detail）**<br>Android / Desktop / iOS / macOS | **方案 2**：简介区域（Synopsis Card / 简介区块）内，简介正文正上方 | Android/iOS/macOS 顶部栏及 Desktop 按钮行的 `TranslationButton`、Hero 区独立进度条与 `TranslationRetryButton` | 若漫画没有简介（`!hasRenderableSynopsis()`）但标题需翻译，在 Hero 下方/信息区顶部（标签上方）渲染 `TranslationBar` 以便翻译标题 |
| **纯图文瀑布流卡片**<br>`GalleryTimelineItem` 等 | **不添加** | 无 | 保持纯图文卡片视觉紧凑 |

---

### 5.7 本地化文案（i18n）

在 `compose-ui/src/commonMain/composeResources/`（`values/strings.xml`、`values-zh-rCN/strings.xml` 及对应语言资源）与 `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings` 新增统一文案 key：

| 语义 | 中文（zh-CN） | 英文（默认 en） |
|------|---------------|-----------------|
| 未翻译 | `显示翻译` | `Show translation` |
| 翻译中 | `翻译中` | `Translating…` |
| 已翻译（有语种） | `翻译自 %1$s`（Apple: `翻译自 %@`） | `Translated from %1$s`（Apple: `Translated from %@`） |
| 已翻译（无语种兜底） | `已翻译` | `Translated` |
| 失败重试 | `翻译失败，点击重试` | `Translation failed, tap to retry` |

（其余已有语种在 `values-*` / `xcstrings` 按仓库现有国际化约定补充或回退默认英文。）

---

## 6. 留给实施者的决定（Left to the Builder）

以下实现细节可由实施者在编码阶段按项目惯例自行敲定，无需再回头确认：
1. 纯 Kotlin 拉丁语种特征表的具体词频/trigram 权重与阈值调优（需附带单元测试覆盖常见中/日/韩/英/法/德/西/葡/俄/阿/泰及短文本、混合 URL/emoji 用例）。
2. `TranslationBar` 在 Compose / SwiftUI / UIKit 下的精确间距微调（字号、行高、icon 尺寸、loading 尺寸，确保与现有 `StatusReplyComponent` 等行内元信息风格协调）。
3. `TranslatePresenter.kt` 若确认已无生产代码引用后的清理方式（直接删除并迁移插件翻译测试，或保留为 internal 测试工具）。
4. `GalleryDetailPresenter` 对插件图库按需翻译的内部实现抽取方式（独立 internal 辅助函数或复现 `MangaTranslatePresenter` 模式）。
5. 除 `en` / `zh-CN` 之外其它语言资源文件的翻译补全策略（遵循仓库既有 strings 同步方式）。

---

## 7. 验证策略（Verification）

1. **Shared 单元测试**：
   - `LanguageDetectorTest`：中（简/繁/泛型）、日、韩、俄、阿、泰、英/法/德/西/葡、纯 URL/emoji/@mention、短文本跨文字系统（如中文环境下 `"WIP"`）。
   - `LocaleDisplayLanguageNameTest`（Android/JVM + Apple）：常见语言码及 `zh-hans`/`zh-hant`、无效码 `"und"` 返回 `null`。
   - `TranslationBarPolicyTest`：4 种状态流转、同语种隐藏、排除语种不隐藏 `Idle`、短文本跨脚本显示、`Skipped(unchanged / ai_same_language)` 隐藏避免死按钮、手动触发后始终显示、源语种展示优先级与降级「已翻译」。
   - `TranslationProvider` 解析测试：Google Web / DeepL / Google Cloud / LibreTranslate 提取 `detectedSourceLanguage`。
   - `TranslationDisplayTest` & `PreTranslationServiceTest` & `UserHandlerTest`：Post、Quote、ReplyPreview、Feed（含 `displayMode` 与双语）、Profile（含手动触发与关闭 `preTranslate`）、Guest 账号 `TranslationEvent`、`LanguageDetector` 接入 `preTranslate` 自动跳过同语种/排除语种。
   - `ArticleTranslatePresenterTest`、`RssDetailTranslatePresenterTest`、`MangaTranslatePresenterTest`、`GalleryDetailPresenterTest`（含 Pixiv 与插件图库）：验证 `translationBar` 状态与 `detectedSourceLanguage` 透传。
2. **Compose UI 测试（`compose-ui` / `app` / `desktopApp`）**：
   - `TranslationBar` 4 状态渲染与点击回调。
   - `CommonStatusComponent`（时间线、详情、Quote、ReplyPreview、ShareCard 隐藏）、`FeedComponent`、`ProfileHeader`、`GalleryTimelineItem`（不显示）、`ArticleScreen`、`RssDetailScreen`、`MangaDetailScreen`、`GalleryDetailScreen`。
   - 确认旧顶栏翻译图标、详情底部翻译按钮、顶部栏翻译按钮均已移除，且 `TLDR` 在开启时仍正常展示。
3. **Apple 测试（`macosTests` / `iosTests`）**：
   - `TranslationBarUIView` 的 `timelineHeight(for:)` 确定性高度与状态切换、`StatusUIKitView` / `FeedUIView` / `ReplyPreviewUIView` 的点击拦截不穿透、`StatusShareContent` 与 `ProfileShareView` 隐藏 `TranslationBar`。
   - iOS/macOS SwiftUI 各详情页与时间线编译与既有测试全部通过。
