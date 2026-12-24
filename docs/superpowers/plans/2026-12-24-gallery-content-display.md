# Gallery Content Display Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add a tri-state `GalleryContentDisplay` (`Auto` / `Show` / `Hide`, default `Auto`) preference across global layout settings, per-timeline overrides, and all gallery surfaces, backed by plugin platform-level and per-item defaults so video plugins display titles under media thumbnails out of the box while users retain full override control.

**Architecture:** Mirror the `TimelineMediaLayout.Auto` design: store `preferredShowGalleryContent: Boolean = false` on `UiTimelineV2.Post` and `UiTimelineV2.Feed` (populated from `PlatformSpec.defaultShowGalleryContent` and plugin manifest `platform.showGalleryContent` / wire `PostV1.showGalleryContent` / `FeedV1.showGalleryContent` with precedence `item ?: platform ?: false`), and resolve media-card text visibility in every gallery renderer via `GalleryContentDisplay.resolve(preferred:)`. Built-in platforms default to `false` and the new serialized field appends at the end of ProtoBuf fields with default `false`, so no `CacheDatabase` version bump or destructive cache wipe is required.

**Tech Stack:** Kotlin Multiplatform (`shared`, `feature/plugin`, `compose-ui`), kotlinx.serialization ProtoBuf & JSON, Jetpack/Multiplatform Compose (`app`, `desktopApp`), SwiftUI & UIKit (`appleApp` via `KotlinSharedUI`), Svelte 5 + TypeScript + Paraglide i18n (`web`), Node.js (`ajv`) plugin JSON Schema tests.

**Spec:** [docs/superpowers/specs/2026-12-24-gallery-content-display-design.md](../specs/2026-12-24-gallery-content-display-design.md)

## Global Constraints

- `GalleryContentDisplay` declaration order MUST be `Auto` (0), `Show` (1), `Hide` (2), with `AppearanceKeys.GalleryContentDisplay` key ID `"timeline.gallery_content_display"` and default `GalleryContentDisplay.Auto`.
- `preferredShowGalleryContent: Boolean = false` MUST be appended after `preferredMediaLayout` (before `@Transient` properties) in `UiTimelineV2.Post`, and after `pluginId` (before `@Transient` properties) in `UiTimelineV2.Feed`; do NOT bump `CACHE_DATABASE_VERSION`.
- `UiTimelineV2.Post.renderHash`, `UiTimelineV2.Post.renderSummaryHash()`, and `UiTimelineV2.Feed.renderHash` MUST include `preferredShowGalleryContent`.
- All 8 built-in platforms inherit `PlatformSpec.defaultShowGalleryContent == false`.
- Plugin precedence MUST be `item.showGalleryContent ?: platform.showGalleryContent ?: false`; `PluginPlatformManifestV1.showGalleryContent` requires `apiVersion >= 2` (error code `"showGalleryContent.version"`, path `"platform.showGalleryContent"`), while `PostV1.showGalleryContent` and `FeedV1.showGalleryContent` have no `apiVersion` gate.
- Media-less cards (no media/cover, or `showMedia == false`) MUST always keep their existing text fallback (5 lines for `Post`; title + description for `Feed`) regardless of `GalleryContentDisplay` (even `Hide`).
- Media + text cards render text between media and author/source row, clamped to 2 lines (bilingual: 2 lines each with divider), preserving media tap vs root/text tap separation.
- CW protection: when `post.contentWarning` has non-empty text and (`!expandContentWarning` or resolved `post.content` is empty), show `contentWarning` text instead of `post.content`. For `Feed` with cover image, show `visibleTitle` (max 2 lines, SemiBold) and fall back to `visibleDescription` (max 2 lines, caption) when title is blank.
- Global Layout Settings MUST always show `GalleryContentDisplay` right below `TimelineDisplayMode` (even when global mode is `Plain` or `Card`); per-timeline editors MUST show it right below `TimelineDisplayMode` only when `timelineAppearance.timelineDisplayMode == TimelineDisplayMode.Gallery`.
- Option order in every UI picker/menu: `Auto` → `Show` → `Hide`.
- Exact localization copy:
  - Title: `en` `"Gallery text content"`, `zh-rCN`/`zh-Hans` `"画廊文字内容"`, `zh-rTW`/`zh-Hant` `"畫廊文字內容"`
  - Description: `en` `"Choose whether to show post text under media in gallery mode"`, `zh-rCN`/`zh-Hans` `"选择画廊模式下是否在媒体下方显示文字内容"`, `zh-rTW`/`zh-Hant` `"選擇畫廊模式下是否在媒體下方顯示文字內容"`
  - Options: `Auto` / `自动` / `自動`, `Show` / `显示` / `顯示`, `Hide` / `隐藏` / `隱藏`
- `HomeTabSettingsPresenter.buildAppearancePatch` MUST preserve existing `AppearanceKeys.GalleryContentDisplay` when `layoutEnabled == true` and clear it when `layoutEnabled == false`.

## Review Focus

1. **Legacy ProtoBuf-cached `UiTimelineV2.Post` and `UiTimelineV2.Feed` payloads without `preferredShowGalleryContent`** — decoding older serialized bytes must succeed with `preferredShowGalleryContent == false` and leave neighboring fields intact without touching `CACHE_DATABASE_VERSION` (pinned in Task 1 `UiTimelineV2GalleryContentTest`).
2. **Text-only posts and coverless RSS feeds under `GalleryContentDisplay.Hide` (and media posts when `showMedia == false`)** — cards without rendered media must always keep their 5-line / title+description fallback and never collapse to an empty author-only box (pinned in Task 3 `GalleryContentDisplayTest` and Task 5 Apple gallery tests).
3. **CW-guarded media posts and captionless titled posts (`contentWarning != null`) under `Show` or `Auto(preferred=true)`** — hidden CW bodies must not leak when `expandContentWarning == false`, and empty-body posts with a title in `contentWarning` (e.g. Pixiv) must still render the title even when `expandContentWarning == true` (pinned in Task 3 `GalleryContentDisplayTest`, Task 5 Apple tests, and Task 6 Web tests).
4. **Explicit per-item `showGalleryContent = false` on a plugin with `platform.showGalleryContent = true` across nested post slots and feeds** — explicit `false` must override platform `true` rather than falling back, for main posts, reposts, quotes, inline parents, reply previews, and feeds (pinned in Task 2 `PluginWireMapperV1Test`).
5. **iOS `UIGalleryTimelineController` height cache invalidation when `galleryContentDisplay`, `expandContentWarning`, `postLineSpacing`, `showOriginalWithTranslation`, or `preferredShowGalleryContent` changes** — reconfiguring an existing controller/item must clear/miss stale heights and produce distinct measured heights so captions are neither clipped nor leaving blank space (pinned in Task 1 `UiTimelineV2GalleryContentTest` and Task 5 `GalleryContentDisplayTests`).

---

### Task 1: Shared Appearance Models, Presenters, `PlatformSpec`, and `UiTimelineV2` (`shared`)

**Files:**
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/model/AppearanceSettings.kt:90-118`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/model/appearance/AppearanceKeys.kt:125-175`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/model/appearance/AppearanceModels.kt:50-165`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/SettingsPresenter.kt:115-135,210-225`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/presenter/home/HomeTabSettingsPresenter.kt:225-240,380-405`
- Modify: `shared/src/appleMain/kotlin/dev/dimension/flare/data/model/appearance/TimelinePresentationAppearancePatchHelper.kt:17-70,115-135`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/model/PlatformSpec.kt:35-45`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiTimelineV2.kt:200-310,420-560,745-770`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/data/model/appearance/AppearancePatchTest.kt`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/presenter/home/HomeTabSettingsPresenterTest.kt`
- Create: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/model/UiTimelineV2GalleryContentTest.kt`

**Interfaces:**
- Consumes: existing `AppearanceBag`, `AppearancePatch`, `PerTimelineAppearanceKey`, `PlatformSpec`, `UiTimelineV2`.
- Produces:
  - `@Serializable public enum class GalleryContentDisplay { Auto, Show, Hide; public fun resolve(preferred: Boolean): Boolean }` (in `dev.dimension.flare.data.model`)
  - `AppearanceKeys.GalleryContentDisplay : PerTimeline<GalleryContentDisplay>("timeline.gallery_content_display", GalleryContentDisplay.Auto, GalleryContentDisplay.serializer())` (registered in `AppearanceKeys.all`)
  - `TimelineAppearance.galleryContentDisplay: GalleryContentDisplay = AppearanceKeys.GalleryContentDisplay.default`
  - `SettingsPresenter.State.updateGalleryContentDisplay(value: GalleryContentDisplay)`
  - `TimelinePresentationAppearancePatchHelper.setGalleryContentDisplay(patch: AppearancePatch, value: GalleryContentDisplay): AppearancePatch` (and included in `layoutOverridesEnabled`, `enableLayoutOverrides`, `disableLayoutOverrides`)
  - `PlatformSpec.defaultShowGalleryContent: Boolean` (default `false`)
  - `UiTimelineV2.Post.preferredShowGalleryContent: Boolean = false` and `UiTimelineV2.Feed.preferredShowGalleryContent: Boolean = false` (both included in `renderHash`, and `Post.renderSummaryHash()`)

- [ ] **Step 1: Write failing unit tests for `GalleryContentDisplay`, `HomeTabSettingsPresenter`, and `UiTimelineV2`**

1. In `AppearancePatchTest.kt`:
   - Add `galleryContentDisplayDefaultsToAutoResolvesAllCombinationsAndRoundTrips`:
     - Assert `TimelineAppearance.Default.galleryContentDisplay == GalleryContentDisplay.Auto` and `AppearanceBag().toPatch().toTimelineAppearance().galleryContentDisplay == GalleryContentDisplay.Auto`.
     - Assert `GalleryContentDisplay.Auto.resolve(false) == false`, `Auto.resolve(true) == true`, `Show.resolve(false) == true`, `Show.resolve(true) == true`, `Hide.resolve(false) == false`, `Hide.resolve(true) == false`.
     - Round-trip `Auto`, `Show`, `Hide` through `AppearancePatch.EMPTY.set(AppearanceKeys.GalleryContentDisplay, mode).toBag().toPatch().toTimelineAppearance().galleryContentDisplay`, and verify per-timeline `withPatch(override)` and `toTimelineAppearance(override)` override global values cleanly.
2. In `HomeTabSettingsPresenterTest.kt`:
   - Add `webPresentationEditsPreserveOrClearGalleryContentDisplayWithLayoutOverrides`:
     - With `existingPatch = AppearancePatch.EMPTY.set(AppearanceKeys.GalleryContentDisplay, GalleryContentDisplay.Show)`:
       - When `layoutEnabled = true`, assert `updated.contains(AppearanceKeys.GalleryContentDisplay)` and `updated[AppearanceKeys.GalleryContentDisplay] == GalleryContentDisplay.Show`.
       - When `layoutEnabled = false`, assert `updated?.contains(AppearanceKeys.GalleryContentDisplay) != true`.
     - When `existingPatch == null` and `layoutEnabled = true`, assert `!updated.contains(AppearanceKeys.GalleryContentDisplay)`.
3. Create `shared/src/commonTest/kotlin/dev/dimension/flare/ui/model/UiTimelineV2GalleryContentTest.kt`:
   - Add `preferredShowGalleryContentDefaultsToFalseAndInvalidatesPostAndFeedRenderHashes`:
     - Construct sample `UiTimelineV2.Post` (default `preferredShowGalleryContent == false`) and copy with `true`; assert `postFalse.renderHash != postTrue.renderHash` and wrapping both in `TimelinePostItem(presentation = PostPresentation(repost = ...))` yields distinct outer `renderHash` (verifying `renderSummaryHash()`).
     - Construct sample `UiTimelineV2.Feed` (default `preferredShowGalleryContent == false`) and copy with `true`; assert `feedFalse.renderHash != feedTrue.renderHash`.
   - Add `protoBufRoundTripAndLegacyPayloadDefaultToFalse`:
     - Encode a `Post` with `preferredShowGalleryContent = false` (default omitted on ProtoBuf wire) and a `Post` with `preferredShowGalleryContent = true` using `ProtoBuf.encodeToByteArray(UiTimelineV2.serializer(), ...)`; decode both and verify `preferredShowGalleryContent` and `preferredMediaLayout` round-trip accurately (repeat for `Feed` and `pluginId`).

- [ ] **Step 2: Run shared tests to verify failure**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.model.appearance.AppearancePatchTest" --tests "dev.dimension.flare.ui.presenter.home.HomeTabSettingsPresenterTest" --tests "dev.dimension.flare.ui.model.UiTimelineV2GalleryContentTest"`
Expected: FAIL (compile errors for unresolved `GalleryContentDisplay`, `AppearanceKeys.GalleryContentDisplay`, `preferredShowGalleryContent`).

- [ ] **Step 3: Implement shared appearance enum/key/models, presenters, Apple patch helper, `PlatformSpec`, and `UiTimelineV2`**

1. In `AppearanceSettings.kt`: add `@Serializable public enum class GalleryContentDisplay { Auto, Show, Hide; public fun resolve(preferred: Boolean): Boolean }`.
2. In `AppearanceKeys.kt`: import `GalleryContentDisplay as AppearanceGalleryContentDisplay`, define `public object GalleryContentDisplay : PerTimeline<AppearanceGalleryContentDisplay>("timeline.gallery_content_display", AppearanceGalleryContentDisplay.Auto, AppearanceGalleryContentDisplay.serializer())`, and add `GalleryContentDisplay` to `all`.
3. In `AppearanceModels.kt`: add `val galleryContentDisplay: GalleryContentDisplay = AppearanceKeys.GalleryContentDisplay.default` to `TimelineAppearance`, and wire it in `toTimelineAppearance(override)` and `withPatch(patch)`.
4. In `SettingsPresenter.kt`: add `public fun updateGalleryContentDisplay(value: GalleryContentDisplay)` to `State` and implement `override fun updateGalleryContentDisplay(value: GalleryContentDisplay) = update(AppearanceKeys.GalleryContentDisplay, value)`.
5. In `HomeTabSettingsPresenter.kt`: add `AppearanceKeys.GalleryContentDisplay` to `hasLayoutAppearanceOverride`; in `buildAppearancePatch`, when `layoutEnabled && existingPatch?.contains(AppearanceKeys.GalleryContentDisplay) == true`, preserve `existingPatch[AppearanceKeys.GalleryContentDisplay]` in `patch`.
6. In `TimelinePresentationAppearancePatchHelper.kt`: include `AppearanceKeys.GalleryContentDisplay` in `layoutOverridesEnabled`, `enableLayoutOverrides`, `disableLayoutOverrides`, and add `public fun setGalleryContentDisplay(patch: AppearancePatch, value: GalleryContentDisplay): AppearancePatch = patch.set(AppearanceKeys.GalleryContentDisplay, value)`.
7. In `PlatformSpec.kt`: add `public val defaultShowGalleryContent: Boolean get() = false`.
8. In `UiTimelineV2.kt`:
   - In `UiTimelineV2.Post`: add `val preferredShowGalleryContent: Boolean = false` immediately after `preferredMediaLayout` (before `@Transient` properties), pass `preferredShowGalleryContent = false` in the secondary constructor, and add `.add(preferredShowGalleryContent)` to both `Post.renderHash` and `Post.renderSummaryHash()`.
   - In `UiTimelineV2.Feed`: add `val preferredShowGalleryContent: Boolean = false` immediately after `pluginId` (before `@Transient` properties), and add `.add(preferredShowGalleryContent)` to `Feed.renderHash`.

- [ ] **Step 4: Run shared JVM & WasmJS verification**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.model.appearance.AppearancePatchTest" --tests "dev.dimension.flare.ui.presenter.home.HomeTabSettingsPresenterTest" --tests "dev.dimension.flare.ui.model.UiTimelineV2GalleryContentTest" :shared:compileKotlinWasmJs`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/
git commit -m "feat(shared): add GalleryContentDisplay appearance preference and UiTimelineV2 default flag"
```

---

### Task 2: Plugin Protocol, Manifest Validation, Wire Mapper, and SDK (`feature/plugin`)

**Files:**
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestV1.kt:45-68`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestValidatorV1.kt:230-255`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginPlatformSpecSourceV1.kt:200-212`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/wire/WireCoreV1.kt:162-202`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/wire/WireTimelineV1.kt:112-130`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginDataSourceV1.kt:1358-1375`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginWireMapperV1.kt:104-120,235-260,1070-1088`
- Modify: `feature/plugin/sdk/skill/flare-plugin/manifest.schema.json`
- Modify: `feature/plugin/sdk/scripts/fixtures/manifest-schema.json`
- Modify: `feature/plugin/sdk/skill/flare-plugin/flare-plugin.d.ts`
- Modify: `feature/plugin/sdk/skill/flare-plugin/references/manifest.md`
- Modify: `feature/plugin/sdk/skill/flare-plugin/references/wire-data.md`
- Modify: `feature/plugin/sdk/skill/flare-plugin/ABI.md`
- Test: `feature/plugin/src/commonTest/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestV1Test.kt`
- Test: `feature/plugin/src/commonTest/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginWireMapperV1Test.kt`
- Test: `feature/plugin/sdk/scripts/schema.test.mjs`

**Interfaces:**
- Consumes: `PlatformSpec.defaultShowGalleryContent`, `UiTimelineV2.Post.preferredShowGalleryContent`, `UiTimelineV2.Feed.preferredShowGalleryContent` from Task 1.
- Produces:
  - `PluginPlatformManifestV1.showGalleryContent: Boolean? = null` (API v2 gated with code `"showGalleryContent.version"`, path `"platform.showGalleryContent"`)
  - `PostV1.showGalleryContent: Boolean? = null` and `FeedV1.showGalleryContent: Boolean? = null`
  - `PluginPlatformSpecV1.defaultShowGalleryContent: Boolean`
  - `PluginWireMapperV1(defaultShowGalleryContent: Boolean = false)` resolving `preferredShowGalleryContent = showGalleryContent ?: defaultShowGalleryContent` for both `PostV1` and `FeedV1`.

- [ ] **Step 1: Write failing Kotlin & JSON Schema tests**

1. In `PluginManifestV1Test.kt`: add `platformShowGalleryContentRequiresApiV2AndAcceptsBoolean`:
   - API v2 manifest JSON with `"showGalleryContent": true` and `"showGalleryContent": false` both decode and pass `validate()`.
   - API v1 manifest with `showGalleryContent = true` and `showGalleryContent = false` both fail `validate()` with code `"showGalleryContent.version"` at path `"platform.showGalleryContent"`.
   - API v1 manifest omitting `showGalleryContent` (`null`) passes `validate()`.
2. In `PluginWireMapperV1Test.kt`: add `mapsPreferredShowGalleryContentWithItemOverrideOverPlatformDefaultAcrossPostsAndFeeds`:
   - Unspecified platform & post/feed → `preferredShowGalleryContent == false`.
   - Platform `defaultShowGalleryContent = true` + unspecified post/feed → `true` on main post, quote, repost, inline parent, reply preview, and feed item.
   - Explicit per-item `showGalleryContent = false` on `defaultShowGalleryContent = true` mapper → `false` for both `PostV1` and `FeedV1`.
   - Explicit per-item `showGalleryContent = true` on `defaultShowGalleryContent = false` mapper → `true` for both `PostV1` and `FeedV1`.
3. In `feature/plugin/sdk/scripts/fixtures/manifest-schema.json`: add fixture cases mirroring `mediaLayout`:
   - API v2 `platform.showGalleryContent: true` (`schemaValid: true`, `hostValid: true`)
   - API v2 `platform.showGalleryContent: false` (`schemaValid: true`, `hostValid: true`)
   - API v2 invalid `platform.showGalleryContent: "show"` (`schemaValid: false`, `hostValid: false`)
   - API v1 `platform.showGalleryContent: true` (`schemaValid: false`, `hostValid: false`)
   - API v1 `platform.showGalleryContent: false` (`schemaValid: false`, `hostValid: false`)

- [ ] **Step 2: Run plugin & schema tests to verify failure**

Run: `./gradlew :feature:plugin:jvmTest --tests "dev.dimension.flare.feature.plugin.manifest.PluginManifestV1Test" --tests "dev.dimension.flare.feature.plugin.adapter.PluginWireMapperV1Test"` and `node --test feature/plugin/sdk/scripts/schema.test.mjs`
Expected: FAIL

- [ ] **Step 3: Implement plugin manifest/wire/mapper changes and update SDK schema & docs**

1. In `PluginManifestV1.kt`: add `val showGalleryContent: Boolean? = null` to `PluginPlatformManifestV1`.
2. In `PluginManifestValidatorV1.kt`: right after `platform.mediaLayout` check, validate `if (platform.showGalleryContent != null) check(apiVersion >= 2, "showGalleryContent.version", "platform.showGalleryContent", "Default gallery content visibility requires Host API v2")`.
3. In `PluginPlatformSpecSourceV1.kt`: override `override val defaultShowGalleryContent: Boolean = platform.showGalleryContent ?: false` on `PluginPlatformSpecV1`.
4. In `WireCoreV1.kt` (`PostV1`) and `WireTimelineV1.kt` (`FeedV1`): add `val showGalleryContent: Boolean? = null`.
5. In `PluginDataSourceV1.kt` & `PluginWireMapperV1.kt`: add `private val defaultShowGalleryContent: Boolean = false` to `PluginWireMapperV1`, pass `plugin.installed.manifest.socialPlatform.showGalleryContent ?: false` from `PluginDataSourceV1`, set `preferredShowGalleryContent = showGalleryContent ?: defaultShowGalleryContent` in `PostV1.toUiPost()`, and set `preferredShowGalleryContent = feed.showGalleryContent ?: defaultShowGalleryContent` in `timelineItem(TimelineItemV1.Feed)`.
6. Update SDK artifacts:
   - `manifest.schema.json`: add `showGalleryContent` (`anyOf: [{ type: "boolean" }, { type: "null" }]`, `default: null`) to `platform.properties` and `"showGalleryContent": { "type": "null" }` to the `apiVersion == 1` schema branch.
   - `flare-plugin.d.ts`: add `showGalleryContent?: boolean;` to `PlatformManifest`, `PostV1`, and `FeedV1`.
   - `references/manifest.md`, `references/wire-data.md`, `ABI.md`: document `platform.showGalleryContent` (API v2) and `PostV1`/`FeedV1.showGalleryContent` precedence (`item > platform > false`).

- [ ] **Step 4: Run full plugin tests and SDK schema tests to verify pass**

Run: `./gradlew :feature:plugin:jvmTest && node --test feature/plugin/sdk/scripts/schema.test.mjs`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature/plugin/
git commit -m "feat(plugin): support platform default and per-item showGalleryContent"
```

---

### Task 3: Compose Gallery Card Rendering (`compose-ui`)

**Files:**
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/GalleryStatusItem.kt:55-285`
- Create: `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/status/GalleryContentDisplayTest.kt`

**Interfaces:**
- Consumes: `GalleryContentDisplay.resolve(preferred:)`, `TimelineAppearance.galleryContentDisplay`, `TimelineAppearance.expandContentWarning`, `UiTimelineV2.Post.preferredShowGalleryContent`, `UiTimelineV2.Feed.preferredShowGalleryContent` from Task 1.
- Produces:
  - Internal pure helper `resolveGalleryPostTextContent(post: UiTimelineV2.Post, appearance: TimelineAppearance): List<UiRichText>` (used by `GalleryPostTile` so CW / bilingual / captionless-CW-fallback logic is single-sourced and clean).
  - Updated `GalleryPostTile` and `GalleryFeedTile` rendering media + optional 2-line text block above `GalleryBottomRow`, while preserving 5-line / title+description fallback for media-less cards.

- [ ] **Step 1: Write failing Compose UI tests**

Create `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/status/GalleryContentDisplayTest.kt` using `createComposeRule()` with a media `UiTimelineV2.Post`, a text-only `UiTimelineV2.Post`, a CW `UiTimelineV2.Post`, a bilingual translated `UiTimelineV2.Post`, and a cover-image + coverless `UiTimelineV2.Feed`:
1. `autoModeShowsPostTextOnlyWhenPreferredAndOverridesWin`:
   - Media post (`preferredShowGalleryContent = false`) under `Auto` → text is NOT rendered; under `Show` → text IS rendered (and clicking the text triggers `post.onClicked`, distinct from media tap).
   - Media post (`preferredShowGalleryContent = true`) under `Auto` → text IS rendered; under `Hide` → text is NOT rendered.
2. `textOnlyPostAndShowMediaFalseKeepTextEvenUnderHide`:
   - Post with `images = persistentListOf()` under `Hide` → text IS rendered.
   - Media post with `showMedia = false` under `Hide` → text IS rendered.
3. `contentWarningGuardsHiddenBodyAndProvidesTitleFallbackWhenBodyEmpty`:
   - Media post with `contentWarning = "CW Warning"`, `content = "Secret Body"`, `expandContentWarning = false`, `Show` → `"CW Warning"` is rendered and `"Secret Body"` does NOT exist.
   - Same post with `expandContentWarning = true` → `"Secret Body"` IS rendered.
   - Media post with `contentWarning = "Pixiv Title"`, `content = ""`, `expandContentWarning = true`, `Show` → `"Pixiv Title"` IS rendered.
4. `bilingualTranslatedMediaPostRendersOriginalAndTranslation`:
   - Translated media post with `showOriginalWithTranslation = true`, `Show` → both original and translated text are rendered.
5. `feedTileWithCoverShowsTitleOrDescriptionFallbackAndCoverlessAlwaysShowsText`:
   - Cover-image `Feed` (`preferredShowGalleryContent = true`, `Auto`) with title `"Video Feed Title"` and description `"Feed Desc"` → `"Video Feed Title"` IS rendered, `"Feed Desc"` does NOT exist.
   - Same cover-image `Feed` under `Hide` → neither title nor description exists.
   - Cover-image `Feed` with blank title and non-blank description `"Fallback Desc"` under `Show` → `"Fallback Desc"` IS rendered.
   - Coverless `Feed` (`media = null`) under `Hide` → both title and description remain rendered.

- [ ] **Step 2: Run Compose test to verify failure**

Run: `./gradlew :compose-ui:jvmTest --tests "dev.dimension.flare.ui.component.status.GalleryContentDisplayTest"`
Expected: FAIL (media posts and cover feeds hide text regardless of `GalleryContentDisplay` / `preferredShowGalleryContent`).

- [ ] **Step 3: Implement `resolveGalleryPostTextContent` and update `GalleryPostTile` / `GalleryFeedTile` in `GalleryStatusItem.kt`**

1. Add `private const val GALLERY_MEDIA_TEXT_MAX_LINES = 2`.
2. Add `internal fun resolveGalleryPostTextContent(post: UiTimelineV2.Post, appearance: TimelineAppearance): List<UiRichText>`:
   - Resolve `bodyTexts` from `post.content` and `cwTexts` from `post.contentWarning` using `post.translationDisplayState == TranslationDisplayState.Translated` and `appearance.aiConfig.showOriginalWithTranslation`, filtering `!it.isEmpty`.
   - Return `cwTexts` when `cwTexts.isNotEmpty() && (!appearance.expandContentWarning || bodyTexts.isEmpty())`, otherwise `bodyTexts`.
3. In `GalleryPostTile`:
   - Compute `val hasMedia = post.images.isNotEmpty() && appearance.showMedia` and `val showText = !hasMedia || appearance.galleryContentDisplay.resolve(post.preferredShowGalleryContent)`.
   - Render the media `TimelineMediaMenuBox` whenever `hasMedia`.
   - When `showText`, resolve `val nonEmptyContent = resolveGalleryPostTextContent(post, appearance)`; if `nonEmptyContent.isNotEmpty()`, render the text `Column` with `maxLines = if (hasMedia) GALLERY_MEDIA_TEXT_MAX_LINES else GALLERY_TEXT_MAX_LINES` and `padding(start = StatusComponentDefaults.horizontalPadding, end = StatusComponentDefaults.horizontalPadding, top = 8.dp, bottom = if (hasMedia) 4.dp else 8.dp)`.
4. In `GalleryFeedTile`:
   - Compute `val hasMedia = media != null && appearance.showMedia`, `val showText = !hasMedia || appearance.galleryContentDisplay.resolve(feed.preferredShowGalleryContent)`, and `val showOriginal = appearance.aiConfig.showOriginalWithTranslation`.
   - Render `MediaItem` whenever `hasMedia`.
   - When `hasMedia && showText`: render `feed.visibleTitle(showOriginal)?.takeIf { it.isNotBlank() }` (SemiBold, `maxLines = GALLERY_FEED_TITLE_MAX_LINES`, ellipsis), or else `feed.visibleDescription(showOriginal)?.takeIf { it.isNotBlank() }` (caption, `maxLines = GALLERY_MEDIA_TEXT_MAX_LINES`, ellipsis), in a `Column` padded `start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp` (omit container entirely if both are blank).
   - When `!hasMedia`: keep existing title (`GALLERY_FEED_TITLE_MAX_LINES`) + description (`GALLERY_FEED_DESC_MAX_LINES`) using `visibleTitle` / `visibleDescription` with `padding(8.dp)`.

- [ ] **Step 4: Run full Compose UI test suite to verify pass**

Run: `./gradlew :compose-ui:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add compose-ui/
git commit -m "feat(compose-ui): render gallery text content under media with CW and Feed support"
```

---

### Task 4: Android & Desktop Settings UI, Per-Timeline Editors, and Localization (`app`, `desktopApp`)

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/AppearanceLayoutScreen.kt:150-175`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/TimelinePresentationEditor.kt:85-100,210-270`
- Modify: `app/src/main/res/values/strings.xml:434-442`
- Modify: `app/src/main/res/values-zh-rCN/strings.xml:340-348`
- Modify: `app/src/main/res/values-zh-rTW/strings.xml`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/SettingsScreen.kt:925-975`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/TimelinePresentationEditor.kt:160-175,235-295`
- Modify: `desktopApp/src/main/composeResources/values/strings.xml:398-406`
- Modify: `desktopApp/src/main/composeResources/values-zh-rCN/strings.xml:330-338`
- Modify: `desktopApp/src/main/composeResources/values-zh-rTW/strings.xml`
- Create: `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/home/GalleryContentDisplaySettingsTest.kt`

**Interfaces:**
- Consumes: `GalleryContentDisplay`, `AppearanceKeys.GalleryContentDisplay`, `TimelineAppearance.galleryContentDisplay` from Task 1.
- Produces: Android & Desktop global layout settings (always visible below `TimelineDisplayMode`) and per-timeline Layout override editors (visible when `timelineDisplayMode == TimelineDisplayMode.Gallery`, included in Layout override enable/clear).

- [ ] **Step 1: Add localization strings and write failing Desktop settings/editor test**

1. Add the 5 string resources to `app/src/main/res/values{,-zh-rCN,-zh-rTW}/strings.xml` and `desktopApp/src/main/composeResources/values{,-zh-rCN,-zh-rTW}/strings.xml`:
   - `settings_appearance_gallery_content_display`
   - `settings_appearance_gallery_content_display_description`
   - `settings_appearance_gallery_content_display_auto`
   - `settings_appearance_gallery_content_display_show`
   - `settings_appearance_gallery_content_display_hide`
   using the exact English, Simplified Chinese, and Traditional Chinese strings from Global Constraints.
2. Create `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/home/GalleryContentDisplaySettingsTest.kt` (following `MediaLayoutSettingsTest.kt`):
   - `galleryContentDisplayIsVisibleOnlyInGalleryModeAndListsAutoShowHideInOrder`: render `TimelinePresentationEditor` with Layout overrides enabled:
     - When `timelineDisplayMode == Plain` or `Card`, assert `"Gallery text content"` does NOT exist.
     - When `timelineDisplayMode == Gallery`, assert `"Gallery text content"` is displayed, click `"Auto"`, and assert popup items appear in vertical order `Auto` < `Show` < `Hide`.
   - `layoutOverridesToggleSetsAndClearsGalleryContentDisplay`: verify enabling Layout overrides writes `AppearanceKeys.GalleryContentDisplay` to the emitted `AppearancePatch`, and disabling clears it.

- [ ] **Step 2: Run Desktop test to verify failure**

Run: `./gradlew :desktopApp:test --tests "dev.dimension.flare.ui.screen.home.GalleryContentDisplaySettingsTest"`
Expected: FAIL (`"Gallery text content"` missing from `TimelinePresentationEditor`).

- [ ] **Step 3: Wire Android & Desktop global layout settings and per-timeline editors**

1. In `app/.../AppearanceLayoutScreen.kt`: change `TimelineDisplayMode`'s `SingleChoiceSettingsItem` shape from `ListItemDefaults.last()` to `ListItemDefaults.item()`, and immediately below add `SingleChoiceSettingsItem` for `AppearanceKeys.GalleryContentDisplay` with options `Auto`, `Show`, `Hide` and `shapes = ListItemDefaults.last()` (always visible).
2. In `app/.../TimelinePresentationEditor.kt`:
   - Include `AppearanceKeys.GalleryContentDisplay` in `layoutOverridesEnabled`, `enable` `.set(...)`, and `disable` `.clearAll(...)`.
   - Below `TimelineDisplayMode` (`shapes = ListItemDefaults.first()`), add `AnimatedVisibility(timelineAppearance.timelineDisplayMode == TimelineDisplayMode.Gallery)` containing `SingleChoiceSettingsItem` (`Auto`, `Show`, `Hide`, `shapes = ListItemDefaults.item()`).
3. In `desktopApp/.../SettingsScreen.kt`: immediately after the `TimelineDisplayMode` `ExpanderItem` (always visible), add `ExpanderItemSeparator()` and an `ExpanderItem` with `MenuFlyoutContainer` + `DropDownButton` for `AppearanceKeys.GalleryContentDisplay` (`Auto`, `Show`, `Hide`).
4. In `desktopApp/.../TimelinePresentationEditor.kt`:
   - Include `AppearanceKeys.GalleryContentDisplay` in `layoutOverridesEnabled`, `enable` `.set(...)`, and `disable` `.clearAll(...)`.
   - Below the `TimelineDisplayMode` `ChoiceItem`, add `AnimatedVisibility(timelineAppearance.timelineDisplayMode == TimelineDisplayMode.Gallery)` containing `Column { ExpanderItemSeparator(); ChoiceItem(...) }` (`Auto`, `Show`, `Hide`).

- [ ] **Step 4: Run Android & Desktop tests and compilation to verify pass**

Run: `./gradlew :desktopApp:test :app:testDebugUnitTest :app:compileDebugKotlin :desktopApp:compileKotlin`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add app/ desktopApp/
git commit -m "feat(android,desktop): add gallery text content setting to layout settings and tab editor"
```

---

### Task 5: Apple Gallery Rendering, Settings UI, Localization, and Tests (`appleApp`)

**Files:**
- Create: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleCore/GalleryContentTextResolver.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelinePagingView.swift:219-395`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/AppearanceSettingsSections.swift:125-145`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/AgentChatView.swift:582-610`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/PostActionLayoutSupport.swift:192-220`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusShareContent.swift:170-234`
- Modify: `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings`
- Modify: `appleApp/ios/UI/FlareTheme.swift:64-95`
- Modify: `appleApp/ios/UI/Screen/GalleryDetailScreen.swift:849-875`
- Modify: `appleApp/ios/UI/Screen/MangaDetailScreen.swift:1129-1155`
- Modify: `appleApp/ios/UI/Screen/PostActionLayoutScreen.swift:227-252`
- Modify: `appleApp/ios/UI/Component/UIKitAppearance.swift:160-200`
- Modify: `appleApp/ios/UI/Component/GalleryTimelinePagingView.swift:840-875,1155-1580`
- Modify: `appleApp/ios/UI/Component/TimelinePresentationEditor.swift:320-360`
- Modify: `appleApp/macos/UI/FlareTheme.swift:48-80`
- Modify: `appleApp/macos/UI/Component/TimelinePagingView.swift:340-587`
- Modify: `appleApp/macos/App/MacSidebarAppearanceOverrideGroups.swift:20-55`
- Modify Swift `TimelineAppearance.doCopy(...)`, `UiTimelineV2.Post(...)`, and `UiTimelineV2.Feed(...)` debug/test fixture call sites:
  - `appleApp/ios/Debug/MediaViewerTestFixture.swift`
  - `appleApp/ios/Debug/PostAppearancePreview.swift`
  - `appleApp/ios/Debug/TimelineTestData.swift`
  - `appleApp/iosControllerTests/StatusPostPresentationTests.swift`
  - `appleApp/iosControllerTests/StatusShareTests.swift`
  - `appleApp/iosControllerTests/StatusActionColorTests.swift`
  - `appleApp/iosControllerTests/TimelineMediaPreviewTests.swift`
  - `appleApp/iosControllerTests/TimelinePluginWidgetTests.swift`
  - `appleApp/iosControllerTests/TimelineRefreshAnimationTests.swift`
  - `appleApp/iosControllerTests/TranslationBarUIViewTests.swift`
  - `appleApp/macosTests/StatusActionAnimationTests.swift`
  - `appleApp/macosTests/TimelineReadingScrollViewTests.swift`
- Create: `appleApp/iosControllerTests/GalleryContentDisplayTests.swift`
- Create: `appleApp/macosTests/MacGalleryContentDisplayTests.swift`

**Interfaces:**
- Consumes: `GalleryContentDisplay`, `TimelineAppearance.galleryContentDisplay`, `SettingsPresenter.State.updateGalleryContentDisplay(value:)`, `TimelinePresentationAppearancePatchHelper.setGalleryContentDisplay(patch:value:)`, `UiTimelineV2.Post.preferredShowGalleryContent`, `UiTimelineV2.Feed.preferredShowGalleryContent` from Task 1 (via rebuilt Apple KMP frameworks).
- Produces: iOS UIKit (`UIGalleryTimelineController`, `GalleryPostTileUIView`, `GalleryFeedTileUIView`), Apple SwiftUI (`TimelineGalleryItemView`), macOS masonry height estimation (`MacTimelineMasonryColumnBuilder`), Apple settings & per-timeline editors, and `Localizable.xcstrings` entries.

- [ ] **Step 1: Rebuild Apple KMP frameworks**

Run: `./gradlew :apple-shared:linkDebugFrameworkMacosArm64 :apple-shared:linkDebugFrameworkIosSimulatorArm64`
Expected: BUILD SUCCESSFUL

- [ ] **Step 2: Update Swift `TimelineAppearance.doCopy`, `UiTimelineV2.Post`, and `UiTimelineV2.Feed` call sites and write failing iOS/macOS tests**

1. Forward `galleryContentDisplay: galleryContentDisplay` (or `base.galleryContentDisplay`) in all 9 production and 4 test `TimelineAppearance.doCopy(...)` calls; pass `preferredShowGalleryContent:` (defaulting fixture helper params to `false`) in all 10 `UiTimelineV2.Post(...)` and 3 `UiTimelineV2.Feed(...)` call sites.
2. Create `appleApp/iosControllerTests/GalleryContentDisplayTests.swift` testing `UIGalleryTimelineController`:
   - `testAutoShowHideUpdatesVisibleTextAndInvalidatesHeightCache`: submit a media `Post` (`preferredShowGalleryContent = false`) with body `"Video Title"`:
     - Under `.auto`: caption is hidden and measured cell height `hHidden` is captured.
     - Update `controller.appearance` to `.show`: assert cell height `hShown > hHidden` and visible text `"Video Title"` appears in the cell.
     - Reconfigure with `preferredShowGalleryContent = true` under `.auto`: assert text is visible; switch to `.hide`: assert text is hidden and height returns to `hHidden`.
   - `testTextOnlyPostAndCoverlessFeedKeepTextUnderHide`: verify media-less post and coverless feed still show text under `.hide`.
   - `testContentWarningGuardsBodyAndFallsBackWhenBodyEmpty`: verify CW post under `.show` with `expandContentWarning = false` renders CW text instead of body, and captionless CW post renders CW text even with `expandContentWarning = true`.
   - `testFeedWithCoverShowsTitleAndFallsBackToDescription`: verify cover `Feed` under `.auto` with `preferredShowGalleryContent = true` renders title, hides under `.hide`, and renders description when title is blank.
3. Create `appleApp/macosTests/MacGalleryContentDisplayTests.swift`:
   - Test `GalleryContentTextResolver` (shared pure helper used by both SwiftUI `TimelineGalleryItemView` and iOS UIKit) across `Auto`/`Show`/`Hide`, CW, bilingual, captionless CW, and `Feed` title/description fallback.
   - Test `MacTimelineMasonryColumnBuilder.galleryEstimatedHeight` (or `makeGalleryColumns` / `TimelineGalleryItemView` rendering) produces a greater estimated height for a media post when `galleryContentDisplay` resolves to showing non-empty text vs hiding it.

- [ ] **Step 3: Run targeted Apple tests to verify failure**

Run:
```bash
cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -only-testing:MacTimelineTests/MacGalleryContentDisplayTests -destination 'platform=macOS'
```
and (picking an available iOS Simulator from `xcrun simctl list devices available` if `iPhone 16` is absent):
```bash
cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:TimelineControllerTests/GalleryContentDisplayTests -destination 'platform=iOS Simulator,name=iPhone 16'
```
Expected: FAIL

- [ ] **Step 4: Implement Apple gallery rendering, height cache/estimation, settings UI, and localization**

1. Create `appleApp/Shared/FlareAppleCore/Sources/FlareAppleCore/GalleryContentTextResolver.swift` defining pure public helpers `resolveGalleryPostTextContent(post:showOriginalWithTranslation:expandContentWarning:) -> [UiRichText]` and `resolveGalleryFeedMediaText(feed:showOriginalWithTranslation:) -> (text: String, isTitle: Bool)?` (reused by both SwiftUI `TimelineGalleryItemView` and iOS UIKit `GalleryPostTileUIView` / `GalleryFeedTileUIView`, plus macOS `MacTimelineMasonryColumnBuilder`).
2. In `appleApp/ios/UI/Component/UIKitAppearance.swift`: add `galleryContentDisplay: GalleryContentDisplay`, `galleryContentDisplayID: String`, and `expandContentWarning: Bool` to `GalleryUIKitAppearance` and its `==` implementation.
3. In `appleApp/ios/UI/Component/GalleryTimelinePagingView.swift`:
   - In `UIGalleryTimelineController.heightCacheKey`: append `appearance.galleryContentDisplayID`, `appearance.expandContentWarning ? "cw-open" : "cw-closed"`, `appearance.postLineSpacing.name`, and `appearance.showOriginalWithTranslation ? "bilingual" : "single"`.
   - In `GalleryPostTileUIView`: store `textStackBottomConstraint`, decouple `hasMedia` and `showText = !hasMedia || appearance.galleryContentDisplay.resolve(preferred: post.preferredShowGalleryContent)`, toggle `bodyText.lineLimit` / `bodyTranslationText.lineLimit` (`hasMedia ? 2 : 5`) and `textStackBottomConstraint.constant` (`hasMedia ? -4 : -8`), and render resolved text from the helper without breaking `gestureRecognizer(_:shouldReceive:)` (media taps stay on `imageView`, text taps fall through to `rootTap`).
   - In `GalleryFeedTileUIView`: decouple `hasMedia` and `showText = !hasMedia || appearance.galleryContentDisplay.resolve(preferred: feed.preferredShowGalleryContent)`, adjust `textStack.directionalLayoutMargins.bottom` (`hasMedia ? 4 : 8`), show `visibleTitle` (max 2 lines) or fallback `visibleDescription` (max 2 lines) when `hasMedia && showText`, and keep existing title + description fallback when `!hasMedia`.
4. In `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelinePagingView.swift` (`TimelineGalleryItemView`): read `@Environment(\.timelineAppearance.galleryContentDisplay)` and `@Environment(\.timelineAppearance.expandContentWarning)`, and apply the exact same `hasMedia` / `showText` / 2-line vs 5-line / CW / Feed title-or-description rules to `postTile` and `feedTile`.
5. In `appleApp/macos/UI/Component/TimelinePagingView.swift`: pass `galleryContentDisplay` and `expandContentWarning` from `MacGalleryTimelineMasonryView` into `MacTimelineMasonryColumnBuilder.makeGalleryColumns` / `galleryEstimatedHeight`, adding estimated 2-line text block height (~40pt) when a media post or cover feed resolves to showing non-empty text.
6. In `AppearanceSettingsSections.swift`, `ios/UI/Component/TimelinePresentationEditor.swift`, and `macos/App/MacSidebarAppearanceOverrideGroups.swift`:
   - Add `Picker` for `GalleryContentDisplay` (`.auto`, `.show`, `.hide` in order) right below `TimelineDisplayMode`: always visible in `AppearanceLayoutSettingsSection`, and gated by `if timelineAppearance.timelineDisplayMode == .gallery` in both per-timeline `LayoutAppearanceOverrideGroup` views.
7. In `Localizable.xcstrings`: add the 5 keys (`appearance_gallery_content_display`, `appearance_gallery_content_display_description`, `appearance_gallery_content_display_auto`, `appearance_gallery_content_display_show`, `appearance_gallery_content_display_hide`) with `en`, `zh-Hans`, and `zh-Hant` values from Global Constraints.

- [ ] **Step 5: Run full Apple macOS & iOS test suites to verify pass**

Run:
```bash
cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -destination 'platform=macOS'
```
and:
```bash
cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:iOSTests -only-testing:TimelineControllerTests -destination 'platform=iOS Simulator,name=iPhone 16'
```
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add appleApp/
git commit -m "feat(apple): support gallery text content display across UIKit, SwiftUI, and settings"
```

---

### Task 6: Web Layout Setting, Search Gallery Support, and i18n (`web`)

**Files:**
- Create: `web/src/lib/components/search/galleryContentUtils.ts`
- Create: `web/scripts/gallery-content-display.test.mjs`
- Modify: `web/src/lib/environment/environmentSettings.svelte.ts:10-28`
- Modify: `web/src/lib/components/UiTimeline/post/postUtils.ts:14-35`
- Modify: `web/src/lib/components/settings/AppearanceSettingsPage.svelte:45-65,135-155`
- Modify: `web/src/lib/components/search/SearchGalleryGrid.svelte:105-120,210-255`
- Modify: `web/messages/*.json` (all locales listed in `web/project.inlang/settings.json` so `i18n-catalog-consistency.test.mjs` stays green: `zh-CN.json` Simplified Chinese, `zh-TW.json` Traditional Chinese, `en.json` / `en-US.json` and remaining locales English)

**Interfaces:**
- Consumes: `@flare/web-presenters` exports `GalleryContentDisplay`, `TimelineAppearance.galleryContentDisplay`, `SettingsPresenter.updateGalleryContentDisplay`, `UiTimelineV2Post.preferredShowGalleryContent` from Task 1 (rebuilt via `pnpm kotlin:build:dev`).
- Produces: Web layout setting dropdown (`Auto / Show / Hide`), pure-TS `shouldShowGalleryContent` and `resolveGalleryPostText` helpers in `galleryContentUtils.ts` (zero `$lib` imports so Node v24 tests import it directly), and `SearchGalleryGrid.svelte` honoring `galleryContentDisplay` + `expandContentWarning` + `preferredShowGalleryContent`.

- [ ] **Step 1: Write failing unit test for Web gallery caption resolution**

Create `web/scripts/gallery-content-display.test.mjs` importing `../src/lib/components/search/galleryContentUtils.ts` and asserting:
- `shouldShowGalleryContent('Auto', false) === false`, `shouldShowGalleryContent('Auto', true) === true`, `shouldShowGalleryContent('Show', false) === true`, `shouldShowGalleryContent('Hide', true) === false`.
- `resolveGalleryPostText(post, expandContentWarning)`:
  - CW post with `expandContentWarning = false` returns CW text (respecting `translationDisplayState === 'Translated'`).
  - CW post with `expandContentWarning = true` and non-empty body returns body text.
  - CW post with `expandContentWarning = true` and empty body (Pixiv title-only case) returns CW text.

- [ ] **Step 2: Run Web utility test to verify failure**

Run: `node --test web/scripts/gallery-content-display.test.mjs`
Expected: FAIL (module not found).

- [ ] **Step 3: Implement Web utility, settings row, search gallery integration, and i18n messages**

1. Create `web/src/lib/components/search/galleryContentUtils.ts` exporting `shouldShowGalleryContent(display: 'Auto' | 'Show' | 'Hide', preferred: boolean): boolean` and `resolveGalleryPostText(post, expandContentWarning)` (no `$lib` alias imports so `node --test` executes it directly).
2. In `web/src/lib/environment/environmentSettings.svelte.ts`: re-export `GalleryContentDisplay`.
3. In `web/src/lib/components/UiTimeline/post/postUtils.ts`: add `galleryContentDisplay: 'Auto'` to `defaultTimelineAppearance`.
4. Add the 5 message keys (`settingsAppearanceGalleryContentDisplay`, `settingsAppearanceGalleryContentDisplayDescription`, `settingsAppearanceGalleryContentDisplayAuto`, `settingsAppearanceGalleryContentDisplayShow`, `settingsAppearanceGalleryContentDisplayHide`) to every locale file in `web/messages/*.json` (`zh-CN.json` Simplified Chinese, `zh-TW.json` Traditional Chinese, `en.json` / `en-US.json` and remaining locales English matching Global Constraints).
5. In `web/src/lib/components/settings/AppearanceSettingsPage.svelte`: add `galleryContentOptions` (`Auto`, `Show`, `Hide`) and render a `SelectRow` right below `TimelineDisplayMode` in `kind === 'layout'` calling `appearanceSettings.updateGalleryContentDisplay(...)`.
6. In `web/src/lib/components/search/SearchGalleryGrid.svelte`: for cards with `cover` (and `appearance.showMedia`), render `.gallery-caption` only when `shouldShowGalleryContent(appearance.galleryContentDisplay, post.preferredShowGalleryContent ?? false)` and `resolveGalleryPostText(post, appearance.expandContentWarning)` is non-empty, keeping `.gallery-text-fallback` untouched for coverless posts.

- [ ] **Step 4: Run Web codegen/catalog tests and full `pnpm check`**

Run: `cd web && pnpm test:codegen && pnpm check`
Expected: PASS (`gallery-content-display.test.mjs`, `i18n-catalog-consistency.test.mjs`, WasmJS rebuild, Paraglide i18n compile, SvelteKit sync, and `svelte-check` all pass with 0 errors).

- [ ] **Step 5: Commit**

```bash
git add web/
git commit -m "feat(web): add gallery text content setting and honor it in search gallery"
```

---

### Final Verification Checklist

Before declaring completion, run the full cross-module verification sweep:
1. `./gradlew :shared:jvmTest :feature:plugin:jvmTest :compose-ui:jvmTest :desktopApp:test :app:testDebugUnitTest :app:compileDebugKotlin :desktopApp:compileKotlin :shared:compileKotlinWasmJs`
2. `node --test feature/plugin/sdk/scripts/schema.test.mjs`
3. `cd web && pnpm test:codegen && pnpm check`
4. `./gradlew :apple-shared:linkDebugFrameworkMacosArm64 :apple-shared:linkDebugFrameworkIosSimulatorArm64`
5. `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -destination 'platform=macOS'`
6. `cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:iOSTests -only-testing:TimelineControllerTests -destination 'platform=iOS Simulator,name=iPhone 16'`
