# Android Compose Redesign (Adaptive M3 Expressive Full-Screen Dialog) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Build a reusable Material 3 Adaptive Full-Screen Dialog container (`FullScreenDialogSceneStrategy` + `AdaptiveFullScreenDialogScaffold`) and redesign Android Compose (Scheme A: App Bar Subtitle multi-account switcher, pure writing canvas without standalone visibility bar or draft button, and bottom `DockedToolbar`), including `ShortcutComposeActivity`, Compact bottom-bar suppression, and Tablet Deck-mode forwarding.

**Architecture:** Compact windows (`< 600dp`) render `Route.Compose.*` as a native Navigation 3 full-screen `Scene` (`SinglePaneSceneStrategy`) with `NavigationSuiteScaffold2` hiding bottom navigation & `PodcastFAB`; Medium+ windows (`>= 600dp`) render `Route.Compose.*` as a `FullScreenDialogScene` (`OverlayScene`) hosting a centered `max 560dp` / `28dp` rounded `Dialog` over the live timeline. `AdaptiveFullScreenDialogScaffold` adapts header/footer placement (`Post` in top header on Compact -> bottom-right dialog footer on Medium+), while `producePresenter(key = "compose")` backed by Navigation 3's `ViewModelStoreNavEntryDecorator` preserves full draft state across fold/unfold transitions.

**Tech Stack:** Kotlin, Jetpack Compose (`compose-bom = 2026.12.00`, Material 3 `1.5.0` Expressive), Navigation 3 (`1.3.0-alpha04`), PreCompose Molecule, JUnit 4, Compose UI Test (`androidTest` on `medium_phone` & `medium_tablet` AVDs), `ktlint`.

**Spec:** [docs/superpowers/specs/2026-12-22-android-compose-redesign-design.md](../specs/2026-12-22-android-compose-redesign-design.md)

## Global Constraints

- `app/build.gradle.kts` enables `allWarningsAsErrors = true` (`-Werror`) and global `ExperimentalMaterial3ExpressiveApi` opt-in; zero compiler warnings permitted.
- Pass `-Dkotlin.daemon.jvmargs=-Xmx6g` on `./gradlew` build/test invocations to avoid Kotlin daemon OOM.
- Never use deprecated `rememberModalBottomSheetState(skipPartiallyExpanded = true)` — use `rememberBottomSheetState(initialValue = SheetValue.Expanded, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))`.
- `TextField(state: TextFieldState, ...)` uses `lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4)` (not `minLines`).
- `ToggleButton` uses `ToggleButtonDefaults.colors(...)` and `ToggleButtonShapes(shape, pressedShape, checkedShape)`.
- Do not modify `shared` public APIs (keep SKIE / Web / iOS untouched).
- Preserve contrast in both normal `FlareTheme` and `pureColorMode` (pure white/black OLED) via `1.dp` `outlineVariant` dividers/borders.
- Always run `./gradlew :app:ktlintFormat && ./gradlew :app:ktlintCheck :desktopApp:ktlintCheck` and re-compile after formatting.

## Review Focus

- **Single-entry backStack with `FullScreenDialogSceneStrategy`:** Passing a 1-entry stack (`entries.size == 1`) on Medium+ must return `null` instead of building an `OverlayScene` with empty `overlaidEntries` (which crashes `rememberSceneState`). Covered by `FullScreenDialogSceneStrategyTest`.
- **Two accounts sharing the same username across different hosts (`@tlaster@misskey.io` vs `@tlaster@mastodon.social`):** 2-account subtitle summary must fall back to full `handle.display` rather than ambiguous `"@tlaster · @tlaster"`. Covered by `ComposeAccountSummaryTest`.
- **Anti-jump account picker ordering & last-account invariant:** Toggling checkboxes inside `ComposeAccountPickerOverlay` must not re-sort rows while open, and unchecking the sole remaining selected account must remain disabled. Covered by `ComposeAccountSummaryTest` & `AdaptiveComposeDialogTest`.
- **Compact BottomBar / `PodcastFAB` overlap & Tablet Deck-mode trapping:** Compact full-screen Compose must hide `NavigationSuiteScaffold2`'s bottom chrome, and Tablet Deck columns must forward `Route.Compose.*` to root `navigate`. Covered in Task 4 & `AdaptiveComposeDialogTest`.
- **Unsaved content dismissal via Back & hardware `Escape` on Medium+ `Dialog`:** `dismissOnBackPress = false` + outer `BackHandler` inside `Dialog` ensures `BackHandler(state.hasTextContent)` shows `"Save draft?"` with `"Save"` / `"Discard"` instead of silently closing. Covered in `AdaptiveComposeDialogTest`.

---

### Task 1: Reusable `FullScreenDialogSceneStrategy` + Unit Tests

**Files:**
- Create: `app/src/main/java/dev/dimension/flare/ui/component/FullScreenDialogSceneStrategy.kt`
- Test: `app/src/test/java/dev/dimension/flare/ui/component/FullScreenDialogSceneStrategyTest.kt`

**Interfaces:**
- Consumes: `androidx.navigation3.runtime.NavEntry`, `androidx.navigation3.scene.OverlayScene`, `androidx.navigation3.scene.SceneStrategy`, `androidx.activity.compose.BackHandler`, `androidx.lifecycle.compose.LocalLifecycleOwner`, `androidx.lifecycle.compose.rememberLifecycleOwner`
- Produces:
  - `internal data class FullScreenDialogProperties(val dialogProperties: DialogProperties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false, usePlatformDefaultWidth = false))`
  - `internal class FullScreenDialogSceneStrategy<T : Any>(private val isCompact: Boolean) : SceneStrategy<T>`
  - `FullScreenDialogSceneStrategy.fullScreenDialog(dialogProperties: DialogProperties = ...): Map<String, Any>`

- [ ] **Step 1: Write failing unit tests in `FullScreenDialogSceneStrategyTest.kt`**

```kotlin
class FullScreenDialogSceneStrategyTest {
    @Test fun returnsNullOnCompactEvenWhenAnnotatedWithMultipleEntries()
    @Test fun returnsNullOnMediumWhenOnlySingleEntryOnStack()
    @Test fun returnsNullOnMediumWhenLastEntryLacksFullScreenDialogMetadata()
    @Test fun returnsOverlaySceneOnMediumWhenAnnotatedWithUnderlyingEntry()
    @Test fun sceneEqualityUsesContentKeysRatherThanNavEntryIdentity()
}
```
Verify:
- `isCompact = true` with 2 entries (last annotated with `fullScreenDialog()`) -> `calculateScene` returns `null`.
- `isCompact = false` with 1 annotated entry -> `calculateScene` returns `null`.
- `isCompact = false` with 2 entries (last unannotated) -> `calculateScene` returns `null`.
- `isCompact = false` with `[homeEntry, composeEntry]` -> returns `OverlayScene` with `key == composeEntry.contentKey`, `entries == listOf(composeEntry)`, `previousEntries == listOf(homeEntry)`, `overlaidEntries == listOf(homeEntry)`.
- Two scenes built from freshly constructed `NavEntry` instances carrying identical `contentKey`s and metadata are equal and produce identical `hashCode()`.

- [ ] **Step 2: Run unit test to verify it fails**

Run: `./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:testDebugUnitTest --tests "dev.dimension.flare.ui.component.FullScreenDialogSceneStrategyTest"`
Expected: FAIL (unresolved reference `FullScreenDialogSceneStrategy`).

- [ ] **Step 3: Implement `FullScreenDialogSceneStrategy.kt`**

Implement `FullScreenDialogProperties`, `FullScreenDialogScene<T : Any> : OverlayScene<T>`, and `FullScreenDialogSceneStrategy<T : Any>(private val isCompact: Boolean)` in `app/src/main/java/dev/dimension/flare/ui/component/FullScreenDialogSceneStrategy.kt`:
- Return `null` if `isCompact || entries.size <= 1` or `lastEntry.metadata[FULL_SCREEN_DIALOG_KEY]` is not `FullScreenDialogProperties`.
- Inside `FullScreenDialogScene.content`: capture `val lifecycleOwner = rememberLifecycleOwner()` outside `Dialog`; render `Dialog(onDismissRequest = onBack, properties = properties.dialogProperties)` containing `CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner)` -> outer `BackHandler { onBack() }` -> `Box(modifier = Modifier.padding(24.dp).imePadding()) { entry.Content() }`.
- Compare `key`, `previousEntries.map { it.contentKey }`, `overlaidEntries.map { it.contentKey }`, `entry.contentKey`, and `properties` in `equals`/`hashCode`.

- [ ] **Step 4: Run unit tests to verify PASS**

Run: `./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:testDebugUnitTest --tests "dev.dimension.flare.ui.component.FullScreenDialogSceneStrategyTest"`
Expected: PASS (5/5 tests).

- [ ] **Step 5: Commit Task 1**

```bash
git add app/src/main/java/dev/dimension/flare/ui/component/FullScreenDialogSceneStrategy.kt app/src/test/java/dev/dimension/flare/ui/component/FullScreenDialogSceneStrategyTest.kt
git commit -m "feat(android): add adaptive FullScreenDialogSceneStrategy for Navigation 3"
```

---

### Task 2: Pure Multi-Account Summary, Batch Selection Helpers, Character Progress & Strings + Unit Tests

**Files:**
- Create: `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeAccountSummary.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Modify: `app/src/main/res/values-zh-rCN/strings.xml`
- Test: `app/src/test/java/dev/dimension/flare/ui/screen/compose/ComposeAccountSummaryTest.kt`

**Interfaces:**
- Consumes: `UiProfile`, `UiHandle`, `MicroBlogKey`
- Produces:
  - `internal data class ComposeAccountSummary(val visibleAvatars: List<UiProfile>, val overflowCount: Int, val label: String)`
  - `internal val UiHandle.shortComposeLabel: String`
  - `internal fun formatComposeAccountSummary(selectedProfiles: List<UiProfile>, selectAccountsFallback: String, multiSummaryFormat: (firstHandle: String, totalCount: Int) -> String): ComposeAccountSummary`
  - `internal fun orderAccountsForPicker(accounts: List<UiProfile>, initialSelectedKeys: Set<MicroBlogKey>): List<UiProfile>`
  - `internal fun applySingleAccountSelection(targetKey: MicroBlogKey, currentSelectedKeys: Set<MicroBlogKey>, toggleAccount: (MicroBlogKey) -> Unit)`
  - `internal fun applySelectAllAccounts(allKeys: List<MicroBlogKey>, currentSelectedKeys: Set<MicroBlogKey>, toggleAccount: (MicroBlogKey) -> Unit)`
  - `internal fun applyKeepFirstAccount(currentSelectedKeys: List<MicroBlogKey>, toggleAccount: (MicroBlogKey) -> Unit)`
  - `internal fun composeCharacterProgress(remaining: Int, maxLength: Int?): Float?`

- [ ] **Step 1: Write failing unit tests in `ComposeAccountSummaryTest.kt`**

Test cases:
- `emptySelectionReturnsFallbackAndNoAvatars`
- `singleAccountReturnsFullDisplayHandle` (`@tlaster@misskey.io` and Bluesky `@flareapp.bsky.social`)
- `twoAccountsWithDistinctUsernamesReturnsShortLabels` (`@tlaster · @shinobu_dev`)
- `twoAccountsWithSameUsernameDifferentHostsFallsBackToFullDisplay` (`@tlaster@misskey.io · @tlaster@mastodon.social`)
- `sixAccountsCapsVisibleAvatarsAtThreeWithOverflowThreeAndFormattedLabel` (`visibleAvatars.size == 3`, `overflowCount == 3`, label uses `multiSummaryFormat("@tlaster", 6)`)
- `orderAccountsForPickerPinsInitialSelectedFirstPreservingRelativeOrder`
- `applySingleAccountSelectionAddsTargetBeforeRemovingOthersSoCountNeverDropsToZero` (verify with fake state enforcing `size == 1` guard identical to `ComposePresenter.selectAccount`, including switching from `[a, b]` to `c`, switching from `[a, b]` to `a`, and no-op when `[a]` to `a`)
- `applySelectAllAccountsTogglesOnlyUnselectedKeys`
- `applyKeepFirstAccountRemovesAllAfterFirst`
- `composeCharacterProgressClampsAndHandlesNullOrNonPositiveMaxLength`

- [ ] **Step 2: Run unit test to verify it fails**

Run: `./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:testDebugUnitTest --tests "dev.dimension.flare.ui.screen.compose.ComposeAccountSummaryTest"`
Expected: FAIL (unresolved references).

- [ ] **Step 3: Implement pure logic in `ComposeAccountSummary.kt` and add strings to `strings.xml` & `values-zh-rCN/strings.xml`**

Add strings:
- `compose_post`: `"Post"` / `"发布"`
- `compose_accounts_summary_many`: `"%1$s (%2$d accounts)"` / `"%1$s 等 %2$d 个账号"`
- `compose_account_picker_title`: `"Posting accounts (%1$d/%2$d)"` / `"发布账号 (%1$d/%2$d)"`
- `compose_account_picker_hint`: `"Tap to switch · Check to cross-post"` / `"点账号单切 · 勾选复选框多账号同步"`
- `compose_accounts_single_only`: `"Single account"` / `"仅单账号"`
- `compose_accounts_select_all`: `"Select all (%1$d)"` / `"全选 (%1$d)"`
- `compose_alt_add`: `"+ ALT"` / `"+ ALT"`
- `compose_language_fallback`: `"Lang"` / `"语言"`

Implement all pure functions in `ComposeAccountSummary.kt` (UI composables will be added in Task 3).

- [ ] **Step 4: Run unit tests to verify PASS**

Run: `./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:testDebugUnitTest --tests "dev.dimension.flare.ui.screen.compose.ComposeAccountSummaryTest"`
Expected: PASS.

- [ ] **Step 5: Commit Task 2**

```bash
git add app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeAccountSummary.kt app/src/test/java/dev/dimension/flare/ui/screen/compose/ComposeAccountSummaryTest.kt app/src/main/res/values/strings.xml app/src/main/res/values-zh-rCN/strings.xml
git commit -m "feat(android): add multi-account compose summary, selection helpers, and strings"
```

---

### Task 3: Reusable `AdaptiveFullScreenDialogScaffold` & M3 Expressive Compose Subcomponents

**Files:**
- Create: `app/src/main/java/dev/dimension/flare/ui/component/AdaptiveFullScreenDialogScaffold.kt`
- Create: `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeComponents.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeAccountSummary.kt` (add `ComposeCappedAvatarCluster`, `ComposeAccountSubtitle`, `ComposeAccountPickerOverlay`, `ComposeAccountAvatar`)

**Interfaces:**
- Consumes: Task 2 pure helpers (`ComposeAccountSummary`, `orderAccountsForPicker`, `composeCharacterProgress`, strings), `ListItemDefaults.segmentedShapes2`, `ButtonGroupDefaults.ConnectedSpaceBetween`, `ToggleButton`, `SegmentedListItem`, `MaterialTheme.typography.*Emphasized`, `MaterialTheme.motionScheme.fastSpatialSpec()`, `StatusVisibilityComponent`, `CommonStatusComponent`, `RichText`, `AvatarComponent`, `TabIcon`.
- Produces:
  - `AdaptiveFullScreenDialogScaffold(...)` (with stable semantics/test tags optional or accessible roles for header/footer/dismiss)
  - `ComposeAccountSubtitle(summary: ComposeAccountSummary, showChevron: Boolean, ringColor: Color, modifier: Modifier = Modifier)`
  - `ComposeAccountPickerOverlay(accounts: List<UiProfile>, selectedKeys: Set<MicroBlogKey>, isExpandedLayout: Boolean, onSelectSingle: (MicroBlogKey) -> Unit, onToggleAccount: (MicroBlogKey) -> Unit, onSelectAll: () -> Unit, onKeepFirstOnly: () -> Unit, onDismiss: () -> Unit)`
  - `ExpressiveToolToggleButton(checked: Boolean, onClick: () -> Unit, contentDescription: String, enabled: Boolean = true, checkedContainerColor: Color = ..., checkedContentColor: Color = ..., content: @Composable () -> Unit)`
  - `ComposeCharacterCounter(remaining: Int, maxLength: Int?, modifier: Modifier = Modifier)`
  - `ComposeCwCard(...)`, `ComposeMediaStrip(...)`, `ComposePollCard(...)`, `ComposeReplyCard(...)`, `ComposeReplyRestrictionTool(...)`

- [ ] **Step 1: Implement `AdaptiveFullScreenDialogScaffold.kt`**

Exact spec values:
- Compact (`isDialog == false`): `Surface(fillMaxSize(), RectangleShape, containerColor)`; header `statusBarsPadding().heightIn(min = 64.dp)` with leading `IconButton(Xmark)` + start-aligned `title` (`titleLargeEmphasized`) / optional `subtitle` (clickable block `heightIn(min = 48.dp)` when `onSubtitleClick != null`, `Role.Button`) + trailing `primaryAction`; `1.dp` `outlineVariant.copy(alpha = 0.45f)` divider; scrollable body `weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)`; divider + `Surface(bottomBarColor)` `DockedToolbar` (`navigationBarsPadding().imePadding()`, `heightIn(min = 64.dp)`) with horizontally scrollable `bottomBarLeading` (`weight(1f)`) and pinned `bottomBarTrailing`.
- Medium+ (`isDialog == true`): `Surface(widthIn(min = 280.dp, max = 560.dp).heightIn(min = 360.dp, max = 600.dp).fillMaxWidth(), RoundedCornerShape(28.dp), containerColor, shadowElevation = 6.dp, border = BorderStroke(1.dp, outlineVariant.copy(alpha = 0.55f)))`; header `padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 12.dp)` with `title` (`headlineSmallEmphasized`) / optional clickable `subtitle` + trailing `IconButton(Xmark)`; divider; scrollable body `padding(horizontal = 24.dp, vertical = 16.dp)`; divider; footer `Surface(bottomBarColor)` `heightIn(min = 68.dp)` with horizontally scrollable `bottomBarLeading` (`weight(1f)`) + `bottomBarTrailing` + `12.dp` gap + `primaryAction`.

- [ ] **Step 2: Add `ComposeCappedAvatarCluster`, `ComposeAccountSubtitle`, and `ComposeAccountPickerOverlay` to `ComposeAccountSummary.kt`**

- `ComposeCappedAvatarCluster`: renders `summary.visibleAvatars` (`18.dp` circles, `-6.dp` overlap, `1.5.dp` ring in `ringColor`) + `18.dp` `primaryContainer` `"+${summary.overflowCount}"` badge when `overflowCount > 0`.
- `ComposeAccountPickerOverlay`:
  - Compact: `ModalBottomSheet` with `rememberBottomSheetState(initialValue = SheetValue.Expanded, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))` and smooth `sheetState.hide()` on dismiss.
  - Medium+: `Dialog(properties = DialogProperties(usePlatformDefaultWidth = false))` wrapping `Surface(widthIn(min = 280.dp, max = 420.dp).heightIn(max = 520.dp), RoundedCornerShape(28.dp), MaterialTheme.colorScheme.background)`.
  - Capture `orderedAccountKeys` once on composition open via `remember { orderAccountsForPicker(accounts, selectedKeys).map { it.key } }` (appending any newly loaded keys if `accounts` updates) so toggling checkboxes never jumps rows.
  - Header with count title, hint, `Done` (`R.string.share_replies_done`), quick `"Single account"` / `"Select all"` pills when applicable, and `LazyColumn` of `SegmentedListItem` (`ListItemDefaults.segmentedShapes2`) with `ComposeAccountAvatar`, `RichText(user.name, maxLines = 1)`, `Text(user.handle.display, maxLines = 1)`, and trailing `Checkbox(enabled = !(isSelected && selectedKeys.size == 1))`. Row click calls `onSelectSingle(user.key)` and dismisses.

- [ ] **Step 3: Implement `ComposeComponents.kt`**

Implement:
- `ExpressiveToolToggleButton`: `40.dp` rounded surface inside `48.dp` touch target (`minimumInteractiveComponentSize()`), animated `12.dp` (checked) vs `20.dp` (unchecked) corner radius with `MaterialTheme.motionScheme.fastSpatialSpec()`.
- `ComposeCharacterCounter`: `22.dp` `Canvas` circular progress ring (`2.5.dp` stroke, `primary` -> `error` when `remaining <= 20`) + tabular remaining text (`labelMedium`), omitting ring when `composeCharacterProgress` returns `null`.
- `ComposeCwCard`, `ComposeMediaStrip` (with `20.dp` rounded cards, bottom-start `ALT` status pill + ALT `AlertDialog`, top-end remove button, and shape-morphing `ToggleButton` for sensitive media using `ToggleButtonDefaults.colors` & `ToggleButtonShapes`), `ComposePollCard` (2-row layout: Row 1 `ConnectedButtonGroup` Single/Multiple + `+` button; segmented option rows; bottom-aligned expiration `FilledTonalButton` + menu), `ComposeReplyCard` (preserving BOTH `LocalStatusBackgroundColor` AND `LocalTimelineAppearance` overrides), and `ComposeReplyRestrictionTool` (uniform `40.dp` `ExpressiveToolToggleButton` + `FlareDropdownMenu` over `ComposeReplyRestriction.entries`).

- [ ] **Step 4: Compile & check formatting**

Run: `./gradlew :app:ktlintFormat && ./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:compileDebugKotlin :app:ktlintCheck`
Expected: BUILD SUCCESSFUL, 0 warnings, 0 ktlint violations.

- [ ] **Step 5: Commit Task 3**

```bash
git add app/src/main/java/dev/dimension/flare/ui/component/AdaptiveFullScreenDialogScaffold.kt app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeComponents.kt app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeAccountSummary.kt
git commit -m "feat(android): add AdaptiveFullScreenDialogScaffold and M3 Expressive compose components"
```

---

### Task 4: Wire `ComposeScreen`, Navigation 3 Routing, Compact BottomBar Suppression, Tablet Deck Mode & `ShortcutComposeActivity`

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/route/Router.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/component/NavigationSuiteScaffold2.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/home/HomeScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/home/HomeEntryBuilder.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/home/HomeTimelineScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeEntryBuilder.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeScreen.kt`
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/compose/ShortcutComposeActivity.kt`
- Modify: `app/src/main/AndroidManifest.xml`
- Modify: `app/src/main/res/values/themes.xml`

**Interfaces:**
- Consumes: Tasks 1, 2, 3 (`FullScreenDialogSceneStrategy`, `AdaptiveFullScreenDialogScaffold`, `ComposeAccountSummary`, `ComposeComponents`).
- Produces: End-to-end redesigned Compose flow across Navigation 3 routes, Compact/Medium+ layouts, Tablet Deck mode, and `ShortcutComposeActivity`.

- [ ] **Step 1: Wire `FullScreenDialogSceneStrategy` in `Router.kt` and `ComposeEntryBuilder.kt`**

- In `Router.kt`: compute `val isCompact = LocalWindowSizeClass.current == WindowSizeClass.Compact` and `val fullScreenDialogStrategy = remember(isCompact) { FullScreenDialogSceneStrategy<NavKey>(isCompact = isCompact) }`; pass `remember(fullScreenDialogStrategy, listDetailStrategy) { listOf(fullScreenDialogStrategy, DialogSceneStrategy(), BottomSheetSceneStrategy(), listDetailStrategy) }` to `AndroidNavDisplay`.
- In `ComposeEntryBuilder.kt`: update all 5 `Route.Compose.*` entries from `DialogSceneStrategy.dialog(...)` to `FullScreenDialogSceneStrategy.fullScreenDialog()`, and remove `onOpenDraftBox` forwarding.

- [ ] **Step 2: Suppress Compact BottomBar & `PodcastFAB` during Compose, and forward Tablet Deck-mode Compose**

- In `NavigationSuiteScaffold2.kt`: add `showNavigationChrome: Boolean = true`. Gate `PodcastFAB`, bottom `NavigationBar` `AnimatedVisibility`, `LocalBottomBarHeight` bottom-bar offset, and `LocalBottomBarShowing` with `showNavigationChrome`.
- In `HomeScreen.kt`: pass `showNavigationChrome = !(LocalWindowSizeClass.current == WindowSizeClass.Compact && state.topLevelBackStack.takeSuccess()?.currentKey is Route.Compose)`.
- In `HomeEntryBuilder.kt` & `HomeTimelineScreen.kt`: add `toCompose: (Route.Compose) -> Unit = {}` to `HomeTimelineScreen` (wired to `{ navigate(it) }` in `HomeEntryBuilder.kt`), and in `HomeTimelineScreen`'s Deck-mode nested `Router.navigate`, forward `is Route.Compose -> toCompose(it)`.

- [ ] **Step 3: Refactor `ComposeScreen.kt` onto `AdaptiveFullScreenDialogScaffold` + Scheme A components**

- Pass `context.applicationContext` into `composePresenter`, collect numeric `remainingLength: UiState<Int>` and `maxTextLength: Int?` inside `composePresenter`.
- Use `rememberSaveable { mutableStateOf(false) }` for `showCloseConfirmDialog`.
- Replace legacy `Column` + `FlareTopAppBar` + `Surface` bottom bar with `AdaptiveFullScreenDialogScaffold`:
  - Title (`compose_title` / `compose_reply_title` / `compose_quote_title` / `compose_vvo_comment_title`)
  - Subtitle: `ComposeAccountSubtitle` when accounts exist (`onSubtitleClick` hides keyboard on Compact and opens `ComposeAccountPickerOverlay` only when `accounts.size > 1`)
  - Primary Action: clean single `Button` (`Text(stringResource(R.string.compose_post))`, `enabled = state.canSend`, zero standalone Draft button)
  - Body: pure borderless `TextField` (`lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4)`, `contentPadding = PaddingValues(0.dp)`, `contentReceiver(state.imageReceiver)`), `ComposeCwCard`, `ComposeMediaStrip`, `ComposePollCard`, `ComposeReplyCard` (zero standalone visibility bar)
  - Bottom `DockedToolbar`: Media, Poll, Visibility (`StatusVisibilityComponent` + `FlareDropdownMenu` with selected checkmark), Reply Restriction (`ComposeReplyRestrictionTool`), CW, Emoji (opens existing `ComposeEmojiPickerOverlay`), Language (`TextButton` with `compose_language_fallback` guard + existing `AlertDialog`), and pinned trailing `ComposeCharacterCounter`.
- Wire `showCloseConfirmDialog` with `R.string.compose_save_draft` (`Button`) and `R.string.compose_close_discard` (`TextButton`).
- Update `ShortcutComposeRoute`: Compact renders full-screen `ComposeScreen`; Medium+ wraps `ComposeScreen` in `Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)).safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center)`.

- [ ] **Step 4: Update `ShortcutComposeActivity.kt`, `AndroidManifest.xml`, and `themes.xml`**

- Add `Theme.Flare.ShortcutCompose` in `themes.xml`.
- Set `android:theme="@style/Theme.Flare.ShortcutCompose"` and `android:windowSoftInputMode="adjustResize"` on `ShortcutComposeActivity` in `AndroidManifest.xml`.
- Call `enableEdgeToEdge()` before `super.onCreate(savedInstanceState)` in `ShortcutComposeActivity.kt`.

- [ ] **Step 5: Run formatting, lint, full unit tests, and androidTest compile**

Run: `./gradlew :app:ktlintFormat && ./gradlew :app:ktlintCheck :desktopApp:ktlintCheck && ./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin`
Expected: BUILD SUCCESSFUL, all unit tests pass, 0 warnings, 0 ktlint violations.

- [ ] **Step 6: Commit Task 4**

```bash
git add app/src/main/AndroidManifest.xml app/src/main/res/values/themes.xml app/src/main/java/dev/dimension/flare/ui/route/Router.kt app/src/main/java/dev/dimension/flare/ui/component/NavigationSuiteScaffold2.kt app/src/main/java/dev/dimension/flare/ui/screen/home/HomeScreen.kt app/src/main/java/dev/dimension/flare/ui/screen/home/HomeEntryBuilder.kt app/src/main/java/dev/dimension/flare/ui/screen/home/HomeTimelineScreen.kt app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeEntryBuilder.kt app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeScreen.kt app/src/main/java/dev/dimension/flare/ui/screen/compose/ShortcutComposeActivity.kt
git commit -m "feat(android): redesign Compose screen with adaptive M3 Expressive full-screen dialog"
```

---

### Task 5: Instrumented Compose Verification on Real `medium_phone` & `medium_tablet` Emulators + Visual Screenshots

**Files:**
- Create: `app/src/androidTest/java/dev/dimension/flare/ui/screen/compose/AdaptiveComposeDialogTest.kt`

- [ ] **Step 1: Write `AdaptiveComposeDialogTest.kt`**

Cover:
1. `compactFullScreenPlacesPostButtonInTopHeaderAboveBody` — verifies `isDialog = false` fills root width (`0dp` frame), `Post` sits in header (`postBounds.top < editorBounds.top`), and `DockedToolbar` sits below body.
2. `mediumModalDialogCapsWidthAt560dpAndMovesPostButtonToBottomFooter` — verifies `isDialog = true` container width `<= 560.dp`, `Post` sits in bottom footer (`postBounds.top > editorBounds.bottom`), and close `×` stays in top header.
3. `accountPickerSingleSwitchAndMultiSelectPreserveRowOrderAndPreventUncheckingLast` — verifies 6 distinct-username accounts render capped `3 + (+3)` subtitle, opening picker shows all 6 `@handle`s without jumping when toggling checkboxes, unchecking sole remaining account is disabled, and tapping a row switches to that single account & dismisses.
4. `visibilityAndDraftAbsenceAndCloseConfirmationFlow` — verifies no standalone Draft button or visibility bar above editor, toggling Visibility inside `DockedToolbar` updates active state, and pressing Back / Close with unsaved text shows `"Save draft?"` with `"Save"` and `"Discard"`.

- [ ] **Step 2: Run instrumented tests on live `medium_phone` AND `medium_tablet` emulators**

Start `medium_phone` and `medium_tablet` via `android emulator start --headless <avd>`, run:
`./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.dimension.flare.ui.screen.compose.AdaptiveComposeDialogTest`
Expected: All tests PASS on both phone and tablet emulators.

- [ ] **Step 3: Capture real emulator screenshots & inspect visually**

Capture screenshots on `medium_phone` (Light, Dark, `pureColorMode`, 6-account Picker Sheet) and `medium_tablet` (`560dp` Modal Dialog over backdrop), inspect every screenshot via `read_file`, fix any visual polish defects if found, delete any temporary screenshot harness, and shut down headless emulators.

- [ ] **Step 4: Final formatting, tests & whole-branch review**

Run: `./gradlew :app:ktlintCheck :desktopApp:ktlintCheck && ./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin`
Commit `AdaptiveComposeDialogTest.kt` and run a fresh whole-branch code review subagent before presenting results.
