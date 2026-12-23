import Foundation

/// `/api/ducks`: the ducks as the owner set them up.
public struct DuckBook: Decodable, Hashable, Sendable {
    /// The dashboard's computer can set a new duck up over Bluetooth, so its address may stay empty.
    public var bluetooth: Bool
    public var ducks: [DuckRecord]
    enum CodingKeys: String, CodingKey { case bluetooth, ducks }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bluetooth = c.get(.bluetooth, false); ducks = try c.decode([DuckRecord].self, forKey: .ducks)
    }
}

extension API {
    public func duckBook() async throws -> DuckBook { try await get("/api/ducks") }
    /// Returns the new duck's id. The answer also holds a list, but the server made that before it added the duck.
    public func addDuck(_ form: DuckForm) async throws -> String {
        guard let id = (try await call("POST", "/api/ducks", form, timeout: 20) as JSON)["id"].string else { throw QuackError.unexpected(200) }
        return id
    }
}

/// The code on a robot's card: `md1:<robot id>:<64 hex digits>`. Its QR code may carry more in front of it.
public enum SetupCode {
    public static func find(in text: String) -> String? {
        text.firstMatch(of: #/md1:[A-Za-z0-9_\-]{1,128}:[a-fA-F0-9]{64}(?![a-fA-F0-9])/#).map { String($0.output) }
    }
}

extension DuckForm {
    public init(_ record: DuckRecord) {
        self.init(name: record.name, color: record.color, mode: record.mode, host: record.host, allowMotion: record.allowMotion)
    }
    /// Why it cannot be saved yet, in the dashboard's words. `id` is the duck being changed.
    public func problem(in book: DuckBook, id: String? = nil) -> String? {
        let plain = name.split(separator: " ").joined(separator: " ")
        if plain.isEmpty { return "Give the duck a name" }
        if plain.contains(",") { return "Use letters and numbers in the name" }
        if book.ducks.contains(where: { $0.id != id && $0.name.compare(plain, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame }) {
            return "Another duck is already called \(plain)"
        }
        let old = book.ducks.first { $0.id == id }
        if mode == .sim || old?.locked == true { return nil }
        let address = host.trimmed
        if !(book.bluetooth && address.isEmpty), address.wholeMatch(of: #/[a-zA-Z0-9][a-zA-Z0-9.\-]{0,252}/#) == nil || address.contains("..") {
            return "Enter the duck's name or IP address on your network, such as duck-2.local"
        }
        if SetupCode.find(in: setup) == nil, !setup.isBlank || old?.hasSetup != true {
            return "Paste the whole setup code. It starts with md1: and is on the duck's card."
        }
        return nil
    }
    /// A simulated duck that can join right away: a name nobody has and the first free colour.
    public static func suggested(beside ducks: [DuckRecord]) -> DuckForm {
        let taken = Set(ducks.map { $0.name.lowercased() }), worn = Set(ducks.map(\.color))
        let name = ["Pip", "Sunny", "Waddles", "Olive", "Biscuit", "Pebble", "Maple", "Juno"].first { !taken.contains($0.lowercased()) }
            ?? (2...).lazy.map { "Duck \($0)" }.first { !taken.contains($0.lowercased()) }!
        return DuckForm(name: name, color: Shell.allCases.first { !worn.contains($0) } ?? .cream)
    }
}

extension Flock {
    /// Means exactly these ducks from now on: one is shown alone, several are the flock with the others left out.
    public func mean(_ ids: Set<String>) {
        if ids.count == 1 { return show(ids.first) }
        if open != nil { show(nil) }
        for duck in about where left.contains(duck.id) == ids.contains(duck.id) { toggle(duck.id) }
    }
}

extension Duck {
    /// The robot's software and the dashboard speak different versions of the protocol.
    public var versionsDiffer: Bool {
        guard live.online, let mine = about.clientVersion else { return false }
        return about.version["api_version"].int != mine
    }
    /// It is held by this phone, or kept on for it: Release lets go.
    public var canRelease: Bool { live.control.holding }
}
