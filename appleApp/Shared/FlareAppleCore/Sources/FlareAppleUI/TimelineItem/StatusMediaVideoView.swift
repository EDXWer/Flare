import SwiftUI
import Observation
import KotlinSharedUI
import AVFoundation
import Combine
import SwiftUIBackports
import FlareAppleCore

#if os(iOS)
import UIKit
#endif

@Observable
@MainActor
public final class VideoPlaybackTimeStore {
    private var times: [String: CMTime] = [:]

    public init() {}

    public func time(for url: String) -> CMTime {
        times[url] ?? CMTime(seconds: MediaPlaybackMemory.shared.position(for: url), preferredTimescale: 600)
    }

    public func setTime(_ time: CMTime, for url: String) {
        if times[url] != time {
            times[url] = time
        }
        VideoPlaybackSession.setPosition(for: url, seconds: time.seconds)
    }
}

private struct VideoTimeSource: DynamicProperty {
    @Binding private var binding: CMTime
    private let store: VideoPlaybackTimeStore?
    private let url: String?

    init(binding: Binding<CMTime>) {
        self._binding = binding
        self.store = nil
        self.url = nil
    }

    init(store: VideoPlaybackTimeStore, url: String) {
        self._binding = .constant(.zero)
        self.store = store
        self.url = url
    }

    @MainActor
    var currentTime: CMTime {
        if let store, let url {
            return store.time(for: url)
        }
        return binding
    }

    @MainActor
    func setTime(_ time: CMTime) {
        if let store, let url {
            store.setTime(time, for: url)
        } else {
            binding = time
        }
    }
}

public struct VideoControlView: View {
    @Binding private var isPlaying: Bool
    private let timeSource: VideoTimeSource
    private let videoState: VideoState
    private let playbackRate: Float
    private let selectedSpeed: VideoPlaybackSpeed
    private let isFastPlayback: Bool
    private let onSpeedSelected: ((VideoPlaybackSpeed) -> Void)?
    @State private var speedSelectionHandler = VideoSpeedSelectionHandler()

    private init(
        isPlaying: Binding<Bool>,
        timeSource: VideoTimeSource,
        videoState: VideoState,
        playbackRate: Float,
        selectedSpeed: VideoPlaybackSpeed,
        isFastPlayback: Bool,
        onSpeedSelected: ((VideoPlaybackSpeed) -> Void)?
    ) {
        self._isPlaying = isPlaying
        self.timeSource = timeSource
        self.videoState = videoState
        self.playbackRate = playbackRate
        self.selectedSpeed = selectedSpeed
        self.isFastPlayback = isFastPlayback
        self.onSpeedSelected = onSpeedSelected
    }

    public init(
        isPlaying: Binding<Bool>,
        currentTime: Binding<CMTime>,
        videoState: VideoState,
        playbackRate: Float,
        selectedSpeed: VideoPlaybackSpeed,
        isFastPlayback: Bool = false,
        onSpeedSelected: ((VideoPlaybackSpeed) -> Void)?
    ) {
        self.init(
            isPlaying: isPlaying,
            timeSource: VideoTimeSource(binding: currentTime),
            videoState: videoState,
            playbackRate: playbackRate,
            selectedSpeed: selectedSpeed,
            isFastPlayback: isFastPlayback,
            onSpeedSelected: onSpeedSelected
        )
    }

    public init(
        isPlaying: Binding<Bool>,
        timeStore: VideoPlaybackTimeStore,
        mediaURL: String,
        videoState: VideoState,
        playbackRate: Float,
        selectedSpeed: VideoPlaybackSpeed,
        isFastPlayback: Bool = false,
        onSpeedSelected: ((VideoPlaybackSpeed) -> Void)?
    ) {
        self.init(
            isPlaying: isPlaying,
            timeSource: VideoTimeSource(store: timeStore, url: mediaURL),
            videoState: videoState,
            playbackRate: playbackRate,
            selectedSpeed: selectedSpeed,
            isFastPlayback: isFastPlayback,
            onSpeedSelected: onSpeedSelected
        )
    }

    public var body: some View {
        #if os(iOS)
        controlContent
        #else
        EmptyView()
        #endif
    }

    @ViewBuilder
    private var controlContent: some View {
        HStack {
            Button {
                isPlaying.toggle()
            } label: {
                Image(fontAwesome: isPlaying ? .pause : .play)
                    .font(.title2)
                    .frame(height: 24)
                    .contentTransition(.symbolEffect(.replace))
            }
            .contentShape(Rectangle())
            .accessibilityLabel(
                Text(
                    isPlaying ? "media_pause" : "media_play",
                    bundle: FlareAppleUILocalization.bundle
                )
            )
            .backport
            .glassButtonStyle(fallbackStyle: .plain)
            .frame(minHeight: 44)
            .contentShape(Rectangle())

            VideoProgressScrubber(
                isPlaying: $isPlaying,
                timeSource: timeSource,
                videoState: videoState,
                playbackRate: playbackRate
            )

            if isFastPlayback {
                VideoFastPlaybackBadge(
                    label: VideoPlaybackSpeed.companion.fromRate(rate: playbackRate).label
                )
                .equatable()
            } else if let onSpeedSelected {
                speedMenu(onSpeedSelected: onSpeedSelected)
            }
        }
    }

    private func speedMenu(onSpeedSelected: @escaping (VideoPlaybackSpeed) -> Void) -> some View {
        speedSelectionHandler.action = onSpeedSelected
        return VideoPlaybackSpeedMenu(
            selectedSpeed: selectedSpeed,
            selectionHandler: speedSelectionHandler
        )
        .equatable()
    }
}

private struct VideoFastPlaybackBadge: View, Equatable {
    let label: String

    var body: some View {
        HStack(spacing: 4) {
            Image(systemName: "forward.fill")
            Text(verbatim: label)
                .lineLimit(1)
        }
        .font(.caption.weight(.semibold))
        .monospacedDigit()
        .foregroundStyle(.white)
        .fixedSize(horizontal: true, vertical: false)
        .padding(.horizontal, 10)
        .frame(minWidth: 44)
        .frame(height: 24)
        .padding(.vertical, 6)
        .backport
        .glassEffect(.tinted(.accentColor), in: .capsule, fallbackBackground: Color.accentColor)
        .frame(minHeight: 44)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text("media_playback_speed", bundle: FlareAppleUILocalization.bundle))
        .accessibilityValue(Text(verbatim: label))
        .accessibilityIdentifier("video-fast-playback-speed")
    }
}

@MainActor
private final class VideoSpeedSelectionHandler {
    var action: (VideoPlaybackSpeed) -> Void = { _ in }
}

private struct VideoPlaybackSpeedMenu: View, Equatable {
    let selectedSpeed: VideoPlaybackSpeed
    let selectionHandler: VideoSpeedSelectionHandler

    nonisolated static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.selectedSpeed == rhs.selectedSpeed && lhs.selectionHandler === rhs.selectionHandler
    }

    var body: some View {
        Menu {
            Picker(
                selection: Binding(
                    get: { selectedSpeed },
                    set: { selectionHandler.action($0) }
                )
            ) {
                ForEach(VideoPlaybackSpeed.allCases, id: \.self) { speed in
                    Text(verbatim: speed.label).tag(speed)
                }
            } label: {
                Text("media_playback_speed", bundle: FlareAppleUILocalization.bundle)
            }
        } label: {
            Text(verbatim: selectedSpeed.label)
                .font(.caption.weight(.semibold))
                .monospacedDigit()
                .lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .frame(minWidth: 44)
                .frame(height: 24)
                .contentShape(Rectangle())
        }
        .accessibilityLabel(Text("media_playback_speed", bundle: FlareAppleUILocalization.bundle))
        .accessibilityValue(Text(verbatim: selectedSpeed.label))
        .accessibilityIdentifier("video-playback-speed")
        .backport
        .glassButtonStyle(fallbackStyle: .plain)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
}

private struct VideoProgressScrubber: View {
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

    private struct ProgressUpdates: Hashable {
        let isActive: Bool
        let duration: Double
        let playbackRate: Float
    }

    var body: some View {
        HStack {
            Text(formatTime(sliderValue))
                .font(.caption)
                .monospacedDigit()

            Slider(value: $sliderValue, in: 0...max(duration, 0.1)) { editing in
                isSeeking = editing
                if editing {
                    wasPlayingBeforeSeek = isPlaying
                    isPlaying = false
                } else {
                    timeSource.setTime(CMTime(seconds: sliderValue, preferredTimescale: 600))
                    baselineSeconds = sliderValue
                    baselineDate = Date()
                    if wasPlayingBeforeSeek {
                        isPlaying = true
                    }
                }
            }
            .accessibilityLabel(
                Text("media_playback_position", bundle: FlareAppleUILocalization.bundle)
            )

            Text(formatTime(duration))
                .font(.caption)
                .monospacedDigit()
        }
        .onAppear {
            lastKnownDuration = duration
            let seconds = timeSource.currentTime.seconds.isFinite ? timeSource.currentTime.seconds : 0
            sliderValue = seconds
            baselineSeconds = seconds
            baselineDate = Date()
        }
        .onDisappear {
            if isSeeking { timeSource.setTime(CMTime(seconds: sliderValue, preferredTimescale: 600)) }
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

    private var isProgressActive: Bool {
        guard !isSeeking, isPlaying, case .playing(let duration) = videoState else { return false }
        return duration > 0
    }

    private var duration: Double {
        switch videoState {
        case .playing(let duration), .paused(let duration):
            return duration
        case .loading:
            return lastKnownDuration
        default:
            return 0
        }
    }

    private func formatTime(_ seconds: Double) -> String {
        if seconds.isNaN || seconds.isInfinite {
            return "0:00"
        }
        let seconds = Int(seconds)
        let minutes = seconds / 60
        let remainingSeconds = seconds % 60
        return String(format: "%d:%02d", minutes, remainingSeconds)
    }
}

public struct StatusMediaVideoView: View {
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.videoPlaybackPresentation) private var presentation
    @State private var fallbackPresentation = VideoPlaybackPresentation()
    @Binding private var play: Bool
    @Binding private var videoState: VideoState
    private let timeSource: VideoTimeSource
    @Binding private var playbackRate: Float
    @State private var playbackResumeTask: Task<Void, Never>?
    @State private var fastPlaybackWasPlaying = false
    @State private var isFastPlaybackActive = false
    @State private var seekFeedback: SeekFeedback?
    @State private var seekFeedbackOpacity: Double = 0
    @State private var seekFeedbackTask: Task<Void, Never>?
    @State private var session = VideoPlaybackSession()
    private let data: UiMediaVideo
    private let seekInterval: Double = 5
    private let normalPlaybackRate: Float
    private let fastPlaybackRate: Float = 2
    private let onFastPlaybackChanged: ((Bool) -> Void)?

    private init(
        data: UiMediaVideo,
        play: Binding<Bool>,
        videoState: Binding<VideoState>,
        timeSource: VideoTimeSource,
        playbackRate: Binding<Float>,
        normalPlaybackRate: Float,
        onFastPlaybackChanged: ((Bool) -> Void)?
    ) {
        self.data = data
        self._play = play
        self._videoState = videoState
        self.timeSource = timeSource
        self._playbackRate = playbackRate
        self.normalPlaybackRate = normalPlaybackRate
        self.onFastPlaybackChanged = onFastPlaybackChanged
    }

    public init(
        data: UiMediaVideo,
        play: Binding<Bool>,
        videoState: Binding<VideoState>,
        time: Binding<CMTime>,
        playbackRate: Binding<Float>,
        normalPlaybackRate: Float = 1,
        onFastPlaybackChanged: ((Bool) -> Void)? = nil
    ) {
        self.init(
            data: data,
            play: play,
            videoState: videoState,
            timeSource: VideoTimeSource(binding: time),
            playbackRate: playbackRate,
            normalPlaybackRate: normalPlaybackRate,
            onFastPlaybackChanged: onFastPlaybackChanged
        )
    }

    public init(
        data: UiMediaVideo,
        play: Binding<Bool>,
        videoState: Binding<VideoState>,
        timeStore: VideoPlaybackTimeStore,
        playbackRate: Binding<Float>,
        normalPlaybackRate: Float = 1,
        onFastPlaybackChanged: ((Bool) -> Void)? = nil
    ) {
        self.init(
            data: data,
            play: play,
            videoState: videoState,
            timeSource: VideoTimeSource(store: timeStore, url: data.url),
            playbackRate: playbackRate,
            normalPlaybackRate: normalPlaybackRate,
            onFastPlaybackChanged: onFastPlaybackChanged
        )
    }

    public var body: some View {
        Group {
            #if os(iOS)
            content
            #else
            Color.clear
                .overlay {
                    NetworkImage(data: data.preview)
                        .scaledToFit()
                        .allowsHitTesting(false)
                }
                .clipped()
                .overlay { player }
            #endif
        }
        .overlay {
            if case .error(let error) = session.state {
                Text(error.localizedDescription)
                    .font(.callout)
                    .foregroundStyle(.white)
                    .padding(12)
                    .background(.black.opacity(0.75), in: .rect(cornerRadius: 8))
                    .padding()
                    .allowsHitTesting(false)
            }
        }
        .onAppear {
            playbackRate = normalPlaybackRate
            if presentation == nil {
                fallbackPresentation.setSuspended(scenePhase != .active)
                fallbackPresentation.begin()
            }
            updatePlayback()
        }
        .onChange(of: play) { _, _ in updatePlayback() }
        .onChange(of: scenePhase) { _, phase in
            if phase != .active { endFastPlayback() }
            if presentation == nil { fallbackPresentation.setSuspended(phase != .active) }
        }
        .onChange(of: playbackRate) { _, _ in updatePlayback() }
        .onChange(of: normalPlaybackRate) { _, rate in
            if !isFastPlaybackActive { playbackRate = rate }
        }
        .onChange(of: data.url) { _, _ in
            session.detach()
            updatePlayback()
        }
        .onChange(of: timeSource.currentTime) { _, target in
            if target == timeSource.currentTime, session.mediaURL == data.url,
               target.seconds.isFinite, abs(session.position - target.seconds) > 0.5 {
                session.seek(to: target.seconds)
            }
        }
        .onReceive(session.updates) { _ in
            if videoState != session.state {
                videoState = session.state
            }
            #if os(macOS)
            if session.player != nil {
                switch session.state {
                case .playing: if !play { play = true }
                case .paused: if play { play = false }
                default: break
                }
            }
            #endif
            let currentSeconds = timeSource.currentTime.seconds
            if abs((currentSeconds.isFinite ? currentSeconds : 0) - session.position) > 0.05 {
                timeSource.setTime(CMTime(seconds: session.position, preferredTimescale: 600))
            }
        }
        .onDisappear {
            endFastPlayback()
            let currentTime = timeSource.currentTime
            if session.mediaURL == data.url, currentTime.seconds.isFinite,
               abs(session.position - currentTime.seconds) > 0.5 {
                session.seek(to: currentTime.seconds)
            }
            (presentation ?? fallbackPresentation).release(session)
            if presentation == nil { fallbackPresentation.end() }
        }
    }

    private func updatePlayback() {
        (presentation ?? fallbackPresentation).update(
            session, media: data,
            playing: play, rate: playbackRate
        )
    }

    #if os(iOS)
    @ViewBuilder
    private var content: some View {
        Color.black
            .overlay {
                if !session.hasDisplayedFrame {
                    NetworkImage(data: data.preview)
                        .scaledToFit()
                        .allowsHitTesting(false)
                }
            }
            .clipped()
            .overlay {
                player
            }
            .overlay {
                VideoGestureOverlay(
                    onDoubleTap: { x, width in
                        if x < width / 2 {
                            seek(by: -seekInterval)
                            showSeekFeedback(.backward)
                        } else {
                            seek(by: seekInterval)
                            showSeekFeedback(.forward)
                        }
                    },
                    onLongPressChanged: { pressing in
                        if pressing {
                            beginFastPlayback()
                        } else {
                            endFastPlayback()
                        }
                    }
                )
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityHidden(true)
            }
            .overlay {
                if let seekFeedback {
                    HStack {
                        if seekFeedback == .forward {
                            Spacer()
                        }
                        Image(systemName: seekFeedback.iconName)
                            .font(.system(size: 44, weight: .semibold))
                            .foregroundStyle(.white)
                            .padding(20)
                            .background(.black.opacity(0.55), in: .circle)
                        if seekFeedback == .backward {
                            Spacer()
                        }
                    }
                    .padding(.horizontal, 56)
                    .opacity(seekFeedbackOpacity)
                    .allowsHitTesting(false)
                }
            }
            .onDisappear {
                endFastPlayback()
                seekFeedbackTask?.cancel()
            }
    }
    #endif

    @ViewBuilder
    private var player: some View {
        if let player = session.player {
            #if os(iOS)
            InlineAVPlayerView(player: player, videoGravity: .resizeAspect,
                               canDisplayFrame: session.hasRestoredPosition, onReady: session.surfaceReady)
                .id(data.url)
                .allowsHitTesting(false)
            #elseif os(macOS)
            MacAVPlayerView(player: player, videoGravity: .resizeAspect, showsControls: true,
                            canDisplayFrame: session.hasRestoredPosition, onReady: session.surfaceReady)
                .id(data.url)
            #endif
        }
    }

    private func seek(by offset: Double) {
        let current = timeSource.currentTime.seconds
        let currentSeconds = current.isFinite ? current : 0
        let target: Double
        if let duration {
            target = min(max(currentSeconds + offset, 0), duration)
        } else {
            target = max(currentSeconds + offset, 0)
        }
        timeSource.setTime(CMTime(seconds: target, preferredTimescale: 600))
    }

    private func showSeekFeedback(_ feedback: SeekFeedback) {
        seekFeedbackTask?.cancel()
        seekFeedback = feedback
        seekFeedbackOpacity = 0
        withAnimation(.easeOut(duration: 0.12)) {
            seekFeedbackOpacity = 1
        }
        seekFeedbackTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 260_000_000)
            guard !Task.isCancelled else { return }
            withAnimation(.easeIn(duration: 0.22)) {
                seekFeedbackOpacity = 0
            }
            try? await Task.sleep(nanoseconds: 240_000_000)
            guard !Task.isCancelled else { return }
            seekFeedback = nil
        }
    }

    private var duration: Double? {
        switch videoState {
        case .playing(let duration), .paused(let duration):
            return duration > 0 ? duration : nil
        default:
            return nil
        }
    }

    private func beginFastPlayback() {
        guard !isFastPlaybackActive else { return }
        fastPlaybackWasPlaying = play
        playbackResumeTask?.cancel()
        play = false
        playbackRate = fastPlaybackRate
        isFastPlaybackActive = true
        onFastPlaybackChanged?(true)
        playbackResumeTask = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 16_000_000)
            guard !Task.isCancelled else { return }
            play = true
        }
    }

    private func endFastPlayback() {
        playbackResumeTask?.cancel()
        playbackResumeTask = nil
        guard isFastPlaybackActive else { return }
        let shouldResume = fastPlaybackWasPlaying
        play = false
        playbackRate = normalPlaybackRate
        if shouldResume {
            playbackResumeTask = Task { @MainActor in
                try? await Task.sleep(nanoseconds: 16_000_000)
                guard !Task.isCancelled else { return }
                play = true
            }
        }
        isFastPlaybackActive = false
        onFastPlaybackChanged?(false)
    }
}

private enum SeekFeedback {
    case backward
    case forward

    var iconName: String {
        switch self {
        case .backward:
            return "gobackward.5"
        case .forward:
            return "goforward.5"
        }
    }
}

#if os(iOS)
private struct VideoGestureOverlay: UIViewRepresentable {
    let onDoubleTap: (CGFloat, CGFloat) -> Void
    let onLongPressChanged: (Bool) -> Void

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.backgroundColor = .clear
        context.coordinator.installGestures(from: view)
        return view
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        context.coordinator.onDoubleTap = onDoubleTap
        context.coordinator.onLongPressChanged = onLongPressChanged
    }

    static func dismantleUIView(_ uiView: UIView, coordinator: Coordinator) {
        coordinator.uninstallGestures()
    }

    func makeCoordinator() -> Coordinator {
        Coordinator(onDoubleTap: onDoubleTap, onLongPressChanged: onLongPressChanged)
    }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        var onDoubleTap: (CGFloat, CGFloat) -> Void
        var onLongPressChanged: (Bool) -> Void
        private weak var sourceView: UIView?
        private var doubleTapRecognizer: UITapGestureRecognizer?
        private var longPressRecognizer: UILongPressGestureRecognizer?
        private var longPressBeganInside = false

        init(
            onDoubleTap: @escaping (CGFloat, CGFloat) -> Void,
            onLongPressChanged: @escaping (Bool) -> Void
        ) {
            self.onDoubleTap = onDoubleTap
            self.onLongPressChanged = onLongPressChanged
        }

        func installGestures(from view: UIView) {
            guard sourceView !== view else { return }
            uninstallGestures()
            sourceView = view

            let doubleTap = UITapGestureRecognizer(target: self, action: #selector(handleDoubleTap(_:)))
            doubleTap.numberOfTapsRequired = 2
            doubleTap.cancelsTouchesInView = false
            doubleTap.delegate = self

            let longPress = UILongPressGestureRecognizer(target: self, action: #selector(handleLongPress(_:)))
            longPress.minimumPressDuration = 0.35
            longPress.allowableMovement = 80
            longPress.cancelsTouchesInView = false
            longPress.delegate = self

            // Let UIKit hit testing exclude controls and panels above the video.
            view.addGestureRecognizer(doubleTap)
            view.addGestureRecognizer(longPress)
            doubleTapRecognizer = doubleTap
            longPressRecognizer = longPress
        }

        func uninstallGestures() {
            if let doubleTapRecognizer {
                sourceView?.removeGestureRecognizer(doubleTapRecognizer)
            }
            if let longPressRecognizer {
                sourceView?.removeGestureRecognizer(longPressRecognizer)
            }
            sourceView = nil
            doubleTapRecognizer = nil
            longPressRecognizer = nil
            longPressBeganInside = false
        }

        @objc func handleDoubleTap(_ recognizer: UITapGestureRecognizer) {
            guard recognizer.state == .ended,
                  let sourceView,
                  let location = localLocation(from: recognizer, in: sourceView) else { return }
            onDoubleTap(location.x, sourceView.bounds.width)
        }

        @objc func handleLongPress(_ recognizer: UILongPressGestureRecognizer) {
            guard let sourceView else { return }

            switch recognizer.state {
            case .began:
                longPressBeganInside = localLocation(from: recognizer, in: sourceView) != nil
                if longPressBeganInside {
                    onLongPressChanged(true)
                }
            case .ended, .cancelled, .failed:
                if longPressBeganInside {
                    onLongPressChanged(false)
                }
                longPressBeganInside = false
            default:
                break
            }
        }

        func gestureRecognizer(
            _ gestureRecognizer: UIGestureRecognizer,
            shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer
        ) -> Bool {
            // A held press must not also toggle the viewer controls when released.
            !((gestureRecognizer is UILongPressGestureRecognizer && otherGestureRecognizer is UITapGestureRecognizer)
                || (gestureRecognizer is UITapGestureRecognizer && otherGestureRecognizer is UILongPressGestureRecognizer))
        }

        private func localLocation(
            from recognizer: UIGestureRecognizer,
            in sourceView: UIView
        ) -> CGPoint? {
            let point = recognizer.location(in: sourceView)
            return sourceView.bounds.contains(point) ? point : nil
        }
    }
}
#endif
