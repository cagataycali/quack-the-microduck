import AVFoundation
import SwiftUI

/// The back camera, looking for QR codes.
@MainActor @Observable
final class CodeScanner: NSObject {
    enum Access: Equatable { case asking, ready, denied, missing }
    private(set) var access = Access.asking
    private(set) var hasTorch = false
    var torch = false { didSet { if torch != oldValue { setTorch(torch) } } }
    @ObservationIgnored var onCode: (String) -> Void = { _ in }

    @ObservationIgnored nonisolated let session = AVCaptureSession()
    @ObservationIgnored let layer = AVCaptureVideoPreviewLayer()
    @ObservationIgnored private var camera: AVCaptureDevice?
    @ObservationIgnored private var turning: (AVCaptureDevice.RotationCoordinator, NSKeyValueObservation)?
    /// Starting and stopping the camera blocks, so it happens here.
    @ObservationIgnored private let queue = DispatchQueue(label: "quack.scanner")
    @ObservationIgnored private var last: (text: String, at: Date)?

    func start() async {
        if camera == nil {
            guard let found = AVCaptureDevice.DiscoverySession(
                // A camera with several lenses moves to the close-up lens by itself, for a code on a small screen.
                deviceTypes: [.builtInTripleCamera, .builtInDualWideCamera, .builtInWideAngleCamera], mediaType: .video, position: .back).devices.first
            else { access = .missing; return }
            guard await AVCaptureDevice.requestAccess(for: .video) else { access = .denied; return }
            guard camera == nil, setUp(found) else { if camera == nil { access = .missing }; return }
        }
        last = nil
        access = .ready
        queue.async { [session] in if !session.isRunning { session.startRunning() } }
    }
    func stop() {
        torch = false
        queue.async { [session] in if session.isRunning { session.stopRunning() } }
    }

    private func setUp(_ device: AVCaptureDevice) -> Bool {
        guard let input = try? AVCaptureDeviceInput(device: device) else { return false }
        let output = AVCaptureMetadataOutput()
        session.beginConfiguration()
        defer { session.commitConfiguration() }
        guard session.canAddInput(input), session.canAddOutput(output) else { return false }
        session.addInput(input); session.addOutput(output)
        guard output.availableMetadataObjectTypes.contains(.qr) else { return false }
        output.setMetadataObjectsDelegate(self, queue: .main)
        output.metadataObjectTypes = [.qr]
        if (try? device.lockForConfiguration()) != nil {
            // With several lenses 1× is the ultra-wide picture; the first switch-over is the usual one.
            let usual = device.virtualDeviceSwitchOverVideoZoomFactors.first.map { CGFloat(truncating: $0) } ?? 1
            device.videoZoomFactor = min(usual * 1.2, device.maxAvailableVideoZoomFactor)
            if device.isFocusModeSupported(.continuousAutoFocus) { device.focusMode = .continuousAutoFocus }
            device.unlockForConfiguration()
        }
        camera = device
        hasTorch = device.hasTorch
        layer.session = session
        layer.videoGravity = .resizeAspectFill
        let turn = AVCaptureDevice.RotationCoordinator(device: device, previewLayer: layer)
        turning = (turn, turn.observe(\.videoRotationAngleForHorizonLevelPreview, options: [.initial, .new]) { [weak layer] turn, _ in
            let angle = turn.videoRotationAngleForHorizonLevelPreview
            DispatchQueue.main.async { if let c = layer?.connection, c.isVideoRotationAngleSupported(angle) { c.videoRotationAngle = angle } }
        })
        return true
    }
    private func setTorch(_ on: Bool) {
        guard let camera, camera.hasTorch, (try? camera.lockForConfiguration()) != nil else { return }
        camera.torchMode = on ? .on : .off
        camera.unlockForConfiguration()
    }
}

extension CodeScanner: AVCaptureMetadataOutputObjectsDelegate {
    nonisolated func metadataOutput(_ output: AVCaptureMetadataOutput, didOutput objects: [AVMetadataObject], from connection: AVCaptureConnection) {
        MainActor.assumeIsolated {
            guard let code = objects.compactMap({ $0 as? AVMetadataMachineReadableCodeObject }).first, let text = code.stringValue else { return }
            // The camera sees the same code many times a second.
            if let last, last.text == text, last.at.timeIntervalSinceNow > -3 { return }
            last = (text, .now)
            onCode(text)
        }
    }
}

/// The camera's picture, filling the view.
struct CameraPreview: UIViewRepresentable {
    let scanner: CodeScanner
    func makeUIView(context: Context) -> Holder { let v = Holder(); v.backgroundColor = .black; v.layer.addSublayer(scanner.layer); return v }
    func updateUIView(_ view: Holder, context: Context) {}
    final class Holder: UIView {
        override func layoutSubviews() {
            super.layoutSubviews()
            CATransaction.begin(); CATransaction.setDisableActions(true)
            layer.sublayers?.first?.frame = bounds
            CATransaction.commit()
        }
    }
}
