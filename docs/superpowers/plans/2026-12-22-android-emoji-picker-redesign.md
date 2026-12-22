# Android Emoji Picker Redesign (Material 3 Expressive) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Redesign Flare's Android custom emoji picker (`AddReactionSheet` and `ComposeScreen`) with an authentic Material 3 Expressive adaptive UI—shape-morphing category chips + full-bleed canvas sheet on Compact (`< 600dp`), and a nested two-pane Segmented Drawer dialog on Medium+ (`>= 600dp`)—backed by a static Frame-0 Coil thumbnail pipeline and hoisted proxy resolution.

**Architecture:** Extract pure-Kotlin catalog normalization, filtering, and search into `EmojiPickerCatalog.kt`; add an opt-in Coil `staticFirstFrame` extra with a ServiceLoader-safe short-circuiting decoder in `App.kt` and a dedicated `EmojiPickerTileImage.kt` consuming a single hoisted `ProxySnapshot`; rebuild `EmojiPicker.kt` and `EmojiPickerComponents.kt` around `LocalWindowSizeClass`; and extend `BottomSheetSceneStrategy.kt`, `AddReactionSheet.kt`, and `ComposeScreen.kt` for adaptive Sheet/Dialog presentation and IME/search-expand coordination.

**Tech Stack:** Kotlin 2.4, Jetpack Compose (BOM `2026.12.00`), Material 3 Expressive (`ExperimentalMaterial3ExpressiveApi`), Navigation 3 (`1.3.0-alpha04`), Coil 3 (`3.7.0` + `coil3-gif`, `coil3-svg`, penfeizhou APNG/AWebP), JUnit 4 + Robolectric (`app/src/test`), Compose UI Test (`app/src/androidTest`).

**Spec:** `docs/superpowers/specs/2026-12-22-android-emoji-picker-redesign-design.md`

## Global Constraints

- Android `minSdk = 26`, `compileSdk = 37`, `allWarningsAsErrors = true` in `app/build.gradle.kts` (zero compiler warnings).
- `ExperimentalMaterial3ExpressiveApi` is opted in globally in `app/build.gradle.kts`; keep `serviceLoaderEnabled(true)` unchanged in `App.kt`.
- Responsive breakpoint uses Flare's `LocalWindowSizeClass`: `Compact` (`< 600dp`) = Phone sheet; `Medium` / `Expanded` / `Large` / `ExtraLarge` (`>= 600dp`) = Large-Screen centered Dialog.
- Preserve contrast across both Flare normal mode and `pureColorMode` (`Theme.kt`): Large-Screen outer shell uses `MaterialTheme.colorScheme.background`, inner cards/canvas use `MaterialTheme.colorScheme.surfaceContainerLowest`, tile placeholders use `MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)`.
- Preserve backward compatibility for `EmptyStatesTest.kt:159` (`EmojiPicker(data = persistentMapOf(), onEmojiSelected = {}, accountType = AccountType.Guest)`) and `DeviceCornerNavEntryDecoratorTest.kt:155` (`BottomSheetSceneStrategy.bottomSheet()`).
- Do not modify KMP shared presenters, Room schema, `EmojiHandler`, or `desktopApp`/`webApp`.

## Review Focus

- **Duplicate shortcodes across categories or between Recent and a category** — must never throw duplicate `LazyVerticalGrid` key crashes under `All` and must deduplicate flat search results (pinned in Task 1 & Task 3).
- **Blank / whitespace Mastodon category keys colliding with a literal `"Other"` category** — must merge blank keys into one canonical uncategorized section with a unique ID that never collides with a server-named `"Other"` category (pinned in Task 1).
- **Stale selected filter after live `data` or `history` update** — if the selected category disappears or Recent becomes empty, UI must resolve cleanly back to `All` instead of showing an empty grid (pinned in Task 1 & Task 3).
- **Coil `GifDecoderServiceLoaderTarget` re-animating static requests & API 26–28 Animated WebP blank decode** — must be verified end-to-end through `App().newImageLoader(context)` with `serviceLoaderEnabled(true)` across API 28 and API 29+ (pinned in Task 2).
- **Live fold/unfold (`Compact ↔ Expanded`) while `AddReactionSheet` is open, followed by dismissal** — `BottomSheetScene.onRemove()` must safely hide an active `SheetState` without crashing on an uninitialized or detached `SheetState` (pinned in Task 4).

---

## File Structure

- **Create** `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerCatalog.kt` — Pure-Kotlin `EmojiPickerFilter`, `EmojiPickerCategory`, `EmojiPickerSnapshot`, normalization, search, and filter resolution.
- **Create** `app/src/test/java/dev/dimension/flare/ui/component/EmojiPickerCatalogTest.kt` — JVM unit tests for catalog normalization, search, deduplication, and filter fallback.
- **Modify** `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/MediaImageRequest.kt` — Add opt-in `ImageRequest.Builder.staticFirstFrame(Boolean)` and `Options.staticFirstFrame` Coil `Extras` helper.
- **Create** `app/src/main/java/dev/dimension/flare/common/StaticFirstFrameDecoder.kt` — `StaticFirstFrameBypassDecoderFactory` and `StaticFirstFrameDecoder.Factory` (API 29+ `StaticImageDecoder`, API 26–28 `BitmapFactoryDecoder`).
- **Modify** `app/src/main/java/dev/dimension/flare/common/AnimatedPngDecoder.kt` — Return `null` when `options.staticFirstFrame`.
- **Modify** `app/src/main/java/dev/dimension/flare/common/AnimatedWebPDecoder.kt` — Return `null` when `options.staticFirstFrame && Build.VERSION.SDK_INT >= 29`.
- **Modify** `app/src/main/java/dev/dimension/flare/App.kt` — Wrap `AnimatedImageDecoder`/`GifDecoder` and register `StaticFirstFrameDecoder.Factory` immediately after `AnimatedWebPDecoder.Factory()`.
- **Create** `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerTileImage.kt` — Static Frame-0 `AsyncImage` tile consuming hoisted `ProxySnapshot?`, `ContentScale.Fit`, exact pixel sizing, isolated memory key, shared disk key.
- **Create** `app/src/test/java/dev/dimension/flare/common/StaticFirstFrameDecoderTest.kt` — End-to-end Robolectric tests against `App().newImageLoader(context)` across SDK 28 and SDK 34.
- **Modify** `app/src/main/res/values/strings.xml` and `app/src/main/res/values-zh-rCN/strings.xml` — Add `emoji_picker_category_all` and `emoji_picker_category_other`.
- **Create** `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerComponents.kt` — Search pill, shape-morphing filter chips, large-screen `SegmentedListItem` sidebar, emphasized right-pane header, and `48.dp` `TooltipBox` emoji tile.
- **Modify** `app/src/main/java/dev/dimension/flare/ui/component/EmojiPicker.kt` — Rewrite `EmojiPicker` around `EmojiPickerCatalog`, hoisted `ProxySnapshot`, `EmojiPickerDismissAction`, adaptive Compact/Expanded layouts, and stable `LazyVerticalGrid` keys.
- **Create** `app/src/androidTest/java/dev/dimension/flare/ui/component/EmojiPickerTest.kt` — Compose UI tests for Compact & Expanded layouts, filtering, search, duplicate shortcodes, stale filters, and `onRequestExpand`.
- **Modify** `app/src/main/java/dev/dimension/flare/ui/component/BottomSheetSceneStrategy.kt` — Add `LocalBottomSheetExpandRequest`, `adaptiveDialog: Boolean = false`, live `Compact ↔ Medium+` switching, and safe `activeSheetState` cleanup.
- **Modify** `app/src/main/java/dev/dimension/flare/ui/screen/status/StatusEntryBuilder.kt` — Enable `adaptiveDialog = true` for `Route.Status.AddReaction`.
- **Modify** `app/src/main/java/dev/dimension/flare/ui/screen/status/action/AddReactionSheet.kt` — Add M3 Expressive loading/error states, wire `it.accountType`, `LocalBottomSheetExpandRequest`, and Expanded close action.
- **Modify** `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeScreen.kt` — Replace `Popup`+`Card` with adaptive `ModalBottomSheet`/`Dialog`, IME dismissal on Compact open, search auto-expand, `Done` action, and selection-safe `selectEmoji`.
- **Create** `app/src/androidTest/java/dev/dimension/flare/ui/component/AdaptiveEmojiOverlayTest.kt` — Compose tests verifying adaptive Sheet/Dialog switching and fold/unfold dismissal safety.

---

### Task 1: Pure-Kotlin Emoji Picker Catalog & Filter Model

**Files:**
- Create: `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerCatalog.kt`
- Test: `app/src/test/java/dev/dimension/flare/ui/component/EmojiPickerCatalogTest.kt`

**Interfaces:**
- Consumes: `dev.dimension.flare.ui.model.UiEmoji`, `kotlinx.collections.immutable.ImmutableList`, `kotlinx.collections.immutable.ImmutableMap`
- Produces:
  - `internal const val EMOJI_PICKER_MAX_RECENT_COUNT = 24`
  - `internal const val EMOJI_PICKER_UNCATEGORIZED_ID = "__uncategorized__"`
  - `internal sealed interface EmojiPickerFilter { data object All; data object Recent; data class Category(val id: String) }`
  - `internal data class EmojiPickerCategory(val id: String, val displayName: String, val emojis: ImmutableList<UiEmoji>, val representative: UiEmoji)`
  - `internal data class EmojiPickerSnapshot(val recent: ImmutableList<UiEmoji>, val categories: ImmutableList<EmojiPickerCategory>, val totalEmojiCount: Int) { val isMultiSection: Boolean }`
  - `internal fun buildEmojiPickerSnapshot(data: ImmutableMap<String, ImmutableList<UiEmoji>>, history: List<UiEmoji>, otherCategoryLabel: String): EmojiPickerSnapshot`
  - `internal fun searchEmojiPicker(snapshot: EmojiPickerSnapshot, query: String): ImmutableList<UiEmoji>`
  - `internal fun resolveEmojiPickerFilter(snapshot: EmojiPickerSnapshot, current: EmojiPickerFilter): EmojiPickerFilter`

- [ ] **Step 1: Write the failing unit tests in `EmojiPickerCatalogTest.kt`**

```kotlin
package dev.dimension.flare.ui.component

import dev.dimension.flare.ui.model.UiEmoji
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmojiPickerCatalogTest {
    private fun emoji(
        code: String,
        category: String = "",
        keywords: List<String> = listOf(code),
    ) = UiEmoji(
        shortcode = code,
        url = "https://example.test/$code.png",
        category = category,
        searchKeywords = keywords.toImmutableList(),
        insertText = " :$code: ",
    )

    @Test
    fun capsRecentAt24AndDeduplicatesPreservingOrder() {
        val history = listOf(emoji("a"), emoji("b"), emoji("a")) + (1..30).map { emoji("e$it") }
        val snapshot = buildEmojiPickerSnapshot(
            data = persistentMapOf("Pack" to persistentListOf(emoji("a"))),
            history = history,
            otherCategoryLabel = "Other",
        )
        assertEquals(24, snapshot.recent.size)
        assertEquals(listOf("a", "b", "e1"), snapshot.recent.take(3).map { it.shortcode })
    }

    @Test
    fun normalizesAndMergesBlankCategoriesWithoutCollidingWithNamedOther() {
        val snapshot = buildEmojiPickerSnapshot(
            data = persistentMapOf(
                "" to persistentListOf(emoji("u1")),
                "   " to persistentListOf(emoji("u2")),
                "Other" to persistentListOf(emoji("named1")),
                "Empty" to persistentListOf(),
            ),
            history = emptyList(),
            otherCategoryLabel = "Other",
        )
        assertEquals(2, snapshot.categories.size)
        assertEquals(EMOJI_PICKER_UNCATEGORIZED_ID, snapshot.categories[0].id)
        assertEquals("Other", snapshot.categories[0].displayName)
        assertEquals(listOf("u1", "u2"), snapshot.categories[0].emojis.map { it.shortcode })
        assertEquals("Other", snapshot.categories[1].id)
        assertEquals(listOf("named1"), snapshot.categories[1].emojis.map { it.shortcode })
        assertEquals(3, snapshot.totalEmojiCount)
    }

    @Test
    fun searchesAcrossShortcodeKeywordsAndCategoryNameWithDeduplication() {
        val shared = emoji("blobcat", category = "Cats", keywords = listOf("blobcat", "meow"))
        val sticker = emoji("yay", category = "Reactions", keywords = listOf("yay", "party"))
        val snapshot = buildEmojiPickerSnapshot(
            data = persistentMapOf(
                "Cats" to persistentListOf(shared),
                "Favorites" to persistentListOf(shared, sticker),
            ),
            history = emptyList(),
            otherCategoryLabel = "Other",
        )
        assertEquals(listOf("blobcat"), searchEmojiPicker(snapshot, "  MEOW ").map { it.shortcode })
        assertEquals(listOf("blobcat"), searchEmojiPicker(snapshot, "cats").map { it.shortcode })
        assertEquals(listOf("blobcat", "yay"), searchEmojiPicker(snapshot, "fav").map { it.shortcode })
        assertTrue(searchEmojiPicker(snapshot, "   ").isEmpty())
    }

    @Test
    fun resolvesStaleFilterBackToAllAndComputesIsMultiSection() {
        val singleOnly = buildEmojiPickerSnapshot(
            data = persistentMapOf("Only" to persistentListOf(emoji("a"))),
            history = emptyList(),
            otherCategoryLabel = "Other",
        )
        assertFalse(singleOnly.isMultiSection)
        assertEquals(EmojiPickerFilter.All, resolveEmojiPickerFilter(singleOnly, EmojiPickerFilter.Recent))
        assertEquals(EmojiPickerFilter.All, resolveEmojiPickerFilter(singleOnly, EmojiPickerFilter.Category("Gone")))
        assertEquals(EmojiPickerFilter.Category("Only"), resolveEmojiPickerFilter(singleOnly, EmojiPickerFilter.Category("Only")))

        val withRecent = buildEmojiPickerSnapshot(
            data = persistentMapOf("Only" to persistentListOf(emoji("a"))),
            history = listOf(emoji("a")),
            otherCategoryLabel = "Other",
        )
        assertTrue(withRecent.isMultiSection)
        assertEquals(EmojiPickerFilter.Recent, resolveEmojiPickerFilter(withRecent, EmojiPickerFilter.Recent))
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "dev.dimension.flare.ui.component.EmojiPickerCatalogTest"`
Expected: FAIL with unresolved references to `buildEmojiPickerSnapshot`, `searchEmojiPicker`, `resolveEmojiPickerFilter`, `EmojiPickerFilter`.

- [ ] **Step 3: Implement `EmojiPickerCatalog.kt`**

Implement the exact types and functions listed in **Interfaces** in `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerCatalog.kt`:
- Merge all blank (`key.isBlank()`) non-empty entries under `id = EMOJI_PICKER_UNCATEGORIZED_ID` (`displayName = otherCategoryLabel`) at the position of the first blank key; keep non-blank keys with `id = key` and `displayName = key`.
- `recent` deduplicates by `shortcode` and takes at most `EMOJI_PICKER_MAX_RECENT_COUNT` (24).
- `searchEmojiPicker` trims `query`, returns `persistentListOf()` if blank, otherwise scans categories in order matching `emoji.shortcode.contains(q, true) || emoji.searchKeywords.any { it.contains(q, true) } || category.displayName.contains(q, true)` and deduplicates results by `shortcode`.
- `resolveEmojiPickerFilter` falls back to `EmojiPickerFilter.All` if `Recent` is empty or `Category.id` is not present in `snapshot.categories`.

- [ ] **Step 4: Run test to verify it passes**

Run: `./gradlew :app:testDebugUnitTest --tests "dev.dimension.flare.ui.component.EmojiPickerCatalogTest"`
Expected: `BUILD SUCCESSFUL` with all 4 tests passing.

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerCatalog.kt app/src/test/java/dev/dimension/flare/ui/component/EmojiPickerCatalogTest.kt
git commit -m "feat(android): add pure-Kotlin EmojiPickerCatalog model and unit tests"
```

---

### Task 2: Coil Opt-In `staticFirstFrame` Pipeline & `EmojiPickerTileImage`

**Files:**
- Modify: `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/MediaImageRequest.kt`
- Create: `app/src/main/java/dev/dimension/flare/common/StaticFirstFrameDecoder.kt`
- Modify: `app/src/main/java/dev/dimension/flare/common/AnimatedPngDecoder.kt`
- Modify: `app/src/main/java/dev/dimension/flare/common/AnimatedWebPDecoder.kt`
- Modify: `app/src/main/java/dev/dimension/flare/App.kt`
- Create: `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerTileImage.kt`
- Test: `app/src/test/java/dev/dimension/flare/common/StaticFirstFrameDecoderTest.kt`

**Interfaces:**
- Consumes: `UiMedia`, `ProxySnapshot`, `ImageRequest.Builder.media(data: UiMedia, snapshot: ProxySnapshot?)` in `MediaImageRequest.kt`
- Produces:
  - In `compose-ui/.../MediaImageRequest.kt`:
    - `public fun ImageRequest.Builder.staticFirstFrame(enable: Boolean): ImageRequest.Builder`
    - `public val Options.staticFirstFrame: Boolean`
  - In `app/.../common/StaticFirstFrameDecoder.kt`:
    - `internal class StaticFirstFrameBypassDecoderFactory(private val delegate: Decoder.Factory) : Decoder.Factory`
    - `internal class StaticFirstFrameDecoderFactory : Decoder.Factory`
  - In `app/.../ui/component/EmojiPickerTileImage.kt`:
    - `@Composable internal fun EmojiPickerTileImage(media: UiMedia, contentDescription: String?, size: Dp, proxySnapshot: ProxySnapshot?, isProxyReady: Boolean, modifier: Modifier = Modifier)`

- [ ] **Step 1: Write the failing Robolectric test in `StaticFirstFrameDecoderTest.kt`**

Create `app/src/test/java/dev/dimension/flare/common/StaticFirstFrameDecoderTest.kt` with `@RunWith(RobolectricTestRunner::class)`:
- Helper `minimalAnimatedGifBytes()` (valid 2-frame 1×1 GIF89a byte array) and `minimalAnimatedWebPBytes()` (valid RIFF/WEBP header with VP8X animation flag + ANIM chunk so `WebPParser.isAWebP` returns `true`).
- Test 1 (`@Config(sdk = [34])`, `gifWithStaticFirstFrameDecodesToStaticBitmapThroughRealAppImageLoader`):
  - Write `minimalAnimatedGifBytes()` to a temp file, build `App().newImageLoader(RuntimeEnvironment.getApplication())` (keeps `serviceLoaderEnabled(true)`!), execute `ImageRequest.Builder(ctx).data(file).size(64, 64).staticFirstFrame(true).build()`.
  - Assert result is `SuccessResult` and `result.image is BitmapImage` (proving `GifDecoderServiceLoaderTarget` was short-circuited!).
- Test 2 (`@Config(sdk = [34])`, `gifWithoutStaticFirstFrameRemainsAnimated`):
  - Execute the same file with default `staticFirstFrame(false)` through `App().newImageLoader(ctx)`.
  - Assert `result.image !is BitmapImage` (preserves timeline animated GIF playback!).
- Test 3 (`@Config(sdk = [28])`, `animatedWebPOnApi28DoesNotBypassAnimatedWebPDecoder`):
  - Write `minimalAnimatedWebPBytes()` to a temp file, invoke `AnimatedWebPDecoder.Factory().create(...)` with `staticFirstFrame(true)` options.
  - Assert returned decoder is non-null (ensuring API 26–28 never falls into blank `BitmapFactoryDecoder` decode).
- Test 4 (`@Config(sdk = [34])`, `animatedWebPOnApi29PlusBypassesAnimatedWebPDecoder`):
  - Same file on SDK 34 with `staticFirstFrame(true)` options.
  - Assert `AnimatedWebPDecoder.Factory().create(...)` returns `null`.
- Test 5 (`@Config(sdk = [34])`, `animatedPngBypassesAnimatedPngDecoderWhenStaticFirstFrameEnabled`):
  - Verify `AnimatedPngDecoder.Factory().create(...)` returns `null` when `options.staticFirstFrame == true`.

- [ ] **Step 2: Run test to verify it fails**

Run: `./gradlew :app:testDebugUnitTest --tests "dev.dimension.flare.common.StaticFirstFrameDecoderTest"`
Expected: FAIL with unresolved reference to `staticFirstFrame`.

- [ ] **Step 3: Implement Coil `staticFirstFrame` extra, decoder factories, `App.kt` wiring, and `EmojiPickerTileImage.kt`**

1. In `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/MediaImageRequest.kt`:
   - Add `private val staticFirstFrameKey = Extras.Key(false)`, `public fun ImageRequest.Builder.staticFirstFrame(enable: Boolean): ImageRequest.Builder = apply { extras[staticFirstFrameKey] = enable }`, and `public val Options.staticFirstFrame: Boolean get() = getExtra(staticFirstFrameKey)`.
2. In `app/src/main/java/dev/dimension/flare/common/StaticFirstFrameDecoder.kt`:
   - `StaticFirstFrameBypassDecoderFactory(delegate)`: returns `null` when `options.staticFirstFrame`, else delegates to `delegate.create(result, options, imageLoader)`.
   - `StaticFirstFrameDecoderFactory`: returns `null` when `!options.staticFirstFrame`; otherwise delegates to `StaticImageDecoder.Factory()` on `Build.VERSION.SDK_INT >= 29` and `BitmapFactoryDecoder.Factory()` on API 26–28 (respecting `allowPartialImage` / `options.size` / `options.scale` / `options.precision`).
3. In `AnimatedPngDecoder.kt`: guard `if (options.staticFirstFrame) return null` before `APNGParser.isAPNG(...)`.
4. In `AnimatedWebPDecoder.kt`: guard `if (options.staticFirstFrame && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return null` before `WebPParser.isAWebP(...)`.
5. In `App.kt`:
   - Wrap `AnimatedImageDecoder.Factory()` / `GifDecoder.Factory()` with `StaticFirstFrameBypassDecoderFactory(...)`.
   - Add `add(StaticFirstFrameDecoderFactory())` **immediately after `add(AnimatedWebPDecoder.Factory())`** (so `SvgDecoder.Factory()` handles SVGs, API 26–28 `AnimatedWebPDecoder` handles animated WebP safely, and `StaticFirstFrameDecoderFactory` intercepts all remaining static-eligible images before `ServiceLoader`'s `GifDecoderServiceLoaderTarget`).
6. In `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerTileImage.kt`:
   - Build `ImageRequest` inside `remember(media, proxySnapshot, isProxyReady, sizePx, context, allowHardware)`:
     - Only call `media(media, proxySnapshot)` when `!media.isRemote || isProxyReady`.
     - Override `memoryCacheKey("${proxySnapshot?.key.orEmpty()}|${media.cacheKey}|static_$sizePx")` while preserving `diskCacheKey(media.cacheKey)` from `media(...)`.
     - Set `.size(sizePx, sizePx)`, `.scale(Scale.FIT)`, `.precision(Precision.INEXACT)`, `.staticFirstFrame(true)`, `.crossfade(false)`, `.applyAllowHardware(allowHardware)`.
   - Render via `AsyncImage` with `contentScale = ContentScale.Fit` and subtle rounded placeholder (`ColorPainter(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))`).

- [ ] **Step 4: Run tests to verify they pass**

Run: `./gradlew :app:testDebugUnitTest --tests "dev.dimension.flare.common.StaticFirstFrameDecoderTest"`
Expected: `BUILD SUCCESSFUL` with all 5 tests passing across SDK 28 and SDK 34.

- [ ] **Step 5: Commit**

```bash
git add compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/MediaImageRequest.kt \
  app/src/main/java/dev/dimension/flare/common/StaticFirstFrameDecoder.kt \
  app/src/main/java/dev/dimension/flare/common/AnimatedPngDecoder.kt \
  app/src/main/java/dev/dimension/flare/common/AnimatedWebPDecoder.kt \
  app/src/main/java/dev/dimension/flare/App.kt \
  app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerTileImage.kt \
  app/src/test/java/dev/dimension/flare/common/StaticFirstFrameDecoderTest.kt
git commit -m "perf(android): add Coil staticFirstFrame pipeline and EmojiPickerTileImage"
```

---

### Task 3: Material 3 Expressive `EmojiPicker` (Phone Chips + Large-Screen Nested Two-Pane Segmented Drawer)

**Files:**
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/res/values-zh-rCN/strings.xml`
- Create: `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerComponents.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/component/EmojiPicker.kt`
- Test: `app/src/androidTest/java/dev/dimension/flare/ui/component/EmojiPickerTest.kt`

**Interfaces:**
- Consumes: `EmojiPickerCatalog.kt` (Task 1), `EmojiPickerTileImage.kt` (Task 2), `rememberMediaProxySnapshot` (`MediaImageRequest.kt`), `ListItemDefaults.segmentedShapes2` (`PlatformShapes.android.kt`), `LocalWindowSizeClass` (`PlatformBigscreen.kt`)
- Produces:
  - In `EmojiPicker.kt`:
    - `internal sealed interface EmojiPickerDismissAction { data object None; data class Done(val onClick: () -> Unit); data class Close(val onClick: () -> Unit) }`
    - `@Composable internal fun EmojiPicker(data: ImmutableMap<String, ImmutableList<UiEmoji>>, onEmojiSelected: (UiEmoji) -> Unit, accountType: AccountType, modifier: Modifier = Modifier, dismissAction: EmojiPickerDismissAction = EmojiPickerDismissAction.None, isExpandedLayout: Boolean = LocalWindowSizeClass.current != WindowSizeClass.Compact, onRequestExpand: () -> Unit = {})`

- [ ] **Step 1: Add localization keys & write Compose UI tests in `EmojiPickerTest.kt`**

1. Add to `app/src/main/res/values/strings.xml`:
   - `<string name="emoji_picker_category_all">All</string>`
   - `<string name="emoji_picker_category_other">Other</string>`
   And to `app/src/main/res/values-zh-rCN/strings.xml`:
   - `<string name="emoji_picker_category_all">全部</string>`
   - `<string name="emoji_picker_category_other">其他</string>`
2. Create `app/src/androidTest/java/dev/dimension/flare/ui/component/EmojiPickerTest.kt` verifying:
   - `compactShowsAllCategoriesImmediatelyAndFiltersByShapeMorphingChip`: passes 2 categories (`Cats`, `Memes`) with `isExpandedLayout = false`, asserts emojis from both categories are immediately visible (not collapsed!), taps `Memes` chip, asserts `Cats` emoji disappears while `Memes` emoji remains visible.
   - `compactSearchFocusCallsOnRequestExpandAndHidesChips`: focuses search field (`hasSetTextAction()`), asserts `onRequestExpand` callback invoked, types query matching an emoji in `Cats`, asserts matching emoji is displayed and category chips are hidden.
   - `expandedTwoPaneSwitchesCategoryAndClearsActiveSearchOnSidebarTap`: passes `isExpandedLayout = true` with 2 categories and `EmojiPickerDismissAction.Close`, types search query, then taps sidebar category item `Memes`, asserts search query clears, header shows `Memes`, and `Memes` emojis display alongside the Close button.
   - `expandedCollapsesSidebarWhenSingleSection`: passes `isExpandedLayout = true` with 1 category and no history, asserts sidebar category list is not shown and grid displays directly.
   - `duplicateShortcodesAndStaleFilterDoNotCrash`: renders an emoji present in two categories under `All`, selects category 2, updates `data` removing category 2, asserts fallback to `All` displays category 1 without crashing.
   - `composeDoneActionInvokesDismissWithoutDismissingOnEmojiTap`: passes `EmojiPickerDismissAction.Done`, taps two emojis in sequence verifying both invoke `onEmojiSelected`, then taps `Done` verifying dismiss callback fires.

- [ ] **Step 2: Compile AndroidTest target to verify failing tests (missing new API)**

Run: `./gradlew :app:compileDebugAndroidTestKotlin`
Expected: FAIL with unresolved references to `EmojiPickerDismissAction`, `isExpandedLayout`, `onRequestExpand`.

- [ ] **Step 3: Implement `EmojiPickerComponents.kt` and rewrite `EmojiPicker.kt`**

1. In `EmojiPickerComponents.kt`:
   - `EmojiSearchPill(state: TextFieldState, containerColor: Color, onFocusChanged: () -> Unit, modifier: Modifier)`: `Surface(shape = CircleShape, color = containerColor)` with `heightIn(min = 44.dp)`, leading `MagnifyingGlass`, `BasicTextField(state = state, lineLimits = TextFieldLineLimits.SingleLine)` with placeholder `R.string.emoji_picker_search`, animated trailing clear `IconButton(Xmark, contentDescription = R.string.clear_search)` calling `state.clearText()`.
   - `EmojiCategoryChipRow(snapshot, selectedFilter, proxySnapshot, isProxyReady, onSelectFilter)`: horizontal `LazyRow` (`horizontalArrangement = Arrangement.spacedBy(6.dp)`, `contentPadding = PaddingValues(horizontal = 14.dp)`). Each chip uses `animateDpAsState(if (selected) 12.dp else 20.dp, MaterialTheme.motionScheme.fastSpatialSpec())`, `animateColorAsState` between `primaryContainer`/`onPrimaryContainer` and `surfaceContainerHighest`/`onSurfaceVariant`, `selectable(selected, role = Role.Tab)`, showing `All`, optional `Recent` (`ClockRotateLeft`), and category chips (`18.dp` `EmojiPickerTileImage` + `displayName`).
   - `EmojiCategorySidebar(snapshot, selectedFilter, isSearching, proxySnapshot, isProxyReady, onSelectFilter, modifier)`: `LazyColumn(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap))` of `SegmentedListItem` items using `ListItemDefaults.segmentedShapes2(index, count)` and `ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, selectedContainerColor = MaterialTheme.colorScheme.primaryContainer, selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer, selectedLeadingContentColor = MaterialTheme.colorScheme.onPrimaryContainer, selectedTrailingContentColor = MaterialTheme.colorScheme.onPrimaryContainer)`.
   - `EmojiExpandedHeader(title: String, count: Int, dismissAction: EmojiPickerDismissAction)`: emphasized `titleMedium` bold header + `secondaryContainer` count pill + trailing `FilledTonalButton(Done)` or circular `IconButton(Close)`.
   - `EmojiGridTile(emoji, proxySnapshot, isProxyReady, onClick)`: `TooltipBox` (`TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above)`, `rememberTooltipState()`, `enableUserInput = true`) wrapping a `48.dp` minimum square touch target (`clip(RoundedCornerShape(14.dp))`, `clickable(onClick = onClick)`, `semantics { contentDescription = emoji.shortcode }`) with centered `32.dp` `EmojiPickerTileImage`; tooltip displays a tonal `Surface(shape = RoundedCornerShape(18.dp))` containing a `64.dp` `EmojiPickerTileImage` + `:shortcode:` label.
2. In `EmojiPicker.kt`:
   - Hoist `rememberMediaProxySnapshot(sampleMedia)` once at root.
   - Compute `snapshot` via `remember(data, history, otherLabel) { buildEmojiPickerSnapshot(...) }`, `effectiveFilter = resolveEmojiPickerFilter(snapshot, selectedFilter)`, and `searchResults = remember(snapshot, query) { searchEmojiPicker(snapshot, query) }`.
   - Reset grid scroll to `0` (`LaunchedEffect(effectiveFilter, query) { gridState.scrollToItem(0) }`).
   - **Compact layout (`!isExpandedLayout`):**
     - `Column` with top row (`EmojiSearchPill` on `surfaceContainerHighest` + optional `TextButton(Done)`), `AnimatedVisibility(query.isBlank() && snapshot.isMultiSection)` wrapping `EmojiCategoryChipRow`, and full-bleed `Surface(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp), shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest)` containing the `LazyVerticalGrid` with bottom `navigationBars` + `16.dp` padding and `Modifier.imePadding()`.
   - **Expanded layout (`isExpandedLayout`):**
     - Outer `Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.background, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)), shadowElevation = 6.dp)`.
     - If `snapshot.isMultiSection`: `widthIn(max = 680.dp).fillMaxWidth().heightIn(min = 340.dp, max = 500.dp)` two-pane `Row` (left `204.dp` column with `EmojiSearchPill` on `surfaceContainerLowest` + `EmojiCategorySidebar`; right `weight(1f)` `24.dp` `surfaceContainerLowest` canvas with `EmojiExpandedHeader`, subtle `HorizontalDivider`, and `LazyVerticalGrid`). Clicking a sidebar item while searching clears `searchTextState` and selects that filter.
     - Else (single section / empty): single-pane `widthIn(max = 520.dp).fillMaxWidth().heightIn(min = 320.dp, max = 460.dp)` with top search pill + dismiss action above the `24.dp` `surfaceContainerLowest` canvas.
   - Grid items use unique `key` (`"header_$sectionId"`, `"${sectionId}_${emoji.shortcode}_$index"`, `"empty"`) and `contentType` (`"header"`, `"emoji"`, `"empty"`), and match `EmptyStatesTest.kt` (`R.string.empty_emojis` when catalog empty & search blank; `R.string.empty_emoji_search` when search non-blank & no matches).
   - Every emoji tap calls `state.addHistory(emoji)` and `onEmojiSelected(emoji)`.

- [ ] **Step 4: Run compile & unit tests to verify zero warnings and clean test compilation**

Run: `./gradlew :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin :app:testDebugUnitTest`
Expected: `BUILD SUCCESSFUL` with zero warnings (`allWarningsAsErrors = true`). (If an Android emulator/device is attached, also run `:app:connectedDebugAndroidTest` targeting `EmojiPickerTest` and `EmptyStatesTest`.)

- [ ] **Step 5: Commit**

```bash
git add app/src/main/res/values/strings.xml \
  app/src/main/res/values-zh-rCN/strings.xml \
  app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerComponents.kt \
  app/src/main/java/dev/dimension/flare/ui/component/EmojiPicker.kt \
  app/src/androidTest/java/dev/dimension/flare/ui/component/EmojiPickerTest.kt
git commit -m "feat(android): redesign EmojiPicker with Material 3 Expressive adaptive layouts"
```

---

### Task 4: Adaptive Overlay Containers (`BottomSheetSceneStrategy`, `AddReactionSheet`, `ComposeScreen`)

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/component/BottomSheetSceneStrategy.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/status/StatusEntryBuilder.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/status/action/AddReactionSheet.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeScreen.kt`
- Test: `app/src/androidTest/java/dev/dimension/flare/ui/component/AdaptiveEmojiOverlayTest.kt`

**Interfaces:**
- Consumes: `EmojiPicker`, `EmojiPickerDismissAction` (Task 3), `LocalWindowSizeClass` (`PlatformBigscreen.kt`), `ContainedLoadingIndicator` (`material3`)
- Produces:
  - In `BottomSheetSceneStrategy.kt`:
    - `internal val LocalBottomSheetExpandRequest: ProvidableCompositionLocal<() -> Unit>`
    - `BottomSheetSceneStrategy.bottomSheet(properties: ModalBottomSheetProperties = ModalBottomSheetProperties(), expandFully: Boolean = false, adaptiveDialog: Boolean = false, dialogProperties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false)): Map<String, Any>`

- [ ] **Step 1: Write the failing overlay test in `AdaptiveEmojiOverlayTest.kt`**

Create `app/src/androidTest/java/dev/dimension/flare/ui/component/AdaptiveEmojiOverlayTest.kt` verifying:
- `adaptiveBottomSheetSwitchesBetweenSheetAndDialogOnWindowSizeChangeWithoutCrashOnRemove`:
  - Hosts `AndroidNavDisplay` with `BottomSheetSceneStrategy()` and a route carrying `BottomSheetSceneStrategy.bottomSheet(adaptiveDialog = true)` inside `CompositionLocalProvider(LocalWindowSizeClass provides windowSize)`.
  - Starts at `WindowSizeClass.Compact`, asserts content displays and `LocalBottomSheetExpandRequest` is callable; flips `windowSize = WindowSizeClass.Expanded` live (simulating foldable unfold), asserts content remains mounted; pops back stack (triggering `BottomSheetScene.onRemove()`), asserts clean removal with zero exceptions.
- `adaptiveBottomSheetOpenedDirectlyOnExpandedDismissesCleanly`:
  - Opens directly at `WindowSizeClass.Expanded` (where `ModalBottomSheet` / `SheetState` was never composed), pops back stack, asserts `onRemove()` completes cleanly without `UninitializedPropertyAccessException`.

- [ ] **Step 2: Compile AndroidTest target to verify it fails**

Run: `./gradlew :app:compileDebugAndroidTestKotlin`
Expected: FAIL with unresolved parameter `adaptiveDialog` and `LocalBottomSheetExpandRequest`.

- [ ] **Step 3: Implement adaptive container updates across `BottomSheetSceneStrategy`, `StatusEntryBuilder`, `AddReactionSheet`, and `ComposeScreen`**

1. **`BottomSheetSceneStrategy.kt`:**
   - Add `internal val LocalBottomSheetExpandRequest = compositionLocalOf<() -> Unit> { {} }`.
   - Extend `BottomSheetProperties` and `BottomSheetSceneStrategy.bottomSheet(...)` with `adaptiveDialog: Boolean = false` and `dialogProperties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false)`.
   - Replace `lateinit var sheetState: SheetState` with `private var activeSheetState: SheetState? = null`.
   - Inside `BottomSheetScene.content`:
     - `val useDialog = properties.adaptiveDialog && LocalWindowSizeClass.current != WindowSizeClass.Compact`.
     - When `useDialog`: render `Dialog(onDismissRequest = { onBack() }, properties = properties.dialogProperties) { Box(Modifier.padding(24.dp).imePadding()) { entry.Content() } }`.
     - When `!useDialog`: create `val sheetState = rememberBottomSheetState(...)`, register `DisposableEffect(sheetState) { activeSheetState = sheetState; onDispose { if (activeSheetState === sheetState) activeSheetState = null } }`, provide `LocalBottomSheetExpandRequest provides { scope.launch { sheetState.expand() } }`, and pass `contentWindowInsets = if (properties.adaptiveDialog) { { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top) } } else { { BottomSheetDefaults.modalWindowInsets } }` to `ModalBottomSheet`.
   - In `override suspend fun onRemove()`: `activeSheetState?.hide()`.
2. **`StatusEntryBuilder.kt`:**
   - Update `Route.Status.AddReaction` metadata to `BottomSheetSceneStrategy.bottomSheet(adaptiveDialog = true)`.
3. **`AddReactionSheet.kt`:**
   - Read `val isExpandedLayout = LocalWindowSizeClass.current != WindowSizeClass.Compact` and `val onRequestExpand = LocalBottomSheetExpandRequest.current`.
   - Render all three `UiState` branches cleanly:
     - `UiState.Loading`: render centered `ContainedLoadingIndicator()` inside either a `240.dp` `Box` (Compact) or the `28.dp` `background` Dialog shell with a top-trailing close `IconButton` (Expanded) so users can cancel while loading.
     - `UiState.Error`: render `ListEmptyView(text = stringResource(R.string.empty_emojis), icon = FontAwesomeIcons.Solid.FaceSmile)` inside the same Compact/Expanded container (with close button on Expanded).
     - `UiState.Success`: render `EmojiPicker(data = it.data, accountType = it.accountType, onEmojiSelected = { emoji -> state.select(emoji); onBack() }, dismissAction = if (isExpandedLayout) EmojiPickerDismissAction.Close(onBack) else EmojiPickerDismissAction.None, isExpandedLayout = isExpandedLayout, onRequestExpand = onRequestExpand, modifier = modifier)` (removing the old rigid `padding(horizontal = screenHorizontalPadding, vertical = 8.dp)`).
4. **`ComposeScreen.kt`:**
   - Read `val keyboardController = LocalSoftwareKeyboardController.current`, `val isExpandedLayout = LocalWindowSizeClass.current != WindowSizeClass.Compact`.
   - When tapping the emoji toolbar button: if `!state.showEmojiMenu && !isExpandedLayout`, call `keyboardController?.hide()` before `state.setShowEmojiMenu(true)`.
   - Remove the nested `Popup` + `Card(maxHeight = 256.dp, maxWidth = 384.dp)` inside the `IconButton`; instead, at the `ComposeScreen` root (sibling to other modals/dialogs), when `state.showEmojiMenu` is true and `state.state.emojiState` is `Success(emojis)`:
     - On `Compact`: present `ModalBottomSheet` with `rememberBottomSheetState(initialValue = SheetValue.PartiallyExpanded, enabledValues = setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded))`, `contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top) }`, `onDismissRequest = { state.setShowEmojiMenu(false) }`, hosting `EmojiPicker(..., dismissAction = EmojiPickerDismissAction.Done { state.setShowEmojiMenu(false) }, isExpandedLayout = false, onRequestExpand = { scope.launch { sheetState.expand() } })`.
     - On `Expanded` (`>= 600dp`): present `Dialog(onDismissRequest = { state.setShowEmojiMenu(false) }, properties = DialogProperties(usePlatformDefaultWidth = false))` with `Box(Modifier.padding(24.dp).imePadding())` hosting `EmojiPicker(..., dismissAction = EmojiPickerDismissAction.Done { state.setShowEmojiMenu(false) }, isExpandedLayout = true)`.
   - Update `selectEmoji` in `ComposeScreen.kt:1381-1385` to `textFieldState.edit { replace(selection.min, selection.max, emoji.insertText) }` so both collapsed cursor insertion and range replacement work cleanly for continuous multi-emoji entry.

- [ ] **Step 4: Run full verification suite**

Run:
```bash
./gradlew :app:testDebugUnitTest :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin :shared:jvmTest --tests "dev.dimension.flare.data.datasource.microblog.handler.EmojiHandlerTest"
```
Expected: `BUILD SUCCESSFUL` across all tasks with zero compiler warnings. (If an Android emulator/device is available, run `:app:connectedDebugAndroidTest` for `EmojiPickerTest`, `EmptyStatesTest`, `AdaptiveEmojiOverlayTest`, and `DeviceCornerNavEntryDecoratorTest`.)

- [ ] **Step 5: Commit**

```bash
git add app/src/main/java/dev/dimension/flare/ui/component/BottomSheetSceneStrategy.kt \
  app/src/main/java/dev/dimension/flare/ui/screen/status/StatusEntryBuilder.kt \
  app/src/main/java/dev/dimension/flare/ui/screen/status/action/AddReactionSheet.kt \
  app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeScreen.kt \
  app/src/androidTest/java/dev/dimension/flare/ui/component/AdaptiveEmojiOverlayTest.kt
git commit -m "feat(android): wire adaptive M3 Expressive emoji sheet and dialog into Reaction and Compose"
```
