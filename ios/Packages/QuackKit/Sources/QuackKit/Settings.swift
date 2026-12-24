import Foundation

/// How far a duck's head and body go. Degrees, and millimetres for height. `speed` is metres a second.
public struct Reach: Codable, Hashable, Sendable {
    public var head, body: [String: [Double]]
    public var speed: Double
    public func head(_ axis: String) -> ClosedRange<Double> { Self.range(head[axis]) }
    public func body(_ axis: String) -> ClosedRange<Double> { Self.range(body[axis]) }
    static func range(_ v: [Double]?) -> ClosedRange<Double> { v.flatMap { $0.count == 2 && $0[0] < $0[1] ? $0[0]...$0[1] : nil } ?? -1...1 }
    public static let usual = Reach(
        head: ["neck": [-90, 60], "pitch": [-90, 90], "yaw": [-170, 170], "roll": [-25, 25]],
        body: ["height": [-25, 10], "roll": [-15, 15], "pitch": [-15, 15]], speed: 0.4)
}
public struct Generation: Codable, Hashable, Sendable {
    public var levels: [String]
    public var output: Int?
    public var canSetVerbosity, fastSupported: Bool
    public var tier, effort, verbosity: String
    enum CodingKeys: String, CodingKey {
        case levels, output, tier, effort, verbosity
        case canSetVerbosity = "can_set_verbosity", fastSupported = "fast_supported"
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        levels = c.get(.levels, []); output = c.get(.output); canSetVerbosity = c.get(.canSetVerbosity, false)
        fastSupported = c.get(.fastSupported, false); tier = c.get(.tier, ""); effort = c.get(.effort, ""); verbosity = c.get(.verbosity, "")
    }
}
public struct Provider: Codable, Hashable, Sendable, Identifiable {
    public var id, label, model, key: String
    public var hasKey: Bool
    public var url, region: String?
    public var generation: Generation
    enum CodingKeys: String, CodingKey { case id, label, model, key, url, region, generation; case hasKey = "has_key" }
}
/// The answer of `GET /api/config`.
public struct Settings: Codable, Hashable, Sendable {
    public struct Agent: Codable, Hashable, Sendable {
        public var provider: String
        public var locked: Bool
        public var options: [Provider]
        public var current: Provider? { options.first { $0.id == provider } }
    }
    public struct Guest: Codable, Hashable, Sendable {
        public var features: [String]
        public init(from decoder: Decoder) throws { features = try decoder.container(keyedBy: CodingKeys.self).get(.features, []) }
    }
    public var name, id, origin: String
    public var sounds, lights: [String]
    public var preview: Bool
    /// Expressions that also sit the duck down.
    public var withPosture: [String]
    public var reach: Reach
    public var agent: Agent?
    public var personality: String
    public var agentGestures, agentMoves, agentCamera: Bool
    /// Whether the agent answers an NFC tag that is held to a duck. Nil on a dashboard that does not know this yet.
    public var agentTags: Bool?
    public var answersTags: Bool { get { agentTags ?? false } set { agentTags = newValue } }
    /// Nil for the owner, who may use everything.
    public var guest: Guest?
    public func can(_ feature: String) -> Bool { guest?.features.contains(feature) ?? true }
    enum CodingKeys: String, CodingKey {
        case name, id, origin, sounds, lights, preview, reach, agent, personality, guest
        case withPosture = "with_posture", agentGestures = "agent_gestures", agentMoves = "agent_moves", agentCamera = "agent_camera", agentTags = "agent_tags"
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        name = c.get(.name, "Quack"); id = c.get(.id, ""); origin = c.get(.origin, "")
        sounds = c.get(.sounds, []); lights = c.get(.lights, []); preview = c.get(.preview, false)
        withPosture = c.get(.withPosture, []); reach = c.get(.reach, .usual); agent = c.get(.agent)
        personality = c.get(.personality, ""); agentGestures = c.get(.agentGestures, false)
        agentMoves = c.get(.agentMoves, false); agentCamera = c.get(.agentCamera, false); agentTags = c.get(.agentTags); guest = c.get(.guest)
    }
}
/// `PUT /api/config`. Leave `agent` out to keep the model.
public struct Preferences: Encodable, Sendable {
    public var personality: String
    public var agent_gestures, agent_moves: Bool
    public var agent_camera, agent_tags: Bool?
    public var agent: ModelChoice?
    public init(_ s: Settings, agent: ModelChoice? = nil) {
        personality = s.personality; agent_gestures = s.agentGestures; agent_moves = s.agentMoves
        agent_camera = s.agentCamera; agent_tags = s.agentTags; self.agent = agent
    }
}
/// `POST /api/ducks` and `PUT /api/ducks/{id}`. An empty `setup` keeps the saved one.
public struct DuckForm: Codable, Hashable, Sendable {
    public var name: String
    public var color: Shell
    public var mode: Mode
    public var host, setup: String
    public var allow_motion: Bool
    public init(name: String, color: Shell = .cream, mode: Mode = .sim, host: String = "", setup: String = "", allowMotion: Bool = true) {
        self.name = name; self.color = color; self.mode = mode; self.host = host; self.setup = setup; allow_motion = allowMotion
    }
}
/// The model the agents use. Nil leaves a value as it is; `api_key` is only ever sent, never read back.
public struct ModelChoice: Codable, Hashable, Sendable {
    public var provider, model: String
    public var api_key, url, region, effort, tier, verbosity: String?
    public init(provider: String, model: String = "", apiKey: String? = nil, url: String? = nil, region: String? = nil,
                effort: String? = nil, tier: String? = nil, verbosity: String? = nil) {
        self.provider = provider; self.model = model; api_key = apiKey; self.url = url; self.region = region
        self.effort = effort; self.tier = tier; self.verbosity = verbosity
    }
}
/// A duck as the owner set it up (`GET /api/ducks`).
public struct DuckRecord: Codable, Hashable, Sendable, Identifiable {
    public var id, name: String
    public var color: Shell
    public var mode: Mode
    public var host, robotID: String
    public var hasSetup, allowMotion: Bool
    /// Set up on the dashboard's own computer; it can only be changed there.
    public var locked: Bool
    enum CodingKeys: String, CodingKey {
        case id, name, color, mode, host, locked
        case robotID = "robot_id", hasSetup = "has_setup", allowMotion = "allow_motion"
    }
}
public struct Friend: Codable, Hashable, Sendable, Identifiable {
    public var id: Int
    public var name: String
    public var ducks: [String]
    public var control, supervised: Bool
    public var hours: Double
    public var joined: Bool
    public var expires, seen: Double
    public var online: Bool
}
/// A learned policy on the Hugging Face Hub.
public struct Policy: Codable, Hashable, Sendable, Identifiable {
    public var id, sha, name, label, about, author, url, slot, mode: String
    public var likes: Int
    public var official: Bool
    public var seconds: Double?
    public var seated: Bool
    public var command: [Double]
    public var problem, video: String
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id); sha = c.get(.sha, ""); name = c.get(.name, ""); label = c.get(.label, name.titled)
        about = c.get(.about, ""); author = c.get(.author, ""); url = c.get(.url, ""); slot = c.get(.slot, ""); mode = c.get(.mode, "walk")
        likes = c.get(.likes, 0); official = c.get(.official, false); seconds = c.get(.seconds); seated = c.get(.seated, false)
        command = c.get(.command, []); problem = c.get(.problem, ""); video = c.get(.video, "")
    }
}
/// What happened to one duck of a command.
public struct Outcome: Codable, Hashable, Sendable, Identifiable { public var id, name: String; public var ok: Bool; public var text: String }

/// One recorded action of a duck, for training data.
public struct Run: Codable, Hashable, Sendable, Identifiable {
    public var id, duck, mode, source, task, model, reply, status, outcome, note, title, prompt: String
    public var ts, seconds: Double
    public var frames, images: Int
    public var date: Date { Date(timeIntervalSince1970: ts) }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id); duck = c.get(.duck, ""); mode = c.get(.mode, ""); source = c.get(.source, "")
        task = c.get(.task, ""); model = c.get(.model, ""); reply = c.get(.reply, ""); status = c.get(.status, "")
        outcome = c.get(.outcome, "unrated"); note = c.get(.note, ""); title = c.get(.title, task); prompt = c.get(.prompt, "")
        ts = c.get(.ts, 0); seconds = c.get(.seconds, 0); frames = c.get(.frames, 0); images = c.get(.images, 0)
    }
}
public struct Runs: Codable, Hashable, Sendable {
    public var count: Int
    public var runs: [Run]
    public var bytes, free: Double
    public var ducks: [String]
    public var enabled, camera, audio, text, canSync: Bool
    public var error: String
    public var active: [String]
    enum CodingKeys: String, CodingKey { case count, runs, bytes, free, ducks, enabled, camera, audio, text, error, active; case canSync = "can_sync" }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        count = c.get(.count, 0); runs = c.get(.runs, []); bytes = c.get(.bytes, 0); free = c.get(.free, 0); ducks = c.get(.ducks, [])
        enabled = c.get(.enabled, false); camera = c.get(.camera, false); audio = c.get(.audio, false); text = c.get(.text, false)
        canSync = c.get(.canSync, false); error = c.get(.error, ""); active = c.get(.active, [])
    }
}
