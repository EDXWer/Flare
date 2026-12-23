# iOS Custom Native-Style Video Progress Scrubber Design

Date: 2026-12-22  
Branch: `ios_video_progress_haptic_bug`

## 1. Intent & Why

On iOS 26+ (Liquid Glass), SwiftUI's `Slider` inside `VideoProgressScrubber` (`StatusMediaVideoView.swift`) wraps `UISlider` backed by `_UIFluidSliderInteraction` and `_UIFluidSliderFeedbackConductor`. When a user drags the progress bar to the end while playing:

1. Releasing triggers an `AnimationKit` elastic rebound spring (~550 ms at 60 Hz) from `> 1.0` back to `1.0`.
2. `AVQueuePlayer` (`actionAtItemEnd = .advance`) immediately loops to `~0.002 s` and writes `UISlider.setValue(~0.0001)` back while the rebound spring is still running.
3. Programmatic `setValue` moves `_UIFluidSliderFeedbackConductor` out of the right-edge zone without cancelling the spring. On the next frame, the spring snaps `UISlider` back to `1.0`, fires a Taptic Engine edge haptic (`fb=3`), and causes SwiftUI to synthesize a new `onEditingChanged(true) → onEditingChanged(false)` cycle — creating a 60 Hz ping-pong twitch and continuous vibration loop.
4. Off-thumb drags (`isTracking == false`) and dynamic time-label width changes on `>= 10:00` videos (`"0:00" ↔ "10:00"`) amplify the loop even further.

Replacing SwiftUI `Slider` with a custom native-styled morphing capsule scrubber decouples visual overscroll physics from the playback progress value and gives Flare full control over gestures, fine scrubbing, and boundary haptics.

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- Match Apple's native iOS media scrubber design language (Apple Music / Apple TV / `AVPlayerViewController` morphing capsule track) inside `MediaViewerScreen`'s Liquid Glass `bottomOverlay`.
- Support **tap-to-jump**, **relative horizontal dragging**, and **vertical-distance fine scrubbing** (`1× / 0.5× / 0.25×`).
- Provide subtle rubber-band visual deformation at `0%` and `100%` completely decoupled from progress values, with strictly **single-shot** boundary haptics.
- Preserve Flare's existing **auto-loop** behavior when releasing at `100%` while playing (clean transition back to `0:00` with zero twitch or extra haptic); paused videos remain at `100%`.
- Keep time-label widths stable so `>= 10:00` videos never cause horizontal layout jitter.
- Prevent `MediaViewerDismissGestureHost`'s window-level vertical dismiss pan from hijacking touches on the scrubber (especially during vertical fine scrubbing).
- Maintain full VoiceOver adjustability and existing `VideoControlView` invariants (no parent re-evaluation or speed-menu rebuilds on progress ticks).

### Non-Goals
- Changing `SharedVideoPlayer`'s 3-item `AVQueuePlayer` looping architecture.
- Replacing `MediaPageSlider` (discrete page slider for `> 10` media items).
- Adding a macOS scrubber (`VideoControlView` remains `#if os(iOS)`).
- Adding video frame thumbnail preview popovers while scrubbing.

### Anti-Goals
- Any rebound animation feeding back into progress writes, seek commits, or haptics.
- Getting stuck in `isSeeking == true` when touches are interrupted (`touchesCancelled`).
- Letting vertical fine-scrubbing pull down and dismiss `MediaViewerScreen`.

## 3. Constraints

- **Deployment target**: iOS 17+ (including iOS 26+ Liquid Glass `bottomOverlay` and pre-iOS 26 `.regularMaterial` fallback).
- **Module boundary**:
  - `VideoControlView` / `VideoProgressScrubber` live in `FlareAppleUI` (`appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift`).
  - `MediaViewerDismissGestureHost` and `MediaViewerDismissGesturePolicy` live in the `ios` app target (`appleApp/ios/UI/Screen/MediaViewerScreen.swift`, `appleApp/ios/Common/MediaViewerDismissGesturePolicy.swift`).
  - `MediaViewerDismissGesturePolicy` imports only `UIKit`; touch exclusion should rely on UIKit (`UIControl` ancestry) rather than importing `FlareAppleUI`.
- **Existing tests**: `VideoControlViewTests` (`appleApp/iosControllerTests/VideoControlViewTests.swift`) currently locates a `UISlider` to inspect progress and frame geometry; it must be updated to inspect the new scrubber while preserving all coverage.

## 4. Approaches Considered

| Approach | Summary | Trade-offs | Decision |
|---|---|---|---|
| **0. Keep SwiftUI `Slider` with workarounds** | Use `.sliderThumbVisibility(.hidden)` + edge freeze or `.id` reset. | Relies on undocumented `_UIFluidSliderInteraction` spring timings (~550 ms); trades off either a ~0.65 s visual lag on loop or clipped release animations / VoiceOver focus loss. | Rejected |
| **1. SwiftUI Visual Layer + Pure Swift Engine + Thin UIKit `UIControl` Touch Layer** | Render the morphing capsule, spring animations, fixed-width time labels, and VoiceOver controls in SwiftUI; capture raw touches via a transparent `UIViewRepresentable` (`UIControl` subclass); house all tap/scrub/tier/overscroll/haptic logic in a pure Swift value type. | Instant `touchesBegan` morphing, first-class `touchesCancelled` recovery, clean UIKit `UIControl` exclusion from `MediaViewerDismissGestureHost` during vertical fine scrubbing, and 100% deterministic unit testing of scrubbing math. Small ~60-line UIKit touch bridge. | **Selected** |
| **2. Pure SwiftUI `DragGesture(minimumDistance: 0)` + Exclusion Marker** | Handle touch via SwiftUI `DragGesture` and place an empty UIKit marker view behind `bottomOverlay`. | Slightly less UIKit code, but SwiftUI `DragGesture` lacks a dedicated `onCancelled` callback (forcing `@GestureState` cancellation workarounds) and gives weaker gesture priority control against window-level `UIPanGestureRecognizer`. | Rejected |

## 5. Design Specification

### 5.1 Visual Anatomy (Native Morphing Capsule)

```text
Resting (track height 6pt, hit area 44pt):
  0:12   ━━━━━━──────────   1:30

Active scrubbing (spring height 11pt, leading time emphasized):
  0:45   █████████░░░░░░░   1:30

Edge overscroll (visual-only damped stretch <= 7pt, value clamped):
  1:30   █████████████████▏ 1:30
```

- **Row layout**: `HStack(spacing: 8)` inside `VideoProgressScrubber`, aligned with Play/Pause and Speed Menu (`minHeight: 44`).
- **Time labels**:
  - `.font(.caption).monospacedDigit()`, single line.
  - Leading time label wrapped in `ZStack(alignment: .trailing)` over a `.hidden()` `Text(formatTime(max(duration, 0)))` placeholder so the scrubber width stays completely fixed across `0:00 → 10:00+` transitions.
  - Leading time uses `.secondary` while resting and `.primary` while actively scrubbing; trailing duration stays `.secondary`.
- **Track & fill**:
  - Track shape: `Capsule()` centered inside a `44pt`-tall hit target.
  - Height: `6pt` resting → `11pt` active (`.spring(response: 0.24, dampingFraction: 0.82)`).
  - Unfilled track color: `.primary.opacity(0.20)`.
  - Filled track color: `.primary` (native high-contrast monochrome over both Liquid Glass and fallback material).
  - Progress fill width: `clampedProgress * renderedTrackWidth`, clipped by the track `Capsule()`.
- **Decoupled rubber-band overscroll**:
  - Purely visual `overscrollOffset` (negative at left edge, positive at right edge), computed with damped saturation: `maxStretch * (1 - exp(-abs(excess) / resistance))`, with `maxStretch = 7pt` and `resistance = 60pt`.
  - Anchor the opposite end so stretching past `100%` extends slightly rightward (width `+= stretch`, subtle height compression up to `1.5pt`), and stretching past `0%` extends slightly leftward.
  - On release or cancel, `overscrollOffset` springs back to `0` independently of `progress`.

### 5.2 Scrubbing & Haptic State Machine (`VideoScrubberEngine`)

Encapsulated in a pure Swift value type (`VideoScrubberEngine`) with zero UIKit dependency so all transitions can be exhaustively unit tested:

- **Touch Down (`begin(at:trackWidth:currentProgress:)`)**:
  - Marks interaction active (triggers track thickening immediately).
  - Records initial touch point, `startProgress`, and arms edge haptics:
    - `startEdgeArmed = currentProgress > edgeRearmThreshold`
    - `endEdgeArmed = currentProgress < (1 - edgeRearmThreshold)`
    - (`edgeRearmThreshold = 0.03`)
  - Does **not** jump progress yet (waits to classify tap vs drag).
  - Caller pauses playback (`wasPlayingBeforeSeek = isPlaying; isPlaying = false; isSeeking = true`).
- **Touch Move (`update(to:trackMidY:trackWidth:)`)**:
  - Tap-to-drag threshold: once `hypot(x - startX, y - startY) >= 8pt` (or once already dragging), transitions from `.pendingTap` to `.scrubbing`.
  - In `.scrubbing`, applies incremental horizontal delta `dx = x - lastX`:
    - Vertical fine-scrubbing multiplier from `verticalDistance = abs(y - trackMidY)`:
      - `< 44pt` → `1.0`
      - `44pt ..< 96pt` → `0.5`
      - `>= 96pt` → `0.25`
    - Raw next progress `candidate = progress + (dx / trackWidth) * multiplier`.
    - Clamping & overscroll:
      - If `candidate <= 0`: `progress = 0`; if `dx < 0`, accumulate `excess -= abs(dx)` (drives left rubber-band); if `dx > 0`, immediately clear `excess = 0` and advance so reversing direction has zero dead-zone.
      - If `candidate >= 1`: `progress = 1`; if `dx > 0`, accumulate `excess += abs(dx)` (drives right rubber-band); if `dx < 0`, immediately clear `excess = 0` and scrub left with zero dead-zone.
      - Otherwise: `progress = candidate`, `excess = 0`.
  - **Single-shot edge haptic emission**:
    - Re-arms `startEdgeArmed` once `progress >= 0.03`; re-arms `endEdgeArmed` once `progress <= 0.97`.
    - Emits `.edgeImpact` **once** when `progress == 0 && startEdgeArmed` (immediately setting `startEdgeArmed = false`) or when `progress == 1 && endEdgeArmed` (immediately setting `endEdgeArmed = false`).
    - UI layer plays `UIImpactFeedbackGenerator(style: .rigid).impactOccurred(intensity: 0.7)` on `.edgeImpact`.
- **Touch Up (`end(at:trackWidth:)`)**:
  - If still `.pendingTap`: computes `progress = clamp(x / trackWidth, 0...1)` (tap-to-jump), no edge haptic.
  - Clears active visual state and resets `excess = 0` (spring back).
  - Commits `committedSeconds = progress * duration` to `timeSource.setTime(...)`, updates `baselineSeconds` / `baselineDate`, sets `isSeeking = false`, and resumes `isPlaying = true` if `wasPlayingBeforeSeek` (naturally looping via `AVQueuePlayer` if released at `100%`).
- **Touch Cancelled (`cancel()`)**:
  - Reverts displayed `progress` to `startProgress`, clears active state and `excess = 0`, sets `isSeeking = false`, and restores `isPlaying = true` if `wasPlayingBeforeSeek` without committing a bogus seek.

### 5.3 UIKit Touch Capture & Dismiss Gesture Integration

- **Touch overlay (`VideoScrubberTouchControl: UIControl`)**:
  - Transparent `UIViewRepresentable` overlaid on the `44pt`-tall scrubber track area (`isAccessibilityElement = false`, `isExclusiveTouch = true`).
  - Overrides `touchesBegan`, `touchesMoved`, `touchesEnded`, `touchesCancelled` to forward local points directly to `VideoScrubberEngine`.
  - Exposes read-only normalized `progress` (and `accessibilityIdentifier = "video-progress-scrubber-control"` or direct type lookup) for `VideoControlViewTests` inspection without leaking implementation details into production behavior.
- **Dismiss gesture protection**:
  - Add `MediaViewerDismissGesturePolicy.touchesInteractiveControl(_ view: UIView) -> Bool` (walks `view` and superviews returning `true` if any is a `UIControl`).
  - In `MediaViewerDismissGestureHost.gestureRecognizer(_:shouldReceive:)`, return `false` for the dismiss `panRecognizer` when `MediaViewerDismissGesturePolicy.touchesInteractiveControl(touchedView)` is `true`.

### 5.4 Accessibility (VoiceOver)

- Apply on the SwiftUI scrubber track container:
  - `.accessibilityElement(children: .ignore)`
  - `.accessibilityIdentifier("video-progress-scrubber")`
  - `.accessibilityLabel(Text("media_playback_position", bundle: FlareAppleUILocalization.bundle))`
  - `.accessibilityValue(Text("\(formatTime(sliderValue)) / \(formatTime(duration))"))`
  - `.accessibilityAdjustableAction`: `.increment` / `.decrement` steps by `max(5, duration * 0.05)` seconds (clamped to `0...duration`), commits via `timeSource.setTime(...)`, and keeps playback state intact.

## 6. Left to the Builder

- Exact file placement for `VideoScrubberEngine` and `VideoProgressScrubber` (separate file(s) under `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/` + updating `appleApp/project.yml` if a new file is added to `TimelineTests`).
- Fine-tuning visual opacity/spring constants against iOS 26/27 light and dark mode if visual inspection warrants minor adjustments.
- Migrating `VideoControlViewTests.swift` from `UISlider` lookup to the new scrubber control and adding unit tests for `VideoScrubberEngine` (tap-to-jump, relative scrubbing, fine-scrubbing speed tiers, single-shot edge haptics, rubber-band bounds, cancel recovery) and `MediaViewerDismissGesturePolicy.touchesInteractiveControl`.
