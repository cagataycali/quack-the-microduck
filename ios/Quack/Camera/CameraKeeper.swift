import AVFoundation
import Photos
import QuackKit
import SwiftUI

/// Keeps pictures and short clips of the duck's camera in the person's photo library.
@MainActor @Observable final class CameraKeeper {
    static let shared = CameraKeeper()
    static let longest = 60.0
    /// When the clip that is being recorded began.
    private(set) var since: Date?
    @ObservationIgnored private var job: Task<Void, Never>?

    func picture(_ feed: VideoFeed) {
        guard feed.state == .fresh, let jpeg = feed.frame?.jpeg else { return AppModel.shared.say("There is no fresh picture to save.", bad: true) }
        AppModel.shared.attempt {
            try await Self.keep { $0.addResource(with: .photo, data: jpeg, options: nil) }
            return "Picture saved to Photos"
        }
    }
    /// Starts a clip, or ends and saves it. It also ends after a minute, with the picture, and when the app goes away.
    func clip(_ feed: VideoFeed) {
        if since != nil { since = nil; return }
        guard feed.state == .fresh else { return AppModel.shared.say("There is no fresh picture to record.", bad: true) }
        let began = Date()
        since = began
        job = Task {
            let hold = Task { await feed.hold() }
            defer { hold.cancel(); since = nil }
            let writer = ClipWriter()
            var last = 0
            do {
                while since == began, Date().timeIntervalSince(began) < Self.longest, feed.state != .gone, UIApplication.shared.applicationState != .background {
                    if let frame = feed.frame, frame.number != last { last = frame.number; try await writer.add(frame) }
                    try await Task.sleep(for: .milliseconds(20))
                }
                since = nil
                let file = try await writer.finish()
                defer { try? FileManager.default.removeItem(at: file) }
                #if DEBUG
                // `-clipTo <file>` checks a clip without the photo library.
                if let to = UserDefaults.standard.string(forKey: "clipTo") { try FileManager.default.copyItem(at: file, to: URL(filePath: to)); return AppModel.shared.say("Clip copied") }
                #endif
                try await Self.keep { $0.addResource(with: .video, fileURL: file, options: nil) }
                AppModel.shared.say("Clip saved to Photos")
            } catch { AppModel.shared.say(error.localizedDescription, bad: true) }
        }
    }
    private static func keep(_ add: @escaping @Sendable (PHAssetCreationRequest) -> Void) async throws {
        guard [.authorized, .limited].contains(await PHPhotoLibrary.requestAuthorization(for: .addOnly)) else {
            throw QuackError.refused("Quack may not add to your photos. You can allow it in Settings → Apps → Quack.")
        }
        try await PHPhotoLibrary.shared().performChanges { add(.forAsset()) }
    }
}

private actor ClipWriter {
    private var painter = VideoPainter()
    private var writer: AVAssetWriter?
    private var adaptor: AVAssetWriterInputPixelBufferAdaptor?
    private var first = Date(), size = (0, 0)
    private struct Failed: LocalizedError { var errorDescription: String? { "The clip could not be saved." } }

    func add(_ frame: VideoFrame) throws {
        guard let picture = painter.paint(frame) else { return }
        if writer == nil {
            let file = FileManager.default.temporaryDirectory.appending(path: "duck-\(UUID().uuidString).mp4")
            let writer = try AVAssetWriter(outputURL: file, fileType: .mp4)
            let input = AVAssetWriterInput(mediaType: .video, outputSettings: [AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: painter.width, AVVideoHeightKey: painter.height])
            input.expectsMediaDataInRealTime = true
            adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input)
            writer.add(input)
            guard writer.startWriting() else { throw writer.error ?? Failed() }
            writer.startSession(atSourceTime: .zero)
            self.writer = writer; first = frame.date; size = (painter.width, painter.height)
        }
        // A camera that changes its size in the middle would break the file.
        guard let adaptor, writer?.status == .writing, adaptor.assetWriterInput.isReadyForMoreMediaData, size == (painter.width, painter.height) else { return }
        adaptor.append(picture, withPresentationTime: CMTime(seconds: frame.date.timeIntervalSince(first), preferredTimescale: 600))
    }
    func finish() async throws -> URL {
        guard let writer, let adaptor else { throw Failed() }
        // A full disk or a locked phone may have ended it already. Finishing it then would end the app.
        guard writer.status == .writing else { throw writer.error ?? Failed() }
        adaptor.assetWriterInput.markAsFinished()
        await writer.finishWriting()
        guard writer.status == .completed else { throw writer.error ?? Failed() }
        return writer.outputURL
    }
}

/// Shown while a clip runs: how long already, and the way to end it.
struct CameraClipChip: View {
    var feed: VideoFeed
    private let keeper = CameraKeeper.shared
    var body: some View {
        if let since = keeper.since {
            Button { keeper.clip(feed) } label: {
                HStack(spacing: 6) {
                    Image(systemName: "stop.circle.fill").foregroundStyle(Theme.stop)
                    Text(since, style: .timer).monospacedDigit()
                }
                .font(.subheadline.weight(.semibold)).padding(.horizontal, 13).frame(height: 44).glassEffect(.regular, in: .capsule).contentShape(.capsule)
            }
            .buttonStyle(.plain).accessibilityLabel("End the clip and save it")
        }
    }
}
