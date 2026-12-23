import Foundation

/// What is being said, added to what was typed before. The recognizer sends each sentence again and again as it grows,
/// and after a pause it starts over, sometimes without saying so.
public struct DictatedText: Sendable, Equatable {
    private let typed: String
    private var settled = ""
    private var growing = ""

    public init(after typed: String = "") { self.typed = typed }

    /// `final`: these words will not change any more.
    public mutating func hear(_ words: String, final: Bool = false) {
        let words = words.trimmingCharacters(in: .whitespacesAndNewlines)
        if startsOver(words) { settled = Self.join(settled, growing) }
        // An empty last message only ends the sentence.
        if !(words.isEmpty && final) { growing = words }
        if final { settled = Self.join(settled, growing); growing = "" }
    }
    public var text: String { Self.join(Self.join(typed, settled), growing) }

    private func startsOver(_ words: String) -> Bool {
        guard !growing.isEmpty, !words.isEmpty else { return false }
        let old = growing.split(separator: " "), new = words.split(separator: " ")
        // A correction changes a word; a new sentence is much shorter and begins with another word.
        return new.count * 2 <= old.count && old.first?.lowercased() != new.first?.lowercased()
    }
    private static func join(_ a: String, _ b: String) -> String {
        if a.isEmpty || b.isEmpty { return a + b }
        return a + (a.last?.isWhitespace == true ? "" : " ") + b
    }
}
