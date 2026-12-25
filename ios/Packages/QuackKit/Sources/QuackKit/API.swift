import Foundation

/// Everything the dashboard answers over HTTP. See docs/API.md.
public struct API: Sendable {
    public let dashboard: Dashboard
    public let transport: any Transport
    /// What may go to an AI service because of this device. See `Sharing`.
    public let consent: Consent

    public init(_ dashboard: Dashboard, transport: (any Transport)? = nil, consent: Consent = .phone) {
        self.dashboard = dashboard; self.consent = consent
        self.transport = transport ?? API.transport(for: dashboard)
    }
    static let network = NetworkTransport()
    /// Stop has connections of its own. The others may all be waiting: iOS opens six at most to one address, and an
    /// answer of the agent or a rehearsal holds one for minutes.
    static let brake = NetworkTransport()
    static func transport(for dashboard: Dashboard) -> any Transport { dashboard.isDemo ? DemoTransport.shared : network }

    public func request(_ path: String, query: [String: String] = [:], method: String = "GET", body: Data? = nil, timeout: TimeInterval = 10) -> URLRequest {
        var parts = URLComponents(url: dashboard.url, resolvingAgainstBaseURL: false)!
        // Without the slash there is no address at all, and some paths come from the dashboard's answers.
        parts.path = path.hasPrefix("/") ? path : "/" + path
        parts.queryItems = query.isEmpty ? nil : query.sorted { $0.key < $1.key }.map { URLQueryItem(name: $0.key, value: $0.value) }
        // URLComponents leaves "+" alone, which a server reads as a space.
        parts.percentEncodedQuery = parts.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
        var r = URLRequest(url: parts.url!, timeoutInterval: timeout)
        r.httpMethod = method
        if let body { r.httpBody = body; r.setValue("application/json", forHTTPHeaderField: "Content-Type") }
        authorize(&r)
        return r
    }
    public func socket(_ path: String, query: [String: String] = [:]) -> any Socket {
        var r = request(path, query: query)
        var parts = URLComponents(url: r.url!, resolvingAgainstBaseURL: false)!
        parts.scheme = parts.scheme == "http" ? "ws" : "wss"
        r.url = parts.url
        let ready = r
        // What goes through these two is sound and pictures for an AI service.
        let kind: SharedKind? = switch path { case "/ws/voice": .voice; case "/ws/thinker": .live; default: nil }
        guard let kind, !dashboard.isDemo else { return transport.socket(for: ready) }
        return AskedSocket(kind, self) { [transport] in transport.socket(for: ready) }
    }
    private func authorize(_ r: inout URLRequest) {
        if dashboard.token.isEmpty {
            // A phone that is about to pair has no key yet; it asks from the dashboard's own origin instead.
            var origin = dashboard.url.absoluteString
            while origin.hasSuffix("/") { origin.removeLast() }
            r.setValue(origin, forHTTPHeaderField: "Origin")
        } else {
            r.setValue("Bearer " + dashboard.token, forHTTPHeaderField: "Authorization")
        }
    }
    static func failure(_ status: Int, _ body: Data) -> QuackError {
        if status == 401 { return .signedOut }
        if let detail = (try? JSONDecoder().decode(JSON.self, from: body))?["detail"].string { return .refused(detail) }
        return .unexpected(status)
    }

    public func data(_ path: String, query: [String: String] = [:], method: String = "GET", body: Data? = nil, timeout: TimeInterval = 10) async throws -> Data {
        let (data, response) = try await transport.data(for: request(path, query: query, method: method, body: body, timeout: timeout))
        guard (200..<300).contains(response.statusCode) else { throw API.failure(response.statusCode, data) }
        return data
    }
    public func get<T: Decodable>(_ path: String, query: [String: String] = [:], timeout: TimeInterval = 10) async throws -> T {
        try JSONDecoder().decode(T.self, from: await data(path, query: query, timeout: timeout))
    }
    @discardableResult
    public func call<T: Decodable>(_ method: String, _ path: String, _ body: (any Encodable & Sendable)? = nil, query: [String: String] = [:], timeout: TimeInterval = 10) async throws -> T {
        try JSONDecoder().decode(T.self, from: await data(path, query: query, method: method, body: body.map { try JSONEncoder().encode($0) }, timeout: timeout))
    }
    /// The address of something the dashboard serves, with this phone's key, for players and image loaders.
    public func file(_ path: String, query: [String: String] = [:]) -> URLRequest { request(path, query: query, timeout: 60) }
}

// MARK: - Pairing

extension API {
    /// Trades a pairing code for this phone's own key. The code works once.
    public static func pair(_ link: PairingLink, transport: (any Transport)? = nil) async throws -> Dashboard {
        struct Answer: Decodable { var token, id, name, dashboard: String; var url: String }
        let api = API(Dashboard(url: link.url, token: ""), transport: transport)
        let a: Answer = try await api.call("POST", "/api/phones/claim", ["code": link.code])
        return Dashboard(url: link.url, token: a.token, id: a.id, name: a.name, dashboard: a.dashboard)
    }
}

// MARK: - Control

extension API {
    public struct Stopped: Decodable, Sendable { public var ok: Bool; public var message: String; public var results: [Outcome] }
    /// Stops ducks at once; an empty list stops them all. `release` also switches their motion off.
    @discardableResult
    public func stop(_ ducks: [String] = [], release: Bool = false) async throws -> Stopped {
        let api = transport is NetworkTransport ? API(dashboard, transport: API.brake, consent: consent) : self
        return try await api.call("POST", "/api/control/stop", ["ducks": .array(ducks.map(JSON.string)), "source": "button", "release": .bool(release)] as JSON, timeout: 6)
    }
    public func state(_ duck: String = "") async throws -> Duck {
        let raw = try await data("/api/state", query: duck.isEmpty ? [:] : ["duck": duck])
        return Duck(about: try JSONDecoder().decode(About.self, from: raw), live: try JSONDecoder().decode(Live.self, from: raw))
    }
    public func snapshot(_ duck: String = "") async throws -> Data { try await data("/api/camera/snapshot", query: duck.isEmpty ? [:] : ["duck": duck]) }
    /// What to look for in this duck's picture. No words mean everything.
    @discardableResult
    public func look(_ duck: String, for words: [String]) async throws -> Found { try await call("PUT", "/api/look/\(duck)", ["words": words]) }
}

// MARK: - Agents and chat

extension API {
    public struct Rows: Decodable, Sendable { public var rows: [Row] }
    /// The answer to a message, piece by piece. `peer` is `Flock.peer`: without it the agent can talk but not move a real duck.
    public func ask(_ message: String, peer: String, picture: Bool = false) -> AsyncThrowingStream<Part, Error> {
        let body = try? JSONEncoder().encode(["message": .string(message), "peer": .string(peer), "picture": .bool(picture)] as JSON)
        return AsyncThrowingStream { out in
            let job = Task {
                do {
                    try await permit(message: message)
                    for try await line in transport.lines(for: request("/api/chat/stream", method: "POST", body: body, timeout: 90)) where !line.isEmpty {
                        let part = try JSONDecoder().decode(Part.self, from: Data(line.utf8))
                        if case .failed(let why) = part { throw QuackError.refused(why) }
                        if case .busy = part { continue }
                        out.yield(part)
                        if case .done = part { return out.finish() }
                    }
                    throw QuackError.refused("The answer broke off. Try again.")
                } catch { out.finish(throwing: error) }
            }
            out.onTermination = { _ in job.cancel() }
        }
    }
    public func history(before: Int = 0, after: Int = 0) async throws -> [Row] {
        (try await get("/api/chat/history", query: ["before": "\(before)", "after": "\(after)"]) as Rows).rows
    }
    public func log(after: Int = 0) async throws -> [Row] { (try await get("/api/log", query: ["after": "\(after)"]) as Rows).rows }
    public func picture(_ key: String) async throws -> Data { try await data("/api/chat/images/\(key)", timeout: 20) }

    public func agents() async throws -> AgentsInfo { try await get("/api/agents") }
    public func set(thinker: ThinkerSettings, for duck: String) async throws -> AgentsInfo {
        // Reads how it is now only when there may be something to ask.
        if try await unasked(thinker: thinker, instead: nil) != nil, let sharing = try await unasked(thinker: thinker, instead: agents().thinkers[duck]?.settings) {
            consent.want(.thinker)
            throw QuackError.askFirst(sharing)
        }
        return try await call("PUT", "/api/agents/thinker/\(duck)", thinker)
    }
    public func thinkNow(_ duck: String) async throws { try await permit(.thinker); let _: JSON = try await call("POST", "/api/agents/thinker/\(duck)/now") }
    public func set(voice provider: String, model: String = "", voice: String = "", apiKey: String? = nil) async throws -> AgentsInfo {
        var body: [String: JSON] = ["provider": .string(provider), "model": .string(model), "voice": .string(voice)]
        if let apiKey { body["api_key"] = .string(apiKey) }
        return try await call("PUT", "/api/agents/voice", JSON.object(body))
    }
    public func set(telegram on: Bool, token: String? = nil) async throws -> AgentsInfo {
        var body: [String: JSON] = ["on": .bool(on)]
        if let token { body["token"] = .string(token) }
        return try await call("PUT", "/api/agents/telegram", JSON.object(body), timeout: 20)
    }
    public func telegramLink() async throws -> JSON { try await call("POST", "/api/agents/telegram/link", timeout: 20) }
    public func remove(telegramPerson id: Int64) async throws -> AgentsInfo { try await call("DELETE", "/api/agents/telegram/people/\(id)") }
    /// A call through the duck's own microphone and speaker.
    public func startDuckCall(_ duck: String, peer: String) async throws -> AgentsInfo { try await permit(.voice); return try await call("POST", "/api/agents/device/\(duck)/start", ["peer": peer], timeout: 20) }
    public func stopDuckCall(_ duck: String) async throws -> AgentsInfo { try await call("POST", "/api/agents/device/\(duck)/stop", timeout: 20) }
    /// Every agent reads the notes with each question.
    public func remember(_ text: String) async throws -> AgentsInfo { try await permit(.messages); return try await call("POST", "/api/notes", ["text": text]) }
    public func forget(note id: Int) async throws -> AgentsInfo { try await call("DELETE", "/api/notes/\(id)") }
}

// MARK: - Settings, ducks and friends

extension API {
    struct Ducks: Decodable { var ducks: [DuckRecord] }
    struct Friends: Decodable { var friends: [Friend] }
    public func settings() async throws -> Settings { try await get("/api/config") }
    public func save(_ preferences: Preferences) async throws -> Settings { try await call("PUT", "/api/config", preferences, timeout: 30) }
    public func models(_ choice: ModelChoice) async throws -> JSON { try await call("POST", "/api/models", choice, timeout: 30) }
    public func modelOptions(_ choice: ModelChoice) async throws -> Generation { try await call("POST", "/api/models/options", choice, timeout: 30) }

    public func duckRecords() async throws -> [DuckRecord] { (try await get("/api/ducks") as Ducks).ducks }
    public func change(_ id: String, _ form: DuckForm) async throws -> [DuckRecord] { (try await call("PUT", "/api/ducks/\(id)", form, timeout: 20) as Ducks).ducks }
    public func remove(duck id: String) async throws -> [DuckRecord] { (try await call("DELETE", "/api/ducks/\(id)", timeout: 20) as Ducks).ducks }

    public func friends() async throws -> [Friend] { (try await get("/api/guests") as Friends).friends }
    /// Returns the link to send to the friend.
    public func invite(name: String, ducks: [String], control: Bool, supervised: Bool, hours: Int) async throws -> URL? {
        let a: JSON = try await call("POST", "/api/guests", ["name": .string(name), "ducks": .array(ducks.map(JSON.string)), "control": .bool(control),
                                                            "supervised": .bool(supervised), "hours": .number(Double(hours))] as JSON)
        return a["url"].string.flatMap(URL.init(string:))
    }
    public func endVisit(_ id: Int) async throws -> [Friend] { (try await call("DELETE", "/api/guests/\(id)") as Friends).friends }
}

// MARK: - Moves, runs and recordings

extension API {
    public struct Page: Decodable, Sendable { public var moves: [Policy]; public var more: Bool }
    public struct Rehearsal: Decodable, Sendable { public var name: String; public var seconds: Double; public var ok: Bool; public var travel, height: Double; public var text: String }
    public struct Learned: Decodable, Sendable { public var results: [Outcome]; public var names: [String: String]; public var message: String }
    public struct Lesson: Codable, Hashable, Sendable {
        public var id, sha: String
        public var seconds: Double?
        public var command: [Double]
        public var ducks: [String]
        /// Teach it even though it fell over in its rehearsal.
        public var anyway: Bool
        public init(_ policy: Policy, ducks: [String] = [], anyway: Bool = false) {
            id = policy.id; sha = policy.sha; seconds = policy.seconds; command = policy.command; self.ducks = ducks; self.anyway = anyway
        }
    }
    public func searchMoves(_ text: String = "", slot: String = "", mode: String = "walk", skip: Int = 0) async throws -> Page {
        try await get("/api/moves", query: ["q": text, "slot": slot, "mode": mode, "skip": "\(skip)"], timeout: 60)
    }
    public func gallery() async throws -> JSON { try await get("/api/moves/gallery", timeout: 60) }
    public func rehearse(_ lesson: Lesson) async throws -> Rehearsal { try await call("POST", "/api/moves/rehearse", lesson, timeout: 150) }
    public func learn(_ lesson: Lesson) async throws -> Learned { try await call("POST", "/api/moves", lesson, timeout: 150) }
    public func forget(move: String, duck: String) async throws -> String { (try await call("DELETE", "/api/moves/\(duck)/\(move)") as JSON)["message"].string ?? "" }

    public func runs(offset: Int = 0, duck: String = "", outcome: String = "") async throws -> Runs { try await get("/api/runs", query: ["offset": "\(offset)", "duck": duck, "outcome": outcome]) }
    public func run(_ id: String) async throws -> JSON { try await get("/api/runs/\(id)", timeout: 30) }
    public func review(_ id: String, task: String, outcome: String, note: String) async throws -> Run { try await call("POST", "/api/runs/\(id)", ["task": task, "outcome": outcome, "note": note]) }
    public func delete(run id: String) async throws { let _: JSON = try await call("DELETE", "/api/runs/\(id)") }
    public func runSettings(enabled: Bool, camera: Bool, audio: Bool, text: Bool) async throws {
        let _: JSON = try await call("POST", "/api/runs/settings", ["enabled": enabled, "camera": camera, "audio": audio, "text": text])
    }
    public func recordings(_ duck: String) async throws -> JSON { try await get("/api/recordings", query: ["duck": duck]) }
    public func record(_ duck: String, on: Bool) async throws -> JSON { try await call("POST", on ? "/api/recordings" : "/api/recordings/stop", query: ["duck": duck], timeout: 30) }
}

// MARK: - Care: the robot's own firmware

extension API {
    public struct Links: Decodable, Sendable {
        public var sim, radio: Bool
        /// "wifi", "bluetooth" or "".
        public var link, why, receiver, host: String
        public var locked: Bool
        public var tags: [String: String]
    }
    public func links(_ duck: String) async throws -> Links { try await get("/api/firmware/\(duck)", timeout: 20) }
    /// Calls the robot's firmware by name and waits for the result, however long it takes.
    public func firmware(_ duck: String, _ call: String, _ params: JSON = [:], peer: String = "") async throws -> JSON {
        try await settle(duck, try await self.call("POST", "/api/firmware/\(duck)", ["call": .string(call), "params": params, "peer": .string(peer)] as JSON, timeout: 40))
    }
    public func getUp(_ duck: String, peer: String) async throws -> String {
        try await settle(duck, try await call("POST", "/api/firmware/\(duck)/get-up", ["peer": peer], timeout: 40))["reason"].string ?? "Getting up"
    }
    public func use(_ policy: Policy, slot: String, duck: String) async throws -> String {
        try await settle(duck, try await call("POST", "/api/firmware/\(duck)/slot", ["slot": slot, "id": policy.id, "sha": policy.sha], timeout: 40))["text"].string ?? ""
    }
    public func report(_ duck: String) async throws -> JSON { try await settle(duck, try await call("POST", "/api/firmware/\(duck)/report", timeout: 40)) }
    private func settle(_ duck: String, _ first: JSON) async throws -> JSON {
        var answer = first
        while let job = answer["job"].string {
            try Task.checkCancellation()
            answer = try await get("/api/firmware/\(duck)/jobs/\(job)", timeout: 40)
        }
        return answer["result"]
    }
}
