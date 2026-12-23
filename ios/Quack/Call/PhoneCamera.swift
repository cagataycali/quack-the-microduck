import AVFoundation
import CoreImage
import QuackKit
import SwiftUI

/// The phone's camera for a live session: a preview on the screen, and the newest picture as a small JPEG.
/// A simulated duck has no eyes of its own and sees through it.
final class PhoneCamera: NSObject, @unchecked Sendable {
    struct Trouble: LocalizedError { var errorDescription: String?; var denied = false }

    let session = AVCaptureSession()
    /// Another app took the camera, or it failed. Called on the main thread.
    var onLost: (@MainActor (String) -> Void)?

    private let queue = DispatchQueue(label: "quack.camera", qos: .userInitiated)
    private let output = AVCaptureVideoDataOutput()
    private let paint = CIContext(options: [.cacheIntermediates: false])
    private let lock = NSLock()
    private var newest: (picture: CIImage, at: ContinuousClock.Instant)?
    private var observers: [NSObjectProtocol] = []
    private var over = false
    private var turning: AVCaptureDevice.RotationCoordinator?
    private var turns: NSKeyValueObservation?
    #if targetEnvironment(simulator)
    private var pretend: Task<Void, Never>?
    #endif

    static var permission: LiveSessionNeed.Permission {
        #if targetEnvironment(simulator)
        return .granted
        #else
        if AVCaptureDevice.default(for: .video) == nil { return .missing }
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .authorized: return .granted
        case .notDetermined: return .askable
        default: return .denied
        }
        #endif
    }

    // MARK: On and off

    func start(front: Bool) async throws {
        #if targetEnvironment(simulator)
        draw(front: front)
        #else
        guard await AVCaptureDevice.requestAccess(for: .video) else {
            throw Trouble(errorDescription: "Quack may not use the camera. Allow it in the iPhone's Settings.", denied: true)
        }
        try Task.checkCancellation()
        try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            queue.async { done.resume(with: Result { try self.open(front: front) }) }
        }
        #endif
        // A camera that opens but shows nothing is of no use to the duck.
        for _ in 0..<80 where picture == nil { try await Task.sleep(for: .milliseconds(100)) }
        guard picture != nil else { throw Trouble(errorDescription: "No picture arrives from the camera. Close other apps that use it and try again.") }
    }
    func turn(front: Bool) {
        #if targetEnvironment(simulator)
        draw(front: front)
        #else
        queue.async {
            do { try self.open(front: front) } catch { self.lost(error.localizedDescription) }
        }
        #endif
    }
    func stop() {
        over = true
        observers.forEach(NotificationCenter.default.removeObserver); observers = []
        #if targetEnvironment(simulator)
        pretend?.cancel(); pretend = nil
        #endif
        queue.async {
            self.turns = nil; self.turning = nil
            if self.session.isRunning { self.session.stopRunning() }
            self.session.inputs.forEach(self.session.removeInput)
            self.lock.withLock { self.newest = nil }
        }
    }

    private func open(front: Bool) throws {
        guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: front ? .front : .back) ?? .default(for: .video) else {
            throw Trouble(errorDescription: "This device has no camera.")
        }
        let input: AVCaptureDeviceInput
        do { input = try AVCaptureDeviceInput(device: device) } catch { throw Trouble(errorDescription: "The camera could not be opened. Close other apps that use it and try again.") }
        session.beginConfiguration()
        // The microphone belongs to PhoneAudio. The camera must not rearrange the sound.
        session.automaticallyConfiguresApplicationAudioSession = false
        if session.canSetSessionPreset(.vga640x480) { session.sessionPreset = .vga640x480 }
        session.inputs.forEach(session.removeInput)
        guard session.canAddInput(input) else { session.commitConfiguration(); throw Trouble(errorDescription: "The camera could not be opened.") }
        session.addInput(input)
        if session.outputs.isEmpty {
            output.alwaysDiscardsLateVideoFrames = true
            output.setSampleBufferDelegate(self, queue: queue)
            guard session.canAddOutput(output) else { session.commitConfiguration(); throw Trouble(errorDescription: "The camera could not be opened.") }
            session.addOutput(output)
        }
        session.commitConfiguration()
        follow(device)
        if !session.isRunning { session.startRunning() }
        DispatchQueue.main.async { self.observe() }
    }
    /// Keeps the horizon level however the phone is held.
    private func follow(_ device: AVCaptureDevice) {
        let turning = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: nil)
        self.turning = turning
        turns = turning.observe(\.videoRotationAngleForHorizonLevelCapture, options: [.initial, .new]) { [weak self] turning, _ in
            let angle = turning.videoRotationAngleForHorizonLevelCapture
            self?.queue.async {
                guard let self, let line = self.output.connection(with: .video), line.isVideoRotationAngleSupported(angle) else { return }
                line.videoRotationAngle = angle
            }
        }
    }
    @MainActor private func observe() {
        guard observers.isEmpty, !over else { return }
        for name in [AVCaptureSession.wasInterruptedNotification, AVCaptureSession.runtimeErrorNotification] {
            observers.append(NotificationCenter.default.addObserver(forName: name, object: session, queue: .main) { [weak self] _ in
                self?.lost("The camera stopped. Another app may be using it.")
            })
        }
    }
    private func lost(_ why: String) { DispatchQueue.main.async { MainActor.assumeIsolated { self.onLost?(why) } } }

    // MARK: Pictures

    /// Nothing older than a second: a frozen picture would make the duck answer to the past.
    private var picture: CIImage? { lock.withLock { newest.flatMap { .now - $0.at < .seconds(1) ? $0.picture : nil } } }

    /// The newest picture, at most 640 points wide or high, in as few bytes as asked.
    func jpeg(_ limit: Int) -> Data? {
        guard let picture, let space = CGColorSpace(name: CGColorSpace.sRGB) else { return nil }
        let scale = min(1, 640 / max(picture.extent.width, picture.extent.height, 1))
        let small = picture.transformed(by: .init(scaleX: scale, y: scale))
        for quality in [0.8, 0.6, 0.4, 0.25] {
            let key = CIImageRepresentationOption(rawValue: kCGImageDestinationLossyCompressionQuality as String)
            if let data = paint.jpegRepresentation(of: small, colorSpace: space, options: [key: quality]), data.count <= limit { return data }
        }
        return nil
    }

    #if targetEnvironment(simulator)
    /// The simulator has no camera. It gets a drawn picture that moves, so the way to the dashboard can be tested.
    private func draw(front: Bool) {
        pretend?.cancel()
        pretend = Task.detached { [weak self] in
            var step = 0.0
            while !Task.isCancelled {
                guard let self else { return }
                let frame = CGRect(x: 0, y: 0, width: 480, height: 640), x = 240 + 90 * sin(step)
                let ball = CIFilter(name: "CIRadialGradient", parameters: [
                    "inputCenter": CIVector(x: x, y: 300), "inputRadius0": 80, "inputRadius1": 84,
                    "inputColor0": CIColor(red: 0.95, green: 0.75, blue: 0.2), "inputColor1": front ? CIColor(red: 0.1, green: 0.35, blue: 0.4) : CIColor(red: 0.2, green: 0.3, blue: 0.22)])
                if let picture = ball?.outputImage?.cropped(to: frame) { self.lock.withLock { self.newest = (picture, .now) } }
                step += 0.12
                try? await Task.sleep(for: .milliseconds(66))
            }
        }
    }
    func still() -> CGImage? { picture.flatMap { paint.createCGImage($0, from: $0.extent) } }
    #endif
}
extension PhoneCamera: AVCaptureVideoDataOutputSampleBufferDelegate {
    func captureOutput(_ output: AVCaptureOutput, didOutput buffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard let pixels = CMSampleBufferGetImageBuffer(buffer) else { return }
        lock.withLock { newest = (CIImage(cvPixelBuffer: pixels), .now) }
    }
}

/// What the phone's camera sees. The front camera is mirrored, as people expect; the duck gets it the right way round.
struct PhoneCameraView: View {
    var camera: PhoneCamera
    var body: some View {
        #if targetEnvironment(simulator)
        TimelineView(.periodic(from: .now, by: 0.1)) { _ in
            Color.black.overlay { if let picture = camera.still() { Image(decorative: picture, scale: 1).resizable().scaledToFill() } }.clipped()
        }
        #else
        CameraLayer(session: camera.session)
        #endif
    }
}
private struct CameraLayer: UIViewRepresentable {
    var session: AVCaptureSession
    final class Surface: UIView {
        override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
        var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
        private var turning: AVCaptureDevice.RotationCoordinator?
        private var turns: NSKeyValueObservation?
        private var started: NSObjectProtocol?
        func show(_ session: AVCaptureSession) {
            guard preview.session !== session else { return }
            preview.session = session; preview.videoGravity = .resizeAspectFill
            follow()
            started = NotificationCenter.default.addObserver(forName: AVCaptureSession.didStartRunningNotification, object: session, queue: .main) { [weak self] _ in self?.follow() }
        }
        override func layoutSubviews() { super.layoutSubviews(); follow() }
        /// Another camera or another way of holding the phone needs another angle.
        private func follow() {
            guard let device = (preview.session?.inputs.first as? AVCaptureDeviceInput)?.device, turning?.device !== device else { return }
            let turning = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: preview)
            self.turning = turning
            turns = turning.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.initial, .new]) { [weak self] turning, _ in
                let angle = turning.videoRotationAngleForHorizonLevelPreview
                DispatchQueue.main.async {
                    guard let line = self?.preview.connection, line.isVideoRotationAngleSupported(angle) else { return }
                    line.videoRotationAngle = angle
                }
            }
        }
        deinit { started.map(NotificationCenter.default.removeObserver) }
    }
    func makeUIView(context: Context) -> Surface { let view = Surface(); view.show(session); return view }
    func updateUIView(_ view: Surface, context: Context) { view.show(session); view.setNeedsLayout() }
}
