import QuackKit
import SwiftUI

/// Two taps to a simulated duck; a real one needs its address and the code from its card.
struct AddDuckSheet: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    @State private var book: DuckBook?
    @State private var busy = false
    @State private var error = ""
    @State private var real = false

    private var preview: Bool { model.settings?.preview == true }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    let next = DuckForm.suggested(beside: book?.ducks ?? [])
                    Button { Task { await addSimulated(next) } } label: {
                        choice("Simulated duck", "Practise without a robot. \(next.name) joins at once; rename it any time.", badge: next.color, symbol: nil) {
                            if busy { ProgressView() } else { Image(systemName: "plus.circle.fill").font(.title2).foregroundStyle(Theme.green) }
                        }
                    }
                    .disabled(busy || book == nil)
                    Button { real = true } label: {
                        choice("Real MicroDuck", preview ? "This local preview runs simulated ducks only. Add real ones on a deployed dashboard." : "Needs its address on your network and the setup code on its card.",
                               badge: nil, symbol: "qrcode") { Image(systemName: "chevron.right").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.sub) }
                    }
                    .disabled(preview || book == nil)
                    .opacity(preview ? 0.6 : 1)
                    if !error.isEmpty { Label(error, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText).frame(maxWidth: .infinity, alignment: .leading) }
                    Text("People and agents call a duck by its name, so each name is used once.").font(.footnote).foregroundStyle(Theme.sub).frame(maxWidth: .infinity, alignment: .leading)
                }
                .buttonStyle(.plain)
                .padding(20)
            }
            .navigationTitle("Add a duck")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
            .navigationDestination(isPresented: $real) { DuckForms(id: nil, book: book, close: { dismiss() }) }
        }
        .presentationDetents(real ? [.large] : [.medium, .large])
        .task {
            do { book = try await flock.api.duckBook() } catch { self.error = error.localizedDescription }
            #if DEBUG
            if UserDefaults.standard.bool(forKey: "real") { real = true }
            #endif
        }
    }
    private func addSimulated(_ form: DuckForm) async {
        busy = true; error = ""
        defer { busy = false }
        do {
            let id = try await flock.api.addDuck(form)
            // Someone who looked at one duck goes on with the new one.
            if flock.focus != nil { model.show(duck: id) }
            model.say("\(form.name) joined the flock"); dismiss()
        } catch { self.error = error.localizedDescription }
    }
    private func choice(_ title: LocalizedStringKey, _ text: String, badge: Shell?, symbol: String?, @ViewBuilder _ end: () -> some View) -> some View {
        HStack(spacing: 14) {
            if let badge { DuckBadge(color: badge, size: 52) } else if let symbol {
                Image(systemName: symbol).font(.title2).foregroundStyle(Theme.green).frame(width: 52, height: 52).background(Theme.mint, in: .circle).accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.headline).fontDesign(.rounded).foregroundStyle(Theme.ink)
                Text(text).font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
            end()
        }
        .padding(16)
        .background(Theme.base, in: .rect(cornerRadius: Theme.radius))
        .contentShape(.rect(cornerRadius: Theme.radius))
    }
}

/// Changes or removes a duck that is already there.
struct DuckEditor: View {
    @Environment(Flock.self) private var flock
    @Environment(\.dismiss) private var dismiss
    let id: String
    @State private var book: DuckBook?
    @State private var error = ""
    var body: some View {
        NavigationStack {
            Group {
                if let book, book.ducks.contains(where: { $0.id == id }) {
                    DuckForms(id: id, book: book, close: { dismiss() })
                } else if book != nil || !error.isEmpty {
                    ContentUnavailableView("Not available", systemImage: "bird", description: Text(error.isEmpty ? "That duck is not on this dashboard any more." : error))
                        .navigationTitle("Duck settings").navigationBarTitleDisplayMode(.inline)
                } else { ProgressView() }
            }
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
        }
        .task { do { book = try await flock.api.duckBook() } catch { self.error = error.localizedDescription } }
    }
}
