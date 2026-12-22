# iOS Custom Native-Style Video Progress Scrubber Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace SwiftUI `Slider` in iOS `VideoProgressScrubber` with a custom Apple-native morphing capsule progress scrubber (tap-to-jump, relative scrubbing with vertical fine-scrubbing tiers, decoupled edge rubber-band stretch, single-shot edge haptic, and dismiss-gesture protection) that eliminates the iOS 26+ edge-twitch and continuous haptic vibration bug while preserving auto-loop playback.

**Architecture:** Split the scrubber into three focused pieces: (1) a pure cross-platform Swift value-type state machine (`VideoScrubberEngine`) handling tap-vs-drag classification, vertical fine-scrubbing multipliers, rubber-band stretch math, and single-shot edge haptic gating; (2) an iOS-only SwiftUI morphing capsule view (`VideoProgressScrubber`) overlaid with a thin `UIControl` touch bridge (`VideoScrubberTouchControl`) for zero-latency press feedback, `touchesCancelled` recovery, and `MediaViewerDismissGestureHost` exclusion; and (3) a `UIControl` ancestor check in `MediaViewerDismissGesturePolicy` so vertical fine-scrubbing never triggers media-viewer dismissal.

**Tech Stack:** Swift 6.3 (`SWIFT_APPROACHABLE_CONCURRENCY`, `SWIFT_UPCOMING_FEATURE_MEMBER_IMPORT_VISIBILITY`), SwiftUI, UIKit, XCTest, XcodeGen (`appleApp/project.yml`).

**Spec:** [2026-12-22-ios-video-progress-scrubber-design.md](file:///Users/tlaster/.gemini/antigravity/worktrees/Flare/ios_video_progress_haptic_bug/docs/superpowers/specs/2026-12-22-ios-video-progress-scrubber-design.md)

## Global Constraints

- Minimum deployment targets: iOS 17.0+, macOS 14.0+ (`FlareAppleUI` builds for both iOS and macOS; UIKit code must stay inside `#if os(iOS)`).
- Swift 6.3 concurrency: `FlareAppleUI` defaults to `@MainActor` isolation while `iOSTests` defaults to `nonisolated`. Shared pure value types compiled in both targets must be marked `nonisolated public` and `Sendable`, with explicit module imports (`Foundation`, `CoreGraphics`, `UIKit`, `SwiftUI`).
- `MediaViewerDismissGesturePolicy` imports only `UIKit` (do not import `FlareAppleUI`).
- Do not modify `SharedVideoPlayer`, `MediaPageSlider`, or macOS playback UI.
- Preserve existing `VideoControlView` invariants: playback progress updates must neither re-evaluate the parent media viewer nor rebuild an open speed menu.

## Review Focus

1. **Zero / non-finite duration or zero track width** (`.loading` before metadata or zero-width initial layout): begin/update/end/tap/adjust must never divide by zero or produce `NaN`/`Infinity` progress.
2. **Immediate direction reversal after edge overscroll**: dragging far past `0%` or `100%` and moving inward must immediately scrub away from the edge on the first inward delta (zero dead-zone) and reset visual stretch to `0`.
3. **Starting a touch already at `0%` or `100%`**: dragging further outward from an already-reached edge must not fire a spurious edge haptic until progress moves inward by at least `3%` (`0.03`) and returns.
4. **System touch interruption (`touchesCancelled`) mid-scrub**: `isSeeking` must reset to `false`, displayed progress must revert to the pre-scrub position, visual stretch must reset to `0`, and `isPlaying` must restore `wasPlayingBeforeSeek` without committing a seek.
5. **Immediate loop-back after releasing at `100%` while playing**: committing `duration` and immediately receiving `~0.002 s` from `AVQueuePlayer` must update the scrubber cleanly to `~0` with zero additional haptics, zero re-entered seek states, and zero bounce back to `1.0`.

---

## File Map

- **Create** `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoScrubberEngine.swift`: Cross-platform pure Swift scrubbing state machine & physics (`VideoScrubberEngine`, `VideoScrubberPhase`, `VideoScrubberUpdate`, `VideoScrubberEndResult`).
- **Create** `appleApp/iosTests/VideoScrubberEngineTests.swift`: Deterministic unit tests for `VideoScrubberEngine`.
- **Modify** `appleApp/project.yml`: Add `VideoScrubberEngine.swift` to `iOSTests.sources` so `iOSTests` compiles and tests it directly; regenerate `appleApp/Flare.xcodeproj` via `xcodegen`.
- **Modify** `appleApp/ios/Common/MediaViewerDismissGesturePolicy.swift`: Add `touchesInteractiveControl(_ view: UIView) -> Bool`.
- **Modify** `appleApp/ios/UI/Screen/MediaViewerScreen.swift`: Guard dismiss `panRecognizer` in `MediaViewerDismissGestureHost.gestureRecognizer(_:shouldReceive:)` with `!MediaViewerDismissGesturePolicy.touchesInteractiveControl(touchedView)`.
- **Modify** `appleApp/iosTests/MediaViewerDismissGesturePolicyTests.swift`: Add unit tests for `touchesInteractiveControl(_:)`.
- **Create** `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoProgressScrubber.swift`: iOS-only `VideoScrubberTouchControl`, `VideoScrubberTouchOverlay`, and morphing capsule `VideoProgressScrubber`.
- **Modify** `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift`: Change `VideoTimeSource` visibility from `private` to `internal` (module-internal to `FlareAppleUI`) and remove the old `Slider`-based `VideoProgressScrubber` struct.
- **Modify** `appleApp/iosControllerTests/VideoControlViewTests.swift`: Migrate `Fixture` from `UISlider` to `VideoScrubberTouchControl` and add regression tests for fixed label width, edge-release loop-back with single-shot haptic, tap-to-jump, and `touchesCancelled` recovery.

---

### Task 1: Pure Swift Scrubbing & Physics Engine (`VideoScrubberEngine`)

**Files:**
- Create: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoScrubberEngine.swift`
- Modify: `appleApp/project.yml` (`iOSTests.sources`, around lines 263–270)
- Test: `appleApp/iosTests/VideoScrubberEngineTests.swift`

**Interfaces:**
- Consumes: `CoreGraphics`, `Foundation` only.
- Produces (in `FlareAppleUI` and `iOSTests`):
  - `nonisolated public enum VideoScrubberPhase: Equatable, Sendable { case idle, pendingTap, scrubbing }`
  - `nonisolated public struct VideoScrubberUpdate: Equatable, Sendable { public let progress: Double; public let overscrollOffset: CGFloat; public let heightCompression: CGFloat; public let hapticTriggered: Bool }`
  - `nonisolated public struct VideoScrubberEndResult: Equatable, Sendable { public let progress: Double; public let didCommit: Bool }`
  - `nonisolated public struct VideoScrubberEngine: Equatable, Sendable`:
    - Constants:
      - `public static let tapThresholdPoints: CGFloat = 8`
      - `public static let halfSpeedVerticalDistance: CGFloat = 44`
      - `public static let fineSpeedVerticalDistance: CGFloat = 96`
      - `public static let edgeRearmThreshold: Double = 0.03`
      - `public static let maxOverscrollStretch: CGFloat = 7`
      - `public static let overscrollResistance: CGFloat = 60`
      - `public static let maxHeightCompression: CGFloat = 1.5`
    - Properties: `public private(set) var phase: VideoScrubberPhase`, `public private(set) var progress: Double`, `public private(set) var startProgress: Double`, `public private(set) var overscrollOffset: CGFloat`, `public private(set) var heightCompression: CGFloat`
    - Methods:
      - `public init()`
      - `public static func speedMultiplier(verticalDistance: CGFloat) -> Double`
      - `public static func dampedStretch(excess: CGFloat) -> CGFloat`
      - `public static func accessibleStep(duration: Double) -> Double`
      - `public mutating func begin(at point: CGPoint, currentProgress: Double)`
      - `public mutating func update(to point: CGPoint, trackMidY: CGFloat, trackWidth: CGFloat) -> VideoScrubberUpdate`
      - `public mutating func end(at point: CGPoint, trackWidth: CGFloat) -> VideoScrubberEndResult`
      - `public mutating func cancel() -> Double`

- [ ] **Step 1: Wire `VideoScrubberEngine.swift` into `appleApp/project.yml` and write failing unit tests in `appleApp/iosTests/VideoScrubberEngineTests.swift`**

Add `- path: Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoScrubberEngine.swift` under `iOSTests.sources` in `appleApp/project.yml`, create a stub `VideoScrubberEngine.swift` only if needed for XcodeGen, or write the test file directly:

```swift
import CoreGraphics
import XCTest

final class VideoScrubberEngineTests: XCTestCase {
    func testTapWithinThresholdJumpsDirectlyToTappedFractionWithoutHaptic() {
        var engine = VideoScrubberEngine()
        engine.begin(at: CGPoint(x: 150, y: 22), currentProgress: 0.2)
        let move = engine.update(to: CGPoint(x: 154, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(engine.phase, .pendingTap)
        XCTAssertEqual(move.progress, 0.2, accuracy: 0.0001)
        XCTAssertFalse(move.hapticTriggered)

        let end = engine.end(at: CGPoint(x: 154, y: 22), trackWidth: 200)
        XCTAssertTrue(end.didCommit)
        XCTAssertEqual(end.progress, 0.77, accuracy: 0.0001)
        XCTAssertEqual(engine.phase, .idle)
        XCTAssertEqual(engine.overscrollOffset, 0)
    }

    func testHorizontalDragUsesRelativeDeltaFromStartingProgress() {
        var engine = VideoScrubberEngine()
        engine.begin(at: CGPoint(x: 20, y: 22), currentProgress: 0.5)
        let update = engine.update(to: CGPoint(x: 70, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(engine.phase, .scrubbing)
        // +50pt over 200pt at 1x = +0.25 from 0.5 -> 0.75
        XCTAssertEqual(update.progress, 0.75, accuracy: 0.0001)
        XCTAssertFalse(update.hapticTriggered)
    }

    func testVerticalDistanceAppliesFineScrubbingSpeedTiers() {
        XCTAssertEqual(VideoScrubberEngine.speedMultiplier(verticalDistance: 0), 1.0)
        XCTAssertEqual(VideoScrubberEngine.speedMultiplier(verticalDistance: 43.9), 1.0)
        XCTAssertEqual(VideoScrubberEngine.speedMultiplier(verticalDistance: 44), 0.5)
        XCTAssertEqual(VideoScrubberEngine.speedMultiplier(verticalDistance: 95.9), 0.5)
        XCTAssertEqual(VideoScrubberEngine.speedMultiplier(verticalDistance: 96), 0.25)

        var engine = VideoScrubberEngine()
        engine.begin(at: CGPoint(x: 100, y: 22), currentProgress: 0.5)
        // Move vertically to fine tier (y = 130, dist = 108 >= 96 -> 0.25x) and +40pt horizontally
        let update = engine.update(to: CGPoint(x: 140, y: 130), trackMidY: 22, trackWidth: 200)
        // +40 / 200 * 0.25 = +0.05 -> 0.55
        XCTAssertEqual(update.progress, 0.55, accuracy: 0.0001)
    }

    func testEdgeHapticFiresOncePerCrossingAndRearmsOnlyAfterMovingThreePercentAway() {
        var engine = VideoScrubberEngine()
        engine.begin(at: CGPoint(x: 100, y: 22), currentProgress: 0.9)

        let hitEnd = engine.update(to: CGPoint(x: 140, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(hitEnd.progress, 1.0)
        XCTAssertTrue(hitEnd.hapticTriggered)
        XCTAssertGreaterThan(hitEnd.overscrollOffset, 0)
        XCTAssertLessThanOrEqual(hitEnd.overscrollOffset, VideoScrubberEngine.maxOverscrollStretch)

        // Continuing outward must not re-trigger haptic
        let moreOutward = engine.update(to: CGPoint(x: 200, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(moreOutward.progress, 1.0)
        XCTAssertFalse(moreOutward.hapticTriggered)

        // Reversing inward must immediately leave 1.0 (zero dead-zone) and clear overscroll
        let backSmall = engine.update(to: CGPoint(x: 196, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(backSmall.progress, 0.98, accuracy: 0.0001)
        XCTAssertEqual(backSmall.overscrollOffset, 0)

        // Returning to 1.0 from 0.98 (< 3% away) must NOT re-trigger haptic
        let rehitTooSoon = engine.update(to: CGPoint(x: 204, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(rehitTooSoon.progress, 1.0)
        XCTAssertFalse(rehitTooSoon.hapticTriggered)

        // Moving >= 3% away (to <= 0.97) re-arms the edge
        let backEnough = engine.update(to: CGPoint(x: 194, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(backEnough.progress, 0.95, accuracy: 0.0001)

        let rehitArmed = engine.update(to: CGPoint(x: 210, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(rehitArmed.progress, 1.0)
        XCTAssertTrue(rehitArmed.hapticTriggered)
    }

    func testStartingAlreadyAtEdgeDoesNotFireSpuriousHapticOnOutwardDrag() {
        var engine = VideoScrubberEngine()
        engine.begin(at: CGPoint(x: 200, y: 22), currentProgress: 1.0)
        let outward = engine.update(to: CGPoint(x: 240, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(outward.progress, 1.0)
        XCTAssertFalse(outward.hapticTriggered)
        XCTAssertGreaterThan(outward.overscrollOffset, 0)

        var leftEngine = VideoScrubberEngine()
        leftEngine.begin(at: CGPoint(x: 0, y: 22), currentProgress: 0.0)
        let leftOutward = leftEngine.update(to: CGPoint(x: -40, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(leftOutward.progress, 0.0)
        XCTAssertFalse(leftOutward.hapticTriggered)
        XCTAssertLessThan(leftOutward.overscrollOffset, 0)
    }

    func testCancelRevertsToStartProgressAndClearsVisualState() {
        var engine = VideoScrubberEngine()
        engine.begin(at: CGPoint(x: 50, y: 22), currentProgress: 0.3)
        _ = engine.update(to: CGPoint(x: 250, y: 22), trackMidY: 22, trackWidth: 200)
        XCTAssertEqual(engine.progress, 1.0)
        XCTAssertGreaterThan(engine.overscrollOffset, 0)

        let reverted = engine.cancel()
        XCTAssertEqual(reverted, 0.3, accuracy: 0.0001)
        XCTAssertEqual(engine.phase, .idle)
        XCTAssertEqual(engine.progress, 0.3, accuracy: 0.0001)
        XCTAssertEqual(engine.overscrollOffset, 0)
        XCTAssertEqual(engine.heightCompression, 0)
    }

    func testZeroOrNonFiniteTrackWidthAndProgressNeverProduceNaN() {
        var engine = VideoScrubberEngine()
        engine.begin(at: CGPoint(x: 10, y: 22), currentProgress: .nan)
        XCTAssertEqual(engine.progress, 0)

        let update = engine.update(to: CGPoint(x: 50, y: 22), trackMidY: 22, trackWidth: 0)
        XCTAssertTrue(update.progress.isFinite)
        XCTAssertEqual(update.progress, 0)
        XCTAssertEqual(update.overscrollOffset, 0)

        let end = engine.end(at: CGPoint(x: 50, y: 22), trackWidth: 0)
        XCTAssertTrue(end.progress.isFinite)
        XCTAssertEqual(end.progress, 0)
    }

    func testAccessibleStepUsesAtLeastFiveSecondsOrFivePercentOfDuration() {
        XCTAssertEqual(VideoScrubberEngine.accessibleStep(duration: 0), 0)
        XCTAssertEqual(VideoScrubberEngine.accessibleStep(duration: 30), 5)
        XCTAssertEqual(VideoScrubberEngine.accessibleStep(duration: 600), 30)
    }
}
```

- [ ] **Step 2: Regenerate project and run `VideoScrubberEngineTests` to verify it fails**

Run:
```bash
cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme CI-iOS -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:iOSTests/VideoScrubberEngineTests
```
(If no booted simulator matches `name=iPhone 17 Pro`, pass an available iOS Simulator destination ID from `xcrun simctl list devices available`.)
Expected: FAIL to compile (`cannot find 'VideoScrubberEngine' in scope`).

- [ ] **Step 3: Implement `VideoScrubberEngine` in `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoScrubberEngine.swift`**

Implement the exact types and signatures listed in the `Interfaces` block above:
- `dampedStretch(excess:)` returns `maxOverscrollStretch * (1 - exp(-abs(excess) / overscrollResistance))` (preserving sign as `0` for `<= 0` magnitude; caller applies sign `-1` for left overscroll and `+1` for right overscroll).
- `heightCompression` scales linearly with `abs(overscrollOffset) / maxOverscrollStretch * maxHeightCompression`.
- In `update(to:trackMidY:trackWidth:)`:
  - Guard `phase != .idle`, `trackWidth.isFinite`, `trackWidth > 0`, `point.x.isFinite`, `point.y.isFinite`.
  - When transitioning from `.pendingTap` to `.scrubbing` (once `hypot(point.x - startPoint.x, point.y - startPoint.y) >= tapThresholdPoints`), apply the delta from `startPoint.x` (`dx = point.x - startPoint.x`) so the first drag step feels seamless with zero jump, then track `lastPoint = point` on subsequent moves.
  - When `candidate <= 0`: clamp `progress = 0`, accumulate `excess = dx < 0 ? excess - abs(dx) : 0`. When `candidate >= 1`: clamp `progress = 1`, accumulate `excess = dx > 0 ? excess + abs(dx) : 0`. When `0 < candidate < 1`: `progress = candidate`, `excess = 0`.
  - Note on zero-dead-zone reversal: because `progress` is already `1.0` when `dx < 0`, `candidate = 1.0 + (dx / trackWidth) * multiplier < 1.0`, so it immediately lands in the `0 < candidate < 1` branch and sets `excess = 0` on the first inward move.
  - Single-shot edge haptic: re-arm `startEdgeArmed` when `progress >= edgeRearmThreshold`; re-arm `endEdgeArmed` when `progress <= 1 - edgeRearmThreshold`; fire `hapticTriggered = true` and disarm when `progress == 0 && startEdgeArmed` or `progress == 1 && endEdgeArmed`.
- In `end(at:trackWidth:)`:
  - If `phase == .pendingTap` and `trackWidth.isFinite && trackWidth > 0`: set `progress = clamp(point.x / trackWidth, 0...1)`.
  - Reset `phase = .idle`, `excess = 0`, `overscrollOffset = 0`, `heightCompression = 0`; return `VideoScrubberEndResult(progress: progress, didCommit: true)`.
- In `cancel()`:
  - Reset `progress = startProgress`, `phase = .idle`, `excess = 0`, `overscrollOffset = 0`, `heightCompression = 0`; return `startProgress`.

- [ ] **Step 4: Run `VideoScrubberEngineTests` to verify all tests pass**

Run:
```bash
cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme CI-iOS -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:iOSTests/VideoScrubberEngineTests
```
Expected: All 8 tests in `VideoScrubberEngineTests` PASS.

- [ ] **Step 5: Commit Task 1**

```bash
git add docs/superpowers/specs/2026-12-22-ios-video-progress-scrubber-design.md docs/superpowers/plans/2026-12-22-ios-video-progress-scrubber.md appleApp/project.yml appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoScrubberEngine.swift appleApp/iosTests/VideoScrubberEngineTests.swift
git commit -m "feat(ios): add pure VideoScrubberEngine for native-style video scrubbing"
```

---

### Task 2: Exclude Interactive `UIControl` Touches from Media Viewer Dismiss Pan

**Files:**
- Modify: `appleApp/ios/Common/MediaViewerDismissGesturePolicy.swift:104-113`
- Modify: `appleApp/ios/UI/Screen/MediaViewerScreen.swift:1111-1145`
- Test: `appleApp/iosTests/MediaViewerDismissGesturePolicyTests.swift`

**Interfaces:**
- Consumes: `UIKit` (`UIView`, `UIControl`).
- Produces:
  - `MediaViewerDismissGesturePolicy.touchesInteractiveControl(_ view: UIView) -> Bool` (`@MainActor static func`)

- [ ] **Step 1: Write failing unit tests in `appleApp/iosTests/MediaViewerDismissGesturePolicyTests.swift`**

Add right after `testChromeTapTargetsThePager()`:

```swift
    @MainActor
    func testTouchesInteractiveControlDetectsControlsAndTheirSubviews() {
        let control = UIControl()
        let child = UIView()
        control.addSubview(child)
        let scrollView = UIScrollView()
        let mediaView = UIView()
        scrollView.addSubview(mediaView)

        XCTAssertTrue(MediaViewerDismissGesturePolicy.touchesInteractiveControl(control))
        XCTAssertTrue(MediaViewerDismissGesturePolicy.touchesInteractiveControl(child))
        XCTAssertTrue(MediaViewerDismissGesturePolicy.touchesInteractiveControl(UIButton()))
        XCTAssertFalse(MediaViewerDismissGesturePolicy.touchesInteractiveControl(mediaView))
        XCTAssertFalse(MediaViewerDismissGesturePolicy.touchesInteractiveControl(scrollView))
    }
```

- [ ] **Step 2: Run `MediaViewerDismissGesturePolicyTests` to verify it fails**

Run:
```bash
cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme CI-iOS -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:iOSTests/MediaViewerDismissGesturePolicyTests
```
Expected: FAIL (`type 'MediaViewerDismissGesturePolicy' has no member 'touchesInteractiveControl'`).

- [ ] **Step 3: Implement `touchesInteractiveControl(_:)` and wire it into `MediaViewerDismissGestureHost`**

1. In `appleApp/ios/Common/MediaViewerDismissGesturePolicy.swift`, add alongside `touchesPager(_:)`:
   ```swift
   @MainActor
   static func touchesInteractiveControl(_ view: UIView) -> Bool
   ```
   Walk `view` up through `superview` and return `true` if any view `is UIControl`, else `false`.
2. In `appleApp/ios/UI/Screen/MediaViewerScreen.swift` inside `MediaViewerDismissGestureHost.Coordinator.gestureRecognizer(_:shouldReceive:)` (right after the `chromeTapRecognizer` check and `guard enabled else { return false }`):
   ```swift
   guard !MediaViewerDismissGesturePolicy.touchesInteractiveControl(touchedView) else {
       return false
   }
   ```

- [ ] **Step 4: Run `MediaViewerDismissGesturePolicyTests` to verify all tests pass**

Run:
```bash
cd appleApp && xcodebuild test -project Flare.xcodeproj -scheme CI-iOS -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:iOSTests/MediaViewerDismissGesturePolicyTests
```
Expected: All tests in `MediaViewerDismissGesturePolicyTests` PASS.

- [ ] **Step 5: Commit Task 2**

```bash
git add appleApp/ios/Common/MediaViewerDismissGesturePolicy.swift appleApp/ios/UI/Screen/MediaViewerScreen.swift appleApp/iosTests/MediaViewerDismissGesturePolicyTests.swift
git commit -m "fix(ios): prevent media viewer dismiss pan from hijacking interactive controls"
```

---

### Task 3: Morphing Capsule `VideoProgressScrubber` + UIKit Touch Bridge + Controller Tests

**Files:**
- Create: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoProgressScrubber.swift`
- Modify: `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift:32-65, 269-388`
- Test: `appleApp/iosControllerTests/VideoControlViewTests.swift`

**Interfaces:**
- Consumes:
  - `VideoTimeSource` (module-internal in `FlareAppleUI`, from `StatusMediaVideoView.swift`)
  - `VideoScrubberEngine`, `VideoScrubberPhase`, `VideoScrubberUpdate`, `VideoScrubberEndResult` (from Task 1)
  - `VideoState` (from `StatusMediaVideoView.swift`)
  - `FlareAppleUILocalization.bundle`
- Produces (in `FlareAppleUI`, `#if os(iOS)`):
  - `public final class VideoScrubberTouchControl: UIControl`:
    - `public private(set) var progress: Double` (clamped `0...1`, updated whenever `VideoProgressScrubber`'s displayed progress changes)
    - `public private(set) var hapticFeedbackCount: Int` (incremented each time single-shot edge haptic fires — lets controller tests assert exact haptic counts without swizzling private UIKit methods)
    - `public private(set) var isScrubbing: Bool`
    - Overrides `touchesBegan`, `touchesMoved`, `touchesEnded`, `touchesCancelled`
    - `isAccessibilityElement = false`, `isExclusiveTouch = true`
    - `accessibilityIdentifier = "video-progress-scrubber-control"`
  - `internal struct VideoProgressScrubber: View`:
    - Same initializer signature as previously used in `VideoControlView`:
      `init(isPlaying: Binding<Bool>, timeSource: VideoTimeSource, videoState: VideoState, playbackRate: Float)`
    - Accessibility on scrubber track container: `.accessibilityElement(children: .ignore)`, `.accessibilityIdentifier("video-progress-scrubber")`, `.accessibilityLabel(Text("media_playback_position", bundle: FlareAppleUILocalization.bundle))`, `.accessibilityValue(...)`, `.accessibilityAdjustableAction(...)`.

- [ ] **Step 1: Update `appleApp/iosControllerTests/VideoControlViewTests.swift` to inspect `VideoScrubberTouchControl` and add new regression tests**

1. Replace `Fixture.slider() -> UISlider` and `Self.findSlider(in:)` with `Fixture.scrubber() -> VideoScrubberTouchControl` and `Self.findScrubber(in:)`, updating `.value` reads to `.progress` across all 7 existing tests.
2. Add four new controller tests in `VideoControlViewTests`:
   - `testLeadingTimeLabelWidthRemainsStableAcrossTenMinuteBoundary()`: Host `VideoControlView` with `videoState = .paused(600)`. Measure `scrubber.frame` at `t = 0` (`"0:00"`) and `t = 600` (`"10:00"`). Assert `abs(frameAtZero.width - frameAtTenMinutes.width) <= 0.5` and `abs(frameAtZero.minX - frameAtTenMinutes.minX) <= 0.5`.
   - `testDraggingPastEndAndLoopingBackTriggersSingleHapticWithoutBouncing()`: Host `VideoControlView` with `videoState = .playing(15)`, `isPlaying = true`, `time = 7.5 s`. Drive `VideoScrubberTouchControl` through simulated `begin → drag to +300pt past right edge → end` via test-accessible event hooks or direct `touchesBegan`/`touchesMoved`/`touchesEnded` helper on `VideoScrubberTouchControl`, verify `scrubber.hapticFeedbackCount == 1`, `fixture.state.isPlaying == true`, `fixture.state.time.seconds == 15` (accuracy `0.05`). Then simulate `AVQueuePlayer` immediate loop-back (`fixture.state.time = CMTime(seconds: 0.002, preferredTimescale: 600)`), settle `200ms`, and assert `scrubber.progress < 0.05`, `scrubber.hapticFeedbackCount == 1` (no extra haptics), and `!scrubber.isScrubbing`.
   - `testCancellingScrubRestoresOriginalProgressAndPlaybackState()`: Host `VideoControlView` with `videoState = .playing(30)`, `isPlaying = true`, `time = 10 s`. Drive `begin → drag to right edge → cancel`. Assert `!scrubber.isScrubbing`, `fixture.state.isPlaying == true`, `fixture.state.time.seconds == 10` (accuracy `0.1`), and `scrubber.progress` reverts to `10.0 / 30.0` (accuracy `0.02`).
   - `testTappingTrackJumpsToTappedPositionWithoutHaptic()`: Host `VideoControlView` with `videoState = .paused(100)`, `time = 10 s`. Drive `begin` and `end` at `75%` of `scrubber.bounds.width` with `< 8pt` movement. Assert `fixture.state.time.seconds == 75` (accuracy `1.0`), `scrubber.progress == 0.75` (accuracy `0.02`), and `scrubber.hapticFeedbackCount == 0`.

*(Note: Provide clean `internal`/`public` helper methods on `VideoScrubberTouchControl` — `handleTouchBegan(at:)`, `handleTouchMoved(to:)`, `handleTouchEnded(at:)`, `handleTouchCancelled()` — called directly by both `touchesBegan/Moved/Ended/Cancelled` and controller tests so tests do not need fake `UITouch` synthesis.)*

- [ ] **Step 2: Run `VideoControlViewTests` to verify it fails**

Run:
```bash
cd appleApp && xcodegen generate && xcodebuild test -project Flare.xcodeproj -scheme TimelineControllerTests -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:TimelineControllerTests/VideoControlViewTests
```
Expected: FAIL to compile (`cannot find type 'VideoScrubberTouchControl' in scope`).

- [ ] **Step 3: Implement `VideoProgressScrubber.swift` and update `StatusMediaVideoView.swift`**

1. In `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift`:
   - Change `private struct VideoTimeSource` (line 32) to `struct VideoTimeSource` (internal to `FlareAppleUI`).
   - Wrap `controlContent` and `speedMenu(onSpeedSelected:)` (lines 144–192) in `#if os(iOS) ... #endif` so macOS `FlareAppleUI` builds cleanly while `VideoProgressScrubber.swift` stays `#if os(iOS)`.
   - Remove the old `private struct VideoProgressScrubber` block (lines 269–388).
2. Create `appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoProgressScrubber.swift` wrapped in `#if os(iOS)`:
   - **`VideoScrubberTouchControl: UIControl`**:
     - Holds callbacks `onBegin`, `onUpdate`, `onEnd`, `onCancel`, an internal `VideoScrubberEngine`, a `UIImpactFeedbackGenerator(style: .rigid)` prepared on touch down, `public private(set) var progress: Double = 0`, `public private(set) var hapticFeedbackCount: Int = 0`, `public private(set) var isScrubbing: Bool = false`.
     - `isAccessibilityElement = false`, `isExclusiveTouch = true`, `backgroundColor = .clear`, `accessibilityIdentifier = "video-progress-scrubber-control"`.
     - `touchesBegan/Moved/Ended/Cancelled` extract `touches.first?.location(in: self)` and delegate to `handleTouchBegan(at:)`, `handleTouchMoved(to:)`, `handleTouchEnded(at:)`, `handleTouchCancelled()`.
     - On `update.hapticTriggered == true`: calls `feedbackGenerator.impactOccurred(intensity: 0.7)` and increments `hapticFeedbackCount += 1`.
   - **`VideoScrubberTouchOverlay: UIViewRepresentable`**:
     - Bridges `VideoScrubberTouchControl` and keeps `control.syncExternalProgress(normalizedProgress)` up to date when `!control.isScrubbing`.
   - **`VideoProgressScrubber: View`**:
     - When `duration <= 0`, touches must not commit a `0 s` seek to `timeSource` (guard `duration > 0` before committing).
     - `HStack(spacing: 8)`:
       - Leading time label inside `ZStack(alignment: .trailing)` with `.hidden()` `Text(formatTime(max(duration, 0)))` placeholder; `.font(.caption).monospacedDigit()`, `.foregroundStyle(isSeeking ? .primary : .secondary)`.
       - Morphing capsule track inside a `GeometryReader` framed at `height: 44`:
         - `baseHeight = isSeeking ? 11 : 6`, `renderedHeight = max(4, baseHeight - heightCompression)`.
         - `stretch = abs(overscrollOffset)`, `renderedWidth = max(0, geo.size.width + stretch)`.
         - Anchor stretch away from the overscrolled edge: `offsetX = overscrollOffset < 0 ? overscrollOffset : 0` (so right overscroll expands rightward with leading edge anchored; left overscroll expands leftward with trailing edge anchored; clamp visual container or allow subtle horizontal bleed inside the spacing).
         - Unfilled `Capsule()` in `.primary.opacity(0.20)` with overlaid filled rectangle (`width: max(0, min(1, normalizedProgress)) * renderedWidth`) in `.primary`, clipped to `Capsule()`.
         - Animate `isSeeking`, `overscrollOffset`, and `heightCompression` with `.spring(response: 0.24, dampingFraction: 0.82)` (do **not** animate `sliderValue` updates during scrubbing so dragging stays 1:1 locked to the finger).
         - Overlay `VideoScrubberTouchOverlay` across the full `44pt`-tall track frame.
         - Accessibility on track container: `.accessibilityElement(children: .ignore)`, `.accessibilityIdentifier("video-progress-scrubber")`, `.accessibilityLabel(Text("media_playback_position", bundle: FlareAppleUILocalization.bundle))`, `.accessibilityValue(Text(verbatim: "\(formatTime(sliderValue)) / \(formatTime(duration))"))`, and `.accessibilityAdjustableAction` stepping by `VideoScrubberEngine.accessibleStep(duration: duration)`.
       - Trailing duration label: `Text(formatTime(duration)).font(.caption).monospacedDigit().foregroundStyle(.secondary)`.
     - Preserve exact `onAppear`, `onDisappear`, `onChange(of: timeSource.currentTime.seconds)`, `onChange(of: isProgressActive)`, `onChange(of: playbackRate)`, `onChange(of: duration)`, and the 100 ms projection `.task(id: ProgressUpdates(...))` from the original `VideoProgressScrubber` (so `VideoControlViewTests` invariants and `VideoPlaybackTimeStore` scoping remain unchanged).

- [ ] **Step 4: Run `VideoControlViewTests`, `iOSTests`, and macOS build verification**

Run:
```bash
cd appleApp && xcodegen generate \
  && xcodebuild test -project Flare.xcodeproj -scheme CI-iOS -destination 'platform=iOS Simulator,name=iPhone 17 Pro' -only-testing:iOSTests/VideoScrubberEngineTests -only-testing:iOSTests/MediaViewerDismissGesturePolicyTests -only-testing:TimelineControllerTests/VideoControlViewTests \
  && xcodebuild build-for-testing -project Flare.xcodeproj -scheme MacTimelineTests -destination 'platform=macOS'
```
Expected:
- `VideoScrubberEngineTests`: ALL PASS
- `MediaViewerDismissGesturePolicyTests`: ALL PASS
- `VideoControlViewTests`: ALL PASS (including all 7 migrated tests + 4 new regression tests)
- `MacTimelineTests` (`FlareAppleUI` macOS compilation): BUILD SUCCEEDED

- [ ] **Step 5: Commit Task 3**

```bash
git add appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/VideoProgressScrubber.swift appleApp/Shared/FlareAppleCore/Sources/FlareAppleUI/TimelineItem/StatusMediaVideoView.swift appleApp/iosControllerTests/VideoControlViewTests.swift
git commit -m "fix(ios): replace UISlider with native morphing capsule VideoProgressScrubber"
```
