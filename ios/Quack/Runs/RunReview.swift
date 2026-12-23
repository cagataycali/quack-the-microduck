import QuackKit
import SwiftUI

/// How it went, in one tap, and what to remember about it. This is what makes a run useful for training.
struct RunReview: View {
    let shelf: RunShelf
    let run: Run
    let saved: (Run) -> Void
    /// Opens the next run of the list, to rate many in a row.
    let next: (() -> Void)?
    @State private var task: String
    @State private var note: String
    @State private var outcome: String
    @State private var saving = false
    @FocusState private var writing: Bool
    @Environment(AppModel.self) private var model

    init(shelf: RunShelf, run: Run, saved: @escaping (Run) -> Void, next: (() -> Void)?) {
        self.shelf = shelf; self.run = run; self.saved = saved; self.next = next
        _task = State(initialValue: run.task); _note = State(initialValue: run.note); _outcome = State(initialValue: run.outcome)
    }
    private var changed: Bool { task != run.task || note != run.note || outcome != run.outcome }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("How did it go?").font(.headline).accessibilityAddTraits(.isHeader)
            ViewThatFits(in: .horizontal) { HStack(spacing: 8) { choices }; VStack(spacing: 8) { choices } }
            field("What it should do", text: $task, prompt: "The task")
            field("Note", text: $note, prompt: "What happened? What should change?")
            if changed || next != nil {
                HStack(spacing: 10) {
                    if changed { Button { save(thenNext: false) } label: { wide("Save") }.buttonStyle(.glass) }
                    if let next {
                        if changed { Button { save(thenNext: true) } label: { wide("Save and next") }.buttonStyle(.glassProminent).tint(Theme.green).foregroundStyle(Theme.onGreen) }
                        else { Button(action: next) { wide("Next run") }.buttonStyle(.glass) }
                    }
                }
                .disabled(saving || (changed && task.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
            }
        }
        .padding(16).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        .animation(.snappy, value: changed)
        .toolbar { ToolbarItemGroup(placement: .keyboard) { if writing { Spacer(); Button("Done") { writing = false } } } }
    }
    private func wide(_ text: String) -> some View { Text(text).font(.headline).frame(maxWidth: .infinity, minHeight: 32) }
    @ViewBuilder private var choices: some View {
        ForEach(RunRating.all.filter { $0.id != "unrated" }) { r in
            let on = outcome == r.id
            Button { outcome = on ? "unrated" : r.id } label: {
                VStack(spacing: 5) { Image(systemName: r.symbol).font(.title3).foregroundStyle(on ? r.color : Theme.sub); Text(r.title).font(.subheadline.weight(on ? .semibold : .regular)).foregroundStyle(Theme.ink).fixedSize() }.padding(.horizontal, 10).padding(.vertical, 8)
                    .frame(maxWidth: .infinity, minHeight: 58).background(on ? r.color.opacity(0.16) : Theme.base, in: .rect(cornerRadius: 14))
                    .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(on ? r.color : .clear, lineWidth: 1.5) }
            }
            .buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
        }
        .haptic(.selection, trigger: outcome)
    }
    private func field(_ title: String, text: Binding<String>, prompt: String) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            Text(title).font(.footnote).foregroundStyle(Theme.sub)
            TextField(prompt, text: text, axis: .vertical).lineLimit(1...6).focused($writing).padding(12).background(Theme.base, in: .rect(cornerRadius: 12)).accessibilityLabel(title)
        }
    }
    private func save(thenNext: Bool) {
        writing = false; saving = true
        let after = next
        Task {
            defer { saving = false }
            do {
                let new = try await shelf.api.review(run.id, task: task.trimmingCharacters(in: .whitespacesAndNewlines), outcome: outcome, note: note)
                // The next run is taken from the list before this one may leave its filter.
                shelf.put(new)
                if thenNext, let after { after() } else { saved(new); task = new.task; note = new.note }
                model.say("Saved")
            } catch { model.say(error.localizedDescription, bad: true) }
        }
    }
}
