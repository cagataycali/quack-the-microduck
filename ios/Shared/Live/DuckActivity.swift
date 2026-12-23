#if os(iOS)
import ActivityKit
import AppIntents
import Foundation
import QuackKit

/// What the Lock Screen and Dynamic Island show while a call, a game, a live session or a drive runs.
struct DuckActivity: ActivityAttributes {
    enum Kind: String, Codable, Hashable { case call, live, game, drive }
    struct ContentState: Codable, Hashable {
        /// One short line: what the duck said or does now.
        var line: String
        var battery: Int?
        var speaking = false
    }
    var duck: String
    var name: String
    var kind: Kind
    var started: Date
}
extension DuckActivity.Kind {
    var title: String { switch self { case .call: "Voice call"; case .live: "Live session"; case .game: "Playing"; case .drive: "Driving" } }
    var symbol: String { switch self { case .call: "waveform"; case .live: "eye.fill"; case .game: "gamecontroller.fill"; case .drive: "steeringwheel" } }
    /// A drive only stops. The others end.
    var button: String { self == .drive ? "Stop" : self == .game ? "End game" : "End" }
    var screen: String { switch self { case .call: "call"; case .live: "live"; case .game, .drive: "drive" } }
}

/// The button on the Live Activity. Being a `LiveActivityIntent` makes it run in the app, where the call and the link are.
struct EndActivity: LiveActivityIntent {
    static let title: LocalizedStringResource = "End on the Lock Screen"
    static let isDiscoverable = false
    @Parameter(title: "Kind") var kind: String
    init() {}
    init(_ kind: DuckActivity.Kind) { self.kind = kind.rawValue }
    @MainActor func perform() async throws -> some IntentResult {
        #if !QUACK_EXTENSION
        let model = AppModel.shared
        switch DuckActivity.Kind(rawValue: kind) {
        case .call where model.voice.isOn: model.voice.stop()
        case .live where model.session.isOn: model.session.stop()
        case .game:
            let playing = model.flock?.ducks.filter { !$0.live.games.isEmpty }.map(\.id) ?? []
            if !playing.isEmpty { _ = try await inWords { try await model.flock?.send("play", ["on": false], to: { _ in true }, ids: playing) } }
        case .drive: model.drive?.release(); _ = try await inWords { try await Remote.stop() }
        default: break
        }
        // One that the app no longer knows is left over, so it goes too.
        try? await Task.sleep(for: .milliseconds(600))
        for old in Activity<DuckActivity>.activities where old.attributes.kind.rawValue == kind { await old.end(nil, dismissalPolicy: .immediate) }
        #endif
        return .result()
    }
}
#endif
