# Android Compose Redesign — Adaptive Material 3 Expressive Full-Screen Dialog

**Date:** 2026-12-22
**Branch:** `redesign_ios_emoji_picker`
**Scope:** Reusable Android Material 3 Adaptive Full-Screen Dialog infrastructure (`FullScreenDialogSceneStrategy` + `AdaptiveFullScreenDialogScaffold`) and full internal Material 3 Expressive redesign of Android Compose (Scheme A — App Bar Subtitle multi-account switcher + Pure Writing Canvas + `DockedToolbar`), including `ShortcutComposeActivity`, Compact bottom-bar suppression, and Tablet Deck-mode compose forwarding.

---

## 1. Problem & Goals

### Current Pain Points
1. **Non-adaptive container:** All 5 Compose routes (`Route.Compose.New`, `Draft`, `Reply`, `Quote`, `VVOReplyComment`) in `ComposeEntryBuilder.kt` use `DialogSceneStrategy.dialog(...)`, forcing Compose into a narrow floating dialog window even on compact phones (`< 600dp`). `ShortcutComposeActivity` uses `android:theme="@android:style/Theme.DeviceDefault.Dialog.NoActionBar"` without `enableEdgeToEdge()`, also trapping share-sheet / app-shortcut compose inside a legacy dialog frame on phones.
2. **Legacy internal UI & cluttered interactions:**
   - Top bar uses a plain `IconButton(PaperPlane)` instead of an M3 primary action button and always renders a separate `Drafts` text button whenever drafts exist.
   - Multi-account selector (`ComposeAccountSelector`) renders only overlapping avatars + a `+` icon without displaying any `@username@host`, and opens a cramped `FlareDropdownMenu`. Users with multiple accounts carrying different usernames cannot easily verify which usernames are selected.
   - Bottom bar is a plain `Surface(tonalElevation = 8.dp)` without `imePadding()` / `navigationBarsPadding()` or expressive state feedback; remaining character count overlaps the bottom-right of the `TextField`.
   - Internal form controls (CW raw `TextField` + divider, media raw `Checkbox`, poll `FilterChip`s + `OutlinedTextField`s, close dialog dismissing via `"Cancel"` instead of `"Discard"`) do not follow Material 3 Expressive patterns already used elsewhere in Flare (`SegmentedListItem`, `ConnectedButtonGroup`, `Typography.*Emphasized`, `MaterialTheme.motionScheme`).

### Goals
1. **Strict Official Material 3 Full-Screen Dialog Adaptive Pattern:**
   - **Compact (`< 600dp`, phones):** True edge-to-edge full-screen dialog (`0dp` corner radius, full viewport, native Navigation 3 `Scene` preserving system Predictive Back and smooth IME animations), with `64dp` header (`×` close + start-aligned title & account subtitle + primary `Post` button) and `64dp` bottom `DockedToolbar` flush above the IME.
   - **Medium / Expanded / Large / ExtraLarge (`>= 600dp`, foldables & tablets):** Centered modal dialog (`min 280dp`, `max 560dp`, `28dp` `extraLarge` corners, dimmed scrim over live timeline). Per official M3 Dialog adaptive guidance, the primary `Post` button relocates from the top header to the **bottom-right dialog action bar** alongside the character counter and toolbar tools.
2. **Lossless Live Fold/Unfold State Retention:** Folding or unfolding while composing preserves all typed text, cursor position, pasted/selected media, ALT text, sensitive toggle, CW text, poll state, visibility, reply restriction, language, and selected accounts without losing state or deleting cached temp media files.
3. **Clean Scheme A Information Architecture:**
   - **No standalone visibility/language strip** above the editor — Visibility, Reply Restriction, and Language stay compactly in the bottom `DockedToolbar`, with shape-morphing tonal highlights when set to non-default values.
   - **No standalone draft button** in the Compose header (`DraftBoxScreen` remains accessible from `HomeScreen`; closing Compose with unsaved content opens the M3 close-confirmation `AlertDialog` with `Save` / `Discard`).
   - **Fixed-height multi-account switcher for arbitrary distinct usernames:** Never scrolls horizontally and never grows vertically even with 6+ selected accounts. Displays capped stacked avatars (max 3 + `+N` badge) + smart username summary in the Expressive App Bar subtitle, opening an adaptive M3 Expressive `SegmentedListItem` account picker (`ModalBottomSheet` on Compact, centered `420dp` `Dialog` on Medium+).
4. **`FlareTheme` Normal & `pureColorMode` Compatibility:** Crisp visual hierarchy in both normal Expressive dynamic color mode and `pureColorMode` (pure white/black OLED surfaces) using `surfaceContainerLowest`, `surfaceContainerHigh`, and subtle `outlineVariant` hairline dividers.

---

## 2. Reusable Adaptive Full-Screen Dialog Architecture

### 2.1 `FullScreenDialogSceneStrategy` (`app/src/main/java/dev/dimension/flare/ui/component/FullScreenDialogSceneStrategy.kt`)

A reusable Navigation 3 `SceneStrategy<T>` implementing Material 3's adaptive full-screen dialog behavior:

- **Metadata API:**
  ```kotlin
  internal data class FullScreenDialogProperties(
      val dialogProperties: DialogProperties =
          DialogProperties(
              dismissOnBackPress = false,
              dismissOnClickOutside = false,
              usePlatformDefaultWidth = false,
          ),
  )

  internal class FullScreenDialogSceneStrategy<T : Any>(
      private val isCompact: Boolean,
  ) : SceneStrategy<T> {
      companion object {
          internal const val FULL_SCREEN_DIALOG_KEY = "full_screen_dialog"

          fun fullScreenDialog(
              dialogProperties: DialogProperties =
                  DialogProperties(
                      dismissOnBackPress = false,
                      dismissOnClickOutside = false,
                      usePlatformDefaultWidth = false,
                  ),
          ): Map<String, Any> =
              mapOf(FULL_SCREEN_DIALOG_KEY to FullScreenDialogProperties(dialogProperties))
      }
  }
  ```
- **Scene calculation (`calculateScene`):**
  - Inspects `entries.lastOrNull()?.metadata?.get(FULL_SCREEN_DIALOG_KEY) as? FullScreenDialogProperties`.
  - **When `isCompact || entries.size <= 1`:** Returns `null`.
    - Guarding `entries.size <= 1` prevents Navigation 3's `rememberSceneState` from throwing `IllegalArgumentException` on an empty `OverlayScene.overlaidEntries`.
    - On Compact phones, Navigation 3 falls through to `SinglePaneSceneStrategy`, rendering the entry as a native full-screen `Scene` inside `AndroidNavDisplay`:
      - Native Edge-to-Edge (`statusBarsPadding()`, `navigationBarsPadding()`, `imePadding()`).
      - Native Predictive Back via `AndroidBackScene` (intercepted cleanly by `BackHandler(state.hasTextContent)` when unsaved changes exist).
      - Zero Dialog-in-Dialog issues when opening the Account Picker `ModalBottomSheet`, Emoji Picker `ModalBottomSheet`, Save Draft `AlertDialog`, ALT Text `AlertDialog`, or Language `AlertDialog`.
  - **When `!isCompact && entries.size > 1` (`Medium` and larger):** Returns `FullScreenDialogScene<T>` implementing `OverlayScene<T>`:
    - `previousEntries = entries.dropLast(1)` and `overlaidEntries = entries.dropLast(1)` so the underlying timeline remains visible behind the scrim.
    - **Lifecycle forwarding (matches official `DialogScene`):** Calls `val lifecycleOwner = rememberLifecycleOwner()` outside `Dialog`, and inside `Dialog` wraps `entry.Content()` with `CompositionLocalProvider(LocalLifecycleOwner provides lifecycleOwner)` so `DialogWrapper` does not clobber the overlay `LifecycleOwner`.
    - **Back & hardware `Escape` protection:** Uses `dismissOnBackPress = false` on `DialogProperties` (preventing `DialogWrapper.onKeyUp` from bypassing `BackHandler` on hardware `KEYCODE_ESCAPE` and silently discarding unsaved text), and installs an outer `BackHandler { onBack() }` *before* `entry.Content()` inside `Dialog`. When `ComposeScreen` registers its child `BackHandler(enabled = state.hasTextContent)`, the child intercepts Back to display the `"Save draft?"` `AlertDialog`; when empty, the outer `BackHandler` calls `onBack()`.
    - Wraps `entry.Content()` in `Box(modifier = Modifier.padding(24.dp).imePadding())`.
    - `equals` and `hashCode` compare `key`, `previousEntries.map { it.contentKey }`, `overlaidEntries.map { it.contentKey }`, `entry.contentKey`, and `properties` — **never** `NavEntry` object identity (matching `BottomSheetSceneStrategy.kt` to prevent duplicate dialogs on recomposition).
- **Root `Router`, `NavigationSuiteScaffold2`, and Tablet Deck Mode wiring:**
  1. **`Router.kt`:** Compute `val isCompact = LocalWindowSizeClass.current == WindowSizeClass.Compact` and `val fullScreenDialogStrategy = remember(isCompact) { FullScreenDialogSceneStrategy<NavKey>(isCompact = isCompact) }`. Pass `remember(fullScreenDialogStrategy, listDetailStrategy) { listOf(fullScreenDialogStrategy, DialogSceneStrategy(), BottomSheetSceneStrategy(), listDetailStrategy) }` to `AndroidNavDisplay`.
  2. **Compact BottomBar & `PodcastFAB` suppression (`HomeScreen.kt` + `NavigationSuiteScaffold2.kt`):** Because Compact Compose renders inside `NavigationSuiteScaffold2`'s content slot instead of a separate `Dialog` window, `NavigationSuiteScaffold2` accepts `showNavigationChrome: Boolean = true`. In `HomeScreen.kt`, pass `showNavigationChrome = !(LocalWindowSizeClass.current == WindowSizeClass.Compact && state.topLevelBackStack.takeSuccess()?.currentKey is Route.Compose)`. When `false`, `NavigationSuiteScaffold2` hides both the bottom `NavigationBar` (`AnimatedVisibility`) and `PodcastFAB`, sets `LocalBottomBarHeight` bottom-bar contribution to `0.dp`, and sets `LocalBottomBarShowing` to `false` so nothing overlaps `ComposeScreen`'s `DockedToolbar` or steals taps.
  3. **Tablet multi-column Deck mode (`HomeEntryBuilder.kt` + `HomeTimelineScreen.kt`):** Deck columns mount a nested `Router` forced to `WindowSizeClass.Compact` inside a `360.dp` column. Forward `is Route.Compose -> toCompose(it)` from `HomeTimelineScreen`'s nested `Router.navigate` up to root `HomeScreen`'s `navigate` so Reply/Quote/VVO comment from Deck mode opens as the centered `560dp` modal dialog over the entire tablet window rather than inside a `360dp` column.
- **Live fold/unfold state retention:**
  - `Router.kt` applies `rememberSaveableStateHolderNavEntryDecorator()` and `rememberViewModelStoreNavEntryDecorator()` to every `NavEntry`.
  - `ComposeScreen` hosts its Molecule presenter inside `producePresenter(key = "compose")`, which runs in an entry-scoped `ViewModel` (`PresenterHolder`) until the entry is popped or Activity finishes. Switching between `SinglePaneScene` and `FullScreenDialogScene` preserves `textFieldState`, `ComposeMediaState` (including cached temp image files and ALT texts), `pollState`, `contentWarningState`, `languageState`, `selectedUsers`, `visibility`, `replyRestriction`, and `replyState`.
  - Pass `context.applicationContext` into `composePresenter` so `ComposeMediaState` never retains a destroyed Activity reference across configuration changes.
  - Use `rememberSaveable` for `showCloseConfirmDialog` so open confirmation dialogs survive window/configuration changes.

### 2.2 `AdaptiveFullScreenDialogScaffold` (`app/src/main/java/dev/dimension/flare/ui/component/AdaptiveFullScreenDialogScaffold.kt`)

A reusable Material 3 Expressive scaffold shared by `ComposeScreen` (both in-app Navigation 3 routes and `ShortcutComposeActivity`) and any future full-screen creation/editing flows:

```kotlin
@Composable
internal fun AdaptiveFullScreenDialogScaffold(
    title: @Composable () -> Unit,
    onDismiss: () -> Unit,
    primaryAction: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    isDialog: Boolean = LocalWindowSizeClass.current != WindowSizeClass.Compact,
    dismissContentDescription: String = stringResource(id = R.string.navigate_back),
    subtitle: (@Composable () -> Unit)? = null,
    onSubtitleClick: (() -> Unit)? = null,
    subtitleContentDescription: String? = null,
    bottomBarLeading: @Composable RowScope.() -> Unit = {},
    bottomBarTrailing: @Composable RowScope.() -> Unit = {},
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    bottomBarColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    content: @Composable ColumnScope.() -> Unit,
)
```

#### Exact Layout & Token Specification

| Attribute | Compact Full-Screen (`isDialog == false`) | Medium+ Modal Dialog (`isDialog == true`) |
|---|---|---|
| Container shape | `RectangleShape` (`0dp`) | `RoundedCornerShape(28.dp)` (`extraLarge`) |
| Container size | `fillMaxSize()` | `widthIn(min = 280.dp, max = 560.dp).heightIn(min = 360.dp, max = 600.dp).fillMaxWidth()` (fills available height up to `600dp` via body `weight(1f)` for stable non-jumping editorial dialog height; shrinks cleanly when IME reduces available height) |
| Container color | `containerColor` (`surfaceContainerLowest`) | `containerColor` (`surfaceContainerLowest`) |
| Elevation & border | `0dp`, no border | `shadowElevation = 6.dp`, `BorderStroke(1.dp, outlineVariant.copy(alpha = 0.55f))` |
| Header layout | `statusBarsPadding()`, `heightIn(min = 64.dp)`, leading `48dp` `IconButton(Xmark)` + start-aligned Title/Subtitle (`weight(1f)`) + trailing `primaryAction` | `padding(start = 24.dp, end = 12.dp, top = 16.dp, bottom = 12.dp)`, start-aligned Title/Subtitle (`weight(1f)`) + trailing `48dp` `IconButton(Xmark)` |
| Title typography | `MaterialTheme.typography.titleLargeEmphasized` | `MaterialTheme.typography.headlineSmallEmphasized` |
| Divider | `HorizontalDivider(color = outlineVariant.copy(alpha = 0.45f))` below header & above bottom bar | `HorizontalDivider(color = outlineVariant.copy(alpha = 0.45f))` below header & above bottom footer |
| Scrollable body | `Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp)` | `Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp)` |
| Bottom bar (`DockedToolbar`) | `Surface(color = bottomBarColor)` wrapping `Modifier.navigationBarsPadding().imePadding()` with `heightIn(min = 64.dp)`: horizontally scrollable `bottomBarLeading` (`weight(1f)`) + pinned `bottomBarTrailing` | `Surface(color = bottomBarColor)` with `heightIn(min = 68.dp)`: horizontally scrollable `bottomBarLeading` (`weight(1f)`) + `bottomBarTrailing` + `12.dp` gap + `primaryAction` |

- **Clickable Subtitle Area:** When `subtitle != null`, renders directly beneath `title`. When `onSubtitleClick != null`, the title+subtitle header block (`heightIn(min = 48.dp)`) uses `.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onSubtitleClick)` with semantic `subtitleContentDescription` so the full subtitle hit target easily meets M3's `48dp` minimum touch height.
- **`pureColorMode` check:** In `pureColorMode`, `surfaceContainerLowest` and `surfaceContainerHigh` both resolve to `White` (light) or `Gray900` (dark). The `1.dp` `outlineVariant` dividers between header / body / `DockedToolbar` and the `1.dp` `outlineVariant` dialog outline ensure crisp structural separation in both light and dark OLED themes.

### 2.3 `ShortcutComposeActivity` Adaptation

- Add a dedicated translucent full-screen Activity theme in `app/src/main/res/values/themes.xml`:
  ```xml
  <style name="Theme.Flare.ShortcutCompose" parent="Theme.Flare">
      <item name="android:windowIsTranslucent">true</item>
      <item name="android:windowBackground">@android:color/transparent</item>
      <item name="android:backgroundDimEnabled">false</item>
  </style>
  ```
- Update `AndroidManifest.xml` for `ShortcutComposeActivity`:
  - `android:theme="@style/Theme.Flare.ShortcutCompose"`
  - `android:windowSoftInputMode="adjustResize"`
- Call `enableEdgeToEdge()` before `super.onCreate(savedInstanceState)` in `ShortcutComposeActivity.onCreate()`.
- Update `ShortcutComposeRoute` in `ComposeScreen.kt`:
  - On **Compact (`LocalWindowSizeClass.current == WindowSizeClass.Compact`)**: renders `ComposeScreen(...)` full-screen edge-to-edge (`fillMaxSize()`).
  - On **Medium+ (`LocalWindowSizeClass.current != WindowSizeClass.Compact`)**: wraps `ComposeScreen(...)` in a full-screen `Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)).safeDrawingPadding().padding(24.dp), contentAlignment = Alignment.Center)` so the shared app remains visible behind the official 32% M3 scrim while respecting status, caption, navigation, and IME insets without spawning a nested `Dialog` window.

---

## 3. Scheme A Compose UI Redesign

### 3.1 Clean Header & Primary Action
- **Title:** Context-aware (`compose_title`, `compose_reply_title`, `compose_quote_title`, `compose_vvo_comment_title`) using `titleLargeEmphasized` (Compact) / `headlineSmallEmphasized` (Medium+).
- **Primary Action:** Single clean M3 Expressive `Button` (`heightIn(min = 40.dp)`, `CircleShape`, `primary` / `onPrimary`) displaying `Text(stringResource(R.string.compose_post))` (`"Post"` / `"发布"`), `enabled = state.canSend`. Avoid setting a conflicting redundant `contentDescription` on the button so TalkBack announces `"Post, button"` cleanly instead of `"Send post, Post"`.
- **No standalone Drafts button:** Remove the top-bar `Drafts` `TextButton` from `ComposeScreen` and remove the unused `onOpenDraftBox` parameter from `ComposeScreen` / `ComposeEntryBuilder`. (`Route.DraftBox` and `Route.Compose.Draft` remain intact and accessible from `HomeScreen`.)
- **Close Confirmation Dialog (`Save draft?`):** When closing via `×` or Back with `state.hasTextContent == true`, show an M3 `AlertDialog` with `R.string.compose_close_confirm_title`, `R.string.compose_close_confirm_message`, confirm `Button` (`R.string.compose_save_draft`), and dismiss `TextButton` (`R.string.compose_close_discard` — fixing the existing bug where `android.R.string.cancel` was displayed on the discard button).

### 3.2 Multi-Account App Bar Subtitle & Adaptive Account Picker (`ComposeAccountSummary.kt`)

Designed explicitly for users with 1 to N accounts having **completely different usernames/handles** (as well as accounts sharing the same username across different instances) without any horizontal scrolling or vertical expansion:

#### Pure Formatting Logic (`ComposeAccountSummary.kt`, unit-tested)
```kotlin
internal data class ComposeAccountSummary(
    val visibleAvatars: List<UiProfile>, // capped at 3
    val overflowCount: Int,              // (selected.size - 3).coerceAtLeast(0)
    val label: String,                   // formatted summary string
)
```
Formatting rules for `formatComposeAccountSummary(selectedProfiles, selectAccountsFallback, multiSummaryFormat)`:
1. **`0` selected:** `visibleAvatars = emptyList()`, `overflowCount = 0`, `label = selectAccountsFallback`.
2. **`1` selected (`p`):** `visibleAvatars = listOf(p)`, `overflowCount = 0`, `label = p.handle.display` (full `@username@host` or `@user.bsky.social`).
3. **`2` selected (`p1`, `p2`):**
   - Compute short labels via `UiHandle.shortComposeLabel`: returns `display` if `normalizedRaw.isBlank()` or `display` is a single-`@` domain handle (e.g. `@flareapp.bsky.social`), otherwise `"@$normalizedRaw"`.
   - If `p1.handle.shortComposeLabel != p2.handle.shortComposeLabel`, display `"${p1.handle.shortComposeLabel} · ${p2.handle.shortComposeLabel}"`; if two accounts share the same username on different hosts (e.g., `@tlaster@misskey.io` and `@tlaster@mastodon.social`), fall back to `"${p1.handle.display} · ${p2.handle.display}"` to eliminate ambiguity.
4. **`3+` selected (`selectedProfiles`):**
   - `visibleAvatars = selectedProfiles.take(3)`
   - `overflowCount = selectedProfiles.size - 3`
   - `label = multiSummaryFormat(selectedProfiles.first().handle.shortComposeLabel, selectedProfiles.size)` using `R.string.compose_accounts_summary_many`:
     - EN: `"%1$s (%2$d accounts)"` -> `"@tlaster (6 accounts)"`
     - ZH-CN: `"%1$s 等 %2$d 个账号"` -> `"@tlaster 等 6 个账号"`

#### App Bar Subtitle Visuals
- Row (`verticalAlignment = Alignment.CenterVertically`, `horizontalArrangement = Arrangement.spacedBy(6.dp)`):
  - `ComposeCappedAvatarCluster`: up to 3 `18.dp` circular avatars overlapped by `-6.dp` with a `1.5.dp` ring matching `containerColor`, plus an `18.dp` `primaryContainer` circle showing `"+N"` when `overflowCount > 0`.
  - Single-line `Text(summary.label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)`.
  - Trailing `12.dp` chevron icon (`FontAwesomeIcons.Solid.CaretDown`) **only when `accounts.size > 1`** (single-account users still see their avatar and `@username@host`, without a dead chevron).

#### Adaptive M3 Expressive Account Picker Overlay (`ComposeAccountPickerOverlay`)
- Shown when `state.showAccountSelectMenu && accounts.size > 1`.
- On Compact, opening the picker calls `keyboardController?.hide()` first (matching Emoji Picker behavior).
- **Adaptive Container:**
  - **Compact:** `ModalBottomSheet` using `rememberBottomSheetState(initialValue = SheetValue.Expanded, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))` (non-deprecated M3 `1.5.0` API matching `BottomSheetSceneStrategy.kt`) with smooth `sheetState.hide()` on dismiss.
  - **Medium+:** Centered `Dialog(properties = DialogProperties(usePlatformDefaultWidth = false))` with `Surface(Modifier.widthIn(min = 280.dp, max = 420.dp).heightIn(max = 520.dp), shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.background)`.
- **Stable Initial Ordering (Anti-Jump Rule):**
  - When the picker opens, capture the ordered account keys once: currently selected accounts first, followed by unselected accounts (preserving original order within each group). Toggling checkboxes while the picker is open does NOT re-sort rows under the user's finger.
- **Header & Quick Actions:**
  - Title: `compose_account_picker_title` (`"Posting accounts (%1$d/%2$d)"` / `"发布账号 (%1$d/%2$d)"`) + supporting hint (`compose_account_picker_hint`: `"Tap to switch · Check to cross-post"` / `"点账号单切 · 勾选复选框多账号同步"`) + `"Done"` button (`R.string.share_replies_done`).
  - Quick batch action pills (shown when `accounts.size > 2` or `selectedProfiles.size > 1`):
    - `"Single account"` (`compose_accounts_single_only`): enabled when `selectedProfiles.size > 1`; keeps only the first selected account.
    - `"Select all"` (`compose_accounts_select_all`): enabled when `selectedProfiles.size < accounts.size`; selects all eligible accounts.
- **M3 Expressive `SegmentedListItem` Rows:**
  - Wrapped in `LazyColumn(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap))` with `shapes = ListItemDefaults.segmentedShapes2(index, orderedAccounts.size)`.
  - `selected = isSelected` (selected rows receive M3 Expressive `secondaryContainer` highlight and morphing `16.dp` corner radius).
  - `leadingContent`: `ComposeAccountAvatar(user = user, size = 36.dp)` (with platform badge).
  - `content`: `RichText(text = user.name, maxLines = 1)`.
  - `supportingContent`: `Text(text = user.handle.display, maxLines = 1, overflow = TextOverflow.Ellipsis)`.
  - `trailingContent`: `Checkbox(checked = isSelected, enabled = !(isSelected && selectedProfiles.size == 1), onCheckedChange = { onToggleAccount(user.key) })`.
  - **Row click (`onClick`):** Calls `onSelectSingle(user.key)` and dismisses immediately (1-tap single-account switch).
    - Pure helper `applySingleAccountSelection(targetKey, currentSelectedKeys, toggleAccount)`: if `targetKey !in currentSelectedKeys`, calls `toggleAccount(targetKey)` first, then calls `toggleAccount(key)` for every `key in currentSelectedKeys` where `key != targetKey` — requires zero `shared` / SKIE / Web API changes and always preserves `ComposePresenter`'s `size >= 1` invariant.
    - Pure helper `applySelectAllAccounts(allKeys, currentSelectedKeys, toggleAccount)`: toggles on every key not in `currentSelectedKeys`.
    - Pure helper `applyKeepFirstAccount(currentSelectedKeys, toggleAccount)`: toggles off `currentSelectedKeys.drop(1)`.

### 3.3 Pure Writing Canvas & Modernized Inline Sections (`ComposeComponents.kt`)
1. **Pure Text Input:**
   - Borderless `TextField` (`state = state.textFieldState`, `lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4)`, `contentPadding = PaddingValues(0.dp)`, `textStyle = MaterialTheme.typography.bodyLarge`, transparent container & indicator colors) with `focusRequester` and `contentReceiver(state.imageReceiver)`.
   - Zero standalone visibility/language bar above the editor; zero character counter overlapping the text field.
2. **Content Warning (CW) Card:**
   - `AnimatedVisibility(it.enabled)` wrapping a `Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer)` with leading `TriangleExclamation` icon + borderless `TextField` (`focusRequester = contentWarningFocusRequester`).
3. **Media Strip & Sensitive Toggle:**
   - Horizontally scrollable `Row` (`contentReceiver(state.attachmentReceiver)`) of `128.dp × 112.dp` `RoundedCornerShape(20.dp)` media cards:
     - Bottom-start `ALT` pill badge (`Surface`, `CircleShape`, `primary` with check icon when `media.textState.text.isNotBlank()`, `Color.Black.copy(alpha = 0.78f)` with `"+ ALT"` when empty) opening the existing ALT `AlertDialog`.
     - Top-end `28.dp` circular remove button (`Color.Black.copy(alpha = 0.68f)` + white `Xmark`).
   - When `mediaState.canSensitive`: shape-morphing `ToggleButton` using `ToggleButtonDefaults.colors(...)` and `ToggleButtonShapes(shape = CircleShape, pressedShape = RoundedCornerShape(12.dp), checkedShape = RoundedCornerShape(10.dp))` (`tertiaryContainer` when sensitive) replacing raw `Checkbox`.
4. **Poll Editor Card:**
   - `AnimatedVisibility(pollState.enabled)` wrapping a `Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)))`:
     - **Row 1 (fits comfortably on `360.dp` phones):** When `pollState.allowsMultiple`, official M3 Expressive **Connected Button Group** (`Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween))` with `ToggleButton` + `connectedLeadingButtonShapes()` / `connectedTrailingButtonShapes()` for Single vs Multiple choice), plus trailing `FilledTonalIconButton(Plus)` to add options.
     - Unsupported account warning (`error` tint) and option limits helper text preserved cleanly.
     - Poll option inputs rendered as clean M3 Expressive **Segmented input containers** (`16.dp` outer / `4.dp` inner corners, `2.dp` `ListItemDefaults.SegmentedGap`, `surfaceContainerLowest` background) with trailing remove `IconButton` enabled when `index > 1`.
     - **Bottom row:** Right-aligned tonal expiration `FilledTonalButton` opening `FlareDropdownMenu` (prevents 1-row overflow on `360.dp` phones).
5. **Reply / Quote Preview Card:**
   - `Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerLow, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)))` hosting `CommonStatusComponent(..., isQuote = true, isClickable = false)` with BOTH `LocalStatusBackgroundColor provides MaterialTheme.colorScheme.surfaceContainerLow` AND `LocalTimelineAppearance provides LocalTimelineAppearance.current.copy(showMedia = false, expandMediaSize = false, showLinkPreview = false, postActionStyle = PostActionStyle.Hidden)`.

### 3.4 Bottom `DockedToolbar` & Character Counter (`ComposeComponents.kt`)
- **Leading scrollable tool strip (`horizontalScroll(rememberScrollState())`, `horizontalArrangement = Arrangement.spacedBy(2.dp)`):**
  1. **Add Media** (`ExpressiveToolToggleButton` / `IconButton` with `Image` icon, enabled by `state.canMedia`)
  2. **Poll** (`ExpressiveToolToggleButton`, active when `pollState.enabled` -> `secondaryContainer` + `12.dp` squircle)
  3. **Visibility** (`ExpressiveToolToggleButton` wrapping `StatusVisibilityComponent`, active/highlighted when `visibility != UiTimelineV2.Post.Visibility.Public || showVisibilityMenu` -> `secondaryContainer` + `12.dp` squircle; opens `FlareDropdownMenu` with selected checkmark & descriptions)
  4. **Reply Restriction** (when `state.state.replyRestriction != null`, rendered natively with `ExpressiveToolToggleButton` + `FlareDropdownMenu` over `ComposeReplyRestriction.entries`, highlighted when `restriction != ComposeReplyRestriction.Everyone || expanded`, ensuring uniform `40.dp` morphing geometry with adjacent tools)
  5. **Content Warning (CW)** (`ExpressiveToolToggleButton`, active when `cw.enabled` -> `tertiaryContainer` + `12.dp` squircle)
  6. **Custom Emoji** (`ExpressiveToolToggleButton`, shown when `emojis.size > 0`, active when `state.showEmojiMenu` -> `secondaryContainer` + `12.dp` squircle; opens existing `ComposeEmojiPickerOverlay`)
  7. **Language** (compact `TextButton` pill when `languageState` is `Success`, falling back to `stringResource(R.string.compose_language_fallback)` if `selectedLanguageName.isBlank()`, opening existing Language `AlertDialog`)
- **Shape-Morphing `ExpressiveToolToggleButton`:**
  - `40.dp` visual surface inside a `48.dp` minimum touch target (`minimumInteractiveComponentSize()`), corner radius animated via `animateDpAsState(targetValue = if (checked) 12.dp else 20.dp, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec())`.
- **Pinned Trailing `ComposeCharacterCounter`:**
  - Collect `maxTextLength: Int?` inside `composePresenter` alongside numeric `remainingLength: UiState<Int>` (no 1-frame flicker on account switch).
  - Pure helper `composeCharacterProgress(remaining: Int, maxLength: Int?): Float?` returns `((maxLength - remaining).toFloat() / maxLength).coerceIn(0f, 1f)` when `maxLength != null && maxLength > 0`, or `null` otherwise.
  - Renders a `22.dp` circular progress ring (`2.5.dp` stroke, `outlineVariant` track, `primary` arc transitioning to `error` when `remaining <= 20` or `< 0`) + tabular numeric remaining count (`labelMedium`). When `progress == null`, renders the remaining count cleanly without a ring.

---

## 4. File Plan

### New Files
- `app/src/main/java/dev/dimension/flare/ui/component/FullScreenDialogSceneStrategy.kt`
- `app/src/main/java/dev/dimension/flare/ui/component/AdaptiveFullScreenDialogScaffold.kt`
- `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeAccountSummary.kt`
- `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeComponents.kt`
- `app/src/test/java/dev/dimension/flare/ui/screen/compose/ComposeAccountSummaryTest.kt`
- `app/src/test/java/dev/dimension/flare/ui/component/FullScreenDialogSceneStrategyTest.kt`
- `app/src/androidTest/java/dev/dimension/flare/ui/screen/compose/AdaptiveComposeDialogTest.kt`

### Modified Files
- `app/src/main/java/dev/dimension/flare/ui/route/Router.kt` — Wire `FullScreenDialogSceneStrategy(isCompact)` ahead of `DialogSceneStrategy()`.
- `app/src/main/java/dev/dimension/flare/ui/component/NavigationSuiteScaffold2.kt` — Add `showNavigationChrome: Boolean = true` to hide bottom navigation bar & `PodcastFAB` during Compact full-screen dialogs.
- `app/src/main/java/dev/dimension/flare/ui/screen/home/HomeScreen.kt` — Pass `showNavigationChrome = !(LocalWindowSizeClass.current == WindowSizeClass.Compact && currentKey is Route.Compose)`.
- `app/src/main/java/dev/dimension/flare/ui/screen/home/HomeEntryBuilder.kt` & `HomeTimelineScreen.kt` — Forward `Route.Compose` from Tablet Deck columns to root `navigate`.
- `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeEntryBuilder.kt` — Switch all 5 `Route.Compose.*` entries to `FullScreenDialogSceneStrategy.fullScreenDialog()` and drop unused `onOpenDraftBox`.
- `app/src/main/java/dev/dimension/flare/ui/screen/compose/ComposeScreen.kt` — Refactor Compose layout onto `AdaptiveFullScreenDialogScaffold`, Scheme A subtitle account switcher + `ComposeAccountPickerOverlay`, modernized CW/Media/Poll/Reply sections, `DockedToolbar`, `applicationContext` + `maxTextLength` in `composePresenter`, `rememberSaveable` for `showCloseConfirmDialog`, `R.string.compose_close_discard`, and updated `ShortcutComposeRoute` with `safeDrawingPadding()`.
- `app/src/main/java/dev/dimension/flare/ui/screen/compose/ShortcutComposeActivity.kt` — Call `enableEdgeToEdge()`.
- `app/src/main/AndroidManifest.xml` & `app/src/main/res/values/themes.xml` — Add `Theme.Flare.ShortcutCompose` translucent full-screen theme and `adjustResize`.
- `app/src/main/res/values/strings.xml` & `app/src/main/res/values-zh-rCN/strings.xml` — Add new Compose strings (`compose_post`, `compose_accounts_summary_many`, `compose_account_picker_title`, `compose_account_picker_hint`, `compose_accounts_single_only`, `compose_accounts_select_all`, `compose_alt_add`, `compose_language_fallback`).

---

## 5. Verification Plan

1. **Static checks & warnings-as-errors:**
   - `./gradlew :app:ktlintFormat && ./gradlew :app:ktlintCheck :desktopApp:ktlintCheck`
   - `./gradlew -Dkotlin.daemon.jvmargs=-Xmx6g :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin`
2. **Unit tests:** `ComposeAccountSummaryTest`, `FullScreenDialogSceneStrategyTest`, plus full `:app:testDebugUnitTest` suite.
3. **Real Android Emulator Verification (`medium_phone` & `medium_tablet`):**
   - Run `AdaptiveComposeDialogTest` on both `medium_phone` (Compact) and `medium_tablet` (Medium+/Expanded).
   - Capture live emulator screenshots across Phone Light/Dark + `pureColorMode` + 6-account Picker Sheet + Tablet `560dp` Modal Dialog and inspect visually before concluding.
