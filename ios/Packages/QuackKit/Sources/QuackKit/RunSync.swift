import Foundation

/// Sending runs to a Hugging Face dataset. The dashboard does the work; this phone only asks how far it is.
public struct RunSync: Codable, Hashable, Sendable {
    public var repo, error: String
    public var total, checked, changed: Int
    public var running: Bool
    public var part: Double { total > 0 ? min(1, Double(checked) / Double(total)) : 0 }
    public var page: URL? { repo.isEmpty ? nil : URL(string: "https://huggingface.co/datasets/" + repo) }

    /// What to send, and where. The token is used for this one transfer and never kept.
    public struct Form: Hashable, Sendable {
        public var repo = "", token = ""
        public var create = false, open = false
        public init(repo: String = "") { self.repo = repo }
        /// "owner/name", also from a pasted link. Nil when it cannot be one.
        public var dataset: String? {
            var name = repo.trimmingCharacters(in: .whitespacesAndNewlines)
            if let cut = name.range(of: "huggingface.co/datasets/") { name = String(name[cut.upperBound...]) }
            while name.hasSuffix("/") { name.removeLast() }
            return name.wholeMatch(of: #/[A-Za-z0-9_\-]+/[A-Za-z0-9_][A-Za-z0-9_.\-]{0,95}/#) != nil && !name.contains("..") && !name.contains("--") ? name : nil
        }
        public var key: String? {
            let text = token.trimmingCharacters(in: .whitespacesAndNewlines)
            return text.wholeMatch(of: #/hf_[A-Za-z0-9]+/#) != nil ? text : nil
        }
    }
}

extension API {
    /// A whole run. Two minutes are a few megabytes, so it is read off the main actor.
    public nonisolated func detail(run id: String) async throws -> RunDetail {
        let raw = try await data("/api/runs/\(id)", timeout: 60)
        return try await Task.detached(priority: .userInitiated) { try JSONDecoder().decode(RunDetail.self, from: raw) }.value
    }
    public func picture(run id: String, _ image: Int) async throws -> Data { try await data("/api/runs/\(id)/camera/\(image)", timeout: 20) }

    public func syncProgress() async throws -> RunSync { try await get("/api/runs/hub") }
    /// Sends one run, or everything that fits a duck and an outcome. `count` is what the person saw: the dashboard
    /// refuses when it no longer matches.
    public func sync(_ form: RunSync.Form, count: Int, run: String = "", duck: String = "", outcome: String = "") async throws -> RunSync {
        guard let repo = form.dataset else { throw QuackError.refused("Enter the dataset as owner/name.") }
        guard let token = form.key else { throw QuackError.refused("Enter a write token. It starts with hf_.") }
        return try await call("POST", "/api/runs/hub", ["repo": .string(repo), "token": .string(token), "create": .bool(form.create), "public": .bool(form.open),
                                                        "count": .number(Double(count)), "id": .string(run), "duck": .string(duck), "outcome": .string(outcome)] as JSON, timeout: 30)
    }
}
