import Foundation

/// The phone's side: does what the watch asks through the app's own live link, so both show and move the same duck.
/// It knows nothing about WatchConnectivity; the app passes messages in and answers out.
@MainActor
public final class WristRelay {
    /// What the app lends to the watch.
    public struct Phone {
        public var flock: @MainActor () -> Flock?
        public var drive: @MainActor () -> Drive?
        public var settings: @MainActor () -> Settings?
        /// Shows one duck in the app too.
        public var choose: @MainActor (String) -> Void
        public init(flock: @escaping @MainActor () -> Flock?, drive: @escaping @MainActor () -> Drive?,
                    settings: @escaping @MainActor () -> Settings?, choose: @escaping @MainActor (String) -> Void) {
            self.flock = flock; self.drive = drive; self.settings = settings; self.choose = choose
        }
    }
    static let source = "watch"
    let phone: Phone
    /// Called when the watch should hear at once that a walk ended by itself.
    public var onTrouble: (() -> Void)?
    private var gate = WristGate()
    private var patience: Task<Void, Never>?
    private var trouble: String?
    /// The press being followed, and whether it ended before the finger lifted.
    private var hold: Int?
    private var over = false
    /// The head's last wanted place. Its measured place sags a little, and following that would let it sink.
    private var gaze: (duck: String, look: DriveLook, at: ContinuousClock.Instant)?

    public init(_ phone: Phone) { self.phone = phone }

    // MARK: State

    public var state: WristState {
        guard let flock = phone.flock() else { return WristState() }
        let link: WristState.Link = switch flock.connection {
        case .open: flock.about.isEmpty ? .connecting : .open
        case .signedOut: .signedOut
        default: .connecting
        }
        let last = Vault.defaults.string(forKey: "lastDuck")
        return WristState(link: link, peer: flock.peer, chosen: flock.focus?.id ?? flock.about.first { $0.id == last }?.id ?? flock.about.first?.id,
                          ducks: link == .open ? flock.ducks.map { WristDuck($0) } : [], walking: hold != nil && !over && phone.drive()?.active == true, trouble: trouble, board: flock.api.dashboard.id)
    }

    /// The key and what Siri and the watch face need without asking.
    public var pairing: WristPairing {
        let catalog = Catalog.saved()
        let api = phone.flock()?.api
        return WristPairing(dashboard: api?.dashboard, chosen: state.chosen, glance: Glance.saved(), catalog: catalog.ducks.isEmpty ? nil : catalog.light,
                            grants: api.map { $0.consent.grants(at: $0.dashboard) })
    }

    // MARK: Walking

    /// Walks while these keep coming. Lets go by itself when they stop.
    public func drive(_ m: WristDrive, now: Double = Date.now.timeIntervalSince1970) {
        guard gate.admits(m, now: now) else { return }
        guard !m.input.isZero else { return letGo() }
        guard let flock = phone.flock(), let drive = phone.drive() else { trouble = "Open Quack on your iPhone."; onTrouble?(); return }
        if m.hold != hold {
            letGo()
            if flock.targets.map(\.id) != [m.duck] { phone.choose(m.duck) }
            hold = m.hold; over = false; trouble = nil
            // Stop, another duck or a broken link also ends a walk whose messages are late at that moment.
            flock.onHalt[Self.source] = { [weak self] in self?.fail("Lift your finger and try again.") }
        }
        guard !over else { return }
        // `Drive` ended it since the last message.
        if patience != nil, !drive.active { return fail(drive.trouble ?? "Lift your finger and try again.") }
        drive.set(m.input, from: Self.source)
        patience?.cancel()
        patience = Task { [weak self] in
            try? await Task.sleep(for: .seconds(WristDrive.patience))
            guard !Task.isCancelled, let self else { return }
            self.patience = nil
            // The same press may go on: the messages were only held up.
            self.phone.drive()?.set(.zero, from: Self.source)
        }
    }
    /// The watch let go, left or went out of reach.
    public func letGo() {
        patience?.cancel(); patience = nil
        guard hold != nil else { return }
        hold = nil
        phone.drive()?.set(.zero, from: Self.source)
    }
    private func fail(_ why: String) {
        guard hold != nil, !over else { return }
        over = true; trouble = why
        patience?.cancel(); patience = nil
        phone.drive()?.set(.zero, from: Self.source)
        onTrouble?()
    }

    // MARK: Questions

    public func answer(_ ask: WristAsk) async -> WristAnswer {
        do { return try await reply(ask) }
        catch QuackError.askFirst(let sharing) { return .failed(sharing.refusal(open: "Quack on your iPhone")) }
        catch { return .failed(error.localizedDescription) }
    }
    private func reply(_ ask: WristAsk) async throws -> WristAnswer {
        switch ask {
        case .state: return .state(state)
        case .pairing: return .pairing(pairing)
        case .askFirst(let kind): phone.flock()?.api.consent.want(kind); return .pairing(pairing)
        case .drive(let m): drive(m); return .state(state)
        case .stop:
            letGo()
            if let flock = phone.flock() { return .done(await flock.halt()) }
            return .done(try await Remote.stop())
        case .choose(let id):
            letGo()
            phone.choose(id)
            return .state(state)
        case .actions(let id):
            let duck = try find(id, in: try await connected())
            let settings = phone.settings()
            return .actions(WristAction.all(for: duck, settings), for: id, reach: settings?.reach ?? .usual)
        case .enable(let id, let keep):
            let flock = try await connected(), duck = try find(id, in: flock)
            if let keep, duck.canEnable { return .done(try await flock.enable(keep: keep, ids: [id])) }
            try await Remote.takeControls(of: id, on: flock)
            return .done("Controls enabled")
        case .look(let id, let yaw, let pitch): return .done(try await look(id, yaw: yaw, pitch: pitch))
        case .aim(let id, let x, let y, let aspect):
            gaze = nil
            return .done(try await send(id, "aim", ["x": .number(x), "y": .number(y), "aspect": .number(aspect)]))
        case .act(let id, let action, let params): return .done(try await send(id, action, params))
        case .perform(let id, let steps, let sure):
            _ = try await connected()
            do {
                let errand = try await Remote.run(steps, duck: id, sure: sure == true)
                return .errand(duck: errand.duck, text: errand.text, finished: errand.finished)
            } catch let question as Steps.Question { return .question(title: question.title, text: question.text) }
        case .tell(let text, let id):
            _ = try await connected()
            return .done(try await Remote.ask(text, duck: id, moving: true))
        case .demo(let method, let path, let query, let body):
            let api = try await connected().api
            guard api.dashboard.isDemo else { throw QuackError.refused("This is not the demo flock.") }
            let request = api.request(path, query: query, method: method, body: body, timeout: 90)
            guard path.hasSuffix("/stream") else {
                let (data, answer) = try await api.transport.data(for: request)
                return .demo(status: answer.statusCode, body: data)
            }
            var lines: [String] = []
            for try await line in api.transport.lines(for: request) { lines.append(line) }
            return .demo(status: 200, body: Data(lines.joined(separator: "\n").utf8))
        }
    }
    /// The app's link. In the background it may need a moment to open again.
    private func connected(within seconds: Double = 6) async throws -> Flock {
        guard let flock = phone.flock() else { throw QuackError.refused("Open Quack on your iPhone and pair it first.") }
        flock.start()
        let limit = ContinuousClock.now + .seconds(seconds)
        while flock.connection != .open || flock.about.isEmpty {
            if flock.connection == .signedOut { throw QuackError.signedOut }
            if ContinuousClock.now > limit { throw QuackError.unreachable }
            try await Task.sleep(for: .milliseconds(50))
        }
        return flock
    }
    private func find(_ id: String, in flock: Flock) throws -> Duck {
        guard let duck = flock.duck(id) else { throw QuackError.refused("That duck is gone.") }
        return duck
    }
    private func send(_ id: String, _ action: String, _ params: [String: JSON]) async throws -> String {
        let flock = try await connected(), duck = WristDuck(try find(id, in: flock))
        let ending = action == "play" && params["on"] == false
        // The dashboard's words for what is in the way, not a general refusal.
        if !ending, !duck.ready { throw QuackError.refused(duck.why.isEmpty ? "\(duck.name) is busy." : duck.why) }
        return try await flock.send(action, params, to: { _ in true }, ids: [id])
    }
    private func look(_ id: String, yaw: Double?, pitch: Double?) async throws -> String {
        let duck = try find(id, in: try await connected()), reach = phone.settings()?.reach ?? .usual
        var look = DriveLook(duck.live.head, within: reach)
        if let gaze, gaze.duck == id, ContinuousClock.now - gaze.at < .seconds(3) { look = gaze.look }
        func within(_ v: Double, _ axis: String) -> Double { let r = reach.head(axis); return min(max(v, r.lowerBound), r.upperBound) }
        if let yaw { look.yaw = within(yaw, "yaw") }
        if let pitch { look.pitch = within(pitch, "pitch") }
        gaze = (id, look, .now)
        return try await send(id, "head", look.params())
    }
}
