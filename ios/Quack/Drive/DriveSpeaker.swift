import AVFoundation
import QuackKit
import SwiftUI

/// Plays the sounds of simulated ducks on this phone. A real duck has its own voice.
@MainActor @Observable final class DriveSpeaker {
    static let shared = DriveSpeaker()
    var muted = UserDefaults.standard.bool(forKey: "mutedDucks") {
        didSet { UserDefaults.standard.set(muted, forKey: "mutedDucks"); if muted { hush() } }
    }
    @ObservationIgnored private var heard: [String: Int] = [:]
    @ObservationIgnored private var players: [String: AVAudioPlayer] = [:]
    @ObservationIgnored private var sounds: [String: Data] = [:]

    struct Cue: Equatable { var duck: String; var number: Int; var path: String; var volume: Double; var silent: Bool }
    static func cues(_ ducks: [Duck]) -> [Cue] {
        ducks.compactMap { d in
            guard let number = d.live.cue?[0].int, let path = d.live.cue?[1].string else { return nil }
            return Cue(duck: d.id, number: number, path: path, volume: d.live.volume ?? 70, silent: d.live.control.paused || !d.live.online)
        }
    }
    func hear(_ cues: [Cue], api: API) {
        for cue in cues {
            if cue.silent || muted { players[cue.duck]?.stop() }
            // The first number seen belongs to a sound from before this phone looked.
            guard let last = heard.updateValue(cue.number, forKey: cue.duck), last != cue.number, !cue.silent, !muted,
                  cue.path.hasPrefix("/api/emotions/") || cue.path.hasPrefix("/api/sounds/") else { continue }
            Task { await play(cue, api: api) }
        }
    }
    func hush() { players.values.forEach { $0.stop() } }

    private func play(_ cue: Cue, api: API) async {
        guard let data = if let known = sounds[cue.path] { known } else { try? await api.data(cue.path) }, heard[cue.duck] == cue.number, !muted else { return }
        sounds[cue.path] = data
        // A chirp would end up in the text that is being dictated.
        guard !Dictation.isListening else { return }
        // A call, a video and the floating camera keep their own audio setup. Otherwise the duck chirps along with whatever plays.
        let session = AVAudioSession.sharedInstance()
        if !AppModel.shared.keepsAwake, [.soloAmbient, .record, .playAndRecord].contains(session.category) { try? session.setCategory(.ambient) }
        guard let player = try? AVAudioPlayer(data: data) else { return }
        player.volume = Float(cue.volume / 200)
        players[cue.duck]?.stop(); players[cue.duck] = player
        player.play()
    }
}
/// Listens as long as the app is connected.
struct DriveSpeakerView: View {
    @Environment(Flock.self) private var flock
    var body: some View {
        let cues = DriveSpeaker.cues(flock.ducks)
        Color.clear.onChange(of: cues, initial: true) { _, cues in DriveSpeaker.shared.hear(cues, api: flock.api) }.accessibilityHidden(true)
    }
}
