import Foundation

extension Steps {
    /// Something a person has to agree to before a real duck does it. Thrown where nobody was asked yet.
    public struct Question: LocalizedError, Equatable, Sendable {
        /// "Is the floor clear?", and what will happen.
        public var title, text: String
        public var errorDescription: String? { text + " " + title }
    }
    /// A step may send the duck across the room by itself, or run a move that fell over in its rehearsal. A walk of a few
    /// seconds, a turn or a look is what the person said, so it needs no question.
    public static func question(before steps: [String], name: String, moves: [Move]) -> Question? {
        if let move = steps.lazy.compactMap({ risky($0, moves) }).first {
            return Question(title: "Run it anyway?", text: "\(move.label) fell over in its rehearsal. Keep a hand near \(name).")
        }
        guard let trip = steps.first(where: isTrip) else { return nil }
        return Question(title: "Is the floor clear, with no stairs or edges?", text: "\(name) will walk by itself: \(trip.trimmingCharacters(in: .whitespaces).lowercased()).")
    }
    public static func question(before steps: [String], on duck: Duck) -> Question? { duck.isReal ? question(before: steps, name: duck.name, moves: duck.moves) : nil }
    public static func question(before steps: [String], on duck: Catalog.Entry) -> Question? { duck.isReal ? question(before: steps, name: duck.name, moves: duck.moves) : nil }

    // The dashboard reads steps loosely (`app/steps.py`), so this does too. A question too many does no harm.

    /// "please go to the door", "explore", "look all around", but not "walk to the left 2".
    static func isTrip(_ step: String) -> Bool {
        let step = plainWords(step).joined(separator: " ")
        if step.wholeMatch(of: #/explore\b.*|survey|look all around|look around the room|scan the room/#) != nil { return true }
        guard let trip = step.wholeMatch(of: #/(?:go|walk|head|navigate|return|come|move)(?: back)? to (.+)/#) else { return false }
        return trip.output.1.wholeMatch(of: #/(?:the )?(?:forwards?|ahead|back|backwards?|left|right)(?: for)?(?: [\d.]+.*)?/#) == nil
    }
    private static func risky(_ step: String, _ moves: [Move]) -> Move? {
        let said = plainWords(step)
        if let exact = moves.first(where: { words($0.name) == words(step) }) { return exact.trusted ? nil : exact }
        // These begin what every duck can do. Anything else is looked for among the moves, also by a part of the name.
        let basics: Set = ["walk", "go", "turn", "spin", "rotate", "look", "face", "glance", "lean", "sit", "stand", "wait", "pause", "hold", "rest", "explore", "survey"]
        guard let first = said.first, !basics.contains(first) else { return nil }
        let wanted = Set(said.map(stem)).subtracting(["move", "trick", "a", "the", "to"])
        guard !wanted.isEmpty else { return nil }
        func fits(_ text: String) -> Bool { wanted.isSubset(of: words(text).map(stem)) }
        if let named = moves.first(where: { fits($0.name) }) { return named.trusted ? nil : named }
        return moves.first { !$0.trusted && (fits($0.about) || fits($0.label)) }
    }
    private static func words(_ text: String) -> [String] { text.lowercased().matches(of: #/[a-z0-9.\-]*[a-z0-9]/#).flatMap { $0.output.split(separator: "-").map(String.init) } }
    /// Without the words people put before a step.
    private static func plainWords(_ text: String) -> [String] {
        let polite: Set = ["and", "then", "please", "now", "do", "does", "play", "act", "be", "feel", "show", "perform", "make", "say", "a", "an", "the", "some"]
        return Array(words(text).drop { polite.contains($0) })
    }
    private static func stem(_ word: String) -> String { word.count > 4 ? word.replacing(#/(?:ping|ing|ed|s)$/#, with: "") : word }
}
