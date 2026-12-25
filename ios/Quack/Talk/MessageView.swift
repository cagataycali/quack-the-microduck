import QuackKit
import SwiftUI

extension Channel {
    var name: String { rawValue.titled }
    var symbol: String {
        switch self {
        case .chat: "bubble.left.fill"
        case .voice: "waveform"
        case .telegram: "paperplane.fill"
        case .thinker: "lightbulb.fill"
        }
    }
}
extension Row {
    /// Who said it, and where.
    var source: String {
        switch (Channel(rawValue: channel), isPerson) {
        case (.telegram, true): "\(actor) · Telegram"
        case (.voice, true): duck.isEmpty ? "You · Voice" : "Heard by \(duck)"
        case (_, true): "You"
        case (let channel, false): [duck, channel?.name ?? self.channel.titled].filter { !$0.isEmpty }.joined(separator: " · ")
        }
    }
    var symbol: String { Channel(rawValue: channel)?.symbol ?? "circle.fill" }
}

/// One line of the conversation: what a person said, or what an agent said and did.
struct MessageView: View {
    @Environment(AppModel.self) private var model
    var entry: Conversation.Entry
    /// Says who and when. Left out while the same one goes on.
    var headed = true

    private var row: Row { entry.row }
    var body: some View {
        VStack(alignment: row.isPerson ? .trailing : .leading, spacing: 6) {
            if headed { header }
            if row.isPerson { question } else { AnswerView(entry: entry) }
        }
        .frame(maxWidth: .infinity, alignment: row.isPerson ? .trailing : .leading)
        .accessibilityElement(children: .contain)
    }
    private var header: some View {
        HStack(spacing: 5) {
            Image(systemName: row.symbol).font(.caption2).foregroundStyle(row.channel == "thinker" ? Theme.amber : Theme.green)
            Text(row.source).fontWeight(.semibold).foregroundStyle(Theme.ink)
            Text(row.date, format: .dateTime.hour().minute()).foregroundStyle(Theme.sub).monospacedDigit()
        }
        .font(.caption).lineLimit(1).padding(.horizontal, 4)
        .accessibilityElement(children: .combine)
    }
    @ViewBuilder private var question: some View {
        MarkdownText(row.text).foregroundStyle(Theme.ink)
            .padding(.horizontal, 14).padding(.vertical, 10)
            .background(entry.delivery == .failed ? Theme.base : Theme.mint, in: .rect(cornerRadius: 20))
            .opacity(entry.delivery == .sending ? 0.75 : 1)
            .contentShape(.contextMenuPreview, .rect(cornerRadius: 20))
            .contextMenu { LineMenu(text: row.text) }
            .padding(.leading, 48)
        ForEach(Array(row.parts.enumerated()), id: \.offset) { _, part in
            if case .pictures(let images) = part { Pictures(images: images).padding(.leading, 48) }
        }
        if entry.delivery == .failed {
            Menu {
                Button("Try again", systemImage: "arrow.clockwise") { model.chat.retry(entry.id) }
                Button("Delete", systemImage: "trash", role: .destructive) { withAnimation { model.chat.dismiss(entry.id) } }
            } label: {
                Label("Not sent", systemImage: "exclamationmark.circle.fill").font(.caption.weight(.semibold)).foregroundStyle(Theme.stop).frame(minHeight: 32)
            }
            .padding(.horizontal, 4).accessibilityHint("Try again or delete")
        }
    }
}

/// What an agent said and did. The one being written reads its words from the model, so the list stays still.
private struct AnswerView: View {
    @Environment(AppModel.self) private var model
    var entry: Conversation.Entry
    var body: some View {
        let live = entry.delivery == .answering ? model.chat.answer : nil
        let parts = live?.parts ?? entry.row.parts
        let growing = live?.state == .writing || live?.state == .waiting
        // Also an answer that broke off can end in the middle of a mark.
        let cut = live != nil && live?.state != .done || entry.row.kind == "interrupted"
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(parts.enumerated()), id: \.offset) { i, part in
                switch part {
                case .text(let text): words(text, growing: cut && i == parts.count - 1)
                case .reasoning(let why): ReasoningCard(why: why)
                case .tool(let tool): ToolCard(tool: tool, repeated: says(tool, parts, i))
                case .pictures(let images): Pictures(images: images)
                default: EmptyView()
                }
            }
            // A line without parts, or one that only carries tools, still has its own words.
            if live == nil, entry.row.kind != "tool", entry.row.kind != "interrupted", parts.said.isEmpty { words(entry.row.text, growing: false) }
            if entry.row.kind == "interrupted" { Label(entry.row.text, systemImage: "scissors").font(.footnote).foregroundStyle(Theme.sub).padding(.horizontal, 4) }
            if growing, !endsWithWords(parts) { Thinking(text: "Thinking…") }
            if case .failed(let why)? = live?.state { failure(why, received: live?.received == true) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
    @ViewBuilder private func words(_ text: String, growing: Bool) -> some View {
        if !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
            MarkdownText(text, growing: growing).foregroundStyle(Theme.ink)
                .padding(.horizontal, 4).padding(.vertical, 2)
                .contentShape(.contextMenuPreview, .rect(cornerRadius: 12))
                .contextMenu { LineMenu(text: text) }
        }
    }
    private func failure(_ why: String, received: Bool) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(why, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText)
            HStack {
                Button("Try again", systemImage: "arrow.clockwise") { model.chat.retry(entry.id) }.buttonStyle(.bordered).tint(Theme.green)
                // A message that never arrived has its own menu.
                if received { Button("Dismiss") { withAnimation { model.chat.dismiss(entry.id) } }.buttonStyle(.borderless).foregroundStyle(Theme.sub).padding(.horizontal, 8) }
            }
            .font(.subheadline)
        }
        .padding(12).frame(maxWidth: .infinity, alignment: .leading).background(Theme.cream, in: .rect(cornerRadius: 14))
    }
    private func endsWithWords(_ parts: [Part]) -> Bool { if case .text? = parts.last { return true }; return false }
    /// The words after a tool often repeat its result.
    private func says(_ tool: Part.Tool, _ parts: [Part], _ i: Int) -> Bool {
        guard tool.ok != nil else { return false }
        var next = i + 1 < parts.count ? "" : entry.row.text
        if i + 1 < parts.count, case .text(let text) = parts[i + 1] { next = text }
        return tool.text.trimmingCharacters(in: .whitespacesAndNewlines) == next.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

struct Thinking: View {
    var text: String
    var body: some View {
        Label { Text(text) } icon: { Image(systemName: "ellipsis").symbolEffect(.variableColor.iterative.dimInactiveLayers, options: .repeating) }
            .font(.subheadline).foregroundStyle(Theme.sub).padding(.horizontal, 4).padding(.vertical, 4)
            .accessibilityAddTraits(.updatesFrequently)
    }
}

/// What can be done with something that was said.
private struct LineMenu: View {
    @Environment(AppModel.self) private var model
    var text: String
    var body: some View {
        Button("Copy", systemImage: "doc.on.doc") { UIPasteboard.general.string = text }
        ShareLink(item: text)
        Button("Remember this", systemImage: "brain.head.profile") {
            guard let api = model.flock?.api else { return }
            model.attempt { _ = try await api.remember(text); return "Saved as a note" }
        }
    }
}
