import QuackKit
import WatchConnectivity
import WidgetKit

/// The way to the iPhone. A message wakes Quack there even when it is closed; the phone holds the live link that
/// watchOS does not allow here.
@MainActor
final class PhoneLink: NSObject, WristPipe {
    static let shared = PhoneLink()
    let model: WristModel
    private let session = WCSession.default
    private var reloaded = Date.distantPast
    private var stale = false

    private override init() {
        #if DEBUG
        model = WatchStage.shared?.model ?? WristModel()
        #else
        model = WristModel()
        #endif
        super.init()
        model.onGlance = { [weak self] _ in self?.stale = true; self?.showOnFace() }
        #if DEBUG
        WatchStage.obey(model)
        if let stage = WatchStage.shared { Remote.phone = stage; return }
        #endif
        model.pipe = self
        Remote.phone = self
        model.onCatalog = { WatchShortcuts.updateAppShortcutParameters() }
        session.delegate = self
        session.activate()
        // On a fresh install activation can stall, so it is asked for again.
        Task {
            for wait in [3.0, 5.0] {
                try? await Task.sleep(for: .seconds(wait))
                if session.activationState != .activated { session.activate() }
            }
        }
    }

    /// The watch face may only be drawn again now and then, so quick changes wait until the app closes.
    func showOnFace(now: Bool = false) {
        guard stale, now || Date.now.timeIntervalSince(reloaded) > 30 else { return }
        stale = false; reloaded = .now
        WidgetCenter.shared.reloadAllTimelines()
    }
    /// Takes what the phone sent while this app was closed.
    func collect() async {
        for _ in 0..<50 where session.activationState != .activated || session.hasContentPending { try? await Task.sleep(for: .milliseconds(100)) }
        showOnFace(now: true)
    }

    // MARK: WristPipe

    var reachable: Bool { session.activationState == .activated && session.isReachable }

    func ask(_ ask: WristAsk, within seconds: Double) async throws -> WristAnswer {
        // Siri may have started this app a moment ago.
        for _ in 0..<20 where !reachable { try await Task.sleep(for: .milliseconds(100)) }
        guard reachable else { throw QuackError.refused("Your iPhone is out of reach.") }
        // When the phone drops out, the system can take minutes to report it. Nobody waits that long.
        let (answers, box) = AsyncThrowingStream<WristAnswer, Error>.makeStream()
        session.sendMessageData(WristWire.pack(ask)) { data in
            if let answer = WristWire.open(WristAnswer.self, data) { box.yield(answer) } else { box.finish(throwing: QuackError.unreachable) }
        } errorHandler: { _ in box.finish(throwing: QuackError.refused("Your iPhone did not answer.")) }
        let clock = Task {
            try await Task.sleep(for: .seconds(seconds))
            box.finish(throwing: QuackError.refused("Your iPhone did not answer."))
        }
        defer { clock.cancel() }
        for try await answer in answers { return answer }
        throw CancellationError()
    }
    func tell(_ ask: WristAsk, failed: @escaping @MainActor () -> Void) {
        guard reachable else { return failed() }
        session.sendMessageData(WristWire.pack(ask), replyHandler: nil) { _ in Task { @MainActor in failed() } }
    }

    private func heard(_ context: [String: Any]) {
        if let news = WristWire.open(WristPairing.self, context[WristWire.key] as? Data) { model.paired(news) }
    }
}

extension PhoneLink: WCSessionDelegate {
    // The system calls these on its own queue. The main queue keeps their order.
    nonisolated func session(_ session: WCSession, activationDidCompleteWith state: WCSessionActivationState, error: Error?) {
        DispatchQueue.main.async { MainActor.assumeIsolated { self.heard(self.session.receivedApplicationContext); self.model.reachabilityChanged() } }
    }
    nonisolated func sessionReachabilityDidChange(_ session: WCSession) {
        DispatchQueue.main.async { MainActor.assumeIsolated { self.model.reachabilityChanged() } }
    }
    nonisolated func session(_ session: WCSession, didReceiveApplicationContext context: [String: Any]) {
        let data = context[WristWire.key] as? Data
        DispatchQueue.main.async { MainActor.assumeIsolated { if let data { self.heard([WristWire.key: data]) } } }
    }
    nonisolated func session(_ session: WCSession, didReceiveMessageData data: Data) {
        guard let news = WristWire.open(WristAnswer.self, data) else { return }
        DispatchQueue.main.async { MainActor.assumeIsolated { self.model.heard(news) } }
    }
    /// The watch face alone: how the ducks are, without the key.
    nonisolated func session(_ session: WCSession, didReceiveUserInfo info: [String: Any]) {
        guard let glance = WristWire.open(Glance.self, info[WristWire.key] as? Data) else { return }
        DispatchQueue.main.async { MainActor.assumeIsolated { self.model.seen(glance); self.showOnFace(now: true) } }
    }
}
