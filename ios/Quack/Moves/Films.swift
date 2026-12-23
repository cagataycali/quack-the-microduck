import AVFoundation
import ImageIO
import Network
import QuackKit
import SwiftUI

/// Whether films may play by themselves: not in Low Power Mode, not in Low Data Mode, not on a hot phone.
@MainActor @Observable
final class FilmRules {
    static let shared = FilmRules()
    private(set) var saving: String?
    @ObservationIgnored private let path = NWPathMonitor()
    @ObservationIgnored private var constrained = false
    private init() {
        path.pathUpdateHandler = { path in
            let constrained = path.isConstrained
            Task { @MainActor in self.constrained = constrained; self.look() }
        }
        path.start(queue: .global(qos: .utility))
        for name in [Notification.Name.NSProcessInfoPowerStateDidChange, ProcessInfo.thermalStateDidChangeNotification] {
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { _ in Task { @MainActor in self.look() } }
        }
        look()
    }
    private func look() {
        let info = ProcessInfo.processInfo
        let now: String? = constrained ? "Low Data Mode is on" : info.isLowPowerModeEnabled ? "Low Power Mode is on"
            : [.serious, .critical].contains(info.thermalState) ? "The phone is hot" : nil
        if saving != now { saving = now }
    }
}

/// Which cards of a screen play: those well in view, once the list rests, and only a few at a time.
@MainActor @Observable
final class FilmStage {
    private(set) var playing: Set<String> = []
    @ObservationIgnored private var inView: [String] = []
    @ObservationIgnored private var soon: Task<Void, Never>?
    /// False while another page covers the screen.
    @ObservationIgnored var open = true { didSet { if open != oldValue { arrange(after: .zero) } } }
    private let most = 5

    func see(_ id: String, _ visible: Bool) {
        inView.removeAll { $0 == id }
        if visible { inView.append(id) }
        arrange(after: .milliseconds(300))
    }
    private func arrange(after wait: Duration) {
        soon?.cancel()
        soon = Task {
            if wait > .zero { try? await Task.sleep(for: wait) }
            guard !Task.isCancelled else { return }
            let now = open ? Set(inView.prefix(most)) : []
            if playing != now { playing = now }
        }
    }
}

/// A move's poster, and its film over it while `plays`.
struct FilmView: View {
    var clip: Clip?
    var plays: Bool
    /// Pixels across, for a poster no larger than needed.
    var width: CGFloat = 600
    /// Gives a move without a film a colour of its own.
    var name = ""
    @State private var poster: UIImage?
    @State private var file: URL?
    @State private var rolling = false

    init(clip: Clip?, plays: Bool, width: CGFloat = 600, name: String = "") {
        self.clip = clip; self.plays = plays; self.width = width; self.name = name
        _poster = State(initialValue: clip?.poster.flatMap { Posters.kept($0, width) })
    }
    var body: some View {
        Color.clear
            .overlay {
                if let poster { Image(uiImage: poster).resizable().scaledToFill().transition(.opacity) } else { NoFilm(name: name, quiet: clip != nil) }
            }
            .overlay { if plays, let file { LoopingFilm(file: file, rolling: $rolling).opacity(rolling ? 1 : 0) } }
            .clipped()
            .animation(.easeOut(duration: 0.25), value: poster == nil)
            .animation(.easeOut(duration: 0.25), value: rolling)
            .task(id: clip?.poster) {
                guard poster == nil, let url = clip?.poster else { return }
                poster = await Posters.load(url, width)
            }
            .task(id: plays) {
                guard plays else { rolling = false; return }
                guard file == nil, let url = clip?.video else { return }
                file = try? await GalleryMedia.shared.file(url)
            }
            .accessibilityHidden(true)
    }
}

/// Stands in where nobody filmed the move, or while its poster is on the way.
struct NoFilm: View {
    var name = ""
    var quiet = false
    private static let tints: [Color] = [Theme.mint, Theme.cream, Shell.sky.color.opacity(0.35), Shell.lavender.color.opacity(0.35)]
    var body: some View {
        // Not `hashValue`, which differs with every launch.
        let tint = Self.tints[name.utf8.reduce(0) { ($0 &* 31 &+ Int($1)) & 0xFFFF } % Self.tints.count]
        Theme.stage
            .overlay { LinearGradient(colors: [tint, tint.opacity(0.25)], startPoint: .topLeading, endPoint: .bottomTrailing) }
            .overlay { if !quiet { PixelDuck().frame(maxWidth: 72, maxHeight: 72).opacity(0.9).padding(12) } }
    }
}

enum Posters {
    private static let cache: NSCache<NSString, UIImage> = {
        let cache = NSCache<NSString, UIImage>()
        cache.totalCostLimit = 60 << 20
        return cache
    }()
    private static func key(_ url: URL, _ width: CGFloat) -> NSString { "\(Int(width)) \(url.absoluteString)" as NSString }
    static func kept(_ url: URL, _ width: CGFloat) -> UIImage? { cache.object(forKey: key(url, width)) }
    /// Fetches and shrinks the picture off the main actor.
    nonisolated static func load(_ url: URL, _ width: CGFloat) async -> UIImage? {
        if let image = kept(url, width) { return image }
        guard let file = try? await GalleryMedia.shared.file(url), let source = CGImageSourceCreateWithURL(file as CFURL, nil) else { return nil }
        let options: [CFString: Any] = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: width,
                                        kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceShouldCacheImmediately: true]
        guard let small = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        let image = UIImage(cgImage: small)
        cache.setObject(image, forKey: key(url, width), cost: small.bytesPerRow * small.height)
        return image
    }
}

/// Plays a film over and over without sound. The sound track is left out, so music from another app goes on.
private struct LoopingFilm: UIViewRepresentable {
    var file: URL
    @Binding var rolling: Bool

    final class Screen: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        var film: AVPlayerLayer { layer as! AVPlayerLayer }
        var looper: AVPlayerLooper?
        var ready: NSKeyValueObservation?
        var opening: Task<Void, Never>?
    }
    func makeUIView(context: Context) -> Screen {
        let view = Screen()
        view.film.videoGravity = .resizeAspectFill
        view.isUserInteractionEnabled = false
        view.ready = view.film.observe(\.isReadyForDisplay) { film, _ in
            let ready = film.isReadyForDisplay
            Task { @MainActor in if ready { rolling = true } }
        }
        view.opening = Task {
            guard let silent = await Self.silent(file), !Task.isCancelled else { return }
            let player = AVQueuePlayer()
            player.isMuted = true
            player.preventsDisplaySleepDuringVideoPlayback = false
            player.allowsExternalPlayback = false
            view.looper = AVPlayerLooper(player: player, templateItem: AVPlayerItem(asset: silent))
            view.film.player = player
            player.play()
        }
        return view
    }
    func updateUIView(_ view: Screen, context: Context) {}
    static func dismantleUIView(_ view: Screen, coordinator: ()) {
        view.opening?.cancel(); view.ready = nil
        view.looper?.disableLooping(); view.film.player?.pause(); view.film.player = nil
    }
    private static func silent(_ file: URL) async -> AVAsset? {
        let asset = AVURLAsset(url: file), film = AVMutableComposition()
        guard let track = try? await asset.loadTracks(withMediaType: .video).first,
              let (range, turn) = try? await track.load(.timeRange, .preferredTransform),
              let only = film.addMutableTrack(withMediaType: .video, preferredTrackID: kCMPersistentTrackID_Invalid),
              (try? only.insertTimeRange(range, of: track, at: .zero)) != nil else { return nil }
        only.preferredTransform = turn
        return film
    }
}
