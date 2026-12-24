# Video Progress Bar & Media Bottom Sheet Layout Design

Date: 2026-12-25
Scope: iOS (`appleApp`) and Android (`app`)

## Intent & Problem Statement

On mobile phones, the media viewer's video playback control bar currently packs play/pause, progress scrubber, elapsed/total time, and playback speed (plus an unintended trailing spacer on Android) into a single horizontal row. On narrower phones (`320–375dp/pt`), with larger system font sizes (Dynamic Type / Android font scale), or for longer (`≥ 1h`) videos, the fixed-width controls consume almost all available horizontal width and squeeze the flexible progress bar (`Modifier.weight(1f)` on Android, `GeometryReader` on iOS) down to a tiny sliver or `0` width—causing the progress bar to disappear or become unusable.

At the same time, the bottom post summary sheet currently has excessive empty top padding on both platforms:
- On **iOS**, `postSummary` adds `.padding(.top, 24)` above `VideoProgressScrubber`'s `44pt`-tall container around a `6pt`-tall visual track (`19pt` of vertical air above and below), placing the visual progress bar `~43pt` below the sheet top edge (`~33pt` below the system grabber).
- On **Android**, `BottomSheetDefaults.DragHandle` adds `22dp` padding above and below the `4dp` pill (`48dp` total), and `MediaPostContent` stacks another `8dp` top padding on top of it (`56dp` above the author row), while the floating video control card sits another `8dp` above the sheet.

Optimizing the video control layout together with the bottom sheet top spacing fixes the squeezed/disappearing progress bar while keeping overall bottom-area vertical footprint compact and well-proportioned.

## Goals, Non-Goals, and Anti-Goals

### Goals
- Guarantee a generous, full-width progress bar on portrait phones and narrow containers across all supported device widths (down to `320dp/pt`), Dynamic Type / font scaling, and hour-long video durations.
- Keep a slim single-row video control bar in wide/landscape viewports where horizontal space is abundant and vertical height is scarce.
- Reduce excessive empty vertical space at the top of the media post bottom sheet on both iOS and Android while staying visually faithful to native sheet conventions.
- Preserve all existing video playback interactions and invariants:
  - Play/pause, drag/tap scrubbing, fine-speed vertical scrubbing & overscroll haptics (iOS), seek settle behavior (Android), RTL layout support.
  - Inline long-press `2×` fast-playback badge replacing the speed menu button without shifting control bar height or scrubber width.
  - Playback progress ticks on iOS must never rebuild an open speed menu (`UIContextMenuInteraction`) or re-evaluate `MediaViewerScreen`.
  - VoiceOver / TalkBack accessibility identifiers, labels, values, and adjustable/expand/collapse actions.

### Non-Goals
- Redesigning macOS (`MacMediaViewerScreen`) or Desktop (`desktopApp`) media viewers.
- Moving the Android video control card inside `MediaPostSheet` (explicitly kept separate per user decision; Option 1).
- Changing video playback engine, gestures (double-tap ±5s, long-press 2×), or speed options.

### Anti-Goals
- Flipping unpredictably between 1-row and 2-row on the same portrait phone simply because one video is `0:15` and another is `12:34`.
- Allowing the progress bar to ever shrink below a usable width (`< 180dp/pt`) in 1-row mode, or collapsing to `0` under any font scale / duration combination.
- Clipping into or colliding with the iOS native sheet grabber (`.presentationDragIndicator(.visible)`).
- Breaking Android `MediaPostSheet`'s `SharedTransitionLayout` drag-progress interpolation or accessibility `Expand`/`Collapse` handle semantics.

## Approaches Considered

1. **Responsive 2-row (portrait/narrow) + 1-row (landscape/wide) + tightened sheet top padding (Chosen)**
   - Portrait phones and narrow containers always show a 2-row layout (full-width progress bar on row 1; play/pause, time, and speed/2× badge on row 2). Wide/landscape viewports use a single-row layout when there is ample room for the track.
   - Sheet top spacing is tightened on both platforms; on Android, the floating control card stays separate from `MediaPostSheet` (Option 1), and the `~32–36dp` saved from the sheet header offsets the height added by the 2-row video card.
   - *Trade-offs*: Slightly more layout branching than always-2-row, in exchange for full-width scrubbing on phones and minimal vertical obstruction in landscape.

2. **Always 2-row on all viewports (Rejected)**
   - Simpler, single layout everywhere, but uses extra vertical height in landscape where screen height is tight (`~360–390dp/pt`) and horizontal space (`640–930dp/pt`) easily fits one row.

3. **Keep single-row via spacing compression or relocating speed button to top bar (Rejected)**
   - Compression alone still risks crowding on `320dp/pt`, large font scales, or `hh:mm:ss` videos; moving the speed control to the top bar hurts thumb reach and breaks the inline `1× ↔ 2×` long-press badge transition.

4. **Android Option 2: Embed video controls inside `MediaPostSheet` like iOS (Not selected)**
   - Would unify the container with iOS and save additional card gap/padding, but adds transition complexity to `MediaPostSheet`'s seekable `SharedTransitionLayout`. The user explicitly chose Option 1 (keep Android's separate floating card and tighten the sheet header).

---

## Detailed Design

### 1. Responsive Mode Selection Rule (Shared Principle)

Both platforms apply the same deterministic two-condition rule to choose **1-row (wide)** vs **2-row (compact)**:
- Use **1-row** only when BOTH:
  1. Available control-bar width is at least **`460dp/pt`** (ensuring all portrait phones—including `430–440pt` Pro Max / large Android phones whose inner control width is `≤ 412dp/pt`—consistently stay in 2-row mode without flipping between short and long videos), AND
  2. The remaining horizontal width for the progress track after subtracting the **worst-case non-track width budget** (play/pause button, duration-width time label(s), **reserved worst-case speed-slot width**, and inter-item gaps) is at least **`180dp/pt`** (so even in landscape or iPad split view, large accessibility font scales or long `hh:mm:ss` durations still fall back safely to 2-row instead of squeezing the track).
- **Mode stability invariant (reserved speed-slot budget):** Condition 2 always reserves the worst-case trailing speed-slot width (covering `0.75×` / `1.75×` and the `2×` fast-playback badge + gap), **even when `onSpeedSelected == null` (GIF / Live Photo) or `1×` is selected**. This guarantees that entering/exiting long-press `2×` or changing speed from `1×` to `0.75×` can never flip a borderline wide viewport between 1-row and 2-row mid-gesture.
- Otherwise, use **2-row**.

Device behavior check:
- iPhone SE / mini (`320–375pt` portrait) → inner `256–343pt` → **2-row** (full-width scrubber).
- iPhone standard / Pro Max (`393–440pt` portrait) → inner `337–408pt` → **2-row** (full-width scrubber).
- Android portrait phones (`320–448dp`) → inner `264–392dp` → **2-row** (full-width slider).
- Phone landscape (`640–932dp/pt`) and iPad / Android tablet (`≥ 520dp/pt` available) → **1-row** (with `≥ 180dp/pt` track; falls back to 2-row if extreme font scaling exceeds budget).

### 2. Visual Structure of Both Modes

#### Compact 2-row mode (portrait phones & narrow containers)
```text
Row 1:  ━━━━━━━━━━●──────────────────────   (100% full width progress bar)
Row 2:  [▶]  0:12 / 1:30             [1×]   (Play + combined time on left, speed / 2× badge on right)
```
- **Row 1**: Full-width progress scrubber/slider. Never shares horizontal space with buttons or text.
- **Row 2**: Keeps full platform-standard interactive row height (**`44pt`** on iOS, **`48dp`** on Android) so touch targets remain compliant with HIG/Material guidelines and Play/Speed heights match (`speed.height == play.height`):
  - Leading: Play/Pause button, followed by combined tabular time `current / duration` (e.g. `0:12 / 1:30`, `monospacedDigit` / `tnum`, current time emphasized while scrubbing).
  - Flexible `Spacer` between time and trailing control.
  - Trailing: Speed menu button (`1×`), or inline `2×` fast-playback badge during long-press.
    - When `onSpeedSelected != null`, the `2×` badge matches the speed button's measured width and shares the same `44pt` / `48dp` row-slot height so swapping in-place produces zero height jump and never shifts Row 1.
    - When `onSpeedSelected == null` (GIF / Live Photo), the `2×` badge animates in/out inside the same `44pt` / `48dp` Row 2 height without shifting Row 1's scrubber width or changing bar height at all.
    - If `0:12 / 1:30` + Play + Speed ever approach container width under extreme Accessibility XXL font scales, the time text uses `lineLimit(1)` + `minimumScaleFactor(0.75)` (iOS) / single-line ellipsis or compact scaling (Android) so Row 2 stays on one clean line without wrapping or clipping the buttons.

#### Wide 1-row mode (landscape & tablets)
- **iOS**: `[▶] [0:12] [━━━━━━●──────] [1:30] [1×]` (preserving the existing clean horizontal rhythm).
- **Android**: `[▶] [━━━━━━●──────] [0:12 / 1:30] [1×]` (removing the redundant trailing `Spacer(16.dp)` so left and right insets are symmetric).

---

### 3. iOS Specification

#### Files touched
- [StatusMediaVideoView.swift](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift)
- [VideoProgressScrubber.swift](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoProgressScrubber.swift)
- [MediaViewerScreen.swift](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/appleApp/ios/UI/Screen/MediaViewerScreen.swift)

#### Scrubber state & menu-stability architecture
Currently `VideoProgressScrubber` owns `sliderValue`, `isSeeking`, `lastKnownDuration`, and the `100ms` tick `.task`, and renders `[leading time] [track] [trailing duration]` together. In 2-row mode, the track is on Row 1 while the time display is on Row 2 alongside `VideoPlaybackSpeedMenu`.

To keep `VideoPlaybackSpeedMenu` from rebuilding on playback ticks (preserving `testPlaybackProgressUpdatesDoNotRebuildOpenSpeedMenu` and `testPlaybackTimeStoreUpdatesScrubberWithoutReevaluatingParentView`):
- Extract a `@MainActor @Observable` progress display model (e.g. `VideoScrubberDisplayModel`) owned as `@State` inside `VideoControlView` (reset per media via `.id(mediaURL)` as today).
- `VideoControlView.body` passes the model reference to child subviews **without reading its changing properties** (`sliderValue`, `duration`, `isSeeking`) inside `VideoControlView.body`.
- Only the leaf subviews observe the model:
  - `VideoProgressTrack` (owns the `GeometryReader`, `VideoScrubberTouchOverlay`, morph/overscroll animations, and the `100ms` playback projection `.task` + `timeSource`/`videoState` sync).
  - `VideoPlaybackTimeView` (renders either the paired leading/trailing labels in 1-row mode or the combined `current / duration` label in 2-row mode, using a hidden duration template for jitter-free width stability and highlighting elapsed time with `.primary` while `isSeeking`).
- `VideoPlaybackSpeedMenu` and `VideoFastPlaybackBadge` remain completely decoupled from the display model and stay `.equatable()`.

#### Responsive layout mechanism on iOS
- Use a single-pass custom SwiftUI `Layout` (not naive `ViewThatFits` over live speed-slot state) inside `VideoControlView` so that:
  - Only **one** `VideoProgressTrack` / `VideoScrubberTouchControl` instance is mounted at a time (no double-mounting or UIKit identity churn).
  - `sizeThatFits(proposal:subviews:cache:)` returns the exact 1-row or 2-row height on the first layout pass (required for `postSummary` height measurement and `UIHostingController.sizeThatFits`).
  - Mode selection evaluates `proposal.width >= 460` AND `proposal.width - reservedNonTrackWidth >= 180`, where `reservedNonTrackWidth` uses the measured play button width, paired duration-template time widths, a reserved worst-case speed-slot width (covering `0.75×` / `2×` badge at the current Dynamic Type size even when `onSpeedSelected == nil`), and the 4 horizontal gaps.
- **1-row placement (wide / landscape)**: `Play` (`44pt` minHeight), leading elapsed time, `VideoProgressTrack` (`44pt` height, filling remaining width `≥ 180pt`), trailing duration time, and trailing speed slot (`44pt` minHeight).
- **2-row placement (portrait / narrow)**: `0pt`–`2pt` vertical gap between rows (since the `6pt` track already has `11pt` of internal visual air below it):
  - Row 1: Full-width `VideoProgressTrack` (`28pt` height — `6pt` resting / `11pt` seeking capsule centered in `28pt`, preserving full touch scrubbing, overscroll stretch, RTL, and accessibility identifier `"video-progress-scrubber"`).
  - Row 2: Play/Pause button (`.frame(minHeight: 44)`), combined `VideoPlaybackTimeView` (`0:12 / 1:30`, `.font(.caption).monospacedDigit()`), flexible space, and trailing speed slot (`VideoPlaybackSpeedMenu` / `VideoFastPlaybackBadge`, `.frame(minHeight: 44)` — preserving exact height parity with the Play button and existing `MediaViewerInteractionTests` assertions).

#### iOS Sheet & Floating Overlay Spacing (`MediaViewerScreen.swift`)
- **`postSummary(for:)` top padding**:
  - Keep native `.presentationDragIndicator(.visible)` untouched.
  - When **`VideoControlView` is the topmost element** (i.e. selected media is video AND no page indicator / `LazyPagerIndicator` / `MediaPageSlider` is shown above it), reduce `.padding(.top, 24)` to **`14pt`** (strictly below the system grabber `maxY ≈ 10–11pt`, placing the `6pt` scrubber visually `~25pt` from sheet top instead of `43pt`, and continuing to satisfy `scrubber.frame.minY >= grabber.frame.maxY`).
  - For **all other `postSummary` configurations** — single image posts (author row at top) AND multi-media posts where `LazyPagerIndicator` (`8pt` dots with `0pt` internal top air) sits at the top — use **`20pt`** top padding so the dots and avatar maintain clean visual clearance below the grabber.
  - Keep expanded sheet `ScrollView` `.padding(.top, 24)` unchanged.
- **Floating `bottomOverlay` (no post / `showPostInMediaViewer == false` / landscape)**:
  - On **iOS 26+**, preserve the concentric bezel-aligned framing (`.glassEffect(..., in: .rect(corners: .concentric, isUniform: true))` with outer `.padding()` = `16pt`) and keep `16pt` bottom inner padding so controls maintain the existing `32pt` clearance above the physical bottom edge / home indicator. Only tighten top inner padding gently (`.padding(.top, 12).padding(.horizontal, 16).padding(.bottom, 16)`) when video controls are shown so the 2-row card stays visually balanced without risking home-indicator overlap or breaking `.concentric` corners.
  - On **pre-iOS 26**, keep the existing docked bottom tray structure with `.safeAreaPadding(.bottom)` and symmetric inner padding (`.padding(.horizontal, 16).padding(.top, 12).padding(.bottom, 16)`), without refactoring it into a centered floating box.

---

### 4. Android Specification

#### Files touched
- [StatusMediaScreen.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/app/src/main/java/dev/dimension/flare/ui/screen/media/StatusMediaScreen.kt)
- [MediaPostSheet.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/app/src/main/java/dev/dimension/flare/ui/screen/media/MediaPostSheet.kt)
- String resources (`values/strings.xml`, etc.) if needed for the drag handle content description.

#### Android `PlayerControl` layout (`StatusMediaScreen.kt`)
- **Outer card width**: Keep the outer `AnimatedVisibility` container capped at `BottomSheetDefaults.SheetMaxWidth` (`640.dp`). Update `PlayerControl`'s modifier from `.widthIn(max = 480.dp)` to `.fillMaxWidth()` (or `.widthIn(max = 560.dp)`) so landscape and tablets can actually utilize the wider container for 1-row playback.
- **Remove asymmetric trailing space**: Remove the redundant trailing `Spacer(Modifier.width(screenHorizontalPadding))` (both in loaded and `!isLoaded` states) that was adding `16dp + 8dp = 24dp` extra right margin inside the already-padded `Surface`.
- **Responsive 1-row vs 2-row switching**:
  - Use a custom single-pass `Layout` inside `PlayerControl` (keeping `sliderState`, `isSliderChanging`, and `pendingSeek` hoisted outside so drag/seek state is never lost and `Slider` is never composed twice):
    - Measure Play/Pause button, duration-width time box, and the **reserved worst-case speed slot width** (`max(SPEED_SLOT_MIN_WIDTH, measuredSpeedSlotWidth)` — always reserved even when `onSpeedSelected == null` so GIF/Live Photo long-press `2×` animation cannot flip modes mid-gesture).
    - `useSingleRow = maxWidth >= 460.dp && (maxWidth - reservedNonSliderWidth) >= 180.dp`.
- **2-row compact layout**:
  - Card inner padding: `horizontal = 12.dp, vertical = 6.dp` (when showing video controls) or `vertical = 8.dp` (keeping visual balance with page indicator above).
  - Row 1: Full-width `Slider(state = sliderState, ...)` with compact vertical height (`~32.dp`) and `0.dp`–`2.dp` gap to Row 2 (preserving reliable touch scrubbing and unclipped thumb rendering).
  - Row 2 (`48.dp` standard Material interactive height):
    - Play/Pause `IconButton` (`48.dp`).
    - Combined time `Text` (`0:12 / 1:30`, `MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")`, width stabilized with hidden `"$durationText / $durationText"` template).
    - Flexible space between time and trailing speed slot.
    - `PlayerSpeedSlot` with `defaultMinSize(minHeight = 48.dp)` centered vertically (matching `IconButton` and `TextButton` height, plus `SPEED_SLOT_MIN_WIDTH` width-matching between `PlaybackSpeedMenu` and `FastPlaybackBadge`, guaranteeing **zero height jump** when long-pressing `2×` on both normal videos and GIF/Live Photos).
- **1-row wide layout**:
  - Single row (`spacedBy(8.dp)` horizontally, `Alignment.CenterVertically`):
    - Play/Pause `IconButton` + `Slider` (filling remaining width `≥ 180.dp`) + stabilized time `Text` + `PlayerSpeedSlot` (no extra trailing `Spacer`).
- **Loading state (`!isLoaded`)**:
  - Keeps `LinearWavyProgressIndicator(Modifier.weight(1f).padding(vertical = 12.dp, horizontal = 4.dp))` + `AnimatedFastPlaybackBadge` without the redundant trailing `Spacer(screenHorizontalPadding)`.

#### Android Bottom Sheet Header (`MediaPostSheet.kt`, Option 1)
- Keep the floating video control card separate above `MediaPostSheet`.
- Replace `BottomSheetDefaults.DragHandle` (which hardcodes `22.dp` top + `22.dp` bottom = `48.dp` height) with a compact drag handle composable in `sheetDragHandle`:
  - Preserves Material 3's standard pill visual (`32.dp × 4.dp`, `MaterialTheme.shapes.extraLarge`, `MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)`).
  - Reduces vertical padding to `top = 10.dp, bottom = 6.dp` (**`20.dp` total height**, saving `28.dp`).
  - Explicitly sets `Modifier.semantics { contentDescription = ... }` (matching the drag-handle accessibility description so `BottomSheetScaffold`'s `Expand`/`Collapse` wrapper and `MediaPostSheetTest` continue to work identically).
  - Updates initial `handleHeight` state from `48.dp` to `20.dp` to prevent an initial layout jump before `onSizeChanged` reports.
- In `MediaPostContent`:
  - Reduce `top` padding in `padding(...)` from `8.dp` to **`4.dp`** (total visual gap from sheet top to avatar drops from `56.dp` to `24.dp`, saving **`32.dp`**, which offsets the `~28–32.dp` height added by the 2-row video control card).

---

## Verification & Test Plan

### iOS
- Update and expand [VideoControlViewTests.swift](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/appleApp/iosControllerTests/VideoControlViewTests.swift):
  - Test **narrow/portrait widths** (`320pt`, `375pt`, `440pt`): verify 2-row layout activates, scrubber sits above play/time/speed controls, scrubber width is near full container width (never squeezed to 0 even with `120:00` duration or `.accessibilityExtraExtraLarge` Dynamic Type), and entering/exiting fast playback does not change height or shift scrubber width.
  - Test **wide/landscape width** (`≥ 560pt`): verify 1-row layout activates with speed button to the right of the scrubber, scrubber width `≥ 180pt`, and fast-playback badge width/height stability.
  - Re-verify `testPlaybackProgressUpdatesDoNotRebuildOpenSpeedMenu`, `testPlaybackTimeStoreUpdatesScrubberWithoutReevaluatingParentView`, `testLeadingTimeLabelWidthRemainsStableAcrossTenMinuteBoundary`, RTL, haptics, and seek/cancel tests all pass.
- Re-run [MediaViewerInteractionTests.swift](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/appleApp/iosMediaUITests/MediaViewerInteractionTests.swift) (especially `testVideoSummaryLayout`, `testVideoSummaryControlsStayBelowGrabberWithZeroHeightProposal`, and `testSummaryFitsProfileAndMediaControls`) to confirm grabber clearance and sheet measurement remain clean.

### Android
- Add/update layout tests covering `PlayerControl` across:
  - Narrow portrait widths (`320.dp`, `360.dp`, `412.dp`), large font scale (`1.3f`–`1.5f`), and hour-long durations (`01:23:45`): verify 2-row layout activates and `Slider` width fills the control bar (`> 200.dp`, never squeezed to 0).
  - Wide/landscape widths (`560.dp`, `640.dp`): verify 1-row layout activates with `Slider` width `≥ 180.dp` and no trailing overflow.
  - Update [VideoPlaybackSpeedTest.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/app/src/androidTest/java/dev/dimension/flare/ui/screen/media/VideoPlaybackSpeedTest.kt) assertions to match the responsive layout (in portrait 2-row mode, `2×` badge aligns horizontally with the speed button / play button on Row 2 below the slider, while slider bounds remain completely stable for both normal video and GIF/LivePhoto).
- Re-run [MediaPostSheetTest.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/app/src/androidTest/java/dev/dimension/flare/ui/screen/media/MediaPostSheetTest.kt) and [PlayerControlHelperTest.kt](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/optimize_video_progressbar_layout/app/src/test/java/dev/dimension/flare/ui/screen/media/PlayerControlHelperTest.kt) to verify compact drag handle semantics, expand/collapse drag interpolation, and seek settle behavior.

## Left to the Builder
- Exact internal implementation details of the iOS custom SwiftUI `Layout` and how it supplies the worst-case speed-slot width budget at the current Dynamic Type size (e.g. hidden/non-placed measurement template subview inside the custom `Layout`), provided it mounts only one `VideoScrubberTouchControl`, preserves single-pass `sizeThatFits` height measurement for `postSummary`, and prevents playback-tick rebuilds of the open speed menu.
- Exact Material 3 `Slider` vertical compaction technique on Android (e.g. `height(32.dp)` vs `LocalMinimumInteractiveComponentSize` adjustment) provided touch scrubbing remains reliable and thumb rendering is not clipped.
- Exact micro-spacing tweaks (`±2dp/pt`) verified visually via simulator/emulator screenshots if needed during implementation.
