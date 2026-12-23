import Foundation
import Observation

/// Everything the watch app shows and does. It prefers the phone's live link and falls back to plain HTTPS.
@MainActor @Observable
public final class WristModel {
    public enum Route: Sendable, Equatable {
        /// No dashboard yet: open Quack on the iPhone.
        case unpaired
        case connecting
        /// Everything works.
        case phone
        /// Stop, state, camera and questions work. Walking and actions need the phone.
        case alone
        case offline
        case signedOut
    }
    public struct Notice: Equatable, Identifiable, Sendable { public let id = UUID(); public var text: String; public var bad = false }
    public struct Exchange: Identifiable, Sendable {
        public let id = UUID()
        public var question: String
        public var parts: [Part] = []
        public var trouble: String?
        public var done = false
        public var text: String {
            parts.compactMap { if case .text(let t) = $0 { return t }; return nil }.joined(separator: "\n").trimmingCharacters(in: .whitespacesAndNewlines)
        }
        /// The tool that runs now.
        public var working: String? {
            guard !done, case .tool(let tool)? = parts.last, tool.ok == nil else { return nil }
            return tool.name.titled
        }
        public init(question: String, parts: [Part] = [], trouble: String? = nil, done: Bool = false) {
            self.question = question; self.parts = parts; self.trouble = trouble; self.done = done
        }
    }
    /// Where the watch keeps the key and small things.
    public struct Store {
        public var load: () -> Dashboard?
        public var save: (Dashboard?) -> Void
        public var defaults: UserDefaults
        public init(load: @escaping () -> Dashboard? = Vault.load, save: @escaping (Dashboard?) -> Void = { Vault.save($0) }, defaults: UserDefaults = Vault.defaults) {
            self.load = load; self.save = save; self.defaults = defaults
        }
    }

    public private(set) var route = Route.unpaired
    /// The phone can be woken, though its own link may still be opening.
    public private(set) var near = false
    public private(set) var ducks: [WristDuck] = []
    public private(set) var chosen: String?
    public private(set) var actions: [WristAction] = []
    public private(set) var reach = Reach.usual
    /// Ids of the actions used last, newest first.
    public private(set) var recent: [String]
    public private(set) var agents: AgentsInfo?
    public private(set) var talk: [Exchange] = []
    public private(set) var notice: Notice?
    /// The action, or "stop", that is under way.
    public private(set) var busy: Set<String> = []
    public let hold = WristHold()
    /// The dashboard's own name.
    public var dashboardName: String { dashboard?.dashboard ?? "Quack" }
    public var duck: WristDuck? { ducks.first { $0.id == chosen } ?? ducks.first }
    public var asking: Bool { talk.last.map { !$0.done } ?? false }

    @ObservationIgnored public weak var pipe: (any WristPipe)?
    /// Called when the watch face should show something new.
    @ObservationIgnored public var onGlance: ((Glance) -> Void)?
    /// Called when Siri has new names to listen for.
    @ObservationIgnored public var onCatalog: (() -> Void)?
    @ObservationIgnored let store: Store
    @ObservationIgnored private var dashboard: Dashboard?
    @ObservationIgnored private var api: API?
    @ObservationIgnored private var transport: (any Transport)?
    @ObservationIgnored private var peer = ""
    /// The phone's ducks live on another dashboard than the key here is for.
    @ObservationIgnored private var astray = false
    @ObservationIgnored private var link = WristState.Link.off
    @ObservationIgnored private var heard = ContinuousClock.now - .seconds(60)
    @ObservationIgnored private var runner: Task<Void, Never>?
    @ObservationIgnored private var answer: Task<Void, Never>?
    @ObservationIgnored private var listed: String?
    @ObservationIgnored private var wanted: Double?
    @ObservationIgnored private var looking = false
    @ObservationIgnored private var stops = 0
    @ObservationIgnored private var shown: Glance?

    public init(store: Store = Store(), transport: (any Transport)? = nil) {
        self.store = store; self.transport = transport
        recent = store.defaults.stringArray(forKey: "wristRecent") ?? []
        chosen = store.defaults.string(forKey: "lastDuck")
        hold.duck = { [weak self] in self?.canWalk == true ? self?.duck?.id : nil }
        hold.send = { [weak self] m in
            guard let self else { return }
            guard let pipe = self.pipe, pipe.reachable else { self.lost(); return }
            pipe.tell(.drive(m)) { [weak self] in self?.lost() }
        }
        if let saved = store.load() { use(saved) }
        if let old = Glance.saved(), dashboard != nil { shown = old }
    }
    private func use(_ new: Dashboard?) {
        dashboard = new
        let demo = new?.isDemo == true ? WristDemo { [weak self] in self?.pipe } : nil
        api = new.map { API($0, transport: transport ?? demo, consent: Consent(store.defaults)) }
        route = new == nil ? .unpaired : .connecting
        ducks = []; actions = []; agents = nil; listed = nil; peer = ""; link = .off
    }

    // MARK: The key

    /// The phone's word on which dashboard this is. None means: forget it here too.
    public func paired(_ news: WristPairing) {
        // The system hands over the last context again at every start, and an answer may have been newer.
        let date = news.date.timeIntervalSince1970
        guard date >= store.defaults.double(forKey: "wristPaired") else { return }
        store.defaults.set(date, forKey: "wristPaired")
        Consent(store.defaults).set(news.grants ?? [:], at: news.dashboard)
        if news.dashboard != dashboard {
            hold.letGo(); answer?.cancel(); talk = []
            store.save(news.dashboard)
            use(news.dashboard)
            shown = nil
            guard news.dashboard != nil else {
                Glance.clear(); Catalog.clear(); store.defaults.removeObject(forKey: "lastDuck"); store.defaults.removeObject(forKey: "wristRecent")
                chosen = nil; recent = []
                onGlance?(Glance(dashboard: "", birds: []))
                return
            }
        }
        if let catalog = news.catalog, catalog != Catalog.saved() { catalog.save(); onCatalog?() }
        if chosen == nil, let first = news.chosen { remember(first) }
        if let glance = news.glance, glance.date > shown?.date ?? .distantPast, dashboard != nil { show(glance) }
    }
    /// How the ducks are, sent by the phone for the watch face alone.
    public func seen(_ glance: Glance) {
        if dashboard != nil, glance.date > shown?.date ?? .distantPast { show(glance) }
    }

    // MARK: How the ducks are

    /// Runs while the app is on the screen.
    public func open() {
        guard runner == nil else { return }
        runner = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                await self.refresh()
                try? await Task.sleep(for: .seconds(self.route == .phone ? 1.5 : self.route == .alone ? 5 : 2))
            }
        }
        Task { await loadAgents() }
    }
    public func close() {
        hold.letGo()
        runner?.cancel(); runner = nil
    }
    public func reachabilityChanged() {
        near = pipe?.reachable == true
        if !near { lost() }
        guard runner != nil else { return }
        Task { await refresh() }
    }
    private func lost() { hold.letGo("Your iPhone is out of reach.") }

    public func refresh() async {
        if near != (pipe?.reachable == true) { near.toggle() }
        if dashboard == nil || astray { await askForKey() }
        guard dashboard != nil else { return }
        for _ in 0..<2 {
            guard let pipe, pipe.reachable, let news = try? await pipe.ask(.state, within: 4) else { break }
            heard(news)
            guard astray else { break }
            await askForKey()
        }
        if ContinuousClock.now - heard < .seconds(5), link == .open || link == .signedOut { return }
        await refreshAlone()
    }
    /// The phone hands its key over by itself, but the system may be late with it or lose it.
    private func askForKey() async {
        guard let pipe, pipe.reachable, case .pairing(let news)? = try? await pipe.ask(.pairing, within: 6) else { return }
        astray = false
        paired(news)
    }
    /// What the phone says, asked or by itself.
    public func heard(_ news: WristAnswer) {
        switch news {
        case .pairing(let pairing): paired(pairing)
        case .state(let s):
            guard let dashboard else { return }
            // Showing them would hide that Stop, sent from here, goes to another dashboard.
            if let board = s.board, board != dashboard.id { astray = true; hold.letGo(); return }
            link = s.link; peer = s.peer; heard = .now
            guard s.link == .open else {
                if s.link == .signedOut { route = .signedOut; ducks = [] }
                hold.letGo("The dashboard cannot be reached.")
                return
            }
            route = .phone
            take(s.ducks)
            if let id = s.chosen, id != chosen, !busy.contains("choose") { remember(id) }
            if let why = s.trouble, !s.walking { hold.letGo(why) }
            if listed != duck?.id { Task { await loadActions() } }
        case .actions(let all, let id, let reach):
            listed = id; self.reach = reach
            if actions != all { actions = all }
        case .done, .errand, .question, .failed, .demo: break
        }
    }
    private func refreshAlone() async {
        guard let api else { return }
        do {
            let records = try await api.duckRecords()
            var found: [WristDuck] = []
            for record in records {
                do { found.append(WristDuck(try await api.state(record.id))) } catch QuackError.signedOut { throw QuackError.signedOut } catch { continue }
            }
            // The phone may have answered in the meantime, and it knows more.
            guard self.api?.dashboard == api.dashboard, !(link == .open && ContinuousClock.now - heard < .seconds(5)) else { return }
            route = .alone; peer = ""
            take(found)
        } catch is CancellationError {
        } catch QuackError.signedOut { route = .signedOut; ducks = []
        } catch { route = .offline }
    }
    private func take(_ now: [WristDuck]) {
        let known = agents
        let all = now.map { duck in
            var duck = duck
            if let on = known?.thinkers[duck.id]?.on { duck.bird.thinker = on }
            if let call = known?.voice.devices.first(where: { $0.slug == duck.id })?.active { duck.bird.call = call }
            return duck
        }
        if ducks != all { ducks = all }
        guard !all.isEmpty else { return }
        show(Glance(dashboard: dashboardName, birds: all.map(\.bird)))
    }
    private func show(_ glance: Glance) {
        // The watch face needs no write for every step the duck takes, only a fresh time now and then.
        if let shown, shown.birds == glance.birds, glance.date.timeIntervalSince(shown.date) < 300 { return }
        let news = shown?.birds != glance.birds
        shown = glance
        glance.save()
        if news { onGlance?(glance) }
    }
    private func remember(_ id: String) {
        chosen = id
        store.defaults.set(id, forKey: "lastDuck")
    }

    // MARK: What works now

    /// Why walking and actions are not possible, or nil. Says what helps.
    public var obstacle: String? {
        switch route {
        case .unpaired: "Open Quack on your iPhone."
        case .connecting: "Connecting…"
        case .alone: near ? "Your iPhone is connecting…" : "To walk and act, keep your iPhone near."
        case .offline: "Dashboard out of reach. Trying again…"
        case .signedOut: "No longer paired. Scan a new code on your iPhone."
        case .phone: duck.map { $0.why.isEmpty ? nil : $0.why } ?? "No ducks yet."
        }
    }
    public var way: WristDuck.Way? { route == .phone ? duck?.way : nil }
    public var canWalk: Bool { route == .phone && duck?.canWalk == true }
    public func can(_ action: WristAction) -> Bool { route == .phone && duck.map(action.fits) == true && busy.isEmpty }

    // MARK: Doing things

    /// Stops every duck: through the phone and alone at the same time, because the first one to arrive counts.
    public func stop() async {
        hold.letGo()
        // Pressed again means sent again, whatever became of the first one.
        stops += 1; busy.insert("stop")
        defer { stops -= 1; if stops == 0 { busy.remove("stop") } }
        let pipe = pipe, api = api
        let said = await withTaskGroup(of: String?.self) { ways in
            if let pipe, pipe.reachable { ways.addTask { try? await pipe.words(.stop, within: 6) } }
            if let api { ways.addTask { try? await api.stop().message } }
            for await answer in ways { if let answer, !answer.hasPrefix("Stop unconfirmed") { ways.cancelAll(); return answer as String? } }
            return nil
        }
        say(said ?? "Stop unconfirmed. Try again, or pick up the duck.", bad: said == nil)
    }
    public func run(_ action: WristAction) async {
        guard let id = duck?.id else { return }
        recent = Array(([action.id] + recent.filter { $0 != action.id }).prefix(12))
        store.defaults.set(recent, forKey: "wristRecent")
        await attempt(action.id) { try await self.ask(.act(duck: id, action: action.action, params: action.params)) }
        await loadActions()
    }
    /// Actions used last, in that order, as far as this duck knows them.
    public var favourites: [WristAction] {
        Array(recent.compactMap { id in actions.first { $0.id == id && $0.params["on"] != false } }.prefix(4))
    }
    public func loadActions() async {
        guard route == .phone, let id = duck?.id, let pipe, let news = try? await pipe.ask(.actions(duck: id), within: 6) else { return }
        heard(news)
    }
    public func choose(_ id: String) async {
        hold.letGo()
        remember(id); actions = []; listed = nil
        guard route == .phone, let pipe else { return }
        busy.insert("choose")
        let news = try? await pipe.ask(.choose(duck: id), within: 6)
        busy.remove("choose")
        if let news { heard(news) }
    }
    public func enable(keep: Bool?) async {
        guard let id = duck?.id else { return }
        await attempt("enable") { try await self.ask(.enable(duck: id, keep: keep)) }
    }
    public func endGame() async {
        guard let id = duck?.id else { return }
        await attempt("game") { try await self.ask(.act(duck: id, action: "play", params: ["on": false])) }
    }
    /// Lets go of controls that stay on when nobody is connected.
    public func release() async {
        guard let id = duck?.id, let api else { return }
        await attempt("release") { try await api.stop([id], release: true).message }
    }
    /// Stands a real duck back up, or starts one. Over HTTPS, in the name of the phone's link.
    public func getUp() async {
        guard let id = duck?.id, let api, !peer.isEmpty else { return }
        let peer = peer
        await attempt("up") { try await api.getUp(id, peer: peer) }
    }
    private func ask(_ ask: WristAsk) async throws -> String {
        guard let pipe, pipe.reachable else { throw QuackError.refused("Your iPhone is out of reach.") }
        return try await pipe.words(ask)
    }
    private func attempt(_ name: String, _ job: @escaping @MainActor () async throws -> String) async {
        guard !busy.contains(name) else { return }
        busy.insert(name); defer { busy.remove(name) }
        do { say(try await job()) } catch is CancellationError {} catch { say(error.localizedDescription, bad: true) }
        await refresh()
    }
    public func say(_ text: String, bad: Bool = false) {
        guard !text.isEmpty else { return }
        let new = Notice(text: text, bad: bad)
        notice = new
        Task { try? await Task.sleep(for: .seconds(bad ? 5 : 2.5)); if notice == new { notice = nil } }
    }

    // MARK: Looking

    /// Turns the head. Only the newest wish travels: older ones would make it lag behind the crown.
    public func look(yaw: Double) {
        wanted = yaw
        guard !looking, let id = duck?.id else { return }
        looking = true
        Task {
            while let yaw = wanted {
                wanted = nil
                do { _ = try await ask(.look(duck: id, yaw: yaw, pitch: nil)) } catch { say(error.localizedDescription, bad: true); wanted = nil }
            }
            looking = false
        }
    }
    /// Looks at a point of the picture, −1…1 from its middle.
    public func aim(x: Double, y: Double, aspect: Double) async {
        guard let id = duck?.id, !looking else { return }
        looking = true; defer { looking = false }
        do { _ = try await ask(.aim(duck: id, x: x, y: y, aspect: aspect)) } catch { say(error.localizedDescription, bad: true) }
    }
    public func lookAhead() async {
        guard let id = duck?.id else { return }
        do { _ = try await ask(.look(duck: id, yaw: 0, pitch: 0)) } catch { say(error.localizedDescription, bad: true) }
    }
    /// The newest camera picture. Works without the phone.
    public func picture() async throws -> Data {
        guard let api, let id = duck?.id else { throw QuackError.unreachable }
        return try await api.snapshot(id)
    }

    // MARK: Talking

    /// Says something to the agent. With the phone's link it may use every tool; alone it answers, looks and stops, but cannot move a duck.
    public func tell(_ text: String) {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, !asking, api != nil else { return }
        talk.append(Exchange(question: text))
        if talk.count > 12 { talk.removeFirst() }
        let id = talk[talk.count - 1].id
        answer = Task { [weak self] in
            do { try await self?.ask(text, for: id) } catch is CancellationError {
                self?.edit(id) { $0.trouble = $0.text.isEmpty ? "Cancelled" : nil }
            } catch { self?.edit(id) { $0.trouble = error.localizedDescription } }
            self?.edit(id) { $0.done = true }
        }
    }
    public func cancelTelling() { answer?.cancel() }
    private func edit(_ id: UUID, _ change: (inout Exchange) -> Void) {
        guard let i = talk.firstIndex(where: { $0.id == id }) else { return }
        change(&talk[i])
    }
    private func ask(_ text: String, for id: UUID) async throws {
        guard let api else { throw QuackError.unreachable }
        do {
            for try await part in api.ask(text, peer: route == .phone ? peer : "") {
                try Task.checkCancellation()
                edit(id) { Part.add(part, to: &$0.parts) }
            }
        } catch let error as QuackError where route == .phone && error.isForPhone {
            // This watch has no way to the dashboard of its own, or an older answer about AI services. The phone has both.
            guard let pipe else { throw error }
            let said = try await pipe.words(.tell(text, duck: duck?.id), within: 90)
            edit(id) { $0.parts = [.text(said)] }
        }
        try Task.checkCancellation()
    }

    // MARK: The Thinker

    public var thinker: ThinkerInfo? { duck.flatMap { agents?.thinkers[$0.id] } }
    /// Why the Thinker cannot be switched on, or nil.
    public var thinkerObstacle: String? {
        guard let agents else { return "Loading" }
        if agents.locked { return "Not on this dashboard" }
        if thinker?.on != true, !agents.model { return "Choose a model provider on the dashboard first" }
        return nil
    }
    public func loadAgents() async {
        guard let api else { return }
        for wait in [0.0, 2, 6] {
            try? await Task.sleep(for: .seconds(wait))
            if let found = try? await api.agents() { agents = found; take(ducks); return }
        }
    }
    public func setThinker(_ on: Bool) async {
        guard let id = duck?.id, let api, var settings = thinker?.settings else { return }
        settings.on = on
        // As the dashboard does: off also ends listening through the duck's own camera and microphone.
        if !on { settings.senses = false }
        await attempt("thinker") {
            do { self.agents = try await api.set(thinker: settings, for: id) } catch QuackError.askFirst(let sharing) {
                // The answer may be newer on the phone.
                guard self.route == .phone, case .pairing(let news)? = try? await self.pipe?.ask(.askFirst(.thinker), within: 6) else { throw QuackError.askFirst(sharing) }
                self.paired(news)
                self.agents = try await api.set(thinker: settings, for: id)
            }
            return on ? "Thinker on" : "Thinker off"
        }
    }
}
