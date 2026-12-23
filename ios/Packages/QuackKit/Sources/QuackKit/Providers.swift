import Foundation

/// The agents' model while a person edits it: what was saved, what changed and what may be sent.
/// The rules are the dashboard's own (`AgentModel.tsx` and `app/providers.py`).
public struct ModelDraft: Hashable, Sendable {
    /// The dashboard never sends a saved key back, so a key can only be kept, replaced or removed.
    public enum Key: Hashable, Sendable { case keep, remove, new(String) }
    public struct Option: Hashable, Sendable, Identifiable {
        public var id, label: String
        public init(_ id: String, _ label: String) { self.id = id; self.label = label }
    }

    public let saved: Provider
    public var model: String { didSet { if model != oldValue { forgetTuning() } } }
    /// Nil when this provider has no address of its own.
    public var url: String? { didSet { if url != oldValue { forgetTuning() } } }
    public var region: String?
    public var key = Key.keep
    /// Nil leaves what the dashboard remembers for this model.
    public var effort, verbosity, tier: String?
    /// What the dashboard says another model than the saved one can do. Ask with `lookup`.
    public var found: Generation?

    public init(_ provider: Provider) {
        saved = provider; model = provider.model; url = provider.url; region = provider.region
    }
    public init?(_ agent: Settings.Agent, provider: String? = nil) {
        guard let option = agent.options.first(where: { $0.id == provider ?? agent.provider }) else { return nil }
        self.init(option)
    }
    private mutating func forgetTuning() { effort = nil; verbosity = nil; tier = nil; found = nil }

    /// "Local commands" runs on the dashboard's computer and has nothing to set.
    public var isLocal: Bool { saved.id == "local" }
    public var isSavedModel: Bool { model == saved.model && url == saved.url }
    /// A key belongs to an address: with another one the dashboard drops it.
    public var hasSavedKey: Bool { saved.hasKey && url == saved.url }
    public var generation: Generation? { isLocal || model.isBlank ? nil : isSavedModel ? saved.generation : found }

    public var lookup: ModelChoice? {
        isLocal || isSavedModel || model.isBlank ? nil : ModelChoice(provider: saved.id, model: model, url: url)
    }
    public var choice: ModelChoice {
        let sent: String? = switch key { case .keep: nil; case .remove: ""; case .new(let text): text.trimmed }
        return ModelChoice(provider: saved.id, model: model.trimmed, apiKey: sent, url: url?.trimmed, region: region?.trimmed,
                           effort: effort, tier: tier, verbosity: verbosity)
    }
    /// Why it cannot be saved yet, in the dashboard's words.
    public var problem: String? {
        if isLocal { return nil }
        if let address = connectionProblem { return address }
        return model.isBlank ? "Choose a model" : nil
    }
    /// Why the dashboard cannot ask the provider for its models yet.
    public var connectionProblem: String? {
        if isLocal { return nil }
        let holdsKey = switch key { case .keep: hasSavedKey; case .remove: false; case .new(let text): !text.isBlank }
        if saved.key == "required", !holdsKey { return "Add an API key for \(saved.label)" }
        if let url, url.isBlank { return "Enter the server's base URL" }
        if let region, region.isBlank { return "Enter an AWS region such as us-east-1" }
        return nil
    }
    public func differs(from agent: Settings.Agent) -> Bool {
        saved.id != agent.provider || !isSavedModel || region != saved.region || key != .keep
            || effort.map { $0 != saved.generation.effort } ?? false || verbosity.map { $0 != saved.generation.verbosity } ?? false
            || tier.map { $0 != saved.generation.tier } ?? false
    }

    // MARK: What can be chosen

    public var efforts: [Option] {
        guard let g = generation else { return [] }
        let best = g.levels.last.map { "Highest supported · " + Self.level($0) } ?? "Highest when supported"
        return [Option("auto", best), Option("default", "Provider default")] + g.levels.map { Option($0, Self.level($0)) }
    }
    public var verbosities: [Option] {
        guard generation?.canSetVerbosity == true else { return [] }
        return [Option("default", "Provider default")] + ["low", "medium", "high"].map { Option($0, $0.titled) }
    }
    public var tiers: [Option] {
        guard generation?.fastSupported == true else { return [] }
        return [Option("auto", "OpenAI project default"), Option("default", "Standard"), Option("fast", "Fast · 2× token price")]
    }
    public var limits: String {
        let most = generation?.output.map { "Up to \($0.formatted()) output tokens." } ?? "The server sets the output limit."
        return most + " More reasoning can increase cost and response time."
    }
    public var privacy: String {
        "Shared chat, notes, robot status and authorized camera frames go to \(saved.label). Usage may be billed to your account."
            + (saved.key.isEmpty ? "" : " Your key is stored on the dashboard's computer.")
    }
    public static func level(_ name: String) -> String { name == "xhigh" ? "Extra high" : name.titled }
}

extension API {
    /// The models a provider offers to this key. The dashboard asks the provider, so it can take some seconds.
    public func modelNames(_ choice: ModelChoice) async throws -> [String] {
        try await models(choice)["models"].array?.compactMap(\.string) ?? []
    }
    /// Seconds for one small request there and back.
    public func ping() async throws -> Double {
        let start = ContinuousClock.now
        _ = try await data("/api/health", timeout: 5)
        return (ContinuousClock.now - start) / .seconds(1)
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    var isBlank: Bool { trimmed.isEmpty }
}
