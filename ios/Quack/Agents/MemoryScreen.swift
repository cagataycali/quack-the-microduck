import QuackKit
import SwiftUI

/// The notes every agent reads. Said with "remember that…" anywhere, or written here.
struct MemoryScreen: View {
    @Environment(Flock.self) private var flock
    var agents: AgentsModel
    @State private var text = ""
    @State private var search = ""
    @FocusState private var writing: Bool

    private var notes: [Note] {
        let all = agents.info?.notes.reversed() ?? []
        return search.isEmpty ? Array(all) : all.filter { $0.text.localizedStandardContains(search) }
    }
    private var full: Bool { agents.info.map { $0.notes.count >= $0.maxNotes } ?? false }
    var body: some View {
        List {
            ProblemSection(text: agents.problem)
            Section {
                HStack(alignment: .bottom) {
                    TextField("Something to remember", text: $text, axis: .vertical).lineLimit(1...5).focused($writing)
                    Button("Add", action: add).buttonStyle(.borderedProminent).buttonBorderShape(.capsule).font(.subheadline.weight(.semibold))
                        .disabled(agents.busy || full || text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            } footer: {
                Text(full ? "Memory is full. Delete a note first." : "Chat, voice, Telegram and the Thinker share these. You can also say “remember that…” to any of them.")
            }
            Section {
                ForEach(notes) { note in
                    VStack(alignment: .leading, spacing: 3) {
                        Text(note.text).textSelection(.enabled)
                        Text(Date(timeIntervalSince1970: note.ts), format: .dateTime.day().month().hour().minute()).font(.caption).foregroundStyle(Theme.sub)
                    }
                    .padding(.vertical, 2)
                    .swipeActions { Button("Forget", systemImage: "trash", role: .destructive) { forget(note) } }
                    .contextMenu {
                        Button("Copy", systemImage: "doc.on.doc") { UIPasteboard.general.string = note.text }
                        Button("Forget", systemImage: "trash", role: .destructive) { forget(note) }
                    }
                }
            } header: { if !notes.isEmpty { Text(search.isEmpty ? "\(notes.count) of \(agents.info?.maxNotes ?? 300)" : "\(notes.count) found") } }
        }
        .scrollDismissesKeyboard(.interactively)
        .animation(.default, value: notes)
        .overlay {
            if agents.info != nil, notes.isEmpty {
                if search.isEmpty { ContentUnavailableView("Nothing remembered yet", systemImage: "brain.head.profile").allowsHitTesting(false) } else { ContentUnavailableView.search(text: search) }
            }
        }
        .searchable(text: $search, prompt: "Search notes")
        .waits(for: agents)
        .navigationTitle("Memory").navigationBarTitleDisplayMode(.inline)
    }
    private func add() {
        let new = text
        Task { if await agents.change({ try await flock.api.remember(new) }) { text = ""; writing = false } }
    }
    private func forget(_ note: Note) { agents.act { try await flock.api.forget(note: note.id) } }
}
