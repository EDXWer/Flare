# Android Large-Screen Emoji Picker — Compact Redesign (Approach A + C)

## Intent & Why
The current Medium+ (`>= 600dp`) Android `EmojiPicker` renders as a `680dp × 500dp` two-pane modal dialog with a `204dp` text sidebar, a nested second rounded card, and an extra header bar with count badge and close button. That layout is wider than the `560dp` Compose dialog itself and feels disproportionately heavy for picking one or two custom emojis.

This change replaces the heavyweight two-pane dialog with a featherweight **single-pane M3 Expressive card** and eliminates double-modal stacking in Compose by anchoring it as a **floating Popover** above the emoji toolbar button.

## Goals, Non-Goals & Anti-Goals
- **Goals:**
  - Shrink the large-screen Reaction emoji picker to a compact single-pane card (`max 400dp × 420dp`).
  - Present the large-screen Compose emoji picker as an undimmed, anchored floating `Popup` (`max 360dp × 380dp`) positioned above the smiley `IconButton` so users watch their post update live during continuous multi-emoji insertion.
  - Reuse the clean single-pane search + horizontal shape-morphing category chip flow already proven on Compact phones, with harmonious light/dark surface tokens matching the redesigned Compose dialog.
  - Preserve search query and active category filter across live fold/unfold transitions between Compose Popover and Compact `ModalBottomSheet`.
- **Non-Goals:**
  - Changing Compact (`< 600dp`) phone `ModalBottomSheet` layout or behavior.
  - Changing iOS/macOS, Desktop, or `shared` emoji caching/history logic.
  - Adding anchor-coordinate plumbing to Navigation 3 routes for `AddReactionSheet`.
- **Anti-Goals:**
  - Stacking a dimming modal `Dialog` wider than `560dp` on top of the Compose dialog.
  - Nested card-inside-card frames, permanent text sidebars, or clashing `secondaryContainer` cyan accents.
  - Clipping the Compose Popover off-screen in split-screen, foldable, or IME-open states.

## Constraints
- `AddReactionSheet` is hosted via Navigation 3 (`BottomSheetSceneStrategy(adaptiveDialog = true)`) without screen coordinates of the tapped reaction button, so it remains a centered `Dialog` on Medium+.
- `ComposeScreen` hosts the emoji button inside `AdaptiveFullScreenDialogScaffold`'s `bottomBarLeading` row (which is itself inside `FullScreenDialogScene`'s `Dialog` window on Medium+). An anchored `Popup` must use `PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)` so `EmojiSearchPill` can receive IME text input and outside taps/Back dismiss cleanly.
- All code must pass `:app:ktlintCheck` and `-Werror` compilation.

## Approaches Considered
1. **Approach A — Compact Single-Pane Dialog (`420dp × 420dp`):** Drop the sidebar and nested card; reuse search pill + horizontal category chips + direct grid inside a compact dialog for both Reaction and Compose. Simple, but Compose still stacks a dimming dialog over the Compose dialog.
2. **Approach B — Compact Card + Bottom Icon Dock (`400dp × 420dp`):** Replace horizontal chips with a `44dp` icon-only dock + category menu (matching iOS). Better for 30+ category servers, but adds a second navigation component on Android.
3. **Approach C — Presentation Split (Popover in Compose + Compact Dialog in Reaction):** Anchor a `360dp × 380dp` floating `Popup` above the Compose emoji button (no double-dimming), while keeping a compact centered `Dialog` for route-driven `AddReactionSheet`.

**Chosen: Approach A + C** — combines the simplicity and muscle-memory consistency of single-pane chips (A) with the native, non-modal Popover ergonomics in Compose (C), while deleting the obsolete sidebar/header chrome.

## Design Decisions

### 1. Compact Single-Pane `ExpandedEmojiPicker` (`EmojiPicker.kt` & `EmojiPickerComponents.kt`)
- Replace the `isMultiSection` two-pane branch with one unified single-pane card inside `ExpandedEmojiPicker`:
  - Default sizing (`Reaction` Dialog): `widthIn(max = 400.dp)`, `heightIn(min = 280.dp, max = 420.dp)`, `RoundedCornerShape(24.dp)`, `shadowElevation = 6.dp`.
  - Compact popover sizing (`Compose` Popover, via `maxWidth` / `maxHeight` parameters or `EmojiPickerExpandedStyle` enum `Dialog` / `Popover`): `widthIn(max = 360.dp)`, `heightIn(min = 260.dp, max = 380.dp)`, `RoundedCornerShape(22.dp)`, `shadowElevation = 8.dp`.
- **Surface hierarchy (no nested second card):**
  - Uses `adaptiveComposeContainerColor(isDialog = true)` (`surfaceContainerLowest` in Light; elevated `surfaceContainerHigh` in Dark) with subtle `1.dp` border (`outlineVariant.copy(alpha = if (isDark) 0.38f else 0.25f)`).
  - Top row (`padding(start = 12.dp, end = 8.dp, top = 10.dp)`): `EmojiSearchPill` (`heightIn(min = 40.dp)`, `color = onSurface.copy(alpha = 0.06f)`) + optional dismiss control:
    - `DismissAction.Done` (Compose): compact `TextButton("Done")`.
    - `DismissAction.Close` (Reaction): clean standard `IconButton` with `16.dp` `Xmark` (48dp touch target, zero `secondaryContainer` cyan fill).
  - Category row (`AnimatedVisibility(!isSearching && snapshot.isMultiSection)`): existing `EmojiCategoryChipRow` with harmonious neutral unselected fill (`onSurface.copy(alpha = 0.07f)`) and `primaryContainer` selected morph (`20.dp -> 12.dp`).
  - Scroll-aware hairline `HorizontalDivider` (`alpha = 0f` at rest, `0.32f` when `gridState` scrolled past top; always composed for zero `1dp` layout shift).
  - Direct `EmojiGridContent` (`weight(1f)`) right inside the card.
- Delete now-unused `EmojiCategorySidebar`, `EmojiExpandedHeader`, and `FilledTonalIconButton` styling from `EmojiPickerComponents.kt`.

### 2. Anchored Popover in `ComposeScreen.kt`
- Extract a pure, unit-testable `AboveAnchorPopupPositionProvider(verticalGapPx: Int, windowMarginPx: Int)` implementing `PopupPositionProvider`:
  - X: align to `anchorBounds.left` (or `anchorBounds.right - popupContentSize.width` in RTL), relaxing margin cleanly toward `0` when tight so the popup never clips off-screen.
  - Y: prefer `anchorBounds.top - popupContentSize.height - verticalGapPx`; flip below if space above is insufficient and more room exists below, relaxing margin toward `0` when tight.
- In `ComposeScreen.kt`:
  - Hoist `val emojiPickerState = rememberEmojiPickerState()` (shared `TextFieldState` + `rememberSaveable` filter, reset when `showEmojiMenu` closes) rather than `SaveableStateHolder`, avoiding `Popup` subcomposition disposal races on live fold/unfold.
  - Wrap the Emoji `IconButton` in `bottomBarLeading` with a `Box`. When `state.showEmojiMenu && isExpandedLayout`, render `Popup(popupPositionProvider = ..., onDismissRequest = { state.setShowEmojiMenu(false) }, properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true))` containing `EmojiPicker(..., pickerState = emojiPickerState, isExpandedLayout = true, expandedStyle = EmojiPickerExpandedStyle.Popover, ...)` (disabling nested `TooltipBox` inside `Popup`).
  - When `state.showEmojiMenu && !isExpandedLayout`, keep the existing `ModalBottomSheet` passing the same `emojiPickerState` so fold/unfold preserves both search text and active category chip.

### 3. `AddReactionSheet.kt` Loading/Error Alignment
- Update `ReactionStateContainer` on `isExpandedLayout` from `520dp × 320dp` (`background`) to `widthIn(max = 400.dp)` × `height(260.dp)` using `adaptiveComposeContainerColor(isDialog = true)` and standard `IconButton` close so Loading/Error and Success cards match seamlessly.

### 4. Verification & Builder Notes
- Unit tests (`AboveAnchorPopupPositionProviderTest`): verify above-anchor placement, horizontal clamping near right/left edges, below-anchor fallback when near top, and small-window clamping.
- Instrumented tests (`EmojiPickerTest` & `AdaptiveEmojiOverlayTest`): update expanded tests for compact single-pane chips (no sidebar, width `<= 402dp`), verify Compose Popover continuous multi-insert + outside-dismiss + fold/unfold state preservation, and capture updated tablet screenshots (Compose Popover + Reaction Dialog in light/dark).
- Left to the builder: exact internal padding micro-tuning (`10–12dp`) and `EmojiSearchPill` height (`40dp` vs `44dp`) to keep optical balance with `EmojiCategoryChipRow`.
