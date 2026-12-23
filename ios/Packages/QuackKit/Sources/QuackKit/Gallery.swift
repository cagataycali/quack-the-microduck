import Foundation

/// Where published moves live. The phone loads nothing from the internet but these public files.
public enum Hub {
    public static let site = URL(string: "https://huggingface.co")!
    /// Pollen Robotics makes the duck; its own set lives in one repository.
    public static let maker = "pollen-robotics"
    public static let official = maker + "/microduck-policies"

    /// The addresses come from a dashboard, so only Hugging Face itself is ever asked.
    public static func allows(_ url: URL?) -> Bool {
        guard let url, url.scheme == "https", url.user == nil, url.password == nil, url.port == nil, let host = url.host?.lowercased() else { return false }
        return host == "huggingface.co" || host.hasSuffix(".huggingface.co") || host.hasSuffix(".hf.co")
    }
    public static func page(_ repo: String) -> URL { site.appending(path: repo) }
    static func link(_ text: String) -> URL? { URL(string: text).flatMap { allows($0) ? $0 : nil } }
}

/// A short film of a move.
public struct Clip: Codable, Hashable, Sendable {
    public var video: URL
    public var poster: URL?
    /// The version of the move that was filmed.
    public var sha: String
    /// Filmed by the author instead of Pollen's own simulator.
    public var byAuthor: Bool
    public init(video: URL, poster: URL? = nil, sha: String = "", byAuthor: Bool = false) {
        self.video = video; self.poster = poster; self.sha = sha; self.byAuthor = byAuthor
    }
    /// As the dashboard sends it, with "" for what is missing.
    struct Raw: Decodable {
        var clip: Clip?
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: Name.self)
            clip = Hub.link(c.get(Name("video"), "")).map {
                Clip(video: $0, poster: Hub.link(c.get(Name("poster"), "")), sha: c.get(Name("sha"), ""), byAuthor: c.get(Name("authorVideo"), false))
            }
        }
    }
}

/// A move somebody published, as a card in the library.
public struct GalleryMove: Codable, Hashable, Sendable, Identifiable {
    /// "owner/repository", or "owner/repository#file" when the repository holds several.
    public var id, title, about, event, license: String
    public var rollers, modified: Bool
    public var likes, downloads: Int
    /// ISO 8601; sorts as text.
    public var changed: String
    public var clip: Clip?
    /// Pollen's simulator in the browser.
    public var simulator: URL?
    /// Nil until its manifest was read: the gallery does not say.
    public var seated: Bool?

    public var repo: String { String(id.prefix { $0 != "#" }) }
    public var owner: String { String(id.prefix { $0 != "/" }) }
    public var author: String { owner == Hub.maker ? "Pollen Robotics" : owner }
    public var official: Bool { owner == Hub.maker }
    public var date: Date? { try? Date(changed, strategy: Date.ISO8601FormatStyle(includingFractionalSeconds: true)) }

    struct Raw: Decodable {
        var move: GalleryMove?
        init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: Name.self)
            let id = c.get(Name("id"), "")
            if id.contains("/") { move = GalleryMove(id, c, clip: try Clip.Raw(from: decoder).clip) }
        }
    }
    private init(_ id: String, _ c: KeyedDecodingContainer<Name>, clip: Clip?) {
        self.id = id; title = Self.title(id); about = c.get(Name("description"), ""); event = c.get(Name("event"), "")
        license = c.get(Name("license"), ""); rollers = c.get(Name("rollers"), false); modified = c.get(Name("mods"), false)
        likes = c.get(Name("likes"), 0); downloads = c.get(Name("downloads"), 0); changed = c.get(Name("modified"), "")
        self.clip = clip; simulator = Hub.link(c.get(Name("simulator"), ""))
    }
    /// A search result has no gallery entry of its own, but may share its film.
    public init(_ p: Policy, clip: Clip? = nil) {
        id = p.id; title = p.label.isEmpty ? Self.title(p.id) : p.label; about = p.about; event = ""; license = ""
        rollers = p.mode == "roller"; modified = false; likes = p.likes; downloads = 0; changed = ""
        self.clip = Hub.link(p.video).map { Clip(video: $0, sha: p.sha, byAuthor: true) } ?? clip
        seated = p.problem.isEmpty ? p.seated : nil
    }
    /// A move a duck knows. Nil when the robot does not say where it came from.
    public init?(_ move: Move, clip: Clip? = nil) {
        guard let source = move.origin else { return nil }
        id = source.id; title = move.label; about = move.about; event = ""; license = ""; rollers = false; modified = false
        likes = 0; downloads = 0; changed = ""; self.clip = clip
    }
    /// "owner/microduck-happy-hop" → "Happy hop".
    static func title(_ id: String) -> String {
        var name = String(id.split(separator: "/").last ?? "").replacingOccurrences(of: "#.*$", with: "", options: .regularExpression)
        name = name.replacingOccurrences(of: "^microduck[-_]", with: "", options: [.regularExpression, .caseInsensitive])
        return name.replacingOccurrences(of: "-", with: " ").titled
    }
}

extension Move {
    /// The published policy and version it was made from: "owner/repository#file@version".
    public var origin: (id: String, sha: String)? {
        guard let at = source.lastIndex(of: "@"), source.contains("/") else { return nil }
        return (String(source[..<at]), String(source[source.index(after: at)...]))
    }
}
extension Policy {
    public var repo: String { String(id.prefix { $0 != "#" }) }
    public var file: String { id.contains("#") ? String(id.drop { $0 != "#" }.dropFirst()) : "" }
    public var source: String { "\(id)@\(sha)" }
    /// Runs until it is stopped, so a person chooses for how long.
    public var endless: Bool { seconds == nil && problem.isEmpty }
}

/// The public library: every move in Pollen's gallery, and films of many more.
public struct Gallery: Codable, Sendable {
    public var moves: [GalleryMove]
    /// By repository. Covers moves that only a search finds.
    public var clips: [String: Clip]
    /// The dashboard could not reach the gallery and answered from memory.
    public var stale: Bool
    public var fetched: Date

    /// Two answers of the dashboard in one. The films may be missing.
    static func read(_ gallery: Data, clips: Data?, at now: Date = .now) throws -> Gallery {
        struct Answer: Decodable { var policies: [GalleryMove.Raw]; var stale: Bool? }
        let answer = try JSONDecoder().decode(Answer.self, from: gallery)
        let films = clips.flatMap { try? JSONDecoder().decode([String: Clip.Raw].self, from: $0) }?.compactMapValues(\.clip) ?? [:]
        var seen: Set<String> = []
        let moves = answer.policies.compactMap(\.move).filter { seen.insert($0.id).inserted }.map { move in
            var move = move
            if let film = films[move.id] { move.clip = film }
            return move
        }
        return Gallery(moves: moves, clips: films, stale: answer.stale ?? false, fetched: now)
    }
}

extension API {
    /// About 1.3 MB of JSON in two answers, read off the main actor.
    public func library() async throws -> Gallery {
        async let films = try? data("/api/moves/previews", timeout: 60)
        let moves = try await data("/api/moves/gallery", timeout: 60)
        return try Gallery.read(moves, clips: await films)
    }
}

/// Keeps the gallery on the phone, so it opens at once and also without a network.
public struct GalleryShelf: Sendable {
    public static let day: TimeInterval = 86_400
    let file: URL
    public init(_ dashboard: Dashboard, folder: URL = .cachesDirectory) {
        file = folder.appending(path: dashboard.isDemo ? "gallery-demo-1.json" : "gallery-1.json")
    }
    public func load() async -> Gallery? { try? JSONDecoder().decode(Gallery.self, from: Data(contentsOf: file)) }
    public func save(_ gallery: Gallery) async { try? JSONEncoder().encode(gallery).write(to: file, options: .atomic) }
}

/// What to show of the gallery, and in which order.
public struct GalleryFilter: Hashable, Sendable {
    public enum Order: String, CaseIterable, Sendable, Identifiable {
        case featured, likes, downloads, newest, name
        public var id: String { rawValue }
        public var title: String {
            switch self {
            case .featured: "Featured"
            case .likes: "Most liked"
            case .downloads: "Most downloaded"
            case .newest: "Newest"
            case .name: "Name"
            }
        }
    }
    public enum Gear: String, CaseIterable, Sendable { case feet, rollers, modified }
    public var text = "", event = ""
    public var gear: Gear?
    public var official = false, filmed = false, saved = false
    /// Only moves that start from sitting. See `MovesLibrary.lookFurther`.
    public var seated = false
    public var order = Order.featured
    public init() {}
    /// Nothing is left out and the order is Pollen's own.
    public var isPlain: Bool { self == GalleryFilter() }

    static func words(_ text: String) -> [String] {
        text.lowercased().split { $0.isWhitespace || "/_-".contains($0) }.map(String.init)
    }
    public func apply(to moves: [GalleryMove], saved marks: Set<String> = []) -> [GalleryMove] {
        let words = Self.words(text)
        let found = moves.filter { m in
            guard !official || m.official, !filmed || m.clip != nil, !saved || marks.contains(m.id),
                  !seated || m.seated == true, event.isEmpty || m.event == event else { return false }
            switch gear {
            case .feet where m.rollers || m.modified: return false
            case .rollers where !m.rollers: return false
            case .modified where !m.modified: return false
            default: break
            }
            guard !words.isEmpty else { return true }
            let all = "\(m.id) \(m.title) \(m.event) \(m.about) \(m.license)".lowercased()
            return words.allSatisfy(all.contains)
        }
        switch order {
        case .featured: return found
        case .likes: return found.ranked { $0.likes > $1.likes }
        case .downloads: return found.ranked { $0.downloads > $1.downloads }
        case .newest: return found.ranked { $0.changed > $1.changed }
        case .name: return found.ranked { $0.title.localizedStandardCompare($1.title) == .orderedAscending }
        }
    }
}
extension Array {
    /// Sorted, with equal ones left in the order they had.
    func ranked(_ before: (Element, Element) -> Bool) -> [Element] {
        enumerated().sorted { before($0.element, $1.element) || !before($1.element, $0.element) && $0.offset < $1.offset }.map(\.element)
    }
}
