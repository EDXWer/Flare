#if os(iOS)
import AVFoundation
import CoreGraphics
import FlareAppleCore
import Foundation
import SwiftUI
import UIKit

@MainActor
public final class VideoScrubberTouchControl: UIControl {
    public private(set) var progress: Double = 0
    public private(set) var hapticFeedbackCount: Int = 0
    public private(set) var isScrubbing: Bool = false

    var canScrub: Bool = true
    var isRightToLeft: Bool = false
    var onBegin: (() -> Void)?
    var onUpdate: ((VideoScrubberUpdate) -> Void)?
    var onEnd: ((VideoScrubberEndResult) -> Void)?
    var onCancel: ((Double) -> Void)?

    private var engine = VideoScrubberEngine()
    private let feedbackGenerator = UIImpactFeedbackGenerator(style: .rigid)
    private weak var activeTouch: UITouch?

    public override init(frame: CGRect) {
        super.init(frame: frame)
        configure()
    }

    @available(*, unavailable)
    public required init?(coder: NSCoder) {
        fatalError("init(coder:) has not been implemented")
    }

    private func configure() {
        backgroundColor = .clear
        isAccessibilityElement = false
        isExclusiveTouch = true
        accessibilityIdentifier = "video-progress-scrubber-control"
    }

    func syncExternalProgress(_ value: Double) {
        guard !isScrubbing else { return }
        progress = value.isFinite ? min(max(value, 0), 1) : 0
    }

    public func handleTouchBegan(at point: CGPoint) {
        guard canScrub else { return }
        isScrubbing = true
        feedbackGenerator.prepare()
        engine.begin(at: logicalPoint(for: point), currentProgress: progress)
        onBegin?()
    }

    public func handleTouchMoved(to point: CGPoint) {
        guard isScrubbing else { return }
        let update = engine.update(
            to: logicalPoint(for: point),
            trackMidY: bounds.midY,
            trackWidth: bounds.width
        )
        progress = update.progress
        if update.hapticTriggered {
            feedbackGenerator.impactOccurred(intensity: 0.7)
            hapticFeedbackCount += 1
        }
        onUpdate?(update)
    }

    public func handleTouchEnded(at point: CGPoint) {
        guard isScrubbing else { return }
        let result = engine.end(at: logicalPoint(for: point), trackWidth: bounds.width)
        isScrubbing = false
        progress = result.progress
        onEnd?(result)
    }

    private func logicalPoint(for point: CGPoint) -> CGPoint {
        guard isRightToLeft else { return point }
        return CGPoint(x: bounds.width - point.x, y: point.y)
    }

    public func handleTouchCancelled() {
        guard isScrubbing else { return }
        let reverted = engine.cancel()
        isScrubbing = false
        progress = reverted
        onCancel?(reverted)
    }

    public override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        super.touchesBegan(touches, with: event)
        guard activeTouch == nil, let touch = touches.first else { return }
        activeTouch = touch
        handleTouchBegan(at: touch.location(in: self))
    }

    public override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        super.touchesMoved(touches, with: event)
        guard let touch = activeTouch, touches.contains(touch) else { return }
        handleTouchMoved(to: touch.location(in: self))
    }

    public override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        super.touchesEnded(touches, with: event)
        guard let touch = activeTouch, touches.contains(touch) else { return }
        activeTouch = nil
        handleTouchEnded(at: touch.location(in: self))
    }

    public override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        super.touchesCancelled(touches, with: event)
        guard let touch = activeTouch, touches.contains(touch) else { return }
        activeTouch = nil
        handleTouchCancelled()
    }
}

private struct VideoScrubberTouchOverlay: UIViewRepresentable {
    let normalizedProgress: Double
    let canScrub: Bool
    let isRightToLeft: Bool
    let onBegin: () -> Void
    let onUpdate: (VideoScrubberUpdate) -> Void
    let onEnd: (VideoScrubberEndResult) -> Void
    let onCancel: (Double) -> Void

    func makeUIView(context: Context) -> VideoScrubberTouchControl {
        let control = VideoScrubberTouchControl()
        updateControl(control)
        control.syncExternalProgress(normalizedProgress)
        return control
    }

    func updateUIView(_ uiView: VideoScrubberTouchControl, context: Context) {
        updateControl(uiView)
        uiView.syncExternalProgress(normalizedProgress)
    }

    private func updateControl(_ control: VideoScrubberTouchControl) {
        control.canScrub = canScrub
        control.isRightToLeft = isRightToLeft
        control.onBegin = onBegin
        control.onUpdate = onUpdate
        control.onEnd = onEnd
        control.onCancel = onCancel
    }
}

struct VideoProgressScrubber: View {
    @Environment(\.layoutDirection) private var layoutDirection
    @Binding var isPlaying: Bool
    let timeSource: VideoTimeSource
    let videoState: VideoState
    let playbackRate: Float

    @State private var sliderValue: Double = 0
    @State private var lastKnownDuration: Double = 0
    @State private var isSeeking = false
    @State private var wasPlayingBeforeSeek = false
    @State private var baselineSeconds: Double = 0
    @State private var baselineDate = Date()
    @State private var overscrollOffset: CGFloat = 0
    @State private var heightCompression: CGFloat = 0

    private static let morphAnimation: Animation = .spring(response: 0.24, dampingFraction: 0.82)

    private struct ProgressUpdates: Hashable {
        let isActive: Bool
        let duration: Double
        let playbackRate: Float
    }

    var body: some View {
        HStack(spacing: 8) {
            ZStack(alignment: .trailing) {
                Text(formatTime(max(duration, 0)))
                    .hidden()
                Text(formatTime(sliderValue))
            }
            .font(.caption)
            .monospacedDigit()
            .lineLimit(1)
            .foregroundStyle(isSeeking ? .primary : .secondary)

            GeometryReader { geometry in
                let trackWidth = geometry.size.width
                let baseHeight: CGFloat = isSeeking ? 11 : 6
                let renderedHeight = max(4, baseHeight - heightCompression)
                let stretch = abs(overscrollOffset)
                let renderedWidth = max(0, trackWidth + stretch)
                let fillWidth = renderedWidth * normalizedProgress
                let offsetX: CGFloat = overscrollOffset < 0
                    ? (layoutDirection == .rightToLeft ? -overscrollOffset : overscrollOffset)
                    : 0

                ZStack(alignment: .leading) {
                    Capsule()
                        .fill(Color.primary.opacity(0.20))

                    Rectangle()
                        .fill(Color.primary)
                        .frame(width: fillWidth)
                }
                .frame(width: renderedWidth, height: renderedHeight)
                .clipShape(Capsule())
                .offset(x: offsetX)
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .leading)
                .animation(Self.morphAnimation, value: isSeeking)
                .animation(Self.morphAnimation, value: overscrollOffset)
                .animation(Self.morphAnimation, value: heightCompression)
                .overlay {
                    VideoScrubberTouchOverlay(
                        normalizedProgress: normalizedProgress,
                        canScrub: duration > 0,
                        isRightToLeft: layoutDirection == .rightToLeft,
                        onBegin: handleScrubBegin,
                        onUpdate: handleScrubUpdate,
                        onEnd: handleScrubEnd,
                        onCancel: handleScrubCancel
                    )
                }
            }
            .frame(height: 44)
            .accessibilityElement(children: .ignore)
            .accessibilityIdentifier("video-progress-scrubber")
            .accessibilityLabel(
                Text("media_playback_position", bundle: FlareAppleUILocalization.bundle)
            )
            .accessibilityValue(
                Text(verbatim: "\(formatTime(sliderValue)) / \(formatTime(duration))")
            )
            .accessibilityAdjustableAction { direction in
                adjustProgress(direction)
            }

            Text(formatTime(duration))
                .font(.caption)
                .monospacedDigit()
                .lineLimit(1)
                .foregroundStyle(.secondary)
        }
        .onAppear {
            lastKnownDuration = duration
            let seconds = timeSource.currentTime.seconds.isFinite ? timeSource.currentTime.seconds : 0
            sliderValue = seconds
            baselineSeconds = seconds
            baselineDate = Date()
        }
        .onDisappear {
            if isSeeking, duration > 0 {
                timeSource.setTime(CMTime(seconds: sliderValue, preferredTimescale: 600))
            }
        }
        .onChange(of: timeSource.currentTime.seconds) { _, newValue in
            guard !isSeeking, newValue.isFinite else { return }
            baselineSeconds = newValue
            baselineDate = Date()
            sliderValue = newValue
        }
        .onChange(of: isProgressActive) { _, active in
            if active {
                baselineSeconds = sliderValue
                baselineDate = Date()
            }
        }
        .onChange(of: playbackRate) { _, _ in
            baselineSeconds = sliderValue
            baselineDate = Date()
        }
        .onChange(of: duration) { _, newValue in
            lastKnownDuration = newValue
            if sliderValue > newValue {
                sliderValue = newValue
            }
        }
        .task(id: ProgressUpdates(
            isActive: isProgressActive,
            duration: duration,
            playbackRate: playbackRate
        )) {
            guard isProgressActive else { return }
            while !Task.isCancelled {
                do {
                    try await Task.sleep(for: .milliseconds(100))
                } catch {
                    return
                }
                guard !Task.isCancelled else { return }
                let elapsed = Date().timeIntervalSince(baselineDate)
                let projected = min(baselineSeconds + elapsed * Double(playbackRate), duration)
                if projected != sliderValue {
                    sliderValue = projected
                }
            }
        }
    }

    private func handleScrubBegin() {
        wasPlayingBeforeSeek = isPlaying
        isPlaying = false
        isSeeking = true
    }

    private func handleScrubUpdate(_ update: VideoScrubberUpdate) {
        overscrollOffset = update.overscrollOffset
        heightCompression = update.heightCompression
        if duration > 0 {
            sliderValue = update.progress * duration
        }
    }

    private func handleScrubEnd(_ result: VideoScrubberEndResult) {
        overscrollOffset = 0
        heightCompression = 0
        isSeeking = false
        if result.didCommit, duration > 0 {
            let committed = result.progress * duration
            sliderValue = committed
            timeSource.setTime(CMTime(seconds: committed, preferredTimescale: 600))
            baselineSeconds = committed
            baselineDate = Date()
        }
        if wasPlayingBeforeSeek {
            isPlaying = true
        }
    }

    private func handleScrubCancel(_ revertedProgress: Double) {
        overscrollOffset = 0
        heightCompression = 0
        isSeeking = false
        if duration > 0 {
            let restored = revertedProgress * duration
            sliderValue = restored
            baselineSeconds = restored
            baselineDate = Date()
        }
        if wasPlayingBeforeSeek {
            isPlaying = true
        }
    }

    private func adjustProgress(_ direction: AccessibilityAdjustmentDirection) {
        let step = VideoScrubberEngine.accessibleStep(duration: duration)
        guard duration > 0, step > 0 else { return }
        let delta: Double
        switch direction {
        case .increment:
            delta = step
        case .decrement:
            delta = -step
        @unknown default:
            return
        }
        let target = min(max(sliderValue + delta, 0), duration)
        sliderValue = target
        baselineSeconds = target
        baselineDate = Date()
        timeSource.setTime(CMTime(seconds: target, preferredTimescale: 600))
    }

    private var normalizedProgress: Double {
        guard duration.isFinite, duration > 0, sliderValue.isFinite else { return 0 }
        return min(max(sliderValue / duration, 0), 1)
    }

    private var isProgressActive: Bool {
        guard !isSeeking, isPlaying, case .playing(let duration) = videoState else { return false }
        return duration > 0
    }

    private var duration: Double {
        let raw: Double
        switch videoState {
        case .playing(let duration), .paused(let duration):
            raw = duration
        case .loading:
            raw = lastKnownDuration
        default:
            raw = 0
        }
        return raw.isFinite && raw > 0 ? raw : 0
    }

    private func formatTime(_ seconds: Double) -> String {
        guard seconds.isFinite else {
            return "0:00"
        }
        let total = max(0, Int(seconds))
        let minutes = total / 60
        let remainingSeconds = total % 60
        return String(format: "%d:%02d", minutes, remainingSeconds)
    }
}
#endif
