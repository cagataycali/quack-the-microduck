import Foundation

/// Markdown as blocks a view can lay out. Foundation reads it; this only sorts the result.
/// Nothing in it loads or opens anything: a picture becomes a link, and only web links stay links.
public indirect enum MarkdownBlock: Hashable, Sendable {
    public struct Item: Hashable, Sendable {
        /// "1." or "•".
        public var mark: String
        /// A task's tick box, or nil for an ordinary item.
        public var done: Bool?
        public var blocks: [MarkdownBlock]
    }
    public struct Table: Hashable, Sendable {
        public enum Side: Hashable, Sendable { case left, center, right }
        public var sides: [Side]
        public var header: [AttributedString]
        public var rows: [[AttributedString]]
    }
    case heading(Int, AttributedString)
    case paragraph(AttributedString)
    case code(language: String, text: String)
    case quote([MarkdownBlock])
    case list([Item])
    case table(Table)
    case rule

    /// `growing`: more is coming, so half a bold word or link is shown as what it is about to be.
    public static func read(_ text: String, growing: Bool = false) -> [MarkdownBlock] {
        let source = growing ? closed(text) : text
        guard let all = try? AttributedString(markdown: source, options: .init(interpretedSyntax: .full, failurePolicy: .returnPartiallyParsedIfPossible))
        else { return [.paragraph(AttributedString(text))] }
        let top = Node(nil)
        for run in all.runs {
            // Outermost first: list, item, paragraph.
            var node = top
            for part in (run.presentationIntent?.components ?? []).reversed() {
                if let last = node.children.last, last.identity == part.identity { node = last } else {
                    let next = Node(part); node.children.append(next); node = next
                }
            }
            node.text.append(inline(all[run.range], run))
        }
        return blocks(top)
    }

    /// The whole text as one piece, for a small screen: bold words and web links, nothing else.
    public static func line(_ text: String) -> AttributedString {
        guard var out = try? AttributedString(markdown: text, options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace, failurePolicy: .returnPartiallyParsedIfPossible))
        else { return AttributedString(text) }
        for run in out.runs {
            if let link = run.link { out[run.range].link = web(link) }
            if run.imageURL != nil { out[run.range].imageURL = nil }
        }
        return out
    }

    /// The first block as plain words: the short line on a tool's card.
    public static func summary(_ text: String) -> String {
        read(text).first.map(\.plain)?.replacingOccurrences(of: "\n", with: " ") ?? ""
    }
    public var plain: String {
        switch self {
        case .heading(_, let t), .paragraph(let t): return String(t.characters)
        case .code(_, let t): return t
        case .quote(let b): return b.map(\.plain).joined(separator: "\n")
        case .list(let items): return items.map { i in i.blocks.map(\.plain).joined(separator: " ") }.joined(separator: " · ")
        case .table(let t): return t.header.map { String($0.characters) }.joined(separator: " · ")
        case .rule: return ""
        }
    }

    private final class Node {
        let kind: PresentationIntent.Kind?
        let identity: Int
        var children: [Node] = []
        var text = AttributedString()
        init(_ part: PresentationIntent.IntentType?) { kind = part?.kind; identity = part?.identity ?? 0 }
    }
    private static func inline(_ piece: AttributedSubstring, _ run: AttributedString.Runs.Run) -> AttributedString {
        var out = AttributedString(piece)
        out.presentationIntent = nil
        let intent = run.inlinePresentationIntent ?? []
        // A chat keeps the line breaks people and models type.
        if intent.contains(.softBreak) || intent.contains(.lineBreak) { return AttributedString("\n") }
        if intent.contains(.inlineHTML), String(piece.characters).range(of: "^<br\\s*/?>$", options: [.regularExpression, .caseInsensitive]) != nil { return AttributedString("\n") }
        if let picture = run.imageURL {
            if out.characters.isEmpty { out = AttributedString("Picture") }
            out.imageURL = nil
            out.link = web(picture)
        } else if let link = run.link { out.link = web(link) }
        return out
    }
    /// Only http and https: an answer must not be able to dial, or to open a screen of this app.
    static func web(_ url: URL) -> URL? {
        guard let scheme = url.scheme?.lowercased(), scheme == "https" || scheme == "http", url.host?.isEmpty == false else { return nil }
        return url
    }
    private static func blocks(_ parent: Node) -> [MarkdownBlock] { parent.children.flatMap(block) }
    private static func block(_ node: Node) -> [MarkdownBlock] {
        switch node.kind {
        case .header(let level): return [.heading(level, node.text)]
        case .codeBlock(let language):
            var text = String(node.text.characters)
            if text.hasSuffix("\n") { text.removeLast() }
            return [.code(language: language?.split(separator: " ").first.map(String.init) ?? "", text: text)]
        case .thematicBreak: return [.rule]
        case .blockQuote: return [.quote(blocks(node))]
        case .orderedList, .unorderedList:
            var ordered = false
            if case .orderedList? = node.kind { ordered = true }
            return [.list(node.children.map { item($0, ordered) })]
        case .table(let columns):
            var table = Table(sides: columns.map { $0.alignment == .right ? .right : $0.alignment == .center ? .center : .left }, header: [], rows: [])
            for row in node.children {
                // An empty cell leaves no trace, so each one is put where its number says.
                var cells = [AttributedString](repeating: AttributedString(), count: columns.count)
                for cell in row.children { if case .tableCell(let at)? = cell.kind, cells.indices.contains(at) { cells[at] = cell.text } }
                if case .tableHeaderRow? = row.kind { table.header = cells } else { table.rows.append(cells) }
            }
            return [.table(table)]
        default:
            let own: [MarkdownBlock] = node.text.characters.isEmpty ? [] : [.paragraph(node.text)]
            return own + blocks(node)
        }
    }
    private static func item(_ node: Node, _ ordered: Bool) -> Item {
        var mark = "•"
        if ordered, case .listItem(let n)? = node.kind { mark = "\(n)." }
        var item = Item(mark: mark, done: nil, blocks: block(node))
        if case .paragraph(var text)? = item.blocks.first {
            let start = String(text.characters.prefix(4)).lowercased()
            if start == "[ ] " || start == "[x] " {
                text.removeSubrange(text.startIndex..<text.index(text.startIndex, offsetByCharacters: 4))
                item.done = start == "[x] "; item.blocks[0] = .paragraph(text)
            }
        }
        return item
    }

    /// Finishes what a growing text has begun, in its last paragraph.
    static func closed(_ text: String) -> String {
        let fences = text.components(separatedBy: "\n").filter { $0.trimmingCharacters(in: .whitespaces).hasPrefix("```") }.count
        guard fences % 2 == 0 else { return text }
        let start = text.range(of: "\n\n", options: .backwards)?.upperBound ?? text.startIndex
        let head = text[..<start]
        var tail = String(text[start...])
        // "Things:" and then a single dash is a list to come, not a heading.
        if let line = tail.range(of: "\n", options: .backwards), !tail[line.upperBound...].isEmpty,
           tail[line.upperBound...].allSatisfy({ "-=* ".contains($0) }) { tail = String(tail[..<line.lowerBound]) }
        if let open = tail.range(of: "!?\\[[^\\]\\n]*(\\]\\([^)\\n]*)?$", options: .regularExpression) {
            let label = tail[open].drop { "![".contains($0) }.prefix { $0 != "]" }
            tail.replaceSubrange(open, with: label)
        }
        for mark in ["`", "**", "~~"] {
            var count = 0, place = tail.startIndex
            while let found = tail.range(of: mark, range: place..<tail.endIndex) { count += 1; place = found.upperBound }
            guard count % 2 == 1 else { continue }
            if tail.hasSuffix(mark) { tail.removeLast(mark.count) } else {
                while tail.last?.isWhitespace == true { tail.removeLast() }
                // Half of a closing "**" has arrived.
                if mark == "**", tail.hasSuffix("*"), !tail.hasSuffix("**") { tail.removeLast() }
                tail += mark
            }
            // Marks inside unfinished code are only letters.
            if mark == "`" { break }
        }
        return head + tail
    }
}
