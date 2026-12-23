import QuackKit
import SwiftUI

/// The ducks that know a move: run it now, what stands in the way and the button that helps, or forget it.
struct KnowsCard: View {
    @Environment(Flock.self) private var flock
    var title: String
    var versions: [String: Move]
    var seated: Bool?
    /// The version on the Hub, to tell an old one.
    var newest: String?
    /// It was taught a moment ago.
    var fresh = false
    @State private var forgetting = false

    var body: some View {
        let ducks = flock.calm.ducks.filter { versions[$0.id] != nil }
        MoveCard {
            HStack {
                Text(fresh ? "Try it now" : ducks.count == 1 ? "\(ducks[0].name) knows it" : "\(ducks.count) ducks know it")
                    .font(.headline).fontDesign(.rounded).accessibilityAddTraits(.isHeader)
                Spacer()
                Menu {
                    Button("Forget it", systemImage: "trash", role: .destructive) { forgetting = true }
                } label: {
                    Image(systemName: "ellipsis").font(.body.weight(.semibold)).foregroundStyle(Theme.sub).frame(width: 44, height: 32).contentShape(.rect)
                }
                .accessibilityLabel("More")
            }
            VStack(spacing: 12) {
                ForEach(ducks) { duck in
                    KnowsRow(title: title, duck: duck, move: versions[duck.id]!, seated: seated, newest: newest)
                    if duck.id != ducks.last?.id { Divider() }
                }
            }
            if ducks.count > 1 {
                RunMoveButton(title: title, versions: versions, seated: seated) { running in
                    Text(running ? "Running…" : "Run on every duck that can").font(.body.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 34)
                }
                .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.green)
            }
        }
        .modifier(ForgetMove(asking: $forgetting, title: title, versions: versions))
    }
}

private struct KnowsRow: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dynamicTypeSize) private var size
    var title: String
    var duck: Duck
    var move: Move
    var seated: Bool?
    var newest: String?

    var body: some View {
        let check = MoveCheck(duck, move: move, seated: seated)
        let row = size.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 8)) : AnyLayout(HStackLayout(spacing: 12))
        row { words(check).frame(maxWidth: .infinity, alignment: .leading); button(check) }
    }
    private func words(_ check: MoveCheck) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 6) {
                StatusDot(online: duck.live.online, warn: duck.mood.warn)
                Text(duck.name).font(.body.weight(.semibold))
                Text(duck.isReal ? "Real" : "Simulated").font(.caption).foregroundStyle(Theme.sub)
            }
            Text(detail(check)).font(.footnote).foregroundStyle(move.trusted ? Theme.sub : Theme.amberText)
        }
        .accessibilityElement(children: .combine)
    }
    private func detail(_ check: MoveCheck) -> String {
        switch check {
        case .blocked(let why): return why
        case .stand: return "It sits, and this move starts standing."
        case .sit: return "This move starts sitting."
        case .enable: return "Its controls are off."
        default:
            if duck.live.control.effect == move.name { return "Running now" }
            if !move.trusted { return "Fell in its rehearsal" }
            return newest.map { $0 != move.origin?.sha } == true ? "Knows an earlier version" : move.facts
        }
    }
    @ViewBuilder private func button(_ check: MoveCheck) -> some View {
        switch check {
        case .stand: help("Stand up") { seat("stand") }
        case .sit: help("Sit down") { seat("sit") }
        case .enable, .blocked: DuckHelp(duck: duck, way: DriveNotice.all([duck]).first?.way)
        default:
            RunMoveButton(title: title, versions: [duck.id: move], seated: seated) { running in
                Text(running ? "Running…" : "Run").font(.subheadline.weight(.bold)).padding(.horizontal, 6).frame(minHeight: 28)
            }
            .buttonStyle(.borderedProminent).buttonBorderShape(.capsule).tint(Theme.green).foregroundStyle(Theme.onGreen)
        }
    }
    private func help(_ title: LocalizedStringKey, _ act: @escaping () -> Void) -> some View {
        Button(action: act) { Text(title).font(.subheadline.weight(.semibold)).frame(minHeight: 28) }
            .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.green)
    }
    private func seat(_ name: String) { model.attempt { try await flock.send("seat", ["name": .string(name)], ids: [duck.id]) } }
}

/// The button that helps a duck which cannot do anything now, with the same steps as the notice on every other screen.
struct DuckHelp: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var duck: Duck
    var way: DriveNotice.Way?
    @State private var checking = false
    @State private var busy = false

    var body: some View {
        if let way {
            Button { act(way) } label: { Text(name(way)).font(.subheadline.weight(.semibold)).frame(minHeight: 28) }
                .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.green).disabled(busy)
                .sheet(isPresented: $checking) { EnableSheet(ids: [duck.id]) }
        }
    }
    private func name(_ way: DriveNotice.Way) -> LocalizedStringKey {
        switch way {
        case .enable: duck.isReal ? "Enable" : "Resume"
        case .takeBack: "Take back"
        case .takeOver: "Take over"
        case .endGame: "End game"
        case .getUp: "Get up"
        case .start: "Start"
        case .openCare: "Open Care"
        }
    }
    private func act(_ way: DriveNotice.Way) {
        let id = duck.id
        switch way {
        case .enable, .takeBack, .takeOver:
            if duck.isReal { checking = true } else { run { try await flock.enable(ids: [id]) } }
        case .endGame: run { try await flock.send("play", ["on": false], to: { _ in true }, ids: [id]) }
        case .getUp, .start: run { try await flock.api.getUp(id, peer: flock.peer) }
        case .openCare: model.show(duck: id); model.go(.care)
        }
    }
    private func run(_ job: @escaping @MainActor () async throws -> String) {
        busy = true
        model.attempt { defer { busy = false }; return try await job() }
    }
}
extension MoveLesson {
    /// What helps a duck that cannot learn now. Learning needs no controls, so enabling them is not among it.
    func way(_ duck: Duck) -> DriveNotice.Way? {
        switch self {
        case .asleep: .openCare
        case .down: duck.fallen ? .getUp : .start
        case .playing: .endGame
        default: nil
        }
    }
}
