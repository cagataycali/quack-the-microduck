import Foundation

/// One thing a duck is busy with now, for the short list over its picture.
public struct Doing: Identifiable, Equatable, Sendable {
    public enum Kind: String, Sendable { case combo, effect, game, walk, call, work, recording, sees, hears }
    public var kind: Kind
    public var title: String
    public var detail = ""
    /// How far a combination has come, 0…1.
    public var progress: Double?
    public var id: String { kind == .game ? kind.rawValue + title : kind.rawValue }
    public init(_ kind: Kind, _ title: String, _ detail: String = "", progress: Double? = nil) {
        self.kind = kind; self.title = title; self.detail = detail; self.progress = progress
    }
}

extension Duck {
    /// What it does and notices now, most important first. `calls` and `working` come from the flock and name ducks.
    public func doings(calls: String = "", working: String = "") -> [Doing] {
        var all: [Doing] = []
        func mentions(_ list: String, _ separator: String) -> Bool {
            list.components(separatedBy: separator).contains { $0.trimmingCharacters(in: .whitespaces) == name }
        }
        if mentions(calls, ",") { all.append(Doing(.call, "In a call", "through its own microphone")) }
        // "Pip · Thinker · Telegram · Chat": a name stands before what works for it, the shared agents stand alone.
        let work = working.components(separatedBy: " · ")
        for (i, word) in work.enumerated() where !word.isEmpty {
            if word == "Thinker" { if i > 0, work[i - 1] == name { all.append(Doing(.work, "Thinking", "Thinker")) } }
            else if word == "Chat" || word == "Telegram" { all.append(Doing(.work, "Agent at work", word)) }
        }
        guard live.online else { return all.unique }
        let c = live.control
        if let combo = c.combo, combo.steps.indices.contains(combo.at) {
            all.append(Doing(.combo, combo.steps[combo.at].titled, "\(combo.at + 1) of \(combo.steps.count)", progress: Double(combo.at + 1) / Double(combo.steps.count)))
        } else if c.effect != nil { all.append(Doing(.effect, performing)) }
        for news in DriveGame.news(self) { all.append(Doing(.game, news.title, news.detail)) }
        let speed = live.move.map { hypot($0.applied.first ?? 0, $0.applied.dropFirst().first ?? 0) } ?? 0
        let turn = abs(live.move?.applied.dropFirst(2).first ?? 0)
        if speed > 0.01 { all.append(Doing(.walk, "Walking", String(format: "%.2f m/s", speed))) }
        else if turn > 0.05 { all.append(Doing(.walk, "Turning")) }
        if let seconds = live.recording { all.append(Doing(.recording, "Recording", "\(Int(near: seconds.rounded(.down))) s")) }
        let labels = Set(live.sees.map(\.label)).sorted()
        if !labels.isEmpty { all.append(Doing(.sees, "Sees " + labels.prefix(3).joined(separator: ", "))) }
        let near = live.nearby.filter { ($0.age ?? 0) < 10 }
        if !near.isEmpty { all.append(Doing(.hears, near.count == 1 ? "A duck is near" : "\(near.count) ducks are near", near.contains { $0.singing } ? "singing" : "")) }
        return all.unique
    }
}
private extension [Doing] {
    var unique: [Doing] { var seen = Set<String>(); return filter { seen.insert($0.id).inserted } }
}
