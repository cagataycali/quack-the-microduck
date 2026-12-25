import Foundation

/// One timeline out of three sources: the saved history, which arrives in pages, what this phone just sent, and the
/// answer that is still being written. It decides which saved line is which, so nothing shows twice and nothing jumps.
public struct Conversation: Sendable {
    /// How many lines the dashboard sends at once.
    public static let page = 40

    public enum Delivery: Hashable, Sendable {
        case saved
        /// Shown already, not yet confirmed by the dashboard.
        case sending
        /// Never reached the dashboard.
        case failed
        /// The answer being written. Its words are in `answer`, so a new word does not touch the list.
        case answering
    }
    public struct Entry: Identifiable, Hashable, Sendable {
        /// Stays the same when a message gets its number from the dashboard, so its view stays too.
        public let id: String
        public var row: Row
        public var delivery = Delivery.saved
    }
    public struct Answer: Hashable, Sendable {
        public enum State: Hashable, Sendable {
            /// Nothing has come back yet.
            case waiting
            case writing, done
            /// The person ended it.
            case stopped
            case failed(String)
        }
        public let id: String
        public var parts: [Part] = []
        public var state = State.waiting
        /// The dashboard has the question, so a failure means "no answer" and not "not sent".
        public var received = false
        public var text: String { parts.said }
    }
    private struct Sent: Sendable {
        let key: String, text: String, picture: Bool, at: Double
        /// The newest line when it was sent. Its own line has a higher number.
        let after: Int
        var row: Int?
        var pictures: [Part] = []
        var answer: Answer
        /// The history was read after it ended, so a missing line means that it never arrived.
        var checked = false
        var line: Row { Row(id: -1, ts: at, kind: "user", actor: "operator", text: text, parts: pictures) }
    }

    public private(set) var rows: [Row] = []
    /// There are older lines on the dashboard.
    public private(set) var more = false
    private var sent: Sent?
    /// Messages that never arrived, kept until the person sends them again or deletes them.
    private var lost: [Sent] = []
    /// Lines that were on screen before they had a number.
    private var names: [Int: String] = [:]
    private var serial = 0

    public init() {}

    /// Where to continue: `API.history(after:)`. 0 loads the latest page.
    public var cursor: Int { rows.last?.id ?? 0 }
    public var answer: Answer? { sent?.answer }
    public var isAnswering: Bool { sent.map { $0.answer.state == .waiting || $0.answer.state == .writing } ?? false }
    /// Something was sent whose saved line has not been seen yet, so the history is worth asking for.
    public var isUnsettled: Bool { sent != nil }

    // MARK: Talking

    /// Shows a message at once. `newest` is the dashboard's newest line, for when no history is loaded yet.
    public mutating func send(_ text: String, picture: Bool = false, newest: Int = 0, at date: Date = .now) {
        guard !isAnswering else { return }
        if let old = sent, old.row == nil, !old.answer.received { lost.append(old) }
        serial += 1
        sent = Sent(key: "sent-\(serial)", text: text, picture: picture, at: date.timeIntervalSince1970,
                    after: max(cursor, newest), answer: Answer(id: "answer-\(serial)"))
    }
    /// The next piece of the answer.
    public mutating func hear(_ part: Part) {
        guard isAnswering, var s = sent else { return }
        s.answer.received = true
        switch part {
        // The pictures at the top belong to the question: what the duck saw when it was sent.
        case .pictures where s.answer.parts.isEmpty: s.pictures.append(part)
        case .text, .reasoning, .tool, .pictures: Part.add(part, to: &s.answer.parts); s.answer.state = .writing
        default: break
        }
        sent = s
    }
    public mutating func finish() { end(.done) }
    public mutating func stop() { end(.stopped) }
    public mutating func fail(_ why: String) { end(.failed(why)) }
    private mutating func end(_ state: Answer.State) {
        guard isAnswering, var s = sent else { return }
        s.answer.state = state
        // Whatever still ran has no result now.
        for (i, part) in s.answer.parts.enumerated() {
            if case .tool(var tool) = part, tool.ok == nil {
                tool.ok = false; tool.text = "No result received. Check the duck before trying again."
                s.answer.parts[i] = .tool(tool)
            }
        }
        sent = s
        settle()
    }
    /// Takes back a message to send it again: the text, and whether a picture went with it.
    public mutating func retry(_ id: String) -> (text: String, picture: Bool)? {
        if let s = sent, !isAnswering, s.key == id || s.answer.id == id { sent = nil; return (s.text, s.picture) }
        guard let at = lost.firstIndex(where: { $0.key == id }) else { return nil }
        let s = lost.remove(at: at)
        return (s.text, s.picture)
    }
    /// Takes back the newest message before it left this phone, as if nobody had sent it.
    public mutating func takeBack() -> (text: String, picture: Bool)? {
        guard let s = sent, s.answer.state == .waiting, !s.answer.received else { return nil }
        sent = nil
        return (s.text, s.picture)
    }
    /// Forgets a failure, or a message that never arrived.
    public mutating func dismiss(_ id: String) { _ = retry(id) }

    // MARK: History

    /// Newer lines, asked for with `after`.
    public mutating func take(newer page: [Row], after: Int) {
        if !isAnswering { sent?.checked = true }
        if after == 0 || page.count >= Self.page {
            // A full page may leave a gap behind it: start again from the newest lines.
            rows = page; more = page.count >= Self.page
        } else {
            let known = Set(rows.map(\.id)), new = page.filter { !known.contains($0.id) }
            guard !new.isEmpty else { return settle() }
            rows = (rows + new).sorted { $0.id < $1.id }
        }
        settle()
    }
    /// Older lines, asked for with `before`: the number of the first line.
    public mutating func take(older page: [Row]) {
        let first = rows.first?.id ?? .max
        rows = page.filter { $0.id < first } + rows
        more = page.count >= Self.page
    }
    /// Lets go of old lines while the newest ones are on screen. They load again on the way up.
    public mutating func trim(over most: Int = 160, to keep: Int = 80) {
        guard rows.count > most else { return }
        rows.removeFirst(rows.count - keep)
        more = true
        names = names.filter { $0.key >= rows[0].id }
    }

    /// Finds the saved lines of what was sent here, and lets them take over.
    private mutating func settle() {
        guard var s = sent else { return }
        if s.row == nil, let mine = rows.first(where: { $0.id > s.after && $0.channel == "chat" && $0.isPerson && $0.text == s.text }) {
            s.row = mine.id; s.answer.received = true
            names[mine.id] = s.key
        }
        sent = s
        guard !isAnswering, s.row != nil else { return }
        let saved = savedAnswer
        switch s.answer.state {
        case .stopped where saved == nil && !s.answer.parts.isEmpty: return
        case .done where saved == nil: return
        // The dashboard answered after all, only the line to this phone broke.
        case .failed where saved?.kind != "reply":
            if let saved, !saved.parts.isEmpty { sent?.answer.parts = saved.parts }
            return
        default: break
        }
        if let saved { names[saved.id] = s.answer.id }
        sent = nil
    }
    /// The saved line of the answer on screen: the same words, or the line right after the question.
    private var savedAnswer: Row? {
        guard let s = sent, let row = s.row else { return nil }
        let later = rows.filter { $0.id > row && $0.channel == "chat" }
        let words = s.answer.text
        if !words.isEmpty, let same = later.first(where: { $0.kind == "reply" && $0.text == words }) { return same }
        // Somebody may say "stop" in between; that has an answer of its own.
        return later.first.flatMap { $0.isPerson ? nil : $0 }
    }

    // MARK: On screen

    /// What to show, oldest first. `channel` leaves out the others.
    public func entries(in channel: Channel? = nil) -> [Entry] {
        let hidden = savedAnswer?.id
        var out = rows.filter { $0.id != hidden && (channel == nil || $0.channel == channel?.rawValue) }
            .map { Entry(id: names[$0.id] ?? String($0.id), row: $0) }
        guard channel == nil || channel == .chat else { return out }
        for s in lost {
            let at = out.lastIndex { $0.row.ts <= s.at }.map { $0 + 1 } ?? 0
            out.insert(Entry(id: s.key, row: s.line, delivery: .failed), at: at)
        }
        guard let s = sent else { return out }
        if s.row == nil {
            let delivery: Delivery = switch s.answer.state {
            case .failed: s.answer.received ? .saved : .failed
            case .stopped: s.answer.received ? .saved : s.checked ? .failed : .sending
            case .waiting: .sending
            case .writing, .done: .saved
            }
            out.append(Entry(id: s.key, row: s.line, delivery: delivery))
        }
        if s.answer.state == .stopped, s.answer.parts.isEmpty { return out }
        out.append(Entry(id: s.answer.id, row: Row(id: -2, ts: s.at, kind: "reply", actor: "agent", text: ""), delivery: .answering))
        return out
    }
}

extension [Part] {
    /// Only the words.
    public var said: String { compactMap { if case .text(let text) = $0 { return text }; return nil }.joined() }
}
extension Row {
    /// What a person would copy: the words, or what the tools answered when nothing was said.
    public var copyText: String {
        if isPerson { return text }
        let words = parts.said.trimmingCharacters(in: .whitespacesAndNewlines)
        if !words.isEmpty { return words }
        let tools = parts.compactMap { if case .tool(let tool) = $0 { return tool.text }; return nil }.filter { !$0.isEmpty }
        return tools.isEmpty ? text : tools.joined(separator: "\n\n")
    }
}
