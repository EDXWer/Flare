# Video Progress Bar & Media Bottom Sheet Layout Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Eliminate video progress bar squeezing/disappearance on narrow phones across iOS and Android by switching to a responsive 2-row (portrait/narrow) / 1-row (landscape/wide) control layout and tightening bottom post sheet top spacing on both platforms.

**Architecture:** Both platforms evaluate the same deterministic responsive rule (`availableWidth >= 460dp/pt` AND `availableWidth - reservedNonTrackWidth >= 180dp/pt`, always reserving worst-case speed-slot width) inside a single-pass custom `Layout` so only one progress control instance is mounted and `sizeThatFits` / Compose measurement settles on pass 1. On iOS, scrubber display state moves into an `@Observable` model observed only by leaf track/time views so playback ticks never rebuild `VideoControlView` or an open speed menu; on Android, `PlayerControl` drops its trailing `Spacer`, pins `PlayerSpeedSlot` to `48.dp` min-height, and `MediaPostSheet` replaces Material 3's `48.dp` default drag handle with a `20.dp` compact handle preserving standard pill visuals and accessibility semantics.

**Tech Stack:** SwiftUI / UIKit (`FlareAppleUI`, iOS 17+ with iOS 26 glass backports, XCTest / XCUITest via XcodeGen `appleApp/project.yml`) and Kotlin / Jetpack Compose Material 3 (`1.5.0`, Media3 ExoPlayer, JUnit + Compose UI tests).

**Spec:** `docs/superpowers/specs/2026-12-25-video-progressbar-layout-design.md`

## Global Constraints

- Android Kotlin compiler enforces `allWarningsAsErrors = true` (`app/build.gradle.kts`).
- Responsive 1-row mode requires BOTH `availableWidth >= 460dp/pt` AND `availableWidth - reservedNonTrackWidth >= 180dp/pt`; otherwise use 2-row mode.
- `reservedNonTrackWidth` MUST reserve worst-case speed-slot width (covering `0.75×` / `1.75×` and `2×` badge + gap) even when `onSpeedSelected == nil/null` (GIF / Live Photo) so long-press `2×` never flips modes mid-gesture.
- Row 2 keeps standard platform interactive heights: `44pt` on iOS (`speed.height == play.height`) and `48dp` on Android (including `PlayerSpeedSlot` min-height `48.dp`), with zero height jump during long-press `2×`.
- iOS must mount only ONE `VideoScrubberTouchControl` per `VideoControlView` and must NEVER re-evaluate `VideoControlView.body` or rebuild an open `UIContextMenuInteraction` speed menu on playback ticks.
- iOS `postSummary` keeps native `.presentationDragIndicator(.visible)` untouched and maintains `scrubber.frame.minY >= grabber.frame.maxY`; iOS 26+ floating `bottomOverlay` preserves `.rect(corners: .concentric, isUniform: true)`, `16pt` outer padding, and `16pt` bottom inner padding (`32pt` home-indicator clearance).
- Android keeps the floating video control card separate above `MediaPostSheet` (Option 1), and the compact drag handle preserves `BottomSheetScaffold` merged `ContentDescription` and `SemanticsActions.Expand` / `Collapse`.
- Do NOT modify macOS (`MacMediaViewerScreen`) or Desktop (`desktopApp`) media viewers.

## Review Focus

1. **Narrowest portrait phone (`320dp/pt`) + large accessibility font (`AX3` / `1.5f` fontScale) + hour-long duration (`01:23:45`)**: must select 2-row mode, give the scrubber/slider full available width (`> 200dp/pt`), and keep Row 2 time text on a single line without clipping Play or Speed buttons (tested in Task 1 & Task 3).
2. **Borderline wide viewport (`460–520dp/pt`) with GIF / Live Photo entering long-press `2×`**: reserved worst-case speed-slot width prevents mid-gesture flipping from 1-row to 2-row and keeps control height constant (tested in Task 1 & Task 3).
3. **iOS multi-media post (`medias.count > 1`) with `LazyPagerIndicator` above `VideoControlView` in `postSummary`**: uses `20pt` top padding (not `14pt`) so `8pt` dots never crowd the native grabber, while single-video posts use `14pt` and keep `scrubber.minY >= grabber.maxY` (tested in Task 2).
4. **iOS playback ticks & live scrubbing in 2-row mode with open speed menu**: `VideoScrubberDisplayState` updates advance both Row 1 track and Row 2 time label without re-evaluating parent views or rebuilding `UIContextMenuInteraction` cells (tested in Task 1).
5. **Android `MediaPostSheet` compact drag handle accessibility & drag interpolation**: compact `20.dp` handle preserves `SemanticsProperties.ContentDescription`, `SemanticsActions.Expand`/`Collapse`, and `SharedTransitionLayout` drag geometry without initial jump (tested in Task 4).

---

### Task 1: iOS Responsive `VideoControlView` & `@Observable` Scrubber Display State

**Files:**
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoProgressScrubber.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift`
- Test: `appleApp/iosControllerTests/VideoControlViewTests.swift`

**Interfaces:**
- Produces in `FlareAppleUI`:
  - `public enum VideoControlLayoutMetrics`:
    - `public static let minSingleRowWidth: CGFloat = 460`
    - `public static let minSingleRowTrackWidth: CGFloat = 180`
    - `public static func shouldUseSingleRow(availableWidth: CGFloat, reservedNonTrackWidth: CGFloat) -> Bool`
  - `VideoControlView` keeps its exact existing public initializers (`init(isPlaying:currentTime:videoState:playbackRate:selectedSpeed:isFastPlayback:onSpeedSelected:)` and `init(isPlaying:timeStore:mediaURL:videoState:playbackRate:selectedSpeed:isFastPlayback:onSpeedSelected:)`) so `MediaViewerScreen` needs zero API changes.
  - Internal `@MainActor @Observable final class VideoScrubberDisplayState` holding `sliderValue: Double`, `duration: Double`, `isSeeking: Bool`, `static func formatTime(_ seconds: Double) -> String`.
  - Internal `VideoProgressTrack` (owns single `VideoScrubberTouchOverlay`, `GeometryReader`, morph/overscroll animations, `100ms` tick `.task`, and accessibility identifier `"video-progress-scrubber"`).
  - Internal `VideoPlaybackElapsedTimeLabel`, `VideoPlaybackDurationLabel`, `VideoPlaybackTimeSeparator` (leaf views observing `VideoScrubberDisplayState` without triggering `VideoControlView.body`).

- [ ] **Step 1: Generate Xcode project (if needed) and write failing tests in `VideoControlViewTests.swift`**

Update existing layout assertions and add new tests in `appleApp/iosControllerTests/VideoControlViewTests.swift`:
- Add a configurable `width: CGFloat?` and `dynamicTypeSize: DynamicTypeSize?` on `Fixture` / `ControlPage` (defaulting to current window width so existing tests run in portrait ~393–402pt, while new tests explicitly test `320pt`, `375pt`, `440pt`, `480pt`, and `640pt`).
- Update `testFastPlaybackIndicatorReplacesSpeedMenuInlineWithoutChangingControlHeight` to test:
  - At wide width (`640pt`): 1-row mode — `speedFrameBefore.minX >= scrubberFrameBefore.maxX`, animated video scrubber expands when no speed button, animated video long-press reserves trailing slot, normal video replaces speed button inline with zero height change.
  - At compact portrait width (`375pt`): 2-row mode — `speedFrameBefore.minY >= scrubberFrameBefore.maxY - 1` (Row 2 sits below Row 1), scrubber keeps full width (`>= 300pt`) regardless of `allowsSpeedSelection` or `isFastPlayback`, and control height does NOT change on long-press `2×`.
- Add `testCompactPortraitLayoutNeverCollapsesScrubberOnNarrowWidthLargeFontAndLongDuration`:
  - Host `VideoControlView` at `width = 320pt`, `videoState = .paused(5025)` (`83:45`), `selectedSpeed = .threeQuarters`, `.environment(\.dynamicTypeSize, .accessibility3)`.
  - Assert `scrubberFrame.width >= 260` (full width minus horizontal padding) and `speedFrame.minY >= scrubberFrame.maxY - 1`.
  - Assert `abs(speedFrame.height - playButtonFrame.height) <= 1` (`44pt` parity).
- Add `testProMaxPortraitWidthStaysInTwoRowMode`:
  - Host at `width = 408pt` (440pt Pro Max minus 32pt sheet padding), `videoState = .paused(15)`.
  - Assert `speedFrame.minY >= scrubberFrame.maxY - 1` (stays in 2-row, does not flip on short videos).
- Add `testBorderlineWideGifLongPressDoesNotFlipModeOrChangeHeight`:
  - Host at `width = 470pt` with `allowsSpeedSelection = false`, `videoState = .playing(90)`, `dynamicTypeSize = .large`.
  - Measure height and `scrubberFrame.minY` before long-press; toggle `isFastPlayback = true`, `playbackRateOverride = 2`; assert height delta `<= 1.0` and scrubber row position unchanged (no mid-gesture 1-row ↔ 2-row flip).
- Add `testWideLandscapeLayoutUsesSingleRowWithMinimumTrackWidth`:
  - Host at `width = 600pt`, `videoState = .playing(90)`.
  - Assert `speedFrame.minX >= scrubberFrame.maxX`, `scrubberFrame.width >= 180`, and `abs(scrubberFrame.midY - speedFrame.midY) <= 4`.
- Keep and run `testPlaybackProgressUpdatesDoNotRebuildOpenSpeedMenu` and `testPlaybackTimeStoreUpdatesScrubberWithoutReevaluatingParentView` (now verifying them in 2-row portrait mode too!).

- [ ] **Step 2: Run `VideoControlViewTests` to verify the new tests fail**

Run:
```bash
cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme TimelineControllerTests -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:TimelineControllerTests/VideoControlViewTests
```
Expected: FAIL on the new 2-row / compact layout tests (since `VideoControlView` is still single-row).

- [ ] **Step 3: Refactor `VideoProgressScrubber.swift` into `@Observable` display state + leaf `VideoProgressTrack` & time labels**

In `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoProgressScrubber.swift`:
- Keep `VideoScrubberTouchControl` and `VideoScrubberTouchOverlay` intact.
- Add `public enum VideoControlLayoutMetrics`:
  - `public static let minSingleRowWidth: CGFloat = 460`
  - `public static let minSingleRowTrackWidth: CGFloat = 180`
  - `public static func shouldUseSingleRow(availableWidth: CGFloat, reservedNonTrackWidth: CGFloat) -> Bool` returning `availableWidth.isFinite && reservedNonTrackWidth.isFinite && availableWidth >= minSingleRowWidth && (availableWidth - reservedNonTrackWidth) >= minSingleRowTrackWidth`.
- Add `@MainActor @Observable final class VideoScrubberDisplayState`:
  - Properties: `var sliderValue: Double = 0`, `var duration: Double = 0`, `var isSeeking: Bool = false`.
  - Helper `static func formatTime(_ seconds: Double) -> String` (same `"%d:%02d"` format as before).
- Replace `VideoProgressScrubber` body with `VideoProgressTrack`:
  - Parameters: `@Binding var isPlaying: Bool`, `let timeSource: VideoTimeSource`, `let videoState: VideoState`, `let playbackRate: Float`, `let displayState: VideoScrubberDisplayState`.
  - Keeps ALL existing scrubbing, `lastKnownDuration`, `baselineSeconds`/`baselineDate`, `100ms` `.task`, RTL, overscroll stretch, height compression, and `"video-progress-scrubber"` accessibility modifiers.
  - Updates `displayState.sliderValue`, `displayState.duration`, and `displayState.isSeeking` whenever they change.
  - Uses `GeometryReader` filling its proposed height (so the custom `Layout` proposes `44pt` in 1-row mode and `28pt` in 2-row mode without needing separate track views).
- Add leaf observer views reading ONLY `displayState`:
  - `VideoPlaybackElapsedTimeLabel(displayState: VideoScrubberDisplayState)`: `ZStack(alignment: .trailing)` with hidden `Text(formatTime(max(duration, 0)))` + visible `Text(formatTime(sliderValue))`, `.font(.caption).monospacedDigit().lineLimit(1).minimumScaleFactor(0.75)`, `.foregroundStyle(displayState.isSeeking ? .primary : .secondary)`.
  - `VideoPlaybackDurationLabel(displayState: VideoScrubberDisplayState)`: `Text(formatTime(displayState.duration))`, `.font(.caption).monospacedDigit().lineLimit(1).minimumScaleFactor(0.75).foregroundStyle(.secondary)`.
  - `VideoPlaybackTimeSeparator()`: `Text("/")`, `.font(.caption).foregroundStyle(.secondary).accessibilityHidden(true)`.

- [ ] **Step 4: Implement single-pass `VideoControlResponsiveLayout` in `StatusMediaVideoView.swift`**

In `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift`:
- Add `@State private var displayState = VideoScrubberDisplayState()` to `VideoControlView` (do NOT read `displayState.sliderValue`, `displayState.duration`, or `displayState.isSeeking` inside `VideoControlView.body`).
- Define `private enum VideoControlSlotRole: Equatable { case play, track, elapsedTime, timeSeparator, durationTime, speedSlot, speedReserve }` with a `LayoutValueKey`.
- Implement `private struct VideoControlResponsiveLayout: Layout`:
  - Constants: `singleRowSpacing: CGFloat = 8`, `twoRowVerticalSpacing: CGFloat = 0`, `twoRowTrackHeight: CGFloat = 28`, `singleRowTrackHeight: CGFloat = 44`, `timeSeparatorSpacing: CGFloat = 3`, `row2MinHeight: CGFloat = 44`.
  - Helper `computeMode(proposalWidth:subviewSizes:)`:
    - Measures `play`, `elapsedTime`, `durationTime`, `speedSlot` (optional), and `speedReserve` (hidden probe containing the wider of `VideoPlaybackSpeed.threeQuarters.label` capsule and `VideoFastPlaybackBadge(label: "2×", matchedSize: .zero)` at current Dynamic Type, `.opacity(0).allowsHitTesting(false).accessibilityHidden(true)`).
    - `reservedSpeedWidth = max(speedSlotWidth, speedReserveWidth)`.
    - `reservedNonTrackWidth = playWidth + elapsedWidth + durationWidth + reservedSpeedWidth + singleRowSpacing * 4`.
    - `useSingleRow = VideoControlLayoutMetrics.shouldUseSingleRow(availableWidth: proposalWidth, reservedNonTrackWidth: reservedNonTrackWidth)`.
  - `sizeThatFits`:
    - When `useSingleRow`: width = `proposalWidth` (or sum of ideal widths when `.unspecified`), height = `max(singleRowTrackHeight, playHeight, speedHeight)`.
    - When `!useSingleRow` (2-row): width = `proposalWidth` (or compact minimum when `.unspecified`), height = `twoRowTrackHeight + twoRowVerticalSpacing + max(row2MinHeight, playHeight, speedHeight, timeHeight)`.
  - `placeSubviews`:
    - Always keeps `.speedReserve` unplaced (or placed at `.zero` with `ProposedViewSize.zero`) so it never renders or takes hits.
    - When `useSingleRow`:
      - Places `.timeSeparator` with `ProposedViewSize.zero` (clipped/hidden).
      - Places `.play`, `.elapsedTime`, `.track` (proposed `width = remainingWidth`, `height = singleRowTrackHeight`), `.durationTime`, and `.speedSlot` (if present; note when `onSpeedSelected == nil && !isFastPlayback`, track still fills up to trailing edge cleanly) centered vertically on one row.
    - When `!useSingleRow` (2-row):
      - Row 1 (`y = bounds.minY`, height `twoRowTrackHeight`): places `.track` at full `bounds.width` and height `twoRowTrackHeight`.
      - Row 2 (`y = bounds.minY + twoRowTrackHeight + twoRowVerticalSpacing`, height `row2Height`):
        - Leading: `.play` at `bounds.minX`, centered vertically in Row 2.
        - Trailing: `.speedSlot` (if present) pinned to `bounds.maxX`, centered vertically in Row 2.
        - Middle-left: `.elapsedTime`, `.timeSeparator` (`3pt` gaps), `.durationTime` starting `8pt` after `.play`, with remaining horizontal budget `max(0, trailingLimit - timeStartX)` split cleanly so extreme Dynamic Type scales down (`minimumScaleFactor(0.75)`) instead of colliding with `.speedSlot`.
- Ensure Play/Pause button keeps `.frame(minHeight: 44)` and `VideoPlaybackSpeedMenu` / `VideoFastPlaybackBadge` keep `.frame(minHeight: 44)` and `.equatable()`.

- [ ] **Step 5: Run `VideoControlViewTests` and `VideoScrubberEngineTests` to verify all pass**

Run:
```bash
cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme TimelineControllerTests -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:TimelineControllerTests/VideoControlViewTests && xcodebuild test -project Flare.xcodeproj -scheme iOS -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:iOSTests/VideoScrubberEngineTests
```
Expected: All tests in `VideoControlViewTests` and `VideoScrubberEngineTests` PASS.

- [ ] **Step 6: Commit Task 1**

```bash
git add appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoProgressScrubber.swift appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift appleApp/iosControllerTests/VideoControlViewTests.swift
git commit -m "feat(ios): add responsive two-row video control layout"
```

---

### Task 2: iOS `MediaViewerScreen` Sheet Top Padding & Floating Overlay Spacing

**Files:**
- Modify: `appleApp/ios/Common/MediaViewerPostSummaryState.swift`
- Modify: `appleApp/ios/UI/Screen/MediaViewerScreen.swift`
- Test: `appleApp/iosTests/MediaViewerPostSummaryStateTests.swift`
- Test: `appleApp/iosMediaUITests/MediaViewerInteractionTests.swift`

**Interfaces:**
- Produces in `MediaViewerPostSummaryState.swift`:
  - `static func topPadding(showsVideoControls: Bool, showsPageIndicator: Bool) -> CGFloat` returning `14` when `showsVideoControls && !showsPageIndicator`, and `20` otherwise.
- Consumes from Task 1:
  - `VideoControlView` (responsive 2-row height `72pt` in portrait `postSummary`, 1-row `44pt` in landscape `bottomOverlay`).

- [ ] **Step 1: Write failing unit tests in `MediaViewerPostSummaryStateTests.swift`**

Inspect `appleApp/iosTests/MediaViewerPostSummaryStateTests.swift` and add tests for `MediaViewerPostSummaryState.topPadding(showsVideoControls:showsPageIndicator:)`:
- `showsVideoControls: true, showsPageIndicator: false` (single video post) → `14`
- `showsVideoControls: true, showsPageIndicator: true` (multi-media video post with dots above) → `20`
- `showsVideoControls: false, showsPageIndicator: true` (multi-image post with dots) → `20`
- `showsVideoControls: false, showsPageIndicator: false` (single image post) → `20`

- [ ] **Step 2: Run `MediaViewerPostSummaryStateTests` to verify it fails**

Run:
```bash
cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:iOSTests/MediaViewerPostSummaryStateTests
```
Expected: FAIL (`topPadding` not yet defined).

- [ ] **Step 3: Implement `topPadding` helper and update `MediaViewerScreen.swift`**

- In `appleApp/ios/Common/MediaViewerPostSummaryState.swift`:
  - Add `static func topPadding(showsVideoControls: Bool, showsPageIndicator: Bool) -> CGFloat` returning `showsVideoControls && !showsPageIndicator ? 14 : 20`.
- In `appleApp/ios/UI/Screen/MediaViewerScreen.swift`:
  - Add computed helper `private var showsPostSummaryPageIndicator: Bool` matching the exact condition in `bottomOverlayContent`: `(chromeVisible || showData) && !isLandscapeViewing && medias.count > 1`.
  - Add computed helper `private var showsPostSummaryVideoControls: Bool` matching `selectedMediaIsVideo && selectedPlaybackSpeed != nil`.
  - In `postSummary(for:)`: replace `.padding(.top, 24)` with `.padding(.top, MediaViewerPostSummaryState.topPadding(showsVideoControls: showsPostSummaryVideoControls, showsPageIndicator: showsPostSummaryPageIndicator))`.
  - Leave expanded `ScrollView` `.padding(.top, 24)` unchanged.
  - In `bottomOverlay`:
    - iOS 26+: change inner `.padding()` to `.padding(.top, showsPostSummaryVideoControls ? 12 : 16).padding(.horizontal, 16).padding(.bottom, 16)` while keeping outer `.padding()` and `.glassEffect(..., in: .rect(corners: .concentric, isUniform: true), ...)` untouched.
    - Pre-iOS 26: change inner `.padding()` to `.padding(.top, showsPostSummaryVideoControls ? 12 : 16).padding(.horizontal, 16).padding(.bottom, 16)` while keeping `.safeAreaPadding(.bottom)` and `.glassEffect(.regular, ...)` untouched.

- [ ] **Step 4: Run `MediaViewerPostSummaryStateTests` and `MediaViewerInteractionTests` to verify all pass**

Run:
```bash
cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme iOS -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:iOSTests/MediaViewerPostSummaryStateTests && xcodebuild test -project Flare.xcodeproj -scheme MediaViewerInteractionTests -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:MediaViewerInteractionTests/MediaViewerInteractionTests/testVideoSummaryLayout -only-testing:MediaViewerInteractionTests/MediaViewerInteractionTests/testVideoSummaryControlsStayBelowGrabberWithZeroHeightProposal -only-testing:MediaViewerInteractionTests/MediaViewerInteractionTests/testSummaryFitsProfileAndMediaControls -only-testing:MediaViewerInteractionTests/MediaViewerInteractionTests/testVideoSpeedPersistsAcrossViewerAndApplicationRelaunch -only-testing:MediaViewerInteractionTests/MediaViewerInteractionTests/testVideoSpeedRemainsSelectableWhilePlaying -only-testing:MediaViewerInteractionTests/MediaViewerInteractionTests/testAnimatedVideosDoNotOfferPlaybackSpeed
```
Expected: All tests PASS, including `scrubber.frame.minY >= grabber.frame.maxY`, `speed.frame.height == play.frame.height`, and `video.sheet.height > indicator.sheet.height > image.sheet.height`.

- [ ] **Step 5: Commit Task 2**

```bash
git add appleApp/ios/Common/MediaViewerPostSummaryState.swift appleApp/ios/UI/Screen/MediaViewerScreen.swift appleApp/iosTests/MediaViewerPostSummaryStateTests.swift
git commit -m "fix(ios): tighten media sheet top padding and video overlay spacing"
```

---

### Task 3: Android Responsive `PlayerControl`, Height-Locked `PlayerSpeedSlot`, & Card Spacing Cleanup

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/media/StatusMediaScreen.kt`
- Test (JVM unit): `app/src/test/java/dev/dimension/flare/ui/screen/media/PlayerControlHelperTest.kt`
- Test (Android Compose UI): `app/src/androidTest/java/dev/dimension/flare/ui/screen/media/VideoPlaybackSpeedTest.kt`

**Interfaces:**
- Produces in `dev.dimension.flare.ui.screen.media`:
  - `internal val PLAYER_CONTROL_MIN_SINGLE_ROW_WIDTH = 460.dp`
  - `internal val PLAYER_CONTROL_MIN_SINGLE_ROW_SLIDER_WIDTH = 180.dp`
  - `internal fun shouldUseSingleRowPlayerControl(availableWidthDp: Float, reservedNonSliderWidthDp: Float): Boolean`
  - `internal data class PlayerControlLayoutMetrics(val useSingleRow: Boolean, val sliderWidthPx: Int)`
  - `internal fun resolvePlayerControlLayout(maxWidthPx: Int, playWidthPx: Int, timeWidthPx: Int, reservedSpeedWidthPx: Int, singleRowSpacingPx: Int, minSingleRowWidthPx: Int, minSingleRowSliderWidthPx: Int): PlayerControlLayoutMetrics`

- [ ] **Step 1: Write failing unit tests in `PlayerControlHelperTest.kt`**

Add unit tests to `app/src/test/java/dev/dimension/flare/ui/screen/media/PlayerControlHelperTest.kt`:
- Narrow portrait phone (`320dp`, `360dp`, `412dp`) and large portrait phone (`448dp` → inner `392dp`) always return `useSingleRow = false` with `sliderWidthPx == maxWidthPx` (full width, never squeezed to 0 even with huge font / hour-long `timeWidthPx = 200` and `reservedSpeedWidthPx = 90`).
- Borderline wide width (`460dp`) with normal controls (`play = 48, time = 80, reservedSpeed = 72, spacing = 8`): `460 - (48 + 80 + 72 + 24) = 236 >= 180` → `useSingleRow = true`, `sliderWidthPx = 236`.
- Borderline wide width (`460dp`) with large font + hour-long duration (`play = 48, time = 150, reservedSpeed = 90, spacing = 8`): `460 - 312 = 148 < 180` → falls back to `useSingleRow = false`, `sliderWidthPx = 460`.
- Landscape width (`580dp`) with normal controls → `useSingleRow = true`, `sliderWidthPx >= 180`.
- GIF / Live Photo at borderline width (`470dp`): because `reservedSpeedWidthPx` always reserves worst-case speed slot (`>= 64dp`) regardless of whether speed button is visible, `useSingleRow` is identical before and during `2×` long-press (zero mode flip).

- [ ] **Step 2: Run `PlayerControlHelperTest` to verify it fails**

Run:
```bash
./gradlew :app:testDebugUnitTest --tests "dev.dimension.flare.ui.screen.media.PlayerControlHelperTest"
```
Expected: FAIL (unresolved `shouldUseSingleRowPlayerControl` / `resolvePlayerControlLayout`).

- [ ] **Step 3: Implement responsive `PlayerControl` layout & card cleanup in `StatusMediaScreen.kt`**

In `app/src/main/java/dev/dimension/flare/ui/screen/media/StatusMediaScreen.kt`:
- Add `PLAYER_CONTROL_MIN_SINGLE_ROW_WIDTH = 460.dp`, `PLAYER_CONTROL_MIN_SINGLE_ROW_SLIDER_WIDTH = 180.dp`, `shouldUseSingleRowPlayerControl`, `PlayerControlLayoutMetrics`, and `resolvePlayerControlLayout`.
- At the `PlayerControl` call site (~line 803):
  - Change `modifier = Modifier.widthIn(max = 480.dp)` to `modifier = Modifier.fillMaxWidth()` (the outer `AnimatedVisibility` container already caps width at `BottomSheetDefaults.SheetMaxWidth = 640.dp`).
  - Adjust card `Column` vertical padding: `vertical = if (isCurrentVideo && !(state.showUi && !state.isLandscapeViewing && pagerState.pageCount > 1)) 6.dp else 8.dp` (keeping `horizontal = 12.dp`).
- In `PlayerControl`:
  - **Remove the redundant trailing `Spacer(Modifier.width(screenHorizontalPadding))`** in BOTH `!isLoaded` and `isLoaded` branches.
  - Keep `sliderState`, `time`, `durationText`, `isSliderChanging`, `pendingSeek`, and `LaunchedEffect` hoisted above the layout so drag/seek state is preserved seamlessly.
  - Use `MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum")` for the time text (preserving the hidden `"$durationText / $durationText"` stabilization template, `maxLines = 1`, `overflow = TextOverflow.Ellipsis`).
  - Pin `PlayerSpeedSlot` to `Modifier.defaultMinSize(minHeight = 48.dp)` centered vertically (`contentAlignment = Alignment.Center`) so `PlaybackSpeedMenu` (`TextButton`, `48.dp`) and `FastPlaybackBadge` (`36.dp`) share identical `48.dp` row height — zero height jump on long-press `2×` for both normal videos and GIF/Live Photos.
  - Implement a single-pass custom `Layout` (`PlayerControlResponsiveLayout`) with `layoutId` slots:
    - `"play"`: Play/Pause `IconButton` (`48.dp`).
    - `"slider"`: `Slider(state = sliderState, ...)` using compact `SliderDefaults.Thumb(interactionSource, sliderState, thumbSize = DpSize(4.dp, 28.dp))` and `CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 32.dp)` when in 2-row compact mode (or compact `32.dp` height that never clips the `28.dp` thumb while keeping easy touch scrubbing).
      - Note: to avoid recomposing `Slider` when switching modes, pass a shared `interactionSource` and use the crisp `28.dp` thumb height (`32.dp` compact track container) cleanly in both modes, or measure at natural `32.dp` height with `48.dp` row alignment in 1-row mode!
    - `"time"`: stabilized `Box` containing hidden duration template + current `time` text.
    - `"speed"`: `PlayerSpeedSlot(...)`.
    - `"speedReserve"`: hidden measurement probe (`Modifier.alpha(0f).clearAndSetSemantics {}`) wrapping the wider of `FastPlaybackBadge(VideoPlaybackSpeed.DOUBLE.label)` and `PlaybackSpeedMenu` width (`SPEED_SLOT_MIN_WIDTH` + `"0.75×"` text width) so `reservedSpeedWidthPx = maxOf(speedPlaceable.width, speedReservePlaceable.width)` is always reserved.
  - Placement inside `PlayerControlResponsiveLayout`:
    - Measure `"play"`, `"time"`, `"speed"`, `"speedReserve"` with loose constraints (`minWidth = 0, minHeight = 0`).
    - Call `resolvePlayerControlLayout(...)`.
    - If `useSingleRow`:
      - Measure `"slider"` with exact width `layout.sliderWidthPx`.
      - Total height = `maxOf(48.dp.roundToPx(), play.height, slider.height, time.height, speed.height)`.
      - Place `"play"`, `"slider"`, `"time"`, `"speed"` horizontally (`8.dp` gaps) centered vertically (RTL handled automatically by Compose `placeRelative`).
    - If `!useSingleRow` (2-row):
      - Measure `"slider"` with `minWidth = constraints.maxWidth, maxWidth = constraints.maxWidth` (full width!).
      - Clamp `"time"` re-measure if `play.width + time.width + speed.width + 12.dp > constraints.maxWidth` so extreme `1.5f` font scale ellipsizes time instead of clipping `"speed"`.
      - Row 2 height = `maxOf(48.dp.roundToPx(), play.height, time.height, speed.height)`.
      - Place `"slider"` at `(0, 0)` (Row 1); place `"play"` at start, `"time"` at `play.width + 4.dp`, and `"speed"` at `constraints.maxWidth - speed.width` centered vertically in Row 2 (`y = slider.height`), using `placeRelative` for RTL!
      - Do not place `"speedReserve"`.

- [ ] **Step 4: Update `VideoPlaybackSpeedTest.kt` for responsive portrait 2-row + wide 1-row verification**

In `app/src/androidTest/java/dev/dimension/flare/ui/screen/media/VideoPlaybackSpeedTest.kt`:
- Update the portrait phone assertions (~lines 221–267):
  - In portrait (`rootWidth < 460.dp`), assert `sliderBounds` sits **above** `fastBadgeBounds` (`fastBadgeBounds.top >= sliderBounds.bottom - 2.dp`), `sliderBounds.right - sliderBounds.left >= 200.dp` (full width), `fastBadgeBounds` aligns vertically with `speedButtonBoundsBeforeFast` (`abs(badgeCenterY - speedCenterY) <= 1f`), `abs(badgeWidth - speedButtonWidth) <= 1f`, and `sliderBounds` left/right edges remain completely stable (`<= 1f`) when entering `2×` for BOTH normal video AND GIF / Live Photo!
- Add a focused Compose UI test `compactAndWidePlayerControlLayoutsSwitchCleanly` in `VideoPlaybackSpeedTest.kt` (hosting `PlayerControl` or `MediaViewerScreen` inside `Box(Modifier.width(320.dp))` with `fontScale = 1.4f` vs `Box(Modifier.width(560.dp))`) verifying:
  - At `320.dp` + `fontScale = 1.4f`: 2-row activates, slider width `>= 260.dp`, speed button sits below slider, and entering `isFastPlayback = true` does not change control height.
  - At `560.dp`: 1-row activates, speed button sits to the right of slider on the same row, and slider width `>= 180.dp`.

- [ ] **Step 5: Run Android JVM unit tests & compile Android instrumented tests**

Run:
```bash
./gradlew :app:testDebugUnitTest --tests "dev.dimension.flare.ui.screen.media.*" :app:compileDebugAndroidTestKotlin
```
Expected: All unit tests PASS and `compileDebugAndroidTestKotlin` succeeds with zero warnings (`allWarningsAsErrors = true`). (If an Android emulator/device is attached, also run `:app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=dev.dimension.flare.ui.screen.media.VideoPlaybackSpeedTest`.)

- [ ] **Step 6: Commit Task 3**

```bash
git add app/src/main/java/dev/dimension/flare/ui/screen/media/StatusMediaScreen.kt app/src/test/java/dev/dimension/flare/ui/screen/media/PlayerControlHelperTest.kt app/src/androidTest/java/dev/dimension/flare/ui/screen/media/VideoPlaybackSpeedTest.kt
git commit -m "feat(android): add responsive two-row video player control layout"
```

---

### Task 4: Android `MediaPostSheet` Compact Drag Handle & Tightened Top Padding

**Files:**
- Modify: `app/src/main/java/dev/dimension/flare/ui/screen/media/MediaPostSheet.kt`
- Modify: `app/src/main/res/values/strings.xml`
- Test: `app/src/androidTest/java/dev/dimension/flare/ui/screen/media/MediaPostSheetTest.kt`

**Interfaces:**
- Produces in `MediaPostSheet.kt`:
  - `private val COMPACT_DRAG_HANDLE_HEIGHT = 20.dp`
  - `private fun MediaPostSheetDragHandle(modifier: Modifier = Modifier)` rendering M3 standard `32.dp × 4.dp` pill (`MaterialTheme.shapes.extraLarge`, `MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)`) with `padding(top = 10.dp, bottom = 6.dp)` and `semantics { contentDescription = stringResource(R.string.media_post_drag_handle) }`.

- [ ] **Step 1: Add compact drag handle assertion to `MediaPostSheetTest.kt`**

In `app/src/androidTest/java/dev/dimension/flare/ui/screen/media/MediaPostSheetTest.kt`:
- Add test `compactDragHandlePreservesSemanticsAndReducesTopHeight`:
  - Mount `MediaPostSheet(post = testPost(), quotes = persistentListOf(), visible = true, ...)`.
  - Fetch `val handleNode = composeRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)).fetchSemanticsNode()`.
  - Assert `handleNode.config.contains(SemanticsProperties.ContentDescription)` (not missing!).
  - Assert `handleNode.boundsInRoot.height` converted to dp is `<= 24f` (verifying `20.dp` compact handle instead of M3's `48.dp` default).

- [ ] **Step 2: Add string resource and implement compact drag handle & top padding in `MediaPostSheet.kt`**

- In `app/src/main/res/values/strings.xml`:
  - Add `<string name="media_post_drag_handle">Drag handle</string>`.
- In `app/src/main/java/dev/dimension/flare/ui/screen/media/MediaPostSheet.kt`:
  - Change initial `var handleHeight by remember { mutableStateOf(48.dp) }` → `mutableStateOf(20.dp)`.
  - Replace `BottomSheetDefaults.DragHandle(Modifier.onSizeChanged { ... })` with `MediaPostSheetDragHandle(Modifier.onSizeChanged { handleHeight = with(density) { it.height.toDp() } })`.
  - Implement `MediaPostSheetDragHandle(modifier: Modifier = Modifier)`:
    - Outer `Box(modifier.padding(top = 10.dp, bottom = 6.dp).semantics { contentDescription = dragHandleDescription })`
    - Inner `Surface(color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), shape = MaterialTheme.shapes.extraLarge) { Box(Modifier.size(width = 32.dp, height = 4.dp)) }`.
  - In `MediaPostContent`: change `top = 8.dp` in `padding(...)` to `top = 4.dp`.

- [ ] **Step 3: Compile & verify Android build, lint/warnings, and tests**

Run:
```bash
./gradlew :app:testDebugUnitTest --tests "dev.dimension.flare.ui.screen.media.*" :app:compileDebugAndroidTestKotlin :app:assembleDebug
```
Expected: PASS with zero warnings. (If an Android emulator/device is available, run `MediaPostSheetTest` and `VideoPlaybackSpeedTest` via `:app:connectedDebugAndroidTest`.)

- [ ] **Step 4: Commit Task 4**

```bash
git add app/src/main/res/values/strings.xml app/src/main/java/dev/dimension/flare/ui/screen/media/MediaPostSheet.kt app/src/androidTest/java/dev/dimension/flare/ui/screen/media/MediaPostSheetTest.kt
git commit -m "fix(android): tighten media post sheet drag handle and top padding"
```
