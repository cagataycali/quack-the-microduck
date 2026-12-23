import Foundation

/// Matches what a person types against titles and their keywords.
public enum Finder {
    /// How well it fits, lower is better, or nil. Every word must be found somewhere; case and accents do not matter.
    public static func score(_ query: String, title: String, keywords: String = "") -> Int? {
        let title = plain(title), all = title + " " + plain(keywords)
        let words = plain(query).split(separator: " ")
        guard !words.isEmpty, words.allSatisfy({ all.contains($0) }) else { return nil }
        let whole = words.joined(separator: " ")
        if title == whole { return 0 }
        if title.hasPrefix(whole) { return 1 }
        if words.allSatisfy({ word in title.split(separator: " ").contains { $0.hasPrefix(word) } }) { return 2 }
        return words.allSatisfy { title.contains($0) } ? 3 : 4
    }
    static func plain(_ text: String) -> String { text.folding(options: [.caseInsensitive, .diacriticInsensitive, .widthInsensitive], locale: nil).lowercased() }
}
