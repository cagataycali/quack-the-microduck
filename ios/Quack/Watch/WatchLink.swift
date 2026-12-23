import QuackKit
import UIKit
import WatchConnectivity

/// The phone's side of the watch app. It gives the watch the dashboard's key, does what the watch asks through this
/// app's live link, and tells it how the ducks are. A message from the watch starts this app in the background.
@MainActor
final class WatchLink: NSObject {
    static let shared = WatchLink()
    /// Without a word from the watch for this long, the phone may sleep again.
    private static let silence = Duration.seconds(20)
    private let session = WCSession.default
    private var relay: WristRelay!
    private var heard = ContinuousClock.now
    /// Answers that are still being worked on.
    private var working = 0
    private var pump: Task<Void, Never>?
    private var night = UIBackgroundTaskIdentifier.invalid
    private var pushed: WristState?
    /// What the watch was given last.
    private var given: WristPairing?
    private var givenAt = Date.distantPast
    private var facedAt = Date.distantPast

    func start() {
        guard WCSession.isSupported(), relay == nil else { return }
        let model = AppModel.shared
        relay = WristRelay(.init(flock: { model.flock }, drive: { model.drive }, settings: { model.settings }, choose: { model.show(duck: $0) }))
        relay.onTrouble = { [weak self] in self?.push() }
        session.delegate = self
        session.activate()
        follow()
        Task { while true { try? await Task.sleep(for: .seconds(15)); share() } }
    }

    // MARK: What the watch has without asking

    /// Pairing and forgetting reach the watch at once.
    private func follow() {
        withObservationTracking { _ = AppModel.shared.dashboard } onChange: { Task { @MainActor in self.share(); self.follow() } }
    }
    private func share() {
        guard session.activationState == .activated, session.isPaired, session.isWatchAppInstalled else { return }
        var now = relay.pairing
        now.glance = glance()
        // None means "forget it" to the watch. A locked phone may only be unable to read its key, so it says nothing.
        if now.dashboard == nil, Vault.load() != nil || !UIApplication.shared.isProtectedDataAvailable { return }
        let calm = Date.now.timeIntervalSince(givenAt) < 60
        if let given, given.dashboard == now.dashboard, given.catalog == now.catalog, given.chosen == now.chosen, given.grants == now.grants, calm || given.glance?.birds == now.glance?.birds { return }
        guard (try? session.updateApplicationContext([WristWire.key: WristWire.pack(now)])) != nil else { return }
        face(now.glance, before: given?.glance)
        given = now; givenAt = .now
    }
    /// The live flock, with what only the agents page knows taken from the last glance.
    private func glance() -> Glance? {
        guard let flock = AppModel.shared.flock, flock.connection == .open, !flock.ducks.isEmpty else { return Glance.saved() }
        let old = Glance.saved()?.birds ?? []
        return Glance(dashboard: flock.api.dashboard.dashboard, birds: flock.ducks.map { duck in
            let known = old.first { $0.id == duck.id }
            return Glance.Bird(duck, thinker: known?.thinker ?? false, call: known?.call ?? false)
        })
    }
    /// The system wakes the watch only some fifty times a day for its face, so it hears of what matters: a duck that
    /// comes, goes or needs help, and a battery that moved by a good step.
    private func face(_ now: Glance?, before: Glance?) {
        guard let now, session.isComplicationEnabled, session.remainingComplicationUserInfoTransfers > 0, Date.now.timeIntervalSince(facedAt) > 300 else { return }
        func gist(_ glance: Glance?) -> [String] { (glance?.birds ?? []).map { "\($0.id) \($0.name) \($0.online) \($0.warn) \(($0.battery ?? -10) / 10)" } }
        guard gist(now) != gist(before) else { return }
        facedAt = .now
        session.transferCurrentComplicationUserInfo([WristWire.key: WristWire.pack(now)])
    }

    // MARK: While the watch app is open

    private func hear(_ ask: WristAsk) {
        heard = .now
        // Written once: views follow this set, and walking sends ten messages a second.
        if !AppModel.shared.awake.contains("watch") { AppModel.shared.awake.insert("watch") }
        AppModel.shared.flock?.start()
        if night == .invalid {
            night = UIApplication.shared.beginBackgroundTask(withName: "watch") { [weak self] in MainActor.assumeIsolated { self?.sleep() } }
        }
        if pump == nil { pump = Task { await run() } }
        if case .drive(let m) = ask { relay.drive(m) }
    }
    private func run() async {
        while !Task.isCancelled {
            try? await Task.sleep(for: .milliseconds(300))
            if working == 0, ContinuousClock.now - heard > Self.silence { break }
            push()
        }
        pump = nil; pushed = nil
        relay.letGo()
        let model = AppModel.shared
        model.awake.remove("watch")
        if UIApplication.shared.applicationState == .background, !model.keepsAwake { model.flock?.stop() }
        sleep()
    }
    private func sleep() {
        guard night != .invalid else { return }
        UIApplication.shared.endBackgroundTask(night)
        night = .invalid
    }
    /// Only what changed, and only to a watch that looks.
    private func push() {
        guard session.activationState == .activated, session.isReachable, ContinuousClock.now - heard < .seconds(6) else { return }
        let now = relay.state
        guard now != pushed else { return }
        pushed = now
        session.sendMessageData(WristWire.pack(WristAnswer.state(now)), replyHandler: nil) { _ in Task { @MainActor in self.pushed = nil } }
    }
    private func answer(_ ask: WristAsk, _ reply: Reply) {
        hear(ask)
        working += 1
        Task {
            let answer = await relay.answer(ask)
            working -= 1; heard = .now
            if case .state(let now) = answer { pushed = now }
            reply.send(WristWire.pack(answer))
        }
    }
    private struct Reply: @unchecked Sendable { let send: (Data) -> Void }
}

extension WatchLink: WCSessionDelegate {
    // The system calls these on its own queue. The main queue keeps their order, which walking needs.
    nonisolated func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: Error?) {
        DispatchQueue.main.async { MainActor.assumeIsolated { self.given = WristWire.open(WristPairing.self, self.session.applicationContext[WristWire.key] as? Data); self.share() } }
    }
    nonisolated func sessionDidBecomeInactive(_ session: WCSession) {}
    /// Another watch was put on.
    nonisolated func sessionDidDeactivate(_ session: WCSession) { session.activate() }
    nonisolated func sessionWatchStateDidChange(_ session: WCSession) {
        DispatchQueue.main.async { MainActor.assumeIsolated { self.given = nil; self.share() } }
    }
    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        DispatchQueue.main.async { MainActor.assumeIsolated { if !self.session.isReachable { self.relay.letGo() } } }
    }
    nonisolated func session(_ session: WCSession, didReceiveMessageData data: Data) {
        guard let ask = WristWire.open(WristAsk.self, data) else { return }
        DispatchQueue.main.async { MainActor.assumeIsolated { self.hear(ask) } }
    }
    nonisolated func session(_ session: WCSession, didReceiveMessageData data: Data, replyHandler: @escaping (Data) -> Void) {
        let reply = Reply(send: replyHandler)
        guard let ask = WristWire.open(WristAsk.self, data) else { return replyHandler(WristWire.pack(WristAnswer.failed("Update Quack on your iPhone."))) }
        DispatchQueue.main.async { MainActor.assumeIsolated { self.answer(ask, reply) } }
    }
}
