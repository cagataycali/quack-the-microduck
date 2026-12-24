import QuackKit
import SwiftUI

/// Every place the app can open, also from a link, a widget, Siri or a launch argument.
enum Screen: String, CaseIterable, Hashable {
    case duck, drive, map, talk, flock
    case call, live, agents, care, moves, runs, friends, settings, telemetry, pair, siri
    /// The tab a screen lives in.
    var tab: Screen {
        switch self {
        case .duck, .telemetry, .pair: .duck
        case .drive: .drive
        case .map: .map
        case .talk, .call, .live, .agents: .talk
        case .flock, .care, .moves, .runs, .friends, .settings, .siri: .flock
        }
    }
}

/// What the whole app shares: the paired dashboard, its live flock, driving, and where the person is.
@MainActor @Observable
final class AppModel {
    static let shared = AppModel()

    private(set) var dashboard: Dashboard?
    private(set) var flock: Flock?
    private(set) var drive: Drive?
    let chat = ChatModel()
    let voice = VoiceSession()
    let session = LiveSession()
    /// Favourite expressions, sounds, moves and combinations. The Duck and Drive tabs show the same ones.
    let shelf = DriveShelf()
    /// `GET /api/config`: sounds, lights, reach and the agent's permissions. Reloaded with `loadSettings()`.
    var settings: QuackKit.Settings?
    var tab = Screen.duck
    /// A screen inside a tab that was asked for from outside. The tab's root view reads it and sets it back to nil.
    var asked: Screen?
    /// A short message at the top of the screen.
    private(set) var toast: Toast?
    /// A scanned or tapped pairing link, waiting for the onboarding.
    var pairing: PairingLink?

    struct Toast: Equatable, Identifiable { let id = UUID(); var text: String; var bad = false }

    private init() {
        tab = AppPreferences.first
        #if DEBUG
        let args = UserDefaults.standard
        if args.bool(forKey: "demo") { connect(.demo, save: false) }
        else if let url = args.string(forKey: "dashboard").flatMap(URL.init(string:)) {
            connect(Dashboard(url: url, token: args.string(forKey: "token") ?? ""), save: false)
        } else if !args.bool(forKey: "fresh"), let saved = Vault.load() { connect(saved, save: false) }
        if let screen = args.string(forKey: "screen").flatMap(Screen.init(rawValue:)) { go(screen) }
        // -onboarding <a pairing link>, also over a running flock.
        pairing = args.string(forKey: "onboarding").flatMap { PairingLink(["siri", "controls"].contains($0) && dashboard != nil ? "quack://pair?url=https://duck.example.com&code=abc" : $0) }
        #else
        if let saved = Vault.load() { connect(saved, save: false) }
        #endif
    }

    // MARK: Dashboard

    func connect(_ dashboard: Dashboard, save: Bool = true) {
        flock?.stop()
        if save { Vault.save(dashboard) }
        let flock = Flock(API(dashboard), open: Vault.defaults.string(forKey: "lastDuck"))
        self.dashboard = dashboard; self.flock = flock; drive = Drive(flock, speed: AppPreferences.speed); settings = nil
        chat.restart(flock)
        Remote.shared = flock
        flock.start()
        Task { await loadSettings() }
    }
    /// Forgets the dashboard on this phone. The owner can also remove the phone under Settings → Phones there.
    func disconnect() {
        voice.stop(); session.stop()
        flock?.stop()
        Vault.save(nil); Consent.phone.forget(); Vault.defaults.removeObject(forKey: "lastDuck")
        dashboard = nil; flock = nil; drive = nil; settings = nil; tab = .duck; asked = nil
        SiriLink.shared.wipe()
    }
    func loadSettings() async {
        guard let api = flock?.api else { return }
        for wait in [0.0, 1, 3, 8] {
            try? await Task.sleep(for: .seconds(wait))
            if let found = try? await api.settings() { settings = found; return }
        }
    }
    func active(_ phase: ScenePhase) {
        switch phase {
        case .active:
            // Started before the phone was first unlocked, the key could not be read yet.
            if flock == nil, let saved = Vault.load(), Self.keepsKey { connect(saved, save: false) }
            flock?.start()
            Task { await askWhatSiriWanted() }
        // A call or live session keeps the link while it runs in the background.
        case .background: if !keepsAwake { flock?.stop() }
        default: drive?.release()
        }
    }
    /// `-fresh YES` shows the app as if nothing was paired.
    private static var keepsKey: Bool {
        #if DEBUG
        !UserDefaults.standard.bool(forKey: "fresh")
        #else
        true
        #endif
    }
    /// Reasons to stay connected in the background, such as a voice call.
    var awake: Set<String> = []
    var keepsAwake: Bool { !awake.isEmpty }

    // MARK: Getting around

    func go(_ screen: Screen) {
        if screen == .pair { scansFrom = tab }
        tab = screen.tab; asked = screen == screen.tab ? nil : screen
    }
    /// A link means the page itself, also when the tab still shows one that was opened from it.
    private func land(_ screen: Screen) { go(screen); asked = screen }
    /// The scanner lives in the first tab. Closed without a code, it leads back to where somebody opened it.
    func leaveScanner() { if let scansFrom { tab = scansFrom }; scansFrom = nil }
    @ObservationIgnored private var scansFrom: Screen?
    /// Opens the conversation itself, with the keyboard up to go on with the draft.
    func write() { tab = .talk; asked = .talk; chat.writing = true }
    func show(duck id: String?) {
        flock?.show(id)
        if let id { Vault.defaults.set(id, forKey: "lastDuck") }
    }
    /// quack://pair?…, quack://open/<screen> and quack://duck/<id>/<screen>
    func open(_ url: URL) {
        if let link = PairingLink(url.absoluteString) { pairing = link; return }
        guard url.scheme == "quack" else { return }
        let parts = url.pathComponents.filter { $0 != "/" }
        switch url.host {
        case "open": parts.first.flatMap(Screen.init(rawValue:)).map(land)
        case "duck":
            if let id = parts.first { show(duck: id) }
            land(parts.dropFirst().first.flatMap(Screen.init(rawValue:)) ?? .duck)
        default: break
        }
    }

    // MARK: Doing things

    func say(_ text: String, bad: Bool = false) {
        guard !text.isEmpty else { return }
        let toast = Toast(text: text, bad: bad)
        withAnimation(.snappy) { self.toast = toast }
        Task { try? await Task.sleep(for: .seconds(bad ? 5 : 2.5)); if self.toast == toast { withAnimation { self.toast = nil } } }
    }
    /// Runs something and shows what the dashboard answered, or why it failed.
    func attempt(quiet: Bool = false, _ job: @escaping @MainActor () async throws -> String) {
        Task {
            do { let text = try await sharing(job); if !quiet { say(text) } }
            catch is CancellationError {} catch { say(error.localizedDescription, bad: true) }
        }
    }
    /// One command to the chosen ducks: `model.send("sound", ["name": "chirp"])`.
    func send(_ action: String, _ params: [String: JSON] = [:], to which: @escaping (Duck) -> Bool = \.ready, quiet: Bool = false) {
        guard let flock else { return }
        attempt(quiet: quiet) { try await flock.send(action, params, to: which) }
    }
    func stopAll() {
        if AppPreferences.haptics { UIImpactFeedbackGenerator(style: .heavy).impactOccurred() }
        guard let flock else { return }
        attempt { await flock.halt() }
    }
}
