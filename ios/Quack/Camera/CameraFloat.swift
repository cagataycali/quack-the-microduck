import AVKit
import QuackKit
import SwiftUI

/// The camera in iOS's own floating window, over other apps and the Home Screen.
/// It starts by a button, or by itself when the person leaves the app if they chose so. Driving never goes on in it.
@MainActor @Observable final class CameraFloat: NSObject {
    static let shared = CameraFloat()
    static let isSupported = AVPictureInPictureController.isPictureInPictureSupported() || isTest
    /// `-floatTest YES` lays what the window would show over the camera, because the simulator has no such window.
    static var isTest: Bool {
        #if DEBUG
        UserDefaults.standard.bool(forKey: "floatTest")
        #else
        false
        #endif
    }

    /// The duck whose picture floats now.
    private(set) var duck: String?
    /// The window opens when the app goes to the background while the camera is on the screen.
    var automatic = UserDefaults.standard.bool(forKey: "cameraFloats") {
        didSet { UserDefaults.standard.set(automatic, forKey: "cameraFloats"); controller?.canStartPictureInPictureAutomaticallyFromInline = automatic && stage != nil }
    }
    private(set) var possible = false
    private(set) var paused = false

    /// The layer iOS takes into its window. It lies under the camera picture of the view that offers this.
    @ObservationIgnored let layer = AVSampleBufferDisplayLayer()
    @ObservationIgnored private var controller: AVPictureInPictureController?
    @ObservationIgnored private var watch: NSKeyValueObservation?
    @ObservationIgnored private var painter: FloatPainter?
    /// The duck whose camera view is on the screen, ready to float.
    @ObservationIgnored private var stage: (duck: Duck, feed: VideoFeed, view: UUID)?
    @ObservationIgnored private var hold: Task<Void, Never>?
    @ObservationIgnored private var paint: Task<Void, Never>?
    @ObservationIgnored private var leave: Task<Void, Never>?
    @ObservationIgnored private var byHand = false
    /// The camera view closed while its picture floated.
    @ObservationIgnored private var orphan = false

    // MARK: The view on the screen

    /// A camera view came up. Its picture goes to the hidden layer too, because iOS only floats what is already there.
    func appear(_ duck: Duck, feed: VideoFeed, view: UUID) {
        guard Self.isSupported else { return }
        if self.duck != nil, self.duck != duck.id { controller?.stopPictureInPicture() }
        stage = (duck, feed, view); orphan = false
        prepare()
        controller?.canStartPictureInPictureAutomaticallyFromInline = automatic
        draw()
    }
    func disappear(_ view: UUID) {
        guard stage?.view == view else { return }
        controller?.canStartPictureInPictureAutomaticallyFromInline = false
        // The window goes on without the view it came from.
        if duck == nil { clear() } else { orphan = true }
    }
    private func clear() {
        stage = nil; orphan = false
        paint?.cancel(); paint = nil
        layer.sampleBufferRenderer.flush(removingDisplayedImage: true) {}
    }
    private func prepare() {
        guard painter == nil else { return }
        layer.videoGravity = .resizeAspect
        painter = FloatPainter(layer.sampleBufferRenderer)
        // Where there is no such window, iOS returns nothing here although it promises a controller.
        guard AVPictureInPictureController.isPictureInPictureSupported() else { return }
        let controller = AVPictureInPictureController(contentSource: .init(sampleBufferDisplayLayer: layer, playbackDelegate: self))
        controller.delegate = self
        // A live picture has nothing to skip.
        controller.requiresLinearPlayback = true
        watch = controller.observe(\.isPictureInPicturePossible, options: [.initial, .new]) { [weak self] _, change in
            let now = change.newValue ?? false
            Task { @MainActor in self?.possible = now }
        }
        self.controller = controller
    }

    // MARK: Start and stop

    func toggle() {
        guard let controller else { return }
        if duck != nil { controller.stopPictureInPicture(); return }
        byHand = true
        listen()
        controller.startPictureInPicture()
    }
    /// iOS floats only what counts as playback. Other sound goes on, and a call keeps its own setup.
    private func listen() {
        guard !AppModel.shared.keepsAwake else { return }
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playback, mode: .moviePlayback, options: .mixWithOthers)
        try? session.setActive(true)
    }
    /// The app is about to go to the background, or came back.
    func phase(_ phase: ScenePhase) {
        switch phase {
        case .inactive where automatic && stage != nil && duck == nil:
            // iOS decides after this moment. Until then the link must not close.
            listen()
            AppModel.shared.awake.insert("camera")
            leave?.cancel()
            leave = Task { try? await Task.sleep(for: .seconds(3)); if !Task.isCancelled, duck == nil { letGo() } }
        case .active:
            leave?.cancel()
            if duck == nil { AppModel.shared.awake.remove("camera") } else if !byHand { controller?.stopPictureInPicture() }
        default: break
        }
    }
    private func letGo() {
        let model = AppModel.shared
        model.awake.remove("camera")
        if UIApplication.shared.applicationState == .background, !model.keepsAwake { model.flock?.stop() }
    }

    // MARK: The picture

    /// Draws every new picture, and says so when there is none.
    private func draw() {
        paint?.cancel()
        paint = Task { [weak self] in
            var last: Int?, words = ""
            while !Task.isCancelled, let self, let stage, let painter {
                let feed = stage.feed, frame = feed.frame, now = self.words(feed, stage.duck.name)
                if frame?.number != last || now != words {
                    last = frame?.number; words = now
                    await painter.show(frame, words: now, floats: self.duck != nil || Self.isTest)
                }
                // Until it floats, the hidden layer only needs to hold a recent picture.
                try? await Task.sleep(for: .milliseconds(self.duck == nil && !Self.isTest ? 500 : now.isEmpty ? 30 : 200))
            }
        }
    }
    private func words(_ feed: VideoFeed, _ name: String) -> String {
        if paused { return "Paused" }
        if AppModel.shared.flock?.connection == .signedOut { return "No longer paired" }
        switch feed.state {
        case .fresh: return ""
        case .waiting: return "Waiting for the camera"
        case .stale: return "Picture is \(max(1, Int(-(feed.frame?.date.timeIntervalSinceNow ?? -1)))) s old"
        case .gone: return AppModel.shared.flock?.duck(stage?.duck.id ?? "")?.online == false ? "\(name) is offline" : "No picture"
        }
    }
}

// iOS calls these on the main thread.
extension CameraFloat: @preconcurrency AVPictureInPictureControllerDelegate {
    func pictureInPictureControllerWillStartPictureInPicture(_ controller: AVPictureInPictureController) {
        guard let stage else { return }
        leave?.cancel()
        duck = stage.duck.id
        AppModel.shared.awake.insert("camera")
        AppModel.shared.drive?.release()
        hold?.cancel()
        hold = Task { await stage.feed.hold() }
    }
    func pictureInPictureController(_ controller: AVPictureInPictureController, failedToStartPictureInPictureWithError error: Error) {
        AppModel.shared.say("The camera could not float now.", bad: true)
        end()
    }
    func pictureInPictureControllerDidStopPictureInPicture(_ controller: AVPictureInPictureController) { end() }
    func pictureInPictureController(_ controller: AVPictureInPictureController, restoreUserInterfaceForPictureInPictureStopWithCompletionHandler done: @escaping (Bool) -> Void) {
        let model = AppModel.shared
        if let duck { model.show(duck: duck) }
        // Back to where a camera is, unless one is on the screen already.
        if model.tab != .duck { model.go(.drive) }
        done(true)
    }
    private func end() {
        duck = nil; byHand = false; paused = false
        // Nobody would end the drawing otherwise, and leaving the app would keep the link for a camera that is not there.
        if orphan { clear() }
        hold?.cancel(); hold = nil
        letGo()
        if !AppModel.shared.keepsAwake { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
    }
}
extension CameraFloat: @preconcurrency AVPictureInPictureSampleBufferPlaybackDelegate {
    func pictureInPictureController(_ controller: AVPictureInPictureController, setPlaying playing: Bool) { paused = !playing; controller.invalidatePlaybackState() }
    /// Without an end: live.
    func pictureInPictureControllerTimeRangeForPlayback(_ controller: AVPictureInPictureController) -> CMTimeRange { CMTimeRange(start: .negativeInfinity, duration: .positiveInfinity) }
    func pictureInPictureControllerIsPlaybackPaused(_ controller: AVPictureInPictureController) -> Bool { paused }
    func pictureInPictureController(_ controller: AVPictureInPictureController, didTransitionToRenderSize size: CMVideoDimensions) {}
    func pictureInPictureController(_ controller: AVPictureInPictureController, skipByInterval interval: CMTime) async {}
}

/// Feeds the floating window, away from the main thread.
actor FloatPainter {
    private let renderer: AVSampleBufferVideoRenderer
    private var painter = VideoPainter()
    init(_ renderer: AVSampleBufferVideoRenderer) { self.renderer = renderer }

    /// After this time without a new picture the window itself says so, even if iOS put the app to sleep meanwhile.
    private static let trust = 2.0

    func show(_ frame: VideoFrame?, words: String, floats: Bool) {
        if renderer.status == .failed || renderer.requiresFlushToResumeDecoding { renderer.flush() }
        guard let now = painter.paint(frame, words: words) else { return }
        // What waits for its time from the last call is no longer true.
        renderer.flush()
        send(now, after: 0)
        if floats, words.isEmpty, let later = painter.paint(frame, words: "The picture stopped") { send(later, after: Self.trust) }
    }
    private func send(_ picture: CVPixelBuffer, after seconds: Double) {
        guard let format = try? CMVideoFormatDescription(imageBuffer: picture) else { return }
        let when = CMTimeAdd(CMClockGetTime(CMClockGetHostTimeClock()), CMTime(seconds: seconds, preferredTimescale: 600))
        guard let sample = try? CMSampleBuffer(imageBuffer: picture, formatDescription: format,
                                               sampleTiming: CMSampleTimingInfo(duration: .invalid, presentationTimeStamp: when, decodeTimeStamp: .invalid)) else { return }
        if seconds == 0 { sample.sampleAttachments[0][.displayImmediately] = true }
        renderer.enqueue(sample)
    }
}

/// The hidden layer, exactly under the picture, so the window grows out of it.
struct CameraFloatLayer: UIViewRepresentable {
    var duck: Duck
    var feed: VideoFeed
    final class Host: UIView {
        let id = UUID()
        var duck: Duck?, feed: VideoFeed?
        /// Two tabs can have a camera, but there is one window: it belongs to the picture on the screen.
        override func didMoveToWindow() {
            super.didMoveToWindow()
            if window == nil { CameraFloat.shared.disappear(id) } else { offer() }
        }
        func offer() {
            guard window != nil, let duck, let feed else { return }
            layer.addSublayer(CameraFloat.shared.layer)
            setNeedsLayout()
            CameraFloat.shared.appear(duck, feed: feed, view: id)
        }
        override func layoutSubviews() {
            super.layoutSubviews()
            guard CameraFloat.shared.layer.superlayer === layer else { return }
            CATransaction.begin(); CATransaction.setDisableActions(true)
            CameraFloat.shared.layer.frame = bounds
            CATransaction.commit()
        }
    }
    func makeUIView(context: Context) -> Host { let host = Host(); host.isUserInteractionEnabled = false; return host }
    func updateUIView(_ host: Host, context: Context) {
        let other = host.duck?.id != duck.id
        host.duck = duck; host.feed = feed
        if other { host.offer() }
    }
}

/// Starts and ends the floating window. Only shown where iOS has one.
struct CameraFloatButton: View {
    private let float = CameraFloat.shared
    var body: some View {
        if CameraFloat.isSupported {
            let on = float.duck != nil
            Button { float.toggle() } label: {
                Image(uiImage: on ? AVPictureInPictureController.pictureInPictureButtonStopImage : AVPictureInPictureController.pictureInPictureButtonStartImage).renderingMode(.template)
                    .foregroundStyle(.white).frame(width: 44, height: 44).glassEffect(.regular, in: .circle).contentShape(.circle)
            }
            .buttonStyle(.plain).disabled(!on && !float.possible).opacity(on || float.possible ? 1 : 0.5)
            .contextMenu { CameraFloatOption() }
            .accessibilityLabel(on ? "End Picture in Picture" : "Picture in Picture")
        }
    }
}
struct CameraFloatOption: View {
    var body: some View {
        if CameraFloat.isSupported { Toggle("Float the camera when I leave", systemImage: "pip", isOn: Bindable(CameraFloat.shared).automatic) }
    }
}
