import QuackKit
import SwiftUI

/// What the chosen ducks can already do, in rows of three as in the App Store.
struct KnownMoves: View {
    @Environment(Flock.self) private var flock
    @Environment(\.dynamicTypeSize) private var size
    var library: MovesLibrary
    var open: (MoveTopic) -> Void

    var body: some View {
        let ducks = flock.chosen, known = KnownMove.all(of: ducks)
        VStack(alignment: .leading, spacing: 12) {
            MovesHeading(title: heading(ducks), detail: known.isEmpty ? nil : "\(known.count)")
            MovesNotice()
            if known.isEmpty { empty(ducks).padding(.horizontal, 20) } else {
                let tall = size.isAccessibilitySize ? 1 : 3
                let columns = stride(from: 0, to: known.count, by: tall).map { Array(known[$0..<min($0 + tall, known.count)]) }
                ScrollView(.horizontal) {
                    HStack(alignment: .top, spacing: 14) {
                        ForEach(columns, id: \.first?.id) { column in
                            VStack(spacing: 0) {
                                ForEach(column) { one in
                                    KnownRow(known: one, ducks: ducks, library: library, open: open)
                                    if one.id != column.last?.id { Divider().padding(.leading, 86) }
                                }
                            }
                            .background(Theme.paper, in: .rect(cornerRadius: Theme.radius + 4, style: .continuous))
                            .containerRelativeFrame(.horizontal) { width, _ in min(420, columns.count > 1 ? width * 0.88 : width) }
                        }
                    }
                    .scrollTargetLayout()
                }
                .scrollTargetBehavior(.viewAligned)
                .scrollIndicators(.hidden)
                .contentMargins(.horizontal, 20, for: .scrollContent)
            }
        }
    }
    private func heading(_ ducks: [About]) -> LocalizedStringKey {
        ducks.count == 1 ? "\(ducks[0].name) knows" : "Your ducks know"
    }
    @ViewBuilder private func empty(_ ducks: [About]) -> some View {
        let text: LocalizedStringKey = ducks.isEmpty ? "Choose a duck to see what it knows."
            : ducks.allSatisfy({ flock.calm.duck($0.id)?.online != true }) ? "An offline duck does not say what it knows."
            : "Nothing learned yet. Pick a move from the library and teach it."
        HStack(spacing: 14) {
            PixelDuck().frame(width: 40, height: 40)
            Text(text).font(.subheadline).foregroundStyle(Theme.sub)
        }
        .frame(maxWidth: .infinity, alignment: .leading).padding(18)
        .background(Theme.paper, in: .rect(cornerRadius: Theme.radius + 4, style: .continuous))
    }
}

/// The shared notice, without the gap an empty one leaves.
private struct MovesNotice: View {
    @Environment(Flock.self) private var flock
    var body: some View {
        if !DriveNotice.all(flock.calm.targets).isEmpty { ControlsNotice(showsRelease: false).padding(.horizontal, 20) }
    }
}

private struct KnownRow: View {
    var known: KnownMove
    var ducks: [About]
    var library: MovesLibrary
    var open: (MoveTopic) -> Void
    @Environment(\.dynamicTypeSize) private var size
    @State private var forgetting = false

    private var topic: MoveTopic {
        guard let origin = known.move.origin else { return .own(known) }
        let repo = String(origin.id.prefix { $0 != "#" })
        // The gallery knows more about it, such as its author's likes; the name stays the one the duck uses.
        if var card = library.gallery?.moves.first(where: { $0.repo == repo }) { card.id = origin.id; card.title = known.move.label; return .published(card) }
        return GalleryMove(known.move, clip: library.clip(repo)).map(MoveTopic.published) ?? .own(known)
    }
    private var clip: Clip? { known.move.origin.flatMap { library.clip(String($0.id.prefix { $0 != "#" })) } }

    var body: some View {
        let big = size.isAccessibilitySize
        let row = big ? AnyLayout(VStackLayout(alignment: .leading, spacing: 12)) : AnyLayout(HStackLayout(spacing: 14))
        row {
            Button { open(topic) } label: {
                HStack(spacing: 14) {
                    FilmView(clip: clip, plays: false, width: 240, name: known.move.label).frame(width: 58, height: 58).clipShape(.rect(cornerRadius: 14, style: .continuous))
                    VStack(alignment: .leading, spacing: 3) {
                        Text(known.move.label).font(.body.weight(.semibold)).foregroundStyle(Theme.ink).lineLimit(2)
                        Text(known.move.facts).font(.footnote).foregroundStyle(Theme.sub).lineLimit(big ? nil : 3).fixedSize(horizontal: false, vertical: true)
                        if let detail { Text(detail).font(.footnote.weight(.medium)).foregroundStyle(known.trusted ? Theme.sub : Theme.amberText).lineLimit(big ? nil : 2).fixedSize(horizontal: false, vertical: true) }
                    }
                    .multilineTextAlignment(.leading)
                    Spacer(minLength: 0)
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityHint("Opens the move")
            RunMoveButton(title: known.move.label, versions: known.versions, seated: nil) { RunLabel(running: $0) }.buttonStyle(.plain)
        }
        .padding(14)
        .contextMenu {
            Button("About this move", systemImage: "info.circle") { open(topic) }
            Button("Forget", systemImage: "trash", role: .destructive) { forgetting = true }
        }
        .modifier(ForgetMove(asking: $forgetting, title: known.move.label, versions: known.versions))
    }
    private var detail: String? {
        let who = ducks.count > 1 && known.versions.count < ducks.count ? ducks.filter { known.versions[$0.id] != nil }.map(\.name).formatted(.list(type: .and)) + " only" : nil
        let all = [known.trusted ? nil : "Fell in its rehearsal", who].compactMap { $0 }
        return all.isEmpty ? nil : all.joined(separator: " · ")
    }
}

struct MovesHeading: View {
    var title: LocalizedStringKey
    var detail: String?
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title).font(.title2.bold()).fontDesign(.rounded).accessibilityAddTraits(.isHeader)
            if let detail { Text(detail).font(.subheadline).foregroundStyle(Theme.sub).monospacedDigit().contentTransition(.numericText()) }
            Spacer(minLength: 0)
        }
        .padding(.horizontal, 20)
    }
}
