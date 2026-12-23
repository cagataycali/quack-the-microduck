import QuackKit
import SwiftUI

/// Markdown as the agents write it: headings, lists, tables, code and links. Links open only when they are tapped.
struct MarkdownText: View {
    let blocks: [MarkdownBlock]
    /// `growing`: the text is still being written.
    init(_ text: String, growing: Bool = false) { blocks = growing ? MarkdownBlock.read(text, growing: true) : Self.read(text) }
    var body: some View { Blocks(blocks: blocks).tint(Theme.green) }

    private final class Box { let blocks: [MarkdownBlock]; init(_ b: [MarkdownBlock]) { blocks = b } }
    private static let kept: NSCache<NSString, Box> = { let c = NSCache<NSString, Box>(); c.countLimit = 600; return c }()
    /// A line is read once, however often it is drawn.
    private static func read(_ text: String) -> [MarkdownBlock] {
        if let box = kept.object(forKey: text as NSString) { return box.blocks }
        let blocks = MarkdownBlock.read(text)
        kept.setObject(Box(blocks), forKey: text as NSString)
        return blocks
    }

    fileprivate struct Blocks: View {
        var blocks: [MarkdownBlock]
        var body: some View {
            VStack(alignment: .leading, spacing: 9) { ForEach(blocks.indices, id: \.self) { Block(block: blocks[$0]) } }
        }
    }
    fileprivate struct Block: View {
        var block: MarkdownBlock
        var body: some View {
            switch block {
            case .heading(let level, let text):
                Text(text).font(level == 1 ? .title3.bold() : level == 2 ? .headline : .subheadline.bold()).fontDesign(.rounded)
                    .padding(.top, 3).accessibilityAddTraits(.isHeader)
            case .paragraph(let text): Text(text).fixedSize(horizontal: false, vertical: true)
            case .code(let language, let text): CodeBlock(language: language, text: text)
            case .quote(let blocks):
                Blocks(blocks: blocks).foregroundStyle(Theme.sub).padding(.leading, 12)
                    .overlay(alignment: .leading) { Capsule().fill(Theme.line).frame(width: 3) }
            case .list(let items):
                VStack(alignment: .leading, spacing: 5) {
                    ForEach(items.indices, id: \.self) { i in
                        HStack(alignment: .firstTextBaseline, spacing: 7) {
                            if let done = items[i].done {
                                Image(systemName: done ? "checkmark.circle.fill" : "circle").foregroundStyle(done ? Theme.green : Theme.sub)
                                    .font(.subheadline).accessibilityLabel(done ? "Done" : "Not done")
                            } else { Text(items[i].mark).monospacedDigit().foregroundStyle(Theme.sub).frame(minWidth: 14, alignment: .trailing) }
                            Blocks(blocks: items[i].blocks)
                        }
                    }
                }
            case .table(let table):
                // A small table fills the width; a wide one scrolls.
                ViewThatFits(in: .horizontal) {
                    TableGrid(table: table)
                    ScrollView(.horizontal) { TableGrid(table: table) }.scrollIndicators(.visible)
                }
                .background(Theme.base, in: .rect(cornerRadius: 12)).clipShape(.rect(cornerRadius: 12))
                .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(Theme.line) }
            case .rule: Divider().padding(.vertical, 2)
            }
        }
    }
    fileprivate struct TableGrid: View {
        var table: MarkdownBlock.Table
        var body: some View {
            Grid(alignment: .topLeading, horizontalSpacing: 0, verticalSpacing: 0) {
                row(table.header, bold: true)
                ForEach(table.rows.indices, id: \.self) { i in
                    Divider()
                    row(table.rows[i], bold: false)
                }
            }
            .font(.subheadline)
        }
        private func row(_ cells: [AttributedString], bold: Bool) -> some View {
            GridRow {
                ForEach(cells.indices, id: \.self) { i in
                    let side = table.sides.indices.contains(i) ? table.sides[i] : .left
                    AtMost(width: 200) { Text(cells[i]).fontWeight(bold ? .semibold : nil).monospacedDigit() }
                        .padding(.horizontal, 12).padding(.vertical, 8)
                        .gridColumnAlignment(side == .right ? .trailing : side == .center ? .center : .leading)
                }
            }
        }
    }
    fileprivate struct CodeBlock: View {
        var language, text: String
        @State private var copied = false
        var body: some View {
            VStack(alignment: .leading, spacing: 0) {
                HStack {
                    Text(language.isEmpty ? "Code" : language).font(.caption).foregroundStyle(Theme.sub)
                    Spacer()
                    Button(copied ? "Copied" : "Copy", systemImage: copied ? "checkmark" : "doc.on.doc") {
                        UIPasteboard.general.string = text; copied = true
                        Task { try? await Task.sleep(for: .seconds(1.8)); copied = false }
                    }
                    .font(.caption.weight(.medium)).buttonStyle(.plain).foregroundStyle(Theme.green)
                    .frame(minHeight: 36).contentShape(.rect).haptic(.success, trigger: copied) { $1 }
                }
                .padding(.horizontal, 12)
                Divider()
                ScrollView(.horizontal) { Text(text).font(.footnote.monospaced()).padding(12).fixedSize() }
            }
            .background(Theme.base, in: .rect(cornerRadius: 12))
            .overlay { RoundedRectangle(cornerRadius: 12).strokeBorder(Theme.line) }
        }
    }
}

/// Lets a text be as wide as it wants up to a limit, and wraps it there.
struct AtMost: Layout {
    var width: CGFloat
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        guard let view = subviews.first else { return .zero }
        let free = view.sizeThatFits(.unspecified)
        return free.width <= width ? free : view.sizeThatFits(.init(width: width, height: nil))
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: .init(bounds.size))
    }
}
