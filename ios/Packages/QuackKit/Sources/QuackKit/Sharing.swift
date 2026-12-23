import Foundation

/// What somebody does in this app that can send something to an AI service. The dashboard sends it, not the app, but it
/// is the person's own words, voice or home, so the app says who gets it and asks first.
public enum SharedKind: String, Codable, CaseIterable, Identifiable, Sendable {
    case messages, voice, live, thinker
    public var id: String { rawValue }
}

/// Who gets it: a company, or an address the dashboard's owner typed in.
public struct AIService: Hashable, Sendable, Identifiable {
    public var id, name: String
    /// What it says about the data it gets.
    public var page: URL?
    init(_ id: String, _ name: String, _ page: String = "") { self.id = id; self.name = name; self.page = page.isEmpty ? nil : URL(string: page) }

    static let openAI = AIService("openai", "OpenAI", "https://developers.openai.com/api/docs/guides/your-data")
    static let anthropic = AIService("anthropic", "Anthropic", "https://privacy.claude.com/en/articles/7996866-how-long-do-you-store-my-organization-s-data")
    static let google = AIService("google", "Google", "https://ai.google.dev/gemini-api/terms")
    static let amazon = AIService("amazon", "Amazon Web Services", "https://docs.aws.amazon.com/bedrock/latest/userguide/data-retention.html")

    /// The service behind a chat model. Nil when nothing goes to anybody else: the built-in commands, or a model on a
    /// computer of the owner's own network.
    init?(_ agent: Settings.Agent?) {
        // A dashboard that does not say must not count as one that shares nothing.
        guard let agent, let now = agent.current else { self.init("unknown", "an AI service"); return }
        switch agent.locked ? "local" : now.id {
        case "local": return nil
        case "openai": self = .openAI
        case "anthropic": self = .anthropic
        case "gemini": self = .google
        case "bedrock": self = .amazon
        // Ollama passes its cloud models on to its own servers.
        case "ollama" where now.model.hasSuffix("cloud"): self.init("ollama", "Ollama", "https://ollama.com/privacy")
        default:
            let host = now.url.flatMap(URL.init(string:))?.host?.lowercased() ?? ""
            if Self.isNear(host) { return nil }
            self.init(host.isEmpty ? now.id : "host " + host, host.isEmpty ? now.label : host)
        }
    }
    /// The service of voice calls. Nil when none is set up; then the dashboard starts no call either.
    init?(_ voice: VoiceInfo) {
        guard voice.ready else { return nil }
        switch voice.provider {
        case "": return nil
        case "openai": self = .openAI
        case "gemini": self = .google
        case "nova": self = .amazon
        case let other: self.init(other, voice.options.first { $0.id == other }?.label ?? other)
        }
    }
    static func isNear(_ host: String) -> Bool {
        if PairingLink.isLocal(host) || ["::1", "[::1]"].contains(host) { return true }
        return !host.isEmpty && !host.contains(".") && !host.contains(":") || [".lan", ".internal", ".home.arpa"].contains { host.hasSuffix($0) }
    }
}

/// One question for the person: what goes where. Not asked again until somebody else would get something.
public struct Sharing: Hashable, Sendable, Identifiable {
    public var kind: SharedKind
    /// Gets what the person does. Nil when only films go out, because the model runs at home.
    public var service: AIService?
    /// Gets the pictures from the duck's camera during a call, when that is not the same one.
    public var looks: AIService?
    /// Gets the films an agent takes with a duck's camera, when that is not the same one.
    public var films: AIService?
    public var id: SharedKind { kind }
    public var services: [AIService] { [service, looks, films].compactMap(\.self).reduce(into: []) { if !$0.contains($1) { $0.append($1) } } }
    public var names: String { services.map(\.name).formatted(.list(type: .and).locale(Locale(identifier: "en_US"))) }

    /// Nil when nothing leaves the dashboard.
    static func made(_ kind: SharedKind, _ settings: Settings, _ voice: VoiceInfo?) -> Sharing? {
        if kind == .live { return Sharing(kind: kind, service: .openAI) }
        let chat = AIService(settings.agent), agent = settings.agent
        // Films are always watched by OpenAI's model, when the dashboard has a key for it.
        let films = agent?.locked != true && agent?.provider != "local" && agent?.options.contains { $0.id == "openai" && $0.hasKey } == true ? AIService.openAI : nil
        let main = kind == .voice ? voice.flatMap(AIService.init(_:)) : chat
        if kind == .voice, main == nil { return nil }
        let all = Sharing(kind: kind, service: main, looks: kind == .voice && chat != main ? chat : nil, films: films == main ? nil : films)
        return all.services.isEmpty ? nil : all
    }

    // MARK: Words

    public var title: String {
        guard let to = service?.name else { return "Send films from the duck's camera to \(names)?" }
        return switch kind {
        case .messages: "Send your messages to \(to)?"
        case .voice: "Send your voice to \(to)?"
        case .live: "Send your camera and voice to \(to)?"
        case .thinker: "Send what your duck sees to \(to)?"
        }
    }
    /// Everything that goes out, one thing in a line.
    public var points: [String] {
        var all: [String] = []
        if service != nil {
            switch kind {
            case .messages: all = ["What you write and ask, and your notes", "The latest part of the conversation, and how your ducks are"]
                + (looks == nil ? ["Pictures from the duck's camera, when an agent looks through it"] : [])
            case .voice: all = ["What the microphone hears during a call, on this device or on the duck", "The latest part of the conversation, your notes and how your ducks are"]
                + (looks == nil ? ["Pictures from the duck's camera, when the agent looks through it"] : [])
            case .live: all = ["What the camera sees and the microphone hears, until you end the session", "The latest part of the conversation and your notes"]
            case .thinker: all = ["Pictures from the duck's camera, and what it hears if you turn that on", "The latest part of the conversation and your notes"]
            }
        }
        if let looks { all.append("To \(looks.name): pictures from the duck's camera, when the agent looks through it") }
        if let films { all.append("To \(films.name): short films an agent takes with the duck's camera") }
        return all
    }
    public var why: String {
        let on = kind == .thinker ? " It goes on until you turn the Thinker off, also while Quack is closed." : ""
        return "Your dashboard sends this to get an answer. Its owner chose the service and has the account there." + on
    }
    /// For Siri, a widget or the watch, which cannot ask.
    public func refusal(open place: String = "Quack") -> String {
        let what = switch kind {
        case .messages: "your words go"
        case .voice: "your voice goes"
        case .live: "your camera and voice go"
        case .thinker: "what the duck sees goes"
        }
        return "Open \(place) first. It asks you once before \(what) to \(names)."
    }
}

/// What the person allowed on this phone, for each dashboard. The phone passes it to the watch with the key.
public struct Consent: @unchecked Sendable {
    public struct Grant: Codable, Hashable, Sendable {
        public var services: [String]
        public var date: Date
    }
    public typealias Grants = [String: Grant]
    static let key = "consent", wish = "consentWanted"
    // `UserDefaults` is safe to use from any thread.
    let defaults: UserDefaults
    public init(_ defaults: UserDefaults) { self.defaults = defaults }
    public static let phone = Consent(Vault.defaults)

    private var book: [String: Grants] {
        get { defaults.data(forKey: Self.key).flatMap { try? JSONDecoder().decode([String: Grants].self, from: $0) } ?? [:] }
        nonmutating set { defaults.set(newValue.isEmpty ? nil : try? JSONEncoder().encode(newValue), forKey: Self.key) }
    }
    public func grants(at dashboard: Dashboard) -> Grants { book[dashboard.url.absoluteString] ?? [:] }
    public func allows(_ sharing: Sharing, at dashboard: Dashboard) -> Bool {
        guard let grant = grants(at: dashboard)[sharing.kind.rawValue] else { return false }
        return Set(sharing.services.map(\.id)).isSubset(of: grant.services)
    }
    /// An older yes to another service stays, so an owner who switches between two is asked once for each.
    public func allow(_ sharing: Sharing, at dashboard: Dashboard, now: Date = .now) {
        var all = grants(at: dashboard)
        let before = all[sharing.kind.rawValue]?.services ?? []
        all[sharing.kind.rawValue] = Grant(services: Set(before + sharing.services.map(\.id)).sorted(), date: now)
        set(all, at: dashboard)
        if wanted() == sharing.kind { defaults.removeObject(forKey: Self.wish) }
    }
    public func revoke(_ kind: SharedKind, at dashboard: Dashboard) {
        var all = grants(at: dashboard)
        all[kind.rawValue] = nil
        set(all, at: dashboard)
    }
    /// One dashboard at a time, like the key.
    public func set(_ grants: Grants, at dashboard: Dashboard?) { book = dashboard.map { grants.isEmpty ? [:] : [$0.url.absoluteString: grants] } ?? [:] }
    public func forget() { book = [:]; defaults.removeObject(forKey: Self.wish) }

    // Siri and the widgets cannot ask, so they leave a word, and Quack asks when it opens soon after.
    func want(_ kind: SharedKind, now: Date = .now) { defaults.set([kind.rawValue: now.timeIntervalSince1970], forKey: Self.wish) }
    public func wanted(within seconds: Double = 600, now: Date = .now) -> SharedKind? {
        guard let (name, at) = (defaults.dictionary(forKey: Self.wish) as? [String: Double])?.first, now.timeIntervalSince1970 - at < seconds else { return nil }
        return SharedKind(rawValue: name)
    }
    public func answered() { defaults.removeObject(forKey: Self.wish) }
}

extension API {
    /// Who would get it now, or nil when nobody would. The owner can change that at any time, so this asks the dashboard.
    public func sharing(_ kind: SharedKind) async throws -> Sharing? {
        if dashboard.isDemo { return nil }
        let settings = try await settings()
        return Sharing.made(kind, settings, kind == .voice ? try await agents().voice : nil)
    }
    /// What the person has not allowed yet, or nil when there is nothing to ask.
    public func unasked(_ kind: SharedKind) async throws -> Sharing? {
        guard let sharing = try await sharing(kind), !consent.allows(sharing, at: dashboard) else { return nil }
        return sharing
    }
    /// The same for one message. Only a stop is let through without a question.
    public func unasked(message: String) async throws -> Sharing? {
        if StopWords.isAll(message) { return nil }
        guard let sharing = try await unasked(.messages) else { return nil }
        if StopWords.isIn(message), StopWords.isAll(message, names: try await duckRecords().map(\.name)) { return nil }
        return sharing
    }
    /// Call it before anything that shares. Throws `QuackError.askFirst` until the person has allowed it.
    public func permit(_ kind: SharedKind) async throws {
        if let sharing = try await unasked(kind) { try refuse(sharing) }
    }
    public func permit(message: String) async throws {
        if let sharing = try await unasked(message: message) { try refuse(sharing) }
    }
    private func refuse(_ sharing: Sharing) throws {
        consent.want(sharing.kind)
        throw QuackError.askFirst(sharing)
    }
    /// Somebody else may have started this Thinker. Then a change needs no question unless it sends more than before,
    /// so that nobody has to say yes only to make a duck do less.
    public func unasked(thinker new: ThinkerSettings, instead old: ThinkerSettings?) async throws -> Sharing? {
        guard new.on, old?.on != true || new.senses && old?.senses != true else { return nil }
        return try await unasked(.thinker)
    }
}

/// A call or a live session goes to an AI service as a whole, so its socket opens only after a yes. The question itself
/// is asked by whoever starts it, before a microphone opens. This is for whoever forgets to.
final class AskedSocket: Socket {
    private let opening: Task<any Socket, Error>
    init(_ kind: SharedKind, _ api: API, open: @escaping @Sendable () -> any Socket) {
        opening = Task {
            do { try await api.permit(kind) } catch QuackError.signedOut { throw SocketClosed(code: 4401) }
            try Task.checkCancellation()
            return open()
        }
    }
    func send(_ frame: SocketFrame) async throws { try await opening.value.send(frame) }
    func receive() async throws -> SocketFrame { try await opening.value.receive() }
    func close() {
        opening.cancel()
        Task { [opening] in try? await opening.value.close() }
    }
}

/// A plain "stop". The dashboard obeys it before any model reads it, so it shares nothing, and no question may stand in
/// front of it. This must never take more for a stop than the dashboard does (`names.py` there).
enum StopWords {
    private static let stop: Set = ["stop", "halt", "freeze"]
    private static let around: Set = ["please", "now", "it", "that", "driving", "moving", "walking", "everything", "right", "the", "duck", "robot", "robots", "and",
                                      "all", "everyone", "everybody", "both", "flock", "ducks"]
    static func isIn(_ text: String) -> Bool { !stop.isDisjoint(with: words(text)) }
    static func isAll(_ text: String, names: [String] = []) -> Bool {
        var rest = " " + words(text).joined(separator: " ") + " "
        for name in names.map({ words($0).joined(separator: " ") }).sorted(by: { $0.count > $1.count }) where !name.isEmpty { rest = rest.replacingOccurrences(of: " \(name) ", with: "  ") }
        let left = Set(words(rest))
        return !stop.isDisjoint(with: left) && left.isSubset(of: stop.union(around))
    }
    private static func words(_ text: String) -> [String] {
        text.lowercased().replacingOccurrences(of: "'", with: "").split { !$0.isLetter && !$0.isNumber && $0 != "_" }.map(String.init)
    }
}
