import AVFoundation
import QuackKit
import SwiftUI

/// One playhead for everything a run has: the figure, the pictures, the video, the sound, the charts and the steps.
@MainActor @Observable
final class RunPlayer {
    enum Look: String, CaseIterable, Identifiable { case twin, camera, video; var id: String { rawValue } }
    let detail: RunDetail
    private let api: API
    private(set) var t = 0.0
    private(set) var playing = false
    /// The step under the playhead. Kept apart from `t`, so the list is drawn again only when it changes.
    private(set) var step: Int?
    var look: Look { didSet { if look == .video { Task { await loadVideo() } } } }
    private(set) var picture: UIImage?
    private(set) var video: AVPlayer?
    private(set) var sound: AVAudioPlayer?
    /// Something large that is being fetched, and why it did not come.
    private(set) var loading: String?
    private(set) var trouble: String?

    @ObservationIgnored private var clock: Task<Void, Never>?
    @ObservationIgnored private var pictures = NSCache<NSNumber, UIImage>()
    @ObservationIgnored private var fetching: Task<Void, Never>?
    @ObservationIgnored private var wanted: Int?

    init(_ detail: RunDetail, api: API) {
        self.detail = detail; self.api = api
        // Unpacked, one picture can take four megabytes.
        pictures.totalCostLimit = 48 << 20
        look = detail.run.images > 0 ? .camera : .twin
        move(to: 0)
    }
    var end: Double { detail.seconds }
    var looks: [Look] { Look.allCases.filter { $0 == .twin || ($0 == .camera ? detail.run.images > 0 : detail.video != nil) } }

    func toggle() { playing ? pause() : play() }
    func play() {
        guard end > 0, !playing else { return }
        if t >= end - 0.05 { move(to: 0) }
        playing = true
        align()
        clock = Task { [weak self] in
            var last = ContinuousClock.now
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(50))
                guard let self, !Task.isCancelled else { return }
                let now = ContinuousClock.now
                self.move(to: self.t + (now - last) / .seconds(1)); last = now
                self.keepTogether()
                if self.t >= self.end { self.pause() }
            }
        }
    }
    func pause() { playing = false; clock?.cancel(); clock = nil; video?.pause(); sound?.pause() }
    /// The playhead was moved by a finger or a step.
    func seek(_ to: Double) { move(to: to); align() }
    func close() { pause(); fetching?.cancel(); video = nil; sound = nil }

    private func move(to: Double) {
        t = min(max(to, 0), end)
        let now = detail.step(at: t)?.id
        if now != step { step = now }
        want(detail.sample(at: t)?.image)
    }

    // MARK: Pictures

    /// Only the newest wish counts: on a slow link the pictures get fewer, never late.
    private func want(_ image: Int?) {
        wanted = image
        guard let image else { return }
        if let ready = pictures.object(forKey: image as NSNumber) { if picture !== ready { picture = ready }; return }
        guard fetching == nil else { return }
        fetching = Task { [weak self] in
            while let self, let next = self.wanted, self.pictures.object(forKey: next as NSNumber) == nil, !Task.isCancelled {
                guard let raw = try? await self.api.picture(run: self.detail.run.id, next), let ready = await UIImage(data: raw)?.byPreparingForDisplay() else { break }
                self.pictures.setObject(ready, forKey: next as NSNumber, cost: Int(near: ready.size.width * ready.scale * ready.size.height * ready.scale * 4)); self.picture = ready
                if self.wanted == next { break }
            }
            self?.fetching = nil
        }
    }

    // MARK: Video and sound

    var canHear: Bool { detail.sound != nil }
    private func loadVideo() async {
        guard video == nil, detail.video != nil, loading == nil else { return }
        await load("video", "mp4") { url in
            let player = AVPlayer(url: url); player.isMuted = true; player.actionAtItemEnd = .pause
            self.video = player
        }
    }
    func toggleSound() {
        if sound != nil { sound?.stop(); sound = nil; return }
        Task {
            await load("sound", "wav") { url in
                // A voice call keeps its own way of using the speaker.
                let session = AVAudioSession.sharedInstance()
                if session.category != .playAndRecord { try session.setCategory(.playback, options: .mixWithOthers); try session.setActive(true) }
                self.sound = try AVAudioPlayer(contentsOf: url)
                self.sound?.prepareToPlay()
            }
        }
    }
    private func load(_ kind: String, _ end: String, _ ready: @MainActor (URL) throws -> Void) async {
        loading = "Loading the \(kind)…"; trouble = nil
        defer { loading = nil }
        do { try ready(try await api.save("/api/runs/\(detail.run.id)/\(kind)", as: "\(detail.run.id).\(end)")); align() }
        catch is CancellationError {} catch { trouble = "The \(kind) did not load. \(error.localizedDescription)" }
    }
    /// Puts video and sound where the playhead is. They began a little after the run, each at its own moment.
    private func align() {
        if let video {
            let at = t - (detail.video?.start ?? 0)
            video.seek(to: CMTime(seconds: max(at, 0), preferredTimescale: 600), toleranceBefore: .zero, toleranceAfter: CMTime(seconds: 0.05, preferredTimescale: 600))
            if playing, at >= 0 { video.play() } else { video.pause() }
        }
        if let sound {
            let at = t - (detail.sound?.start ?? 0)
            if at >= 0, at < sound.duration { sound.currentTime = at; if playing { sound.play() } else { sound.pause() } } else { sound.pause() }
        }
    }
    private func keepTogether() {
        if let video, look == .video {
            let at = t - (detail.video?.start ?? 0), drift = abs(video.currentTime().seconds - at), length = video.currentItem?.duration.seconds ?? 0
            if at >= 0, at < length, drift > 0.4 || video.timeControlStatus == .paused { align(); return }
        }
        if let sound {
            let at = t - (detail.sound?.start ?? 0)
            if at >= 0, at < sound.duration - 0.1, !sound.isPlaying || abs(sound.currentTime - at) > 0.3 { sound.currentTime = at; sound.play() }
        }
    }
}

/// The video without controls of its own: the run's playhead moves it.
struct RunVideo: UIViewRepresentable {
    let player: AVPlayer
    final class Surface: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        var layerOfPlayer: AVPlayerLayer { layer as! AVPlayerLayer }
    }
    func makeUIView(context: Context) -> Surface { let v = Surface(); v.layerOfPlayer.videoGravity = .resizeAspect; v.layerOfPlayer.player = player; return v }
    func updateUIView(_ view: Surface, context: Context) { if view.layerOfPlayer.player !== player { view.layerOfPlayer.player = player } }
}
