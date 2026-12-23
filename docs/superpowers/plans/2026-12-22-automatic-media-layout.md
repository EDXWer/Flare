# Automatic Media Layout Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add `TimelineMediaLayout.Auto` as the new default media layout so mixed timelines render each post using its own `UiTimelineV2.Post.preferredMediaLayout` (`Grid` or `Carousel`), while explicit `Grid` / `Carousel` settings override per-post preferences and static share screenshots always force `Grid`.

**Architecture:** Introduce a concrete two-value enum `PostMediaLayout` (`Grid`, `Carousel`) stored on `UiTimelineV2.Post.preferredMediaLayout` and declared on `PlatformSpec.defaultMediaLayout` (`X` and `Pixiv` default to `Carousel`; all other 6 built-in platforms default to `Grid`). Plugins can declare a platform-level `mediaLayout` in API v2 manifests and override per post via `PostV1.preferredMediaLayout`, while `CACHE_DATABASE_VERSION` bumps from `59` to `60` to destructively clear pre-existing cached posts. All four native UI clients resolve layout purely via `TimelineMediaLayout.resolve(preferred:)` without adding new environment providers or changing `TimelineAppearance` fields.

**Tech Stack:** Kotlin Multiplatform (`shared`, `social/*`, `feature/plugin`, `compose-ui`), Room 3 SQLite cache (`CacheDatabase`), kotlinx.serialization ProtoBuf & JSON, Jetpack/Multiplatform Compose (Android & Desktop), SwiftUI & UIKit (iOS & macOS via KMP `KotlinSharedUI`), Node.js (`ajv`) plugin JSON Schema tests.

**Spec:** [docs/superpowers/specs/2026-12-22-automatic-media-layout-design.md](../specs/2026-12-22-automatic-media-layout-design.md)

## Global Constraints

- `TimelineMediaLayout` MUST keep declaration order `Grid` (0), `Carousel` (1), `Auto` (2) so existing persisted `AppearanceBag` ProtoBuf ordinals (`0` = `Grid`, `1` = `Carousel`) remain binary-compatible.
- `AppearanceKeys.MediaLayout` default MUST change from `Grid` to `Auto`.
- `PostMediaLayout` (`Grid`, `Carousel`) MUST be used for `UiTimelineV2.Post.preferredMediaLayout`, `PlatformSpec.defaultMediaLayout`, and iOS `StatusUIKitMedia` so `Auto` cannot reach underlying post/media types.
- Built-in platform defaults: `Carousel` for `X` (`xQt`) and `Pixiv`; `Grid` for `VVo`, `Bluesky`, `Mastodon`, `Misskey`, `Nostr`, `FANBOX`.
- Plugin precedence: `PostV1.preferredMediaLayout` > `PluginPlatformManifestV1.mediaLayout` (API v2 gated) > `PostMediaLayout.Grid`.
- `CACHE_DATABASE_VERSION` bumps from `59` to `60` with destructive rebuild (`MIGRATION_57_59` removed).
- `UiTimelineV2.Post.renderHash` and `UiTimelineV2.Post.renderSummaryHash()` MUST include `preferredMediaLayout`.
- Interactive post detail screens and gallery/manga detail comment lists keep `allowsMediaCarousel = true` (follow resolved layout under `Auto`); static share screenshot cards (`StatusShareContent.kt` / `StatusShareContent.swift`) MUST force `mediaLayout = Grid`.
- All 6 settings & per-timeline presentation editors list options in order `Auto` / `Grid` / `Carousel` and show `LimitMediaGridToNine` whenever `mediaLayout.allowsGrid` (`Auto` and `Grid`).
- Localization copy for the new Auto option: `en` = `"Auto"`, `zh-rCN`/`zh-Hans` = `"自动"`, `zh-rTW`/`zh-Hant` = `"自動"`; existing `media_layout_description` stays unchanged.
- Web UI (`web/`) is out of scope; only `shared` WasmJS compilation must remain green.

## Review Focus

1. **Pre-upgrade persisted ProtoBuf appearance settings (`Grid` ordinal `0`, `Carousel` ordinal `1`)** — decoding legacy hex payloads must preserve explicit `Grid` and `Carousel` rather than shifting them to `Auto`/`Grid`, while an empty bag resolves to `Auto` (pinned in Task 1 `AppearancePatchTest`).
2. **Mixed nested posts under `Auto` (outer `Grid` quoting `Carousel`, and outer `Carousel` quoting `Grid`)** — outer and quoted posts must resolve independently from their own `preferredMediaLayout`, and side-avatar clearance must activate only when the outer post resolves to `Carousel` (pinned in Task 4 `AutoMediaLayoutTest` and Task 6 `StatusPostPresentationTests`).
3. **Static share screenshot of a multi-image `Carousel`-preferred post under default `Auto`** — share card export must force `Grid` on both Compose and Apple so media items are never clipped horizontally (pinned in Task 4 `AutoMediaLayoutTest` and Task 6 `StatusShareTests` / `StatusActionAnimationTests`).
4. **Plugin per-post `preferredMediaLayout` overriding manifest `platform.mediaLayout` (including explicit `"grid"` on a `"carousel"` platform) across all nested post slots** — main post, quote, repost, inline parent, and reply preview must each resolve `post ?: platform ?: Grid` (pinned in Task 3 `PluginWireMapperV1Test`).
5. **Reconfiguring an existing iOS UIKit `StatusUIKitView` for the same `statusKey` when `preferredMediaLayout` flips under `Auto`** — `renderHash` / `renderSummaryHash` must change so `ConfigureSignature` invalidates and switches between grid and carousel without stale frames (pinned in Task 1 `UiTimelineV2PostMediaLayoutTest` and Task 6 `StatusPostPresentationTests`).

---

### Task 1: Shared Models, Resolution, `UiTimelineV2.Post`, and Cache DB v60 Upgrade

**Files:**
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/model/AppearanceSettings.kt:96-100`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/model/appearance/AppearanceKeys.kt:76-80`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/model/PlatformSpec.kt:28-40`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/ui/model/UiTimelineV2.kt:371-540,715-745`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/cache/CacaheDatabase.kt:14-16,79-87`
- Modify: `shared/src/commonMain/kotlin/dev/dimension/flare/data/database/ProvideDatabase.kt:34-41`
- Test: `shared/src/commonTest/kotlin/dev/dimension/flare/data/model/appearance/AppearancePatchTest.kt`
- Create: `shared/src/commonTest/kotlin/dev/dimension/flare/ui/model/UiTimelineV2PostMediaLayoutTest.kt`
- Test: `shared/src/jvmTest/kotlin/dev/dimension/flare/data/database/cache/CacheDatabaseDestructiveMigrationTest.kt`

**Interfaces:**
- Consumes: existing `AppearanceBag` / `AppearancePatch` / `ProtoBuf` serialization and Room 3 `CacheDatabase`.
- Produces:
  - `public enum class PostMediaLayout { Grid, Carousel }` (`@Serializable`, in `dev.dimension.flare.data.model`)
  - `public enum class TimelineMediaLayout { Grid, Carousel, Auto }` with `public val allowsGrid: Boolean` and `public fun resolve(preferred: PostMediaLayout): PostMediaLayout`
  - `AppearanceKeys.MediaLayout.default == TimelineMediaLayout.Auto`
  - `PlatformSpec.defaultMediaLayout: PostMediaLayout` (default `PostMediaLayout.Grid`)
  - `UiTimelineV2.Post.preferredMediaLayout: PostMediaLayout = PostMediaLayout.Grid` (serialized right after `communityNote`, included in `renderHash` and `renderSummaryHash()`)
  - `CACHE_DATABASE_VERSION = 60`

- [ ] **Step 1: Write failing tests for `TimelineMediaLayout`, ProtoBuf ordinal compatibility, `Post.renderHash`, and Cache DB v60 rebuild**

In `AppearancePatchTest.kt`:
- Update `emptyPatchSynthesizesDefaultAppearanceSettings` to assert `assertEquals(TimelineMediaLayout.Auto, TimelineAppearance.Default.mediaLayout)`.
- Add `mediaLayoutResolutionAndAllowsGridCoverAllCombinations` asserting:
  - `TimelineMediaLayout.Auto.resolve(PostMediaLayout.Grid) == PostMediaLayout.Grid`
  - `TimelineMediaLayout.Auto.resolve(PostMediaLayout.Carousel) == PostMediaLayout.Carousel`
  - `TimelineMediaLayout.Grid.resolve(PostMediaLayout.Carousel) == PostMediaLayout.Grid`
  - `TimelineMediaLayout.Carousel.resolve(PostMediaLayout.Grid) == PostMediaLayout.Carousel`
  - `TimelineMediaLayout.Auto.allowsGrid == true`, `TimelineMediaLayout.Grid.allowsGrid == true`, `TimelineMediaLayout.Carousel.allowsGrid == false`
- Add `legacyMediaLayoutProtoBufOrdinalsRemainCompatible` encoding legacy ordinal hex (`Grid` = ordinal 0, `Carousel` = ordinal 1) in `AppearanceBag(entries = mapOf(AppearanceKeys.MediaLayout.id to hex))` and asserting `toPatch().toTimelineAppearance().mediaLayout` decodes back to `Grid` and `Carousel` respectively, while `Auto` round-trips cleanly via `set(AppearanceKeys.MediaLayout, TimelineMediaLayout.Auto).toBag().toPatch()`.

Create `shared/src/commonTest/kotlin/dev/dimension/flare/ui/model/UiTimelineV2PostMediaLayoutTest.kt`:
- Add `preferredMediaLayoutDefaultsToGridAndInvalidatesRenderHashes`: construct a sample `UiTimelineV2.Post` (default `preferredMediaLayout == PostMediaLayout.Grid`), copy with `PostMediaLayout.Carousel`, assert `gridPost.renderHash != carouselPost.renderHash`, and wrap both as quotes in `UiTimelineV2.TimelinePostItem(..., presentation = PostPresentation(quotes = persistentListOf(...)))` asserting the outer `TimelinePostItem.renderHash` also differs (verifying `renderSummaryHash()`).

In `CacheDatabaseDestructiveMigrationTest.kt`:
- Update the v57 test and `olderAndNewerCacheVersionsAreRebuiltWithoutMigration` so versions `57`, `58`, and `59` (plus earlier versions) are all verified to destructively rebuild to `CACHE_DATABASE_VERSION` (`60`) with `statusDao().count().first() == 0L`.

- [ ] **Step 2: Run shared tests to verify failure**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.model.appearance.AppearancePatchTest" --tests "dev.dimension.flare.ui.model.UiTimelineV2PostMediaLayoutTest" --tests "dev.dimension.flare.data.database.cache.CacheDatabaseDestructiveMigrationTest"`
Expected: FAIL (compile error: unresolved `PostMediaLayout`, `TimelineMediaLayout.Auto`, `resolve`, `preferredMediaLayout`).

- [ ] **Step 3: Implement shared models, `PlatformSpec.defaultMediaLayout`, `UiTimelineV2.Post`, and `CacheDatabase` v60**

1. In `AppearanceSettings.kt`: add `@Serializable public enum class PostMediaLayout { Grid, Carousel }`; append `Auto` after `Carousel` in `TimelineMediaLayout`; add `public val allowsGrid: Boolean get() = this != Carousel` and `public fun resolve(preferred: PostMediaLayout): PostMediaLayout`.
2. In `AppearanceKeys.kt`: change `AppearanceKeys.MediaLayout` default from `AppearanceTimelineMediaLayout.Grid` to `AppearanceTimelineMediaLayout.Auto`.
3. In `PlatformSpec.kt`: add `public val defaultMediaLayout: PostMediaLayout get() = PostMediaLayout.Grid`.
4. In `UiTimelineV2.kt`: add `val preferredMediaLayout: PostMediaLayout = PostMediaLayout.Grid` to `UiTimelineV2.Post` right after `communityNote` (before `@Transient` properties); pass `preferredMediaLayout = PostMediaLayout.Grid` in the compatibility secondary constructor; add `.add(preferredMediaLayout)` to both `Post.renderHash` and `Post.renderSummaryHash()`.
5. In `CacaheDatabase.kt` & `ProvideDatabase.kt`: bump `CACHE_DATABASE_VERSION` to `60`, remove `CacheDatabase.MIGRATION_57_59` and its `.addMigrations(...)` call.

- [ ] **Step 4: Run shared JVM & WasmJS tests to verify pass**

Run: `./gradlew :shared:jvmTest --tests "dev.dimension.flare.data.model.appearance.AppearancePatchTest" --tests "dev.dimension.flare.ui.model.UiTimelineV2PostMediaLayoutTest" --tests "dev.dimension.flare.data.database.cache.CacheDatabaseDestructiveMigrationTest" :shared:compileKotlinWasmJs`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add shared/
git commit -m "feat(shared): add auto media layout, PostMediaLayout, and cache db v60"
```

---

### Task 2: Built-In Platform Defaults & Mappers (`social/xqt`, `social/pixiv`)

**Files:**
- Modify: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/data/platform/XqtPlatformSpec.kt:33-45`
- Modify: `social/xqt/src/commonMain/kotlin/dev/dimension/flare/ui/model/mapper/XQT.kt:739-840`
- Modify: `social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/platform/PixivPlatformSpec.kt:32-45`
- Modify: `social/pixiv/src/commonMain/kotlin/dev/dimension/flare/data/datasource/pixiv/PixivMapper.kt:48-152`
- Test: `social/xqt/src/commonTest/kotlin/dev/dimension/flare/data/platform/XqtPlatformSpecTest.kt`
- Test: `social/xqt/src/commonTest/kotlin/dev/dimension/flare/ui/model/mapper/XQTTest.kt`
- Test: `social/pixiv/src/commonTest/kotlin/dev/dimension/flare/data/platform/PixivPlatformSpecTest.kt`
- Test: `social/pixiv/src/commonTest/kotlin/dev/dimension/flare/data/datasource/pixiv/PixivMapperTest.kt`

**Interfaces:**
- Consumes: `PostMediaLayout`, `PlatformSpec.defaultMediaLayout`, `UiTimelineV2.Post.preferredMediaLayout` from Task 1.
- Produces:
  - `XqtPlatformSpec.defaultMediaLayout == PostMediaLayout.Carousel` and X mapped posts carry `preferredMediaLayout = PostMediaLayout.Carousel`
  - `PixivPlatformSpec.defaultMediaLayout == PostMediaLayout.Carousel` and Pixiv illust/comment mapped posts carry `preferredMediaLayout = PostMediaLayout.Carousel`

- [ ] **Step 1: Write failing tests for X and Pixiv specs and mappers**

- In `XqtPlatformSpecTest.kt`: add `defaultMediaLayoutIsCarousel` asserting `assertEquals(PostMediaLayout.Carousel, XqtPlatformSpec.defaultMediaLayout)`.
- In `XQTTest.kt`: add `mappedTweetSetsCarouselPreferredMediaLayout` verifying a mapped tweet `UiTimelineV2.Post` has `preferredMediaLayout == PostMediaLayout.Carousel`.
- In `PixivPlatformSpecTest.kt`: add `defaultMediaLayoutIsCarousel` asserting `assertEquals(PostMediaLayout.Carousel, PixivPlatformSpec.defaultMediaLayout)`.
- In `PixivMapperTest.kt`: add `mappedIllustAndCommentSetCarouselPreferredMediaLayout` asserting both `pixivIllust(...).toUiTimeline(...)` and `PixivComment(...).toUiTimeline(...)` have `preferredMediaLayout == PostMediaLayout.Carousel`.

- [ ] **Step 2: Run X and Pixiv tests to verify failure**

Run: `./gradlew :social:xqt:jvmTest --tests "dev.dimension.flare.data.platform.XqtPlatformSpecTest" --tests "dev.dimension.flare.ui.model.mapper.XQTTest" :social:pixiv:jvmTest --tests "dev.dimension.flare.data.platform.PixivPlatformSpecTest" --tests "dev.dimension.flare.data.datasource.pixiv.PixivMapperTest"`
Expected: FAIL (`defaultMediaLayout` and `preferredMediaLayout` return `PostMediaLayout.Grid`).

- [ ] **Step 3: Implement `defaultMediaLayout` overrides and mapper wiring**

1. In `XqtPlatformSpec.kt`: add `override val defaultMediaLayout: PostMediaLayout = PostMediaLayout.Carousel`.
2. In `XQT.kt`: pass `preferredMediaLayout = XqtPlatformSpec.defaultMediaLayout` in the `UiTimelineV2.Post(...)` builder at line 739.
3. In `PixivPlatformSpec.kt`: add `override val defaultMediaLayout: PostMediaLayout = PostMediaLayout.Carousel`.
4. In `PixivMapper.kt`: pass `preferredMediaLayout = PixivPlatformSpec.defaultMediaLayout` in both `PixivIllust.toUiTimeline` (line 50) and `PixivComment.toUiTimeline` (line 125).

- [ ] **Step 4: Run X and Pixiv test suites to verify pass**

Run: `./gradlew :social:xqt:jvmTest :social:pixiv:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add social/xqt/ social/pixiv/
git commit -m "feat(social): set carousel preferred media layout for X and Pixiv"
```

---

### Task 3: Plugin Protocol, Manifest Validation, Wire Mapper, and SDK (`feature/plugin`)

**Files:**
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/wire/WireCoreV1.kt:122-183`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestV1.kt:43-63`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/manifest/PluginManifestValidatorV1.kt:225-245`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginPlatformSpecSourceV1.kt:198-210`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginDataSourceV1.kt:1100-1115`
- Modify: `feature/plugin/src/commonMain/kotlin/dev/dimension/flare/feature/plugin/adapter/PluginWireMapperV1.kt:102-115,997-1085`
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
- Consumes: `PostMediaLayout`, `PlatformSpec.defaultMediaLayout`, `UiTimelineV2.Post.preferredMediaLayout` from Task 1.
- Produces:
  - `@Serializable public enum class MediaLayoutV1 { @SerialName("grid") Grid, @SerialName("carousel") Carousel }`
  - `PluginPlatformManifestV1.mediaLayout: MediaLayoutV1? = null` (API v2 gated with validation error code `"mediaLayout.version"`, path `"platform.mediaLayout"`)
  - `PostV1.preferredMediaLayout: MediaLayoutV1? = null`
  - `PluginPlatformSpecV1.defaultMediaLayout: PostMediaLayout`
  - `PluginWireMapperV1(defaultMediaLayout: PostMediaLayout = PostMediaLayout.Grid)` resolving `preferredMediaLayout = preferredMediaLayout?.toHost() ?: defaultMediaLayout`

- [ ] **Step 1: Write failing Kotlin & JSON Schema tests**

- In `PluginManifestV1Test.kt`: add `platformMediaLayoutRequiresApiV2AndAcceptsGridOrCarousel` verifying:
  - API v2 manifest with `platform.mediaLayout = MediaLayoutV1.Carousel` and `MediaLayoutV1.Grid` both validate cleanly and decode from JSON `"carousel"` / `"grid"`.
  - API v1 manifest with `platform.mediaLayout = MediaLayoutV1.Carousel` fails validation with code `"mediaLayout.version"` at path `"platform.mediaLayout"`.
- In `PluginWireMapperV1Test.kt`: add `mapsPreferredMediaLayoutWithPostOverrideOverPlatformDefaultAcrossNestedPosts` verifying:
  - Unspecified platform & post -> `PostMediaLayout.Grid`.
  - Platform default `Carousel` + unspecified post -> `PostMediaLayout.Carousel` across main post, quote, repost, inline parent, and reply preview.
  - Platform default `Carousel` + post `preferredMediaLayout = MediaLayoutV1.Grid` -> `PostMediaLayout.Grid` (post overrides platform); platform default `Grid` + post `MediaLayoutV1.Carousel` -> `PostMediaLayout.Carousel`.
- In `feature/plugin/sdk/scripts/fixtures/manifest-schema.json`: add test cases for API v2 `platform.mediaLayout: "carousel"` (`schemaValid: true`), API v2 `platform.mediaLayout: "grid"` (`schemaValid: true`), API v2 invalid enum value `"auto"` (`schemaValid: false`), and API v1 `platform.mediaLayout: "carousel"` (`schemaValid: false`).

- [ ] **Step 2: Run plugin & schema tests to verify failure**

Run: `./gradlew :feature:plugin:jvmTest --tests "dev.dimension.flare.feature.plugin.manifest.PluginManifestV1Test" --tests "dev.dimension.flare.feature.plugin.adapter.PluginWireMapperV1Test"` and `node --test feature/plugin/sdk/scripts/schema.test.mjs`
Expected: FAIL

- [ ] **Step 3: Implement plugin wire/manifest/adapter changes and update SDK schema & docs**

1. In `WireCoreV1.kt`: add `MediaLayoutV1` (`@SerialName("grid") Grid`, `@SerialName("carousel") Carousel`), `internal fun MediaLayoutV1.toHost(): PostMediaLayout`, and `val preferredMediaLayout: MediaLayoutV1? = null` on `PostV1`.
2. In `PluginManifestV1.kt`: add `val mediaLayout: MediaLayoutV1? = null` to `PluginPlatformManifestV1`.
3. In `PluginManifestValidatorV1.kt`: when `platform.mediaLayout != null`, validate `apiVersion >= 2` with code `"mediaLayout.version"` and path `"platform.mediaLayout"`.
4. In `PluginPlatformSpecSourceV1.kt`: override `override val defaultMediaLayout: PostMediaLayout = platform.mediaLayout?.toHost() ?: PostMediaLayout.Grid` on `PluginPlatformSpecV1`.
5. In `PluginDataSourceV1.kt` & `PluginWireMapperV1.kt`: add `private val defaultMediaLayout: PostMediaLayout = PostMediaLayout.Grid` to `PluginWireMapperV1`, pass `plugin.installed.manifest.socialPlatform.mediaLayout?.toHost() ?: PostMediaLayout.Grid` from `PluginDataSourceV1`, and set `preferredMediaLayout = preferredMediaLayout?.toHost() ?: defaultMediaLayout` in `PostV1.toUiPost()`.
6. Update `manifest.schema.json` (`platform.properties.mediaLayout` with `enum: ["grid", "carousel"]` and `apiVersion == 1` branch `"mediaLayout": { "type": "null" }`), `flare-plugin.d.ts` (`PlatformManifest.mediaLayout?: "grid" | "carousel"`, `Post.preferredMediaLayout?: "grid" | "carousel"`), and SDK docs (`manifest.md`, `wire-data.md`, `ABI.md`).

- [ ] **Step 4: Run full plugin tests and SDK schema test to verify pass**

Run: `./gradlew :feature:plugin:jvmTest && node --test feature/plugin/sdk/scripts/schema.test.mjs`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add feature/plugin/
git commit -m "feat(plugin): support platform default and per-post preferred media layout"
```

---

### Task 4: Compose Rendering Resolution & Static Share Card Grid Override (`compose-ui`)

**Files:**
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/CommonStatusComponent.kt:291-298`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/StatusMediaComponent.kt:158-162`
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/status/StatusShareContent.kt:50-58`
- Create: `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/status/AutoMediaLayoutTest.kt`

**Interfaces:**
- Consumes: `PostMediaLayout`, `TimelineMediaLayout.resolve(preferred:)`, `UiTimelineV2.Post.preferredMediaLayout` from Task 1.
- Produces: Compose status/media rendering honors `Auto` per post (including mixed outer + quoted posts) and `StatusShareContent` always forces `TimelineMediaLayout.Grid`.

- [ ] **Step 1: Write failing Compose UI tests**

Create `compose-ui/src/jvmTest/kotlin/dev/dimension/flare/ui/component/status/AutoMediaLayoutTest.kt` using `createComposeRule()` (following `StatusHeaderSpacingTest.kt` pattern with a local image fixture and 2-image posts):
1. `autoLayoutUsesCarouselAndClearsSideAvatarWhenPostPrefersCarousel`: render `CommonStatusComponent(post.copy(preferredMediaLayout = PostMediaLayout.Carousel), allowMediaCarousel = true)` under `TimelineAppearance(fullWidthPost = false, mediaLayout = TimelineMediaLayout.Auto)` and assert carousel renders (media starts below side avatar and uses carousel width/bounds).
2. `autoLayoutUsesGridWhenPostPrefersGridAndExplicitOverridesWin`: verify under `Auto` a `PostMediaLayout.Grid` post renders grid (not carousel), under `Grid` a `PostMediaLayout.Carousel` post renders grid, and under `Carousel` a `PostMediaLayout.Grid` post renders carousel.
3. `mixedOuterGridAndQuotedCarouselResolveIndependently`: render a `Grid`-preferred outer post with 2 images quoting a `Carousel`-preferred post with 2 images under `Auto` (`allowMediaCarousel = true`); assert outer post does not apply side-avatar carousel offset while the quoted post renders in carousel mode (horizontal bounds extend to quote card edge).
4. `statusShareContentForcesGridEvenUnderAutoAndCarouselPreference`: render `StatusShareContent(status = carouselPost, ...)` under `TimelineAppearance(mediaLayout = TimelineMediaLayout.Auto)` and assert the media renders as Grid rather than Carousel.

- [ ] **Step 2: Run Compose test to verify failure**

Run: `./gradlew :compose-ui:jvmTest --tests "dev.dimension.flare.ui.component.status.AutoMediaLayoutTest"`
Expected: FAIL (`CommonStatusComponent`, `StatusMediaComponent`, and `StatusShareContent` do not resolve `Auto` or override share layout).

- [ ] **Step 3: Update Compose rendering and share override**

1. In `CommonStatusComponent.kt` (line 296): replace `appearanceSettings.mediaLayout == TimelineMediaLayout.Carousel` with `appearanceSettings.mediaLayout.resolve(item.preferredMediaLayout) == PostMediaLayout.Carousel`.
2. In `StatusMediaComponent.kt` (line 160): replace `appearanceSettings.mediaLayout == TimelineMediaLayout.Carousel` with `appearanceSettings.mediaLayout.resolve(post.preferredMediaLayout) == PostMediaLayout.Carousel`.
3. In `StatusShareContent.kt` (lines 51-57): add `mediaLayout = TimelineMediaLayout.Grid` to `shareAppearance`.

- [ ] **Step 4: Run Compose test suite to verify pass**

Run: `./gradlew :compose-ui:jvmTest`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add compose-ui/
git commit -m "feat(compose-ui): resolve auto media layout per post and force grid in share cards"
```

---

### Task 5: Android & Desktop Settings UI, Per-Timeline Editors, and Localization (`app`, `desktopApp`)

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/AppearanceMediaScreen.kt:200-220`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/settings/TimelinePresentationEditor.kt:538-560`
- Modify: `app/src/main/res/values/strings.xml:397-401`
- Modify: `app/src/main/res/values-zh-rCN/strings.xml:313-317`
- Modify: `app/src/main/res/values-zh-rTW/strings.xml:267-271`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/settings/SettingsScreen.kt:1232-1270`
- Modify: `desktopApp/src/main/kotlin/dev/dimension/flare/ui/screen/home/TimelinePresentationEditor.kt:555-576`
- Modify: `desktopApp/src/main/composeResources/values/strings.xml:382-386`
- Modify: `desktopApp/src/main/composeResources/values-zh-rCN/strings.xml:314-318`
- Modify: `desktopApp/src/main/composeResources/values-zh-rTW/strings.xml:254-258`
- Create: `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/home/MediaLayoutSettingsTest.kt`

**Interfaces:**
- Consumes: `TimelineMediaLayout.Auto`, `TimelineMediaLayout.allowsGrid` from Task 1.
- Produces: Android & Desktop global settings and per-timeline editors expose `Auto / Grid / Carousel` in that order and keep `LimitMediaGridToNine` visible when `mediaLayout.allowsGrid`.

- [ ] **Step 1: Add localization strings and write failing Desktop settings/editor UI test**

1. Add `settings_appearance_media_layout_auto` to Android & Desktop string resources:
   - `values/strings.xml`: `Auto`
   - `values-zh-rCN/strings.xml`: `自动`
   - `values-zh-rTW/strings.xml`: `自動`
2. Create `desktopApp/src/test/kotlin/dev/dimension/flare/ui/screen/home/MediaLayoutSettingsTest.kt` rendering `TimelinePresentationEditor(...)` with media overrides enabled (`AppearancePatch.EMPTY.set(AppearanceKeys.MediaLayout, ...)` and `timelineAppearance` set to `Auto`, `Grid`, and `Carousel` in turn):
   - Asserts `Auto` is selected/displayed when `mediaLayout == TimelineMediaLayout.Auto` and that opening the media layout menu lists `Auto`, `Grid`, `Carousel` in order.
   - Asserts the `LimitMediaGridToNine` toggle is visible for both `Auto` and `Grid`, and hidden for `Carousel`.

- [ ] **Step 2: Run Desktop test to verify failure**

Run: `./gradlew :desktopApp:test --tests "dev.dimension.flare.ui.screen.home.MediaLayoutSettingsTest"`
Expected: FAIL (`Auto` missing from option map and `LimitMediaGridToNine` hidden under `Auto`).

- [ ] **Step 3: Update Android and Desktop settings screens and timeline presentation editors**

In all 4 files (`app/.../AppearanceMediaScreen.kt`, `app/.../TimelinePresentationEditor.kt`, `desktopApp/.../SettingsScreen.kt`, `desktopApp/.../TimelinePresentationEditor.kt`):
- Order the `persistentMapOf` choices as:
  1. `TimelineMediaLayout.Auto` -> `settings_appearance_media_layout_auto`
  2. `TimelineMediaLayout.Grid` -> `settings_appearance_media_layout_grid`
  3. `TimelineMediaLayout.Carousel` -> `settings_appearance_media_layout_carousel`
- Change the `LimitMediaGridToNine` visibility condition from `mediaLayout == TimelineMediaLayout.Grid` to `mediaLayout.allowsGrid` (keeping `timelineAppearance.showMedia &&` where already present).

- [ ] **Step 4: Run Android and Desktop unit tests & compilation to verify pass**

Run: `./gradlew :desktopApp:test :app:testDebugUnitTest :app:compileDebugKotlin :desktopApp:compileKotlin`
Expected: PASS

- [ ] **Step 5: Commit**

```bash
git add app/ desktopApp/
git commit -m "feat(android,desktop): add Auto media layout option and keep 9-grid toggle visible"
```

---

### Task 6: Apple Rendering, Settings UI, Localization, and Tests (`appleApp`)

**Files:**
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusView.swift:170-178`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaView.swift:147-149`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusShareContent.swift:202-232`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/AppearanceSettingsSections.swift:553-576`
- Modify: `appleApp/Shared/FlareAppleResource/Resources/Localizable.xcstrings`
- Modify: `appleApp/ios/UI/Component/Status/StatusUIKitView.swift:1070-1080`
- Modify: `appleApp/ios/UI/Component/Status/StatusUIKitMedia.swift:456-495,623-665,1110-1114,1492-1540,1610-1655`
- Modify: `appleApp/ios/UI/Component/TimelinePresentationEditor.swift:552-578`
- Modify: `appleApp/macos/App/MacSidebarAppearanceOverrideGroups.swift:244-271`
- Modify Swift `UiTimelineV2.Post(...)` test/debug fixture call sites (pass `preferredMediaLayout: .grid` or expose helper parameter):
  - `appleApp/ios/Debug/TimelineTestData.swift`
  - `appleApp/ios/Debug/MediaViewerTestFixture.swift`
  - `appleApp/ios/Debug/PostAppearancePreview.swift`
  - `appleApp/iosControllerTests/StatusPostPresentationTests.swift`
  - `appleApp/iosControllerTests/StatusShareTests.swift`
  - `appleApp/iosControllerTests/TimelineMediaPreviewTests.swift` (also update `func configure(_ layout: PostMediaLayout, ...)`)
  - `appleApp/iosControllerTests/TimelinePluginWidgetTests.swift`
  - `appleApp/iosControllerTests/TimelineRefreshAnimationTests.swift`
  - `appleApp/iosControllerTests/TranslationBarUIViewTests.swift`
  - `appleApp/macosTests/StatusActionAnimationTests.swift`

**Interfaces:**
- Consumes: `PostMediaLayout`, `TimelineMediaLayout.resolve(preferred:)`, `TimelineMediaLayout.allowsGrid`, `UiTimelineV2.Post.preferredMediaLayout` from Task 1 (rebuilt via KMP Apple frameworks).
- Produces: iOS (UIKit + SwiftUI) and macOS (SwiftUI) fully support `Auto` media layout, concrete `PostMediaLayout` in `StatusUIKitMedia`, `Grid`-forced `StatusShareContent`, and updated settings pickers + `Localizable.xcstrings`.

- [ ] **Step 1: Rebuild Apple KMP frameworks so Swift sees the new Kotlin APIs**

Run: `./gradlew :apple-shared:linkDebugFrameworkMacosArm64 :apple-shared:linkDebugFrameworkIosSimulatorArm64`
Expected: BUILD SUCCESSFUL

- [ ] **Step 2: Update Swift `UiTimelineV2.Post` fixture call sites and write failing iOS/macOS tests**

1. Update the 10 Swift debug/test files calling `UiTimelineV2.Post(...)` to pass `preferredMediaLayout:` (defaulting helper parameters to `.grid` so tests can pass `.carousel`).
2. In `appleApp/iosControllerTests/StatusPostPresentationTests.swift`: add tests:
   - `testAutoMediaLayoutResolvesPerPostAndReconfiguresOnPreferredLayoutChange`: configure `StatusUIKitView` under default `Auto` with a 2-image `.grid` post (assert no `UICollectionView` carousel), then reconfigure the same view & `statusKey` with `.carousel` (assert carousel `UICollectionView` appears, proving `renderHash` invalidation), then configure under explicit `.grid` override (assert grid).
   - `testAutoMediaLayoutResolvesOuterAndQuotedPostsIndependently`: configure a `.grid` outer post quoting a `.carousel` post under `Auto` with `allowsMediaCarousel: true`; assert outer media is grid while quoted media is carousel.
3. In `appleApp/iosControllerTests/StatusShareTests.swift`: add `testShareCardForcesGridForCarouselPreferredPostUnderAuto` verifying `StatusShareContent` renders grid (not horizontal carousel) for a 2-image `.carousel`-preferred post under `TimelineAppearance.companion.Default` (`Auto`).
4. In `appleApp/macosTests/StatusActionAnimationTests.swift` (or a new test file in `appleApp/macosTests/`): add a test verifying SwiftUI `StatusView` resolves `Auto` for `.carousel` vs `.grid` posts and `StatusShareContent` forces `.grid`.

- [ ] **Step 3: Run targeted Apple tests to verify failure**

Run:
```bash
cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:TimelineControllerTests/StatusPostPresentationTests/testAutoMediaLayoutResolvesPerPostAndReconfiguresOnPreferredLayoutChange -only-testing:TimelineControllerTests/StatusShareTests/testShareCardForcesGridForCarouselPreferredPostUnderAuto -destination 'platform=iOS Simulator,name=iPhone 16'
```
(Pick an available simulator from `xcrun simctl list devices available` if `iPhone 16` is absent.)
Expected: FAIL (carousel does not appear under `Auto` in `StatusUIKitView` and share card is not forced to grid).

- [ ] **Step 4: Implement Apple SwiftUI, UIKit, settings UI, and localization changes**

1. In `StatusView.swift` (line 176): change `mediaLayout == .carousel` to `mediaLayout.resolve(preferred: data.preferredMediaLayout) == .carousel`.
2. In `StatusMediaView.swift` (line 148): change `mediaLayout == .carousel` to `mediaLayout.resolve(preferred: post.preferredMediaLayout) == .carousel`.
3. In `StatusShareContent.swift` (`withSharePreviewDefaults`, line 210): change `mediaLayout: mediaLayout` to `mediaLayout: .grid`.
4. In `StatusUIKitView.swift` (line 1076): change `appearanceMediaLayout: allowsMediaCarousel ? appearance.mediaLayout : .grid` to `appearanceMediaLayout: allowsMediaCarousel ? appearance.mediaLayout.resolve(preferred: data.preferredMediaLayout) : .grid`.
5. In `StatusUIKitMedia.swift`: change `mediaLayout` and `appearanceMediaLayout` property/parameter types from `TimelineMediaLayout` to `PostMediaLayout` (keeping `.grid` and `.carousel` semantics unchanged); update `TimelineMediaPreviewTests.swift` `func configure(_ layout: PostMediaLayout, ...)` (line 1264) and confirm `TimelineCells.swift:56` and `StatusPostPresentationTests.swift:797` compile cleanly with `.grid`.
6. In `AppearanceSettingsSections.swift`, `TimelinePresentationEditor.swift` (iOS), and `MacSidebarAppearanceOverrideGroups.swift` (macOS):
   - Add `Text("appearance_media_layout_auto", ...).tag(TimelineMediaLayout.auto)` as the first Picker option (before `.grid` and `.carousel`).
   - Change `if appearance.mediaLayout == .grid` / `if timelineAppearance.mediaLayout == .grid` to `.allowsGrid`.
7. In `Localizable.xcstrings`: add key `"appearance_media_layout_auto"` with `en` = `"Auto"`, `zh-Hans` = `"自动"`, `zh-Hant` = `"自動"`.

- [ ] **Step 5: Run Apple test suites (macOS & iOS Simulator) to verify pass**

Run:
```bash
cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -destination 'platform=macOS'
```
and
```bash
cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:iOSTests -only-testing:TimelineControllerTests -destination 'platform=iOS Simulator,name=iPhone 16'
```
Expected: PASS

- [ ] **Step 6: Commit**

```bash
git add appleApp/
git commit -m "feat(apple): support auto media layout across SwiftUI, UIKit, and settings"
```

---

### Final Verification Checklist

Before declaring completion, run the full cross-module verification sweep:
1. `./gradlew :shared:jvmTest :social:xqt:jvmTest :social:pixiv:jvmTest :feature:plugin:jvmTest :compose-ui:jvmTest :desktopApp:test :app:testDebugUnitTest :app:compileDebugKotlin :desktopApp:compileKotlin :shared:compileKotlinWasmJs`
2. `node --test feature/plugin/sdk/scripts/schema.test.mjs`
3. `./gradlew :apple-shared:linkDebugFrameworkMacosArm64 :apple-shared:linkDebugFrameworkIosSimulatorArm64`
4. `cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme MacTimelineTests -destination 'platform=macOS'`
5. `cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -only-testing:iOSTests -only-testing:TimelineControllerTests -destination 'platform=iOS Simulator,name=iPhone 16'`
