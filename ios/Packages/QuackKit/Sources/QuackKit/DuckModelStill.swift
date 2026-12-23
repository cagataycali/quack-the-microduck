import Foundation

/// A picture of a duck that the app drew and left in the App Group, for widgets, which cannot draw 3D themselves.
///
///     if let url = Still.saved(bird.id), let picture = UIImage(contentsOfFile: url.path) { Image(uiImage: picture) }
public struct Still: Hashable, Sendable {
    public var duck: String
    public var color: Shell
    public var away: Bool
    public init(duck: String, color: Shell, away: Bool) { self.duck = duck; self.color = color; self.away = away }

    static var folder: URL? { FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Vault.group)?.appending(path: "Stills") }
    /// The name tells the look, so a duck that got another colour gets another picture.
    public var url: URL? { Self.folder?.appending(path: name) }
    var name: String { Self.safe(duck) + "." + color.rawValue + (away ? ".away" : "") + ".png" }
    /// An id comes from the dashboard; only plain characters may end up in a path.
    static func safe(_ id: String) -> String { String(id.map { $0.isASCII && ($0.isLetter || $0.isNumber) || $0 == "-" ? $0 : "_" }) }

    /// The newest picture of a duck, or nil when the app has not drawn one yet.
    public static func saved(_ duck: String) -> URL? { folder.flatMap { files(of: duck, in: $0).last } }
    public static func forget(_ duck: String? = nil) {
        guard let folder else { return }
        if let duck { files(of: duck, in: folder).forEach { try? FileManager.default.removeItem(at: $0) } } else { try? FileManager.default.removeItem(at: folder) }
    }
    static func files(of duck: String, in folder: URL) -> [URL] {
        let all = (try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil)) ?? []
        return all.filter { $0.lastPathComponent.hasPrefix(safe(duck) + ".") }.sorted { $0.lastPathComponent < $1.lastPathComponent }
    }
}
