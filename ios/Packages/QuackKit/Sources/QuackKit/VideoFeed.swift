import CoreGraphics
import Foundation
import ImageIO
import Observation

/// One picture of a duck's camera, decoded and ready to draw.
public struct VideoFrame: @unchecked Sendable {
    public let image: CGImage
    /// The same picture, tiny and soft, to fill the room around it.
    public let glow: CGImage?
    public let jpeg: Data
    public let number: Int
    public let date: Date
    /// Width divided by height.
    public var aspect: Double { Double(image.width) / Double(max(1, image.height)) }

    /// Decodes off the main actor: a picture is only drawn once it is ready.
    nonisolated static func decode(_ jpeg: Data, number: Int, largest: Int? = nil) async -> VideoFrame? {
        guard let source = CGImageSourceCreateWithData(jpeg as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) else { return nil }
        let image = if let largest {
            CGImageSourceCreateThumbnailAtIndex(source, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceShouldCacheImmediately: true,
                                                            kCGImageSourceThumbnailMaxPixelSize: largest] as CFDictionary)
        } else {
            CGImageSourceCreateImageAtIndex(source, 0, [kCGImageSourceShouldCacheImmediately: true] as CFDictionary)
        }
        guard let image, image.width > 0, image.height > 0 else { return nil }
        return VideoFrame(image: image, glow: soften(image), jpeg: jpeg, number: number, date: Date())
    }
    /// Down to a few pixels and up again: a blur that costs next to nothing.
    private nonisolated static func soften(_ image: CGImage) -> CGImage? {
        func drawn(_ image: CGImage, _ width: Int, _ height: Int) -> CGImage? {
            guard let c = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(),
                                    bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
            c.interpolationQuality = .high
            c.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
            return c.makeImage()
        }
        return drawn(image, 8, 8).flatMap { drawn($0, 64, 64) }
    }
}

/// A duck's camera, live. Every view of the same duck shares one feed; it runs while at least one of them holds it.
///
///     let feed = VideoFeed.shared(duck.id, on: flock.api)
///     view.task { await feed.hold() }
@MainActor @Observable
public final class VideoFeed {
    public enum State: Sendable, Equatable {
        /// No picture yet.
        case waiting
        /// The picture shown is younger than a second. Driving by camera depends on it.
        case fresh
        /// The picture shown is old.
        case stale
        /// There was no picture for a while, so none is shown.
        case gone
    }
    /// Seconds.
    struct Timing: Sendable {
        var stale = 1.0, gone = 10.0
        /// The dashboard closes after 1.5 s without a new picture. Longer silence means a dead link.
        var answer = 2.5
        var retry = 0.4, slowest = 5.0
        /// Swapping two views must not reconnect.
        var linger = 0.6
        var tick = 0.1
    }
    public let duck: String
    public private(set) var state = State.waiting
    public private(set) var frame: VideoFrame?
    /// The longest side in pixels a view needs, for a watch or a widget. Nil keeps the camera's own size.
    @ObservationIgnored public var largest: Int?

    @ObservationIgnored let api: API
    @ObservationIgnored var timing: Timing
    @ObservationIgnored private(set) var viewers = 0
    @ObservationIgnored private var runner: Task<Void, Never>?
    @ObservationIgnored private var clock: Task<Void, Never>?
    @ObservationIgnored private var ending: Task<Void, Never>?
    @ObservationIgnored private var socket: (any Socket)?
    @ObservationIgnored private var asked: ContinuousClock.Instant?
    @ObservationIgnored private var last = ContinuousClock.now
    @ObservationIgnored private var count = 0

    init(_ duck: String, api: API, timing: Timing = Timing()) { self.duck = duck; self.api = api; self.timing = timing }

    private struct Key: Hashable { var dashboard: Dashboard; var duck: String }
    private static var all: [Key: VideoFeed] = [:]
    public static func shared(_ duck: String, on api: API) -> VideoFeed {
        let key = Key(dashboard: api.dashboard, duck: duck)
        if let feed = all[key] { return feed }
        all = all.filter { $0.value.viewers > 0 }
        let feed = VideoFeed(duck, api: api)
        all[key] = feed
        return feed
    }

    /// Keeps the feed running until the calling task is cancelled, which SwiftUI's `.task` does when the view goes away.
    public func hold() async {
        viewers += 1
        ending?.cancel(); ending = nil
        if runner == nil { start() }
        while !Task.isCancelled { try? await Task.sleep(for: .seconds(3600)) }
        viewers -= 1
        guard viewers == 0 else { return }
        ending = Task {
            try? await Task.sleep(for: .seconds(timing.linger))
            if !Task.isCancelled, viewers == 0 { stop() }
        }
    }
    private func start() {
        state = .waiting; frame = nil; last = .now
        runner = Task { [weak self] in await self?.run() }
        clock = Task { [weak self] in
            while !Task.isCancelled {
                guard let wait = self?.timing.tick else { return }
                try? await Task.sleep(for: .seconds(wait))
                self?.look()
            }
        }
    }
    private func stop() {
        runner?.cancel(); runner = nil
        clock?.cancel(); clock = nil
        socket?.close(); socket = nil
        asked = nil; frame = nil; state = .waiting
    }
    /// Says how old the picture is and gives up on a link that went silent.
    private func look() {
        let now = ContinuousClock.now
        if let asked, now - asked > .seconds(timing.answer) { self.asked = nil; socket?.close() }
        let age = now - last
        if age > .seconds(timing.gone) {
            if state != .gone { state = .gone; frame = nil }
        } else if age > .seconds(timing.stale), state == .fresh { state = .stale }
    }

    private func run() async {
        var delay = timing.retry
        while !Task.isCancelled {
            let socket = api.socket("/ws/video", query: ["duck": duck])
            self.socket = socket
            var code = 1006
            do {
                while !Task.isCancelled {
                    // Asking only after the last picture is shown keeps the feed at the speed of the link, never behind it.
                    asked = .now
                    try await socket.send(.text("next"))
                    guard case .data(let jpeg) = try await socket.receive() else { continue }
                    asked = nil
                    guard let next = await VideoFrame.decode(jpeg, number: count + 1, largest: largest) else { break }
                    guard !Task.isCancelled, self.socket === socket else { return }
                    count += 1
                    last = .now; frame = next
                    if state != .fresh { state = .fresh }
                    delay = timing.retry
                }
            } catch let closed as SocketClosed { code = closed.code } catch {}
            socket.close()
            guard !Task.isCancelled, self.socket === socket else { return }
            asked = nil
            // The phone was removed: the live link says so and the app returns to pairing.
            if code == 4401 { return }
            try? await Task.sleep(for: .seconds(delay))
            delay = min(timing.slowest, delay * 1.7)
        }
    }
}
