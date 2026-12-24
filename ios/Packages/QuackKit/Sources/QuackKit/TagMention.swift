import Foundation

/// How an AprilTag is named in a message, so that an agent knows which one is meant. A tag counts as picked exactly while
/// its mention stands in the draft: nothing else is remembered, and what a person types or deletes counts as well.
public enum TagMention {
    public static func of(_ tag: AprilTag) -> String { tag.name.map { "\($0) (tag \(tag.id))" } ?? "tag \(tag.id)" }

    public static func has(_ draft: String, _ tag: AprilTag) -> Bool { find(of(tag), in: draft) != nil }

    /// Adds the mention at the end, or takes it out wherever it stands.
    public static func toggle(_ draft: String, _ tag: AprilTag) -> String { has(draft, tag) ? without(draft, tag) : with(draft, tag) }

    /// Those of `tags` that the draft mentions, in its order.
    public static func picked(_ draft: String, among tags: some Sequence<AprilTag>) -> [AprilTag] {
        tags.compactMap { tag in find(of(tag), in: draft).map { (tag, $0.lowerBound) } }.sorted { $0.1 < $1.1 }.map(\.0)
    }
    /// The draft without any of them.
    public static func clear(_ draft: String, of tags: some Sequence<AprilTag>) -> String { tags.reduce(draft, without) }

    private static func with(_ draft: String, _ tag: AprilTag) -> String {
        let bare = String(draft.reversed().drop { $0 == " " }.reversed())
        if endsInMention(bare) { return "\(bare), \(of(tag)) " }
        return draft + (draft.last?.isWhitespace == false ? " " : "") + of(tag) + " "
    }
    private static func without(_ draft: String, _ tag: AprilTag) -> String {
        var text = draft
        while let place = find(of(tag), in: text) {
            let before = text[..<place.lowerBound], after = text[place.upperBound...]
            if after.hasPrefix(", ") { text = String(before + after.dropFirst(2)) }
            // The last of several: the comma before it goes, and what follows stays.
            else if before.hasSuffix(", "), endsInMention(String(before.dropLast(2))) { text = String(before.dropLast(2) + after) }
            else { text = String(before + (after.hasPrefix(" ") ? after.dropFirst() : after)) }
        }
        return text
    }
    /// "tag 1" stands neither in "tag 12" nor in "Foo (tag 1)", which means a tag with a name.
    private static func find(_ mention: String, in text: String) -> Range<String.Index>? {
        var from = text.startIndex
        while let place = text.range(of: mention, options: .literal, range: from..<text.endIndex) {
            let before = text[..<place.lowerBound].last, after = text[place.upperBound...].first
            if !(before.map { isWord($0) || $0 == "(" } ?? false), !(after.map(isWord) ?? false) { return place }
            from = text.index(after: place.lowerBound)
        }
        return nil
    }
    private static func isWord(_ c: Character) -> Bool { c.isLetter || c.isNumber }
    private static func endsInMention(_ text: String) -> Bool {
        text.range(of: #"((^|[^\p{L}\p{N}(])tag [0-9]+|\(tag [0-9]+\))\z"#, options: .regularExpression) != nil
    }
}
