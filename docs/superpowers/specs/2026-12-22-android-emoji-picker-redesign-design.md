# Android Emoji Picker Redesign Design Spec (Material 3 Expressive)

- **Date:** 2026-12-22
- **Status:** Approved
- **Primary Target:** Flare Android (`app` module, with a minimal Coil `Extras` helper in `compose-ui`)

---

## 1. Intent & Why

Flare's current Android custom emoji picker (`app/src/main/java/dev/dimension/flare/ui/component/EmojiPicker.kt`) serves two entry points:
1. **Post reaction picker** (`AddReactionSheet.kt`, routed via `Route.Status.AddReaction` + `BottomSheetSceneStrategy`)
2. **Compose emoji insertion** (`ComposeScreen.kt`, currently hosted inside an anchored `Popup` + `Card`)

Today, the Android emoji picker has major visual, adaptive, and performance problems across both phones and large-screen devices (foldables and tablets):
1. **Wall of collapsed rows & broken search:** On multi-category servers (Misskey, categorized Mastodon, VVO), `expandedCategory` starts empty so users open the picker to a list of collapsed headers instead of emojis. Typing a search query filters items inside categories without auto-expanding matching categories, leaving results hidden unless the user manually taps each header.
2. **Cramped, inconsistent containers & zero large-screen adaptation:** `ComposeScreen` stuffs the picker into a tiny `Popup` + `Card(maxHeight = 256.dp, maxWidth = 384.dp)`. `AddReactionSheet` uses a fixed `BottomSheetSceneStrategy.bottomSheet()` with rigid outer padding, no loading/error state (blank sheet while loading), and no large-screen layout—on tablets and unfolded foldables it stretches awkwardly at the bottom instead of using the available width for parallel category navigation and emoji browsing.
3. **Unpolished Material 3 UI & bugs:** Bare `OutlinedTextField` (no search icon or clear button), a stray `HorizontalDivider` rendered even when Recent is empty, Mastodon's uncategorized `""` category rendered as a blank header, unbounded Recent history, and `36.dp` tiles using `ContentScale.Crop` (cropping wide text/meme stickers).
4. **Scroll jank on large animated packs (e.g., Misskey.io):** Every emoji tile calls `NetworkImage` → `rememberMediaImageRequest` → `rememberMediaProxySnapshot`, spawning an individual `produceState` coroutine and `ProxyNetwork.changes.collectAsState()` per visible tile (plus a 1-frame empty request before proxy resolves), `crossfade(true)` with a solid `outline` `ColorPainter` placeholder, no `LazyVerticalGrid` `key`/`contentType`, and full multi-frame animation decoding via `AnimatedImageDecoder`/`AnimatedPngDecoder`/`AnimatedWebPDecoder` for dozens of simultaneously visible picker cells.

The goal of this redesign is to build an **authentically Android Material 3 Expressive** custom emoji picker with first-class **Compact (phone)** and **Medium+ (foldable/tablet)** adaptation, fluid 60–120fps scrolling even on 1,000+ emoji Misskey servers, and zero regressions to existing functionality or timeline animated emoji rendering.

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- **Authentic Material 3 Expressive visual language:** Nested tonal surfaces (`surfaceContainer` / `surfaceContainerLow` / `surfaceContainerLowest`), shape morphing (`CircleShape` ↔ `12.dp` rounded rectangle on selection), expressive motion (`MaterialTheme.motionScheme.fastSpatialSpec()`), and `SegmentedListItem` (`ListItemDefaults.segmentedShapes2`).
- **True adaptive layouts across form factors (`LocalWindowSizeClass`):**
  - **Compact (`< 600.dp`, phones & narrow multi-window):** Edge-to-edge resizable `ModalBottomSheet` (`PartiallyExpanded` → `Expanded`) with top pill search bar (auto-expanding the sheet on search focus), horizontal shape-morphing category filter chips, and an unobstructed full-bleed `22.dp` nested canvas card (no bottom dock blocking emojis).
  - **Medium+ (`>= 600.dp`, unfolded foldables, tablets, desktop/ChromeOS windows):** Centered Material 3 Expressive `Dialog` hosting a nested two-pane layout—`MaterialTheme.colorScheme.background` outer shell (which maps to M3 `surfaceContainer` in normal mode and `Gray100`/`Black` in Flare's `pureColorMode`) containing a left pane with compact search bar + `SegmentedListItem` category list, and a right pane with an emphasized title header (title + count badge + close/done action) and `24.dp` rounded `surfaceContainerLowest` emoji canvas.
- **Unified, roomy presentation for both entry points:** Upgrade `ComposeScreen` off the cramped `256.dp` `Popup` onto the same adaptive Sheet/Dialog presentation while preserving continuous multi-emoji insertion; upgrade `AddReactionSheet` to support adaptive Sheet/Dialog + M3 Expressive loading (`ContainedLoadingIndicator`) and error states.
- **Instant, accurate search & normalized categories:** Search across `shortcode`, `searchKeywords`, and category `displayName` into an immediate flat deduplicated result grid; cap Recent at 24; localize Mastodon's blank `""` category to `"Other"`.
- **Long-press / hover sticker preview:** Expressive tooltip preview showing enlarged emoji + `:shortcode:` so users can inspect small-text Misskey meme stickers without permanently sacrificing grid space.
- **Smooth Misskey-scale performance:** Hoist `ProxySnapshot` once per picker, decode static Frame-0 downsampled thumbnails in the picker grid (without breaking animated emoji playback in posts), use `ContentScale.Fit` with `48.dp` touch targets, and assign stable `key`/`contentType` in `LazyVerticalGrid`.

### Non-Goals
- Modifying KMP shared presenters, database schema, or network handlers (`EmojiHandler`, `EmojiHistoryPresenter`, `AddReactionPresenter`, `EmojiDao` — Android already benefits automatically from the shared `EmojiHandler` memory cache + 30-minute TTL and `O(N)` history lookup).
- Redesigning `desktopApp` or `webApp` emoji pickers.
- Adding a Unicode system emoji keyboard, skin-tone selector, or custom emoji favorites/pinning beyond existing local usage history.
- Changing global media fetching in `proxyImageFetcherFactory()`.

### Anti-Goals
- **Never hide emojis behind collapsed accordions by default.**
- **Never crop wide custom meme emojis** with `ContentScale.Crop`.
- **Never spawn per-tile proxy coroutines or animate dozens of APNG/WebP/GIF bitmaps simultaneously** inside the picker grid.
- **Never break animated emoji playback inside timelines/posts** (static first-frame decoding must be opt-in and memory-cache-isolated from `EmojiImage`).
- **Never trap tablet/foldable users** without an explicit close/done button or fail when folding/unfolding a device while the picker is open.
- **Never break `EmptyStatesTest.emojiPickerDistinguishesAnEmptyCatalogFromNoSearchMatches`**.

---

## 3. Constraints

- **SDK & Toolchain:** Android `minSdk = 26`, `compileSdk = 37`, Compose BOM `2026.12.00` (Material 3 Expressive opted in globally in `app/build.gradle.kts`), `allWarningsAsErrors = true` (zero compiler warnings permitted), Navigation 3 (`androidx.navigation3:1.3.0-alpha04`), Coil 3 (`3.7.0`).
- **Adaptive Breakpoint System:** `FlareTheme` already provides `LocalWindowSizeClass` (`dev.dimension.flare.ui.component.platform.WindowSizeClass`: `Compact` `< 600.dp`, `Medium` `600..839.dp`, `Expanded` `840..1023.dp`, `Large` `1024..1199.dp`, `ExtraLarge` `>= 1200.dp`). `ShortcutComposeRoute` also wraps `FlareTheme`, so `LocalWindowSizeClass` is available across both main activity and share/shortcut compose flows.
- **Compose Entry Context:** All `Route.Compose.*` entries are hosted inside `DialogSceneStrategy.dialog(DialogProperties(dismissOnClickOutside = false))`. `ComposeScreen` already presents modal dialogs (`AlertDialog` for language picker) from within this dialog window cleanly; `ModalBottomSheet` and `Dialog` both create dedicated overlay windows above it.
- **Reaction Entry Context:** `Route.Status.AddReaction` uses `BottomSheetSceneStrategy` in `StatusEntryBuilder.kt`. `BottomSheetScene` implements Navigation 3's `OverlayScene<T>`, and `DeviceCornerNavEntryDecoratorTest` verifies `BottomSheetSceneStrategy.bottomSheet()` default behavior must remain unchanged for other routes.
- **Coil Decoder Pipeline (`App.kt`):** Registers `CorruptImageRetryInterceptor`, `AnimatedImageDecoder` (API 28+) / `GifDecoder` (API 26–27), `AnimatedPngDecoder`, `SvgDecoder`, `AnimatedWebPDecoder`, `VideoFrameDecoder`, and `proxyImageFetcherFactory()`, with `serviceLoaderEnabled(true)` (default), meaning `coil3-gif`'s `GifDecoderServiceLoaderTarget` runs after user-registered factories and before Coil's built-in static decoders. On API 29+, Coil provides `StaticImageDecoder` (`android.graphics.ImageDecoder`); on API 26–28, `BitmapFactoryDecoder` cannot decode animated WebP (`ANIM`/`ANMF`).
- **FlareTheme Surface Token Remapping (`Theme.kt`):** In normal mode, `FlareTheme` remaps `background = it.surfaceContainer` and `surfaceContainer = it.surfaceContainerHighest`. In `pureColorMode`, `surfaceContainer`, `surfaceContainerHigh`, `surfaceContainerHighest`, and `surfaceContainerLowest` all collapse to `White` (light) or `Gray900` (dark), while `background` and `surfaceContainerLow` retain contrast (`Gray100` light / `Black` dark). Nested surfaces must therefore use `background` / `surfaceContainerLow` for outer containers and `surfaceContainerLowest` for inner cards so contrast holds across both normal and pure-color themes.
- **Custom Emoji Data Shapes:**
  - Mastodon: uncategorized emojis arrive under key `""`; `shortcode` is `:name:`, `insertText` is `" :name: "`.
  - Misskey: 20–50+ categories, 500–2,000+ custom emojis including APNG, animated WebP, GIF, and wide text stickers.
  - VVO (Weibo): named Chinese categories, bracketed `[shortcode]`.
  - `EmojiDao.getHistory` has no SQL limit; UI must cap Recent display to 24.
- **Testing:** `app` supports fast JVM unit tests (`./gradlew :app:testDebugUnitTest` with JUnit + Robolectric) and instrumented Compose tests (`app/src/androidTest/...`, including `EmptyStatesTest.kt`).

---

## 4. Approaches Considered

Three authentic Material 3 Expressive designs (for both Phone Compact and Tablet/Foldable Medium+) were prototyped interactively in `android-m3-expressive-v2.html` and compared:

### Approach 1 (Rejected): Bottom Vibrant `HorizontalFloatingToolbar` + Detached Search FAB + Tonal Group Cards
- **Phone:** Bottom thumb-zone Vibrant `HorizontalFloatingToolbar` (icon-only category pills) + detached squircle Search FAB that morphs into a bottom search bar, over stacked `24.dp` tonal group cards.
- **Large Screen:** Top pill search bar + left Vibrant `VerticalFloatingToolbar` + multi-column tonal group cards.
- **Trade-offs:** Highest thumb reachability on phones, but icon-only category tabs lose text readability on multi-pack servers and require an extra tap to reveal search.

### Approach 2 (Selected): Shape-Morphing Category Chips (Phone) + Nested Two-Pane Segmented Drawer (Large Screen)
- **Phone:** Top pill search bar + horizontally scrollable shape-morphing category filter chips (`CircleShape` → `12.dp` `primaryContainer` squircle on select) + unobstructed full-bleed `22.dp` nested `surfaceContainerLowest` canvas card (no bottom dock covering emojis).
- **Large Screen:** Nested M3 Expressive two-pane `Dialog` (`surfaceContainer` outer `28.dp` shell) with left search + `SegmentedListItem` text+icon category drawer (`204.dp`) and right `24.dp` `surfaceContainerLowest` canvas featuring an emphasized title/count header and close/done button.
- **Trade-offs:** Category names are 100% readable in text on both phones and tablets, search is immediately visible without extra taps, the grid canvas is completely unobstructed on phones, and the tablet two-pane nested surfaces leverage Flare's existing `SegmentedListItem` / `segmentedShapes2` idiom. On phones, reaching top chips requires upper-sheet reach, mitigated by opening in `PartiallyExpanded` half-sheet height (~50% viewport).

### Approach 3 (Rejected): Quick Recent Hero Strip + Visual 2×2 Pack Switcher / Tablet Three-Zone Live Inspector
- **Phone:** Top `primaryContainer` quick-recent horizontal strip + bottom split pill (current pack switcher opening a 2×2 4-thumbnail overview grid + Search FAB).
- **Large Screen:** Three-zone layout adding a permanent `156.dp` right-side Live Inspector card.
- **Trade-offs:** Strong for discovering small-text Misskey packs, but adds layout complexity and sacrifices horizontal grid columns on `Medium` (600–840dp) foldables/tablets. Long-press/hover tooltip preview captures the sticker-inspection benefit without losing grid columns.

### Decision Rationale
The user selected **Approach 2**, valuing clear text-readable category navigation on both form factors, an unobstructed emoji grid on phones, and the structured Material 3 Expressive nested two-pane Segmented Drawer on large screens.

---

## 5. Detailed Design

### 5.1 Adaptive Presentation & Entry Points

#### A. Breakpoint Rule (Our Call)
- Determine layout mode from `LocalWindowSizeClass.current`:
  - `WindowSizeClass.Compact` (`< 600.dp`) → **Compact (Phone) Mode**: `ModalBottomSheet` + single-pane shape-morphing chip layout.
  - `WindowSizeClass.Medium`, `Expanded`, `Large`, `ExtraLarge` (`>= 600.dp`) → **Expanded (Large-Screen) Mode**: centered M3 Expressive `Dialog` + nested two-pane Segmented Drawer layout.
- `EmojiPicker` accepts an optional `isExpandedLayout: Boolean = LocalWindowSizeClass.current != WindowSizeClass.Compact` (defaulted so existing callers and tests remain backward-compatible and Compose tests can override either `LocalWindowSizeClass` or `isExpandedLayout`).

#### B. Reaction Picker (`Route.Status.AddReaction` & `AddReactionSheet.kt` & `BottomSheetSceneStrategy.kt`)
- **Adaptive `BottomSheetSceneStrategy` (Our Call):**
  - Extend `BottomSheetSceneStrategy.bottomSheet(...)` with optional `adaptiveDialog: Boolean = false` and `dialogProperties: DialogProperties = DialogProperties(usePlatformDefaultWidth = false)` (all existing routes keep `adaptiveDialog = false`, preserving 100% existing behavior and `DeviceCornerNavEntryDecoratorTest`).
  - Update `StatusEntryBuilder.kt` so `Route.Status.AddReaction` uses `BottomSheetSceneStrategy.bottomSheet(adaptiveDialog = true)`.
  - Inside `BottomSheetScene.content`:
    - Check `val useDialog = properties.adaptiveDialog && LocalWindowSizeClass.current != WindowSizeClass.Compact`.
    - When `useDialog` is `false`: render `ModalBottomSheet` with `sheetState` (`initialValue = PartiallyExpanded`, `enabledValues = setOf(Hidden, PartiallyExpanded, Expanded)`), `contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top) }` when `adaptiveDialog` is enabled (preserving status-bar / display-cutout clearance when expanded while letting the canvas extend edge-to-edge behind the bottom gesture bar), track `activeSheetState` via `DisposableEffect` so `onRemove()` calls `activeSheetState?.hide()` safely even across live fold/unfold changes, and provide a `CompositionLocal` (`LocalBottomSheetExpandRequest`) so nested screens (`AddReactionSheet` → `EmojiPicker`) can request `sheetState.expand()` when search receives focus.
    - When `useDialog` is `true`: render `Dialog(onDismissRequest = { onBack() }, properties = properties.dialogProperties)` hosting `entry.Content()`.
- **`AddReactionSheet.kt` States:**
  - `UiState.Loading`: Render an adaptive container (on Compact, a `240.dp`-tall centered `Box`; on Expanded, the `Dialog` card shell with top-trailing close button) showing Material 3 Expressive `ContainedLoadingIndicator()`.
  - `UiState.Error`: Render `ListEmptyView` (with `empty_emojis` or error feedback + close button on Expanded so users can dismiss cleanly).
  - `UiState.Success`: Render `EmojiPicker` passing `data = it.data`, `accountType = it.accountType` (fixing the bug where raw `accountType` was passed instead of resolved `EmojiData.accountType`), `dismissAction = if (isExpandedLayout) EmojiPickerDismissAction.Close(onBack) else EmojiPickerDismissAction.None`, and `onEmojiSelected = { emoji -> state.select(emoji); onBack() }` (single-tap react & dismiss; history is recorded inside `EmojiPicker` before invoking `onEmojiSelected`).

#### C. Compose Emoji Picker (`ComposeScreen.kt`)
- Replace the `Popup` + `Card(maxHeight = 256.dp, maxWidth = 384.dp)` block inside `ComposeScreen.kt` (around lines 952–994) with a hoisted `AdaptiveEmojiPickerOverlay` rendered when `state.showEmojiMenu` is true (outside the `IconButton` slot so overlay placement is clean):
  - **Compact (`< 600.dp`) (Our Call for IME handling):**
    - Tapping the emoji button calls `keyboardController?.hide()` before setting `showEmojiMenu = true` so the post editor's open keyboard yields cleanly to the half-sheet (no squeezed sheet behind the IME, and no surprise keyboard reopen when the user dismisses the picker to hit Send).
    - Present `ModalBottomSheet` with `rememberBottomSheetState(initialValue = SheetValue.PartiallyExpanded, enabledValues = setOf(SheetValue.Hidden, SheetValue.PartiallyExpanded, SheetValue.Expanded))`, `contentWindowInsets = { BottomSheetDefaults.modalWindowInsets.only(WindowInsetsSides.Top) }`, `onDismissRequest = { state.setShowEmojiMenu(false) }`, and pass `onRequestExpand = { scope.launch { sheetState.expand() } }` so focusing the picker's search field smoothly expands the sheet above the keyboard.
  - **Medium+ (`>= 600.dp`) (Our Call):** Centered `Dialog(onDismissRequest = { state.setShowEmojiMenu(false) }, properties = DialogProperties(usePlatformDefaultWidth = false))` hosting the exact same M3 Expressive two-pane shell as `AddReactionSheet`. *(Rationale: `ComposeScreen` itself lives in `DialogSceneStrategy.dialog()`, where an anchored `Popup` gets constrained by the parent dialog window and IME; a centered M3 Expressive `Dialog` gives full two-pane breathing room, scrim, and reliable Back dismissal.)*
- **Continuous multi-emoji insertion:**
  - `onEmojiSelected = state::selectEmoji` keeps the picker open (matching current Android Compose behavior and redesigned iOS behavior).
  - Configure `dismissAction = EmojiPickerDismissAction.Done { state.setShowEmojiMenu(false) }` so both phone and large-screen users see an explicit **Done** action in addition to swipe-down / scrim tap / Back dismissal.
  - Also ensure `ComposeScreen.selectEmoji` handles non-collapsed text selections cleanly via `textFieldState.edit { replace(selection.min, selection.max, emoji.insertText) }` (which inserts at cursor when collapsed and replaces selection when highlighted, advancing the cursor past the inserted text for repeated taps).

---

### 5.2 Visual Architecture (Approach 2 — Material 3 Expressive)

#### A. Phone Layout (`Compact`, `< 600.dp`)
Hosted inside `ModalBottomSheet` (`containerColor = MaterialTheme.colorScheme.surfaceContainerLow`, default M3 drag handle):

```text
╭──────────────────────────────────────────╮
│                  ──────                  │  ← M3 Drag Handle
│  [ 🔍 Search...                (×) ] Done│  ← Pill Search Bar + optional Done (Compose)
│  ┌────┐  ┌────────┐  ┌──────────┐        │  ← Shape-Morphing Filter Chips
│  │ All│  │ 🕒 Rec │  │ 😺 Missk │ ...    │     (Selected: 12dp primaryContainer;
│  └────┘  └────────┘  └──────────┘        │      Unselected: CircleShape surfaceContainerHighest)
│  ╭────────────────────────────────────╮  │
│  │  Recent                        12  │  │  ← Nested 22dp surfaceContainerLowest
│  │  [😀] [😺] [🔥] [✨] [🎉] [💯]     │  │     full-bleed edge-to-edge canvas card
│  │                                    │  │
│  │  Misskey Original              48  │  │     (NO bottom dock obstructing grid;
│  │  [🐱] [🍙] [🚀] [❤️] [🌈] [⭐]     │  │      bottom navBar inset applied inside
│  │  [🎵] [🌸] [🍀] [⚡] [🎮] [☕]     │  │      LazyVerticalGrid contentPadding)
╰──┴────────────────────────────────────┴──╯
```

- **Search Row:** `padding(horizontal = 14.dp)` + `Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp))`:
  - Custom pill `BasicTextField(state = searchTextState, lineLimits = SingleLine)` inside a `Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest)` (`heightIn(min = 44.dp)`), leading `MagnifyingGlass` (`16.dp`, `onSurfaceVariant`), placeholder `R.string.emoji_picker_search`, trailing `IconButton` with `Xmark` (`R.string.clear_search`) animated with `AnimatedVisibility(searchQuery.isNotEmpty())`.
  - Uses Compose `BasicTextField` with `TextFieldState` so `hasSetTextAction()` semantics in `EmptyStatesTest.kt` work identically, and attaches `Modifier.onFocusChanged { if (it.isFocused) onRequestExpand() }` so tapping search while `PartiallyExpanded` smoothly expands the bottom sheet above the IME (Our Call).
  - Trailing `TextButton(onClick = ...)` displaying `R.string.share_replies_done` when `dismissAction is Done`.
- **Shape-Morphing Category Chips Row:**
  - Visible only when `searchQuery.isBlank()` AND `snapshot.isMultiSection`.
  - `LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(6.dp))`.
  - Each chip renders inside a `Surface` whose `shape = RoundedCornerShape(cornerRadius)` animates via `animateDpAsState(targetValue = if (selected) 12.dp else 20.dp, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec())`, `color` animates between `primaryContainer` (selected) and `surfaceContainerHighest` (unselected), content color between `onPrimaryContainer` and `onSurfaceVariant`.
  - Chip order:
    1. `All` (`R.string.emoji_picker_category_all`)
    2. `Recent` (`R.string.emoji_picker_recent`, leading `FontAwesomeIcons.Solid.Clock`, only when `snapshot.recent.isNotEmpty()`)
    3. Each `EmojiPickerCategory` (leading `18.dp` static thumbnail of `category.representative` + single-line `category.displayName`).
  - Uses `selectable` semantics (`Role.Tab` / `selected = isSelected`) for TalkBack accessibility.
- **Unobstructed Full-Bleed Canvas Card:**
  - `Surface(modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp), shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest)`.
  - Inside: `LazyVerticalGrid` with `columns = GridCells.Adaptive(minSize = 48.dp)`, `horizontalArrangement = Arrangement.spacedBy(4.dp)`, `verticalArrangement = Arrangement.spacedBy(4.dp)`, `contentPadding = PaddingValues(start = 10.dp, top = 10.dp, end = 10.dp, bottom = 16.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())`, plus `Modifier.imePadding()`.
  - When `All` is selected (and search blank): renders `Recent` (if non-empty) + every category continuously with lightweight transparent section headers (`labelMedium` SemiBold `onSurfaceVariant` + trailing count).
  - When `Recent` or a specific `Category` chip is selected (and search blank): renders that section's emojis directly at the top of the canvas (no duplicate header).
  - When searching: hides the chip row and renders flat deduplicated matching emojis directly in the canvas.

#### B. Large-Screen Layout (`Medium+`, `>= 600.dp`)
Hosted inside centered `Dialog(usePlatformDefaultWidth = false)` with `Modifier.padding(horizontal = 24.dp, vertical = 24.dp).imePadding()`:

```text
╭───────────────────────────────────────────────────────────────────╮
│  ┌──────────────────────┐  ╭───────────────────────────────────╮  │
│  │ [ 🔍 Search... (×) ] │  │  Misskey Original  [48]      Done │  │
│  │                      │  ├───────────────────────────────────┤  │
│  │ ╭──────────────────╮ │  │  [😀] [😺] [🔥] [✨] [🎉] [💯] [🐱] │  │
│  │ │ ✨ All       142 │ │  │  [🍙] [🚀] [❤️] [🌈] [⭐] [🎵] [🌸] │  │
│  │ ├──────────────────┤ │  │  [🍀] [⚡] [🎮] [☕] [🦊] [🐼] [🍓] │  │
│  │ │ 🕒 Recent     12 │ │  │  [🎨] [💡] [🔥] [✨] [🎉] [💯] [🐱] │  │
│  │ ╰──────────────────╯ │  │                                   │  │
│  │ ╭──────────────────╮ │  │                                   │  │
│  │ │ 😺 Misskey    48 │ │  │                                   │  │
│  │ ╰──────────────────╯ │  │                                   │  │
│  │ ╭──────────────────╮ │  │                                   │  │
│  │ │ 🍙 Meme       36 │ │  │                                   │  │
│  │ ├──────────────────┤ │  │                                   │  │
│  │ │ ⭐ Other      46 │ │  │                                   │  │
│  │ ╰──────────────────╯ │  │                                   │  │
│  └──────────────────────┘  ╰───────────────────────────────────╯  │
╰───────────────────────────────────────────────────────────────────╯
```

- **Outer Shell:**
  - `Surface(modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth().heightIn(min = 340.dp, max = 500.dp), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.background, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)), shadowElevation = 6.dp)`. *(Using `MaterialTheme.colorScheme.background` intentionally matches M3's `surfaceContainer` in Flare normal mode AND `Gray100`/`Black` in `pureColorMode`, preserving crisp separation against the `surfaceContainerLowest` inner search pill, segmented rows, and canvas card across every theme with zero mode-specific branching.)*
  - Inner layout: `Row(modifier = Modifier.fillMaxSize().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp))`.
  - **Single-Section / Empty Degenerate Case (Our Call):** When `snapshot.isMultiSection` is `false` (empty catalog or a server with only 1 category and no Recent history), skip the empty sidebar and render a single-pane `widthIn(max = 520.dp)` nested canvas card with top search bar + dismiss button so the dialog never displays a wasted sidebar column.
- **Left Pane (`width = 204.dp`, `Column(verticalArrangement = Arrangement.spacedBy(8.dp))`):**
  - Top pill search bar (`Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerLowest)`, `42.dp` height, leading `MagnifyingGlass`, trailing clear button).
  - Below: `LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap))` of **M3 Expressive Segmented Category Items**:
    - Uses Flare's `SegmentedListItem` with `shapes = ListItemDefaults.segmentedShapes2(index, count)` (which automatically rounds outer ends, keeps inner corners crisp, and morphs the selected row to a pill!).
    - Colors: `ListItemDefaults.segmentedColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest, selectedContainerColor = MaterialTheme.colorScheme.primaryContainer, selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer, selectedLeadingContentColor = MaterialTheme.colorScheme.onPrimaryContainer, selectedTrailingContentColor = MaterialTheme.colorScheme.onPrimaryContainer)`.
    - Each row shows:
      - Leading: `18.dp` icon (`FaceSmile` for All, `Clock` for Recent, or `20.dp` static thumbnail of `category.representative`).
      - Content: single-line ellipsized category name (`labelLarge`, `maxLines = 1`).
      - Trailing: compact item count (`labelSmall`).
    - When `searchQuery.isNotBlank()`, no sidebar item is marked `selected`; clicking any sidebar item clears `searchTextState`, selects that filter, and scrolls the right grid to `0`.
- **Right Pane (`Modifier.weight(1f).fillMaxHeight()`):**
  - Nested `Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLowest)`.
  - **Emphasized Header Bar (`padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp)`):**
    - Leading: active section title (`titleMedium` SemiBold, single-line ellipsized) — active category name, `"All"`, `"Recent"`, or search query heading — plus a `secondaryContainer` count pill (`CircleShape`, `labelSmall` SemiBold) showing the visible emoji count.
    - Trailing:
      - `EmojiPickerDismissAction.Done`: compact `FilledTonalButton` / pill (`R.string.share_replies_done`).
      - `EmojiPickerDismissAction.Close`: circular `IconButton` with `Xmark` (`contentDescription = R.string.session_challenge_close`).
  - Hairline divider (`HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))`).
  - `LazyVerticalGrid(columns = GridCells.Adaptive(minSize = 48.dp), contentPadding = PaddingValues(12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp))`.

---

### 5.3 Emoji Tile, Long-Press Preview & Accessibility

- **Tile Geometry & Content:**
  - `48.dp × 48.dp` minimum touch target (`aspectRatio(1f)` within the adaptive grid cell, minimum `48.dp`).
  - Clipped to `RoundedCornerShape(14.dp)` for M3 Expressive ripple and hover state.
  - Inner emoji rendered at `32.dp` (or `fillMaxSize().padding(6.dp)`) with `ContentScale.Fit` so tall or wide custom text stickers are never cropped.
  - Semantics `contentDescription = emoji.shortcode`.
- **Long-Press / Hover Preview Tooltip (Our Call):**
  - Wrap each tile with Material 3 `TooltipBox` (`TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above)`, `rememberTooltipState()`, `enableUserInput = true` which automatically responds to long-press on touch devices and pointer hover on tablets/ChromeOS!).
  - Tooltip content (`PlainTooltip` or custom tonal `Surface(shape = RoundedCornerShape(18.dp), tonalElevation = 4.dp, shadowElevation = 4.dp)`): renders a `64.dp` enlarged preview (`ContentScale.Fit`) + `:shortcode:` (`labelMedium` monospace/medium) so users can inspect small-text Misskey stickers effortlessly.
- **Selection Behavior:**
  - Tapping a tile calls `state.addHistory(emoji)` and `onEmojiSelected(emoji)` uniformly across Recent, category, and search grids.
  - Selection never mutates the currently rendered `Recent` list mid-session (already guaranteed by `EmojiHistoryPresenter`'s one-shot load).

---

### 5.4 Pure-Kotlin Catalog & State Model (`EmojiPickerCatalog.kt`)

Extract pure, UI-independent catalog/filtering logic into `app/src/main/java/dev/dimension/flare/ui/component/EmojiPickerCatalog.kt` (unit-testable with JUnit on JVM without needing Compose or Android runtime):

```kotlin
internal const val EMOJI_PICKER_MAX_RECENT_COUNT = 24

internal sealed interface EmojiPickerFilter {
    data object All : EmojiPickerFilter
    data object Recent : EmojiPickerFilter
    data class Category(val id: String) : EmojiPickerFilter
}

internal data class EmojiPickerCategory(
    val id: String,
    val displayName: String,
    val emojis: ImmutableList<UiEmoji>,
    val representative: UiEmoji,
)

internal data class EmojiPickerSnapshot(
    val recent: ImmutableList<UiEmoji>,
    val categories: ImmutableList<EmojiPickerCategory>,
    val totalEmojiCount: Int,
) {
    val isMultiSection: Boolean
        get() = categories.size > 1 || (recent.isNotEmpty() && categories.isNotEmpty())
}
```

Rules:
1. **Recent normalization:** Cap `history` to first `24` items, deduplicated by `shortcode` preserving order.
2. **Category normalization:**
   - Drop empty categories (`emojis.isEmpty()`).
   - Map blank/whitespace-only keys (Mastodon `""`) to `otherCategoryLabel` (using a canonical category `id` like `"__uncategorized__"` or normalized display name, merging safely if multiple blank keys exist so category IDs remain unique).
   - Preserve server category ordering.
   - `representative` is `emojis.first()`.
3. **Search (`search(snapshot, query)`):**
   - Trim `query`; if empty, return null/unused (caller renders normal filtered view).
   - Case-insensitive substring match against `emoji.shortcode`, any item in `emoji.searchKeywords`, OR `category.displayName`.
   - Flatten across all categories and deduplicate by `shortcode` (first match wins).
4. **Filter resolution (`resolveFilter(snapshot, current)`):**
   - If `current == Recent` and `snapshot.recent.isEmpty()`, fall back to `All`.
   - If `current is Category` and no category matches `current.id`, fall back to `All`.
   - Otherwise keep `current`.
5. **Empty-state semantics:**
   - Blank search + `snapshot.totalEmojiCount == 0 && snapshot.recent.isEmpty()` → `R.string.empty_emojis`.
   - Non-blank search + empty search results → `R.string.empty_emoji_search`.

---

### 5.5 Android Performance & Coil Static-First-Frame Pipeline

1. **Hoist `ProxySnapshot` once per picker (`EmojiPicker.kt`):**
   - Resolve `val sampleMedia = remember(data) { data.values.firstOrNull()?.firstOrNull()?.media }` and call `val proxyRoute = rememberMediaProxySnapshot(sampleMedia)` **once** at the root of `EmojiPicker`.
   - Pass `proxySnapshot: ProxySnapshot?` and `isProxyReady: Boolean` into `EmojiPickerTileImage`.
   - Eliminates `O(N)` `produceState` coroutines, `O(N)` `ProxyNetwork.changes` subscriptions, and the 1-frame empty-request flicker on every recycled cell!
2. **Opt-in Coil `staticFirstFrame` extra & ServiceLoader-safe short-circuiting decoder (`compose-ui/.../MediaImageRequest.kt` + `App.kt` + `AnimatedPngDecoder.kt` + `AnimatedWebPDecoder.kt`):**
   - Add `private val staticFirstFrameKey = Extras.Key(false)`, `public fun ImageRequest.Builder.staticFirstFrame(enable: Boolean): ImageRequest.Builder`, and `public val Options.staticFirstFrame: Boolean` in `compose-ui/src/commonMain/kotlin/dev/dimension/flare/ui/component/MediaImageRequest.kt`.
   - Keep `serviceLoaderEnabled(true)` unchanged in `App.kt` (zero global impact on `coil-video`, `coil-network-ktor3`, or non-emoji callers).
   - Because `coil3-gif` registers `GifDecoderServiceLoaderTarget` via `ServiceLoader` (which runs *after* user-registered factories and *before* Coil's built-in static decoders), returning `null` alone would still animate GIFs and Animated WebPs via ServiceLoader. To defeat this cleanly:
     - Wrap `AnimatedImageDecoder.Factory` / `GifDecoder.Factory` in `App.kt` with a bypass factory returning `null` when `options.staticFirstFrame == true`.
     - In `AnimatedPngDecoder.Factory.create`: return `null` when `options.staticFirstFrame == true` (PNG/APNG Frame 0 decodes cleanly on all API levels 26+).
     - In `AnimatedWebPDecoder.Factory.create`: return `null` when `options.staticFirstFrame == true && Build.VERSION.SDK_INT >= 29` (on API 26–28, `BitmapFactoryDecoder` cannot decode `ANIM`/`ANMF` Animated WebP chunks, so API 26–28 keeps `AnimatedWebPDecoder` active rather than rendering blank).
     - Keep `SvgDecoder.Factory()` active regardless of `staticFirstFrame` so vector emojis still render.
     - Register a dedicated `StaticFirstFrameDecoder.Factory` in `App.kt` **immediately after `AnimatedWebPDecoder.Factory()`** (so `SvgDecoder.Factory()` handles vector emojis first, API 26–28 `AnimatedWebPDecoder` still catches animated WebP safely, and `StaticFirstFrameDecoder.Factory` intercepts all remaining static-eligible rasters before ServiceLoader targets): when `options.staticFirstFrame == false`, it returns `null` immediately; when `options.staticFirstFrame == true`, it delegates directly to Coil's `StaticImageDecoder.Factory()` on API 29+ (`android.graphics.ImageDecoder`, decoding Frame 0 of PNG/APNG/GIF/WebP/Animated WebP as a downsampled hardware `Bitmap`) and `BitmapFactoryDecoder.Factory()` on API 26–28 (decoding Frame 0 of PNG/APNG/GIF/static WebP).
   - Result: picker thumbnails decode **only Frame 0** sized to exact thumbnail pixels (`Size(px, px)`, `Scale.FIT`, `Precision.INEXACT`) without letting `GifDecoderServiceLoaderTarget` animate them, while timeline `EmojiImage` animations stay 100% untouched!
3. **Cache Isolation & Shared Disk Cache (`EmojiPickerTileImage`):**
   - `diskCacheKey(media.cacheKey)` (shared with `EmojiImage` — zero duplicate downloads!).
   - `memoryCacheKey("${proxySnapshot?.key.orEmpty()}|${media.cacheKey}|static_$sizePx")` (isolated from animated timeline drawables and size-keyed between `20.dp` chip icons, `32.dp` grid tiles, and `64.dp` tooltip previews!).
   - `crossfade(false)` for crisp instant recycling; subtle placeholder uses `MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)` (rounded tile shape, visible cleanly on both normal and `pureColorMode` themes) instead of harsh `ColorPainter(outline)`.
4. **Stable `LazyVerticalGrid` keys & `contentType`:**
   - Every grid header (`key = "header_$sectionId"`, `contentType = "header"`), emoji item (`key = "${sectionId}_${emoji.shortcode}_$index"`, `contentType = "emoji"`), and empty state (`key = "empty"`, `contentType = "empty"`) uses deterministic unique keys so Compose reuses item compositions efficiently and never crashes if the same emoji appears in both `Recent` and a category.

---

### 5.6 Localization

Reuse existing strings in `app/src/main/res/values/strings.xml`:
- `emoji_picker_recent`, `emoji_picker_search`, `clear_search`, `empty_emojis`, `empty_emoji_search`, `share_replies_done`, `session_challenge_close`.

Add two new emoji-picker-specific strings to `app/src/main/res/values/strings.xml` and `app/src/main/res/values-zh-rCN/strings.xml`:
- `emoji_picker_category_all`: `"All"` / `"全部"`
- `emoji_picker_category_other`: `"Other"` / `"其他"`

---

## 6. What Is Left to the Builder

- Exact file split of UI subcomponents (e.g., keeping catalog/state in `EmojiPickerCatalog.kt`, image tile in `EmojiPickerTileImage.kt` or inside `EmojiPicker.kt`, and adaptive overlay wrapper in `EmojiPicker.kt` or `AdaptiveEmojiPickerDialog.kt`).
- Exact spacing/typography fine-tuning within M3 Expressive tokens (e.g., `44.dp` vs `46.dp` search pill height, tooltip fade timing).
- Concrete unit test and Compose UI test file organization (`EmojiPickerCatalogTest.kt` in `app/src/test/...`, `StaticFirstFrameDecoderTest.kt` if practical, and Compose UI tests in `app/src/androidTest/...` alongside `EmptyStatesTest.kt`).
- Whether `ComposeScreen` hoists the `ModalBottomSheet` / `Dialog` inside `ComposeScreen` directly or via a small private helper composable.

---

## 7. Verification Plan

1. **JVM Unit Tests (`./gradlew :app:testDebugUnitTest`):**
   - `EmojiPickerCatalogTest`: Recent cap at 24 & deduplication, Mastodon `""` normalization & merging, empty-category dropping, case-insensitive search across `shortcode`/`searchKeywords`/`displayName` with deduplication, `resolveFilter` fallback when category/recent disappears, `isMultiSection` detection.
   - `StaticFirstFrameDecoderTest` (Robolectric): verify against `App`'s real `ImageLoader` component chain (with `serviceLoaderEnabled(true)`) that a GIF / APNG request with `staticFirstFrame(true)` short-circuits before `GifDecoderServiceLoaderTarget` into a static `BitmapImage`, while `staticFirstFrame(false)` preserves animated decoding.
2. **Shared KMP Tests (`./gradlew :shared:jvmTest --tests "...EmojiHandlerTest"`):** ensure zero regressions.
3. **Compile & Lint Check (`./gradlew :app:compileDebugKotlin :app:compileDebugAndroidTestKotlin`):** verify zero warnings under `allWarningsAsErrors = true` and verify `EmptyStatesTest.kt` compiles cleanly.
4. **Instrumented / Emulator Verification (when emulator/device available):**
   - Verify `EmptyStatesTest.emojiPickerDistinguishesAnEmptyCatalogFromNoSearchMatches` passes.
   - Visually verify on both phone emulator (`Compact`) and tablet/resizable emulator (`Medium`/`Expanded`) in both Reaction and Compose flows, light & dark themes, and with real Misskey/Mastodon custom emojis.
