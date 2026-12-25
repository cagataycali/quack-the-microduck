import QuackKit
import SwiftUI

/// What an agent did with one of its tools: running, done or failed. Unfolds to what went in and what came back.
struct ToolCard: View {
    var tool: Part.Tool
    /// Leaves out the short result when the answer says the same below.
    var repeated = false
    @State private var open = false
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { withAnimation(.snappy) { open.toggle() } } label: {
                HStack(alignment: .firstTextBaseline, spacing: 9) {
                    state.frame(width: 18)
                    VStack(alignment: .leading, spacing: 3) {
                        ViewThatFits(in: .horizontal) {
                            HStack(alignment: .firstTextBaseline, spacing: 8) { name.lineLimit(1); Spacer(minLength: 8); status.lineLimit(1) }
                            VStack(alignment: .leading, spacing: 2) { name; status }
                        }
                        if !open, !repeated, tool.ok != nil, !short.isEmpty {
                            Text(short).font(.footnote).foregroundStyle(Theme.sub).lineLimit(2).multilineTextAlignment(.leading)
                        }
                    }
                    Image(systemName: "chevron.down").font(.caption2.weight(.bold)).foregroundStyle(Theme.sub).rotationEffect(.degrees(open ? 180 : 0))
                }
                .padding(.horizontal, 12).padding(.vertical, 11).frame(minHeight: 44).contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine).accessibilityHint(open ? "Hides the details" : "Shows the details")
            if open {
                VStack(alignment: .leading, spacing: 10) {
                    Divider()
                    if let input = tool.input, !input.isEmpty { part("Input") { ScrollView(.horizontal) { Text(input).font(.caption.monospaced()).textSelection(.enabled) } } }
                    if tool.ok == nil { Text("Waiting for a result…").font(.footnote).foregroundStyle(Theme.sub) }
                    else if !tool.text.isEmpty { part("Result") { MarkdownText(tool.text).font(.footnote) } }
                    else if tool.input?.isEmpty != false { Text("It returned nothing to read.").font(.footnote).foregroundStyle(Theme.sub) }
                }
                .padding(.horizontal, 12).padding(.bottom, 12)
            }
        }
        .background(Theme.base, in: .rect(cornerRadius: 14))
        .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(tool.ok == false ? Theme.amber.opacity(0.6) : Theme.line) }
        if !tool.images.isEmpty { Pictures(images: tool.images) }
    }
    private var short: String { MarkdownBlock.summary(tool.text) }
    private var name: some View { Text(tool.name.titled).font(.subheadline.weight(.semibold)) }
    private var status: some View {
        let time = tool.ms.map { $0 < 1000 ? "\(Int(near: $0)) ms" : String(format: "%.1f s", $0 / 1000) }
        return Text([tool.ok == nil ? "Running" : tool.ok == true ? "Done" : "Failed", time].compactMap { $0 }.joined(separator: " · "))
            .font(.caption).monospacedDigit().foregroundStyle(tool.ok == false ? Theme.amberText : Theme.sub)
    }
    @ViewBuilder private var state: some View {
        switch tool.ok {
        case nil: ProgressView().controlSize(.mini).accessibilityHidden(true)
        case true?: Image(systemName: "checkmark").font(.footnote.weight(.bold)).foregroundStyle(Theme.green).accessibilityHidden(true)
        case false?: Image(systemName: "exclamationmark.triangle.fill").font(.footnote).foregroundStyle(Theme.amberText).accessibilityHidden(true)
        }
    }
    private func part(_ title: LocalizedStringKey, @ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 4) { Text(title).font(.caption.weight(.semibold)).foregroundStyle(Theme.sub); content() }
    }
}

/// Why an agent did what comes next. One line until somebody wants to read it all.
struct ReasoningCard: View {
    var why: String
    @State private var open = false
    var body: some View {
        if !why.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            VStack(alignment: .leading, spacing: 0) {
                Button { withAnimation(.snappy) { open.toggle() } } label: {
                    HStack(alignment: .firstTextBaseline, spacing: 9) {
                        Image(systemName: "lightbulb.fill").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).frame(width: 18).accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 3) {
                            Text("Its reasoning").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.sub)
                            if !open { Text(MarkdownBlock.summary(why)).font(.footnote).foregroundStyle(Theme.sub).lineLimit(1) }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        Image(systemName: "chevron.down").font(.caption2.weight(.bold)).foregroundStyle(Theme.sub).rotationEffect(.degrees(open ? 180 : 0))
                    }
                    .padding(.horizontal, 12).padding(.vertical, 8).frame(minHeight: 44).contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityElement(children: .combine).accessibilityHint(open ? "Hides its reasoning" : "Shows its reasoning")
                if open { MarkdownText(why).font(.footnote).foregroundStyle(Theme.sub).padding(.leading, 39).padding(.trailing, 12).padding(.bottom, 12) }
            }
        }
    }
}
