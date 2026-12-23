import QuackKit
import SwiftUI

/// What a move's page is about: something published, or something a duck knows that nobody published.
enum MoveTopic: Hashable, Identifiable {
    case published(GalleryMove)
    case own(KnownMove)
    var id: String { switch self { case .published(let card): card.id; case .own(let known): "own " + known.id } }
}

/// One card of a page.
struct MoveCard<Content: View>: View {
    var title: LocalizedStringKey?
    @ViewBuilder var content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            if let title { Text(title).font(.headline).fontDesign(.rounded).accessibilityAddTraits(.isHeader) }
            content
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(18)
        .background(Theme.paper, in: .rect(cornerRadius: Theme.radius + 4, style: .continuous))
    }
}

/// A sentence that needs attention, with a symbol.
struct MoveNote: View {
    var text: String
    var symbol = "exclamationmark.triangle.fill"
    var bad = true
    var body: some View {
        Label { Text(text).fixedSize(horizontal: false, vertical: true) } icon: { Image(systemName: symbol) }
            .font(.subheadline)
            .foregroundStyle(bad ? Theme.amberText : Theme.sub)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(bad ? Theme.cream : Theme.base, in: .rect(cornerRadius: 14, style: .continuous))
    }
}

/// Small text on a card's picture.
struct FilmTag: View {
    var text: LocalizedStringKey
    var symbol: String
    var body: some View {
        Label(text, systemImage: symbol)
            .font(.caption2.weight(.semibold)).labelStyle(.titleAndIcon)
            .padding(.horizontal, 8).padding(.vertical, 4)
            .background(.ultraThinMaterial, in: .capsule)
    }
}

/// Runs a move on ducks that know it, after the usual checks. Asks before a real duck does something it fell over with.
struct RunMoveButton<Label: View>: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var title: String
    /// By duck: the same move may have another name or version on each.
    var versions: [String: Move]
    var seated: Bool?
    @ViewBuilder var label: (_ running: Bool) -> Label
    @State private var asking = false

    private var able: [Duck] { versions.keys.sorted().compactMap(flock.duck).filter { MoveCheck($0, move: versions[$0.id], seated: seated).canRun } }
    private var risky: [Duck] { able.filter { MoveCheck($0, move: versions[$0.id], seated: seated) == .ask } }
    private var running: Bool { versions.contains { id, move in flock.calm.duck(id)?.control.effect == move.name } }

    var body: some View {
        Button { if risky.isEmpty { run() } else { asking = true } } label: { label(running) }
            .disabled(able.isEmpty || running)
            .accessibilityLabel(running ? Text("\(title) is running") : Text("Run \(title)"))
            .confirmationDialog("\(title) fell over in its rehearsal", isPresented: $asking, titleVisibility: .visible) {
                Button("Run it on \(risky.map(\.name).formatted(.list(type: .and))) anyway", role: .destructive) { run() }
            } message: { Text("Clear the floor and stay close. Stop is always at the bottom of the screen.") }
    }
    private func run() {
        let ducks = able
        model.attempt {
            var said: [String] = []
            for (name, some) in Dictionary(grouping: ducks, by: { versions[$0.id]!.name }).sorted(by: { $0.key < $1.key }) {
                said.append(try await flock.send("move", ["name": .string(name)], ids: some.map(\.id)))
            }
            return said.joined(separator: " ")
        }
    }
}

/// "Run" as the App Store writes "Get".
struct RunLabel: View {
    var running: Bool
    @Environment(\.isEnabled) private var enabled
    var body: some View {
        ZStack {
            Text("Run").font(.subheadline.weight(.bold)).opacity(running ? 0 : 1)
            if running { ProgressView().controlSize(.small) }
        }
        .foregroundStyle(enabled || running ? Theme.green : Theme.sub.opacity(0.6))
        .padding(.horizontal, 18).frame(minHeight: 32)
        .background(Theme.mint.opacity(enabled || running ? 1 : 0.5), in: .capsule)
        .frame(minWidth: 44, minHeight: 44)
        .contentShape(.rect)
    }
}

/// Asks, then makes a duck forget a move.
struct ForgetMove: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Binding var asking: Bool
    var title: String
    var versions: [String: Move]
    func body(content: Content) -> some View {
        content.confirmationDialog("Forget \(title)?", isPresented: $asking, titleVisibility: .visible) {
            ForEach(versions.keys.sorted().compactMap(flock.duck)) { duck in
                Button(versions.count > 1 ? "\(duck.name) forgets it" : "Forget it", role: .destructive) { forget([duck.id]) }
            }
            if versions.count > 1 { Button("All of them forget it", role: .destructive) { forget(versions.keys.sorted()) } }
        } message: { Text("A published move can be learned again from the library.") }
    }
    private func forget(_ ids: [String]) {
        model.attempt {
            var said: [String] = [], failed: [String] = []
            for id in ids {
                do { said.append(try await flock.api.forget(move: versions[id]!.name, duck: id)) } catch { failed.append("\(flock.duck(id)?.name ?? id): \(error.localizedDescription)") }
            }
            if !failed.isEmpty { throw QuackError.refused((said + failed).joined(separator: ". ")) }
            return said.joined(separator: ". ")
        }
    }
}

extension String {
    /// With a capital, whatever the dashboard began it with.
    var sentence: String { prefix(1).uppercased() + dropFirst() }
}
