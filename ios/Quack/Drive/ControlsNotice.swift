import QuackKit
import SwiftUI

/// Why the chosen ducks cannot move, and the one button that helps: enable, take over, get up, end the game or open Care.
/// When this phone holds a real duck it offers to release it. Otherwise it is empty.
struct ControlsNotice: View {
    /// Also say that this phone has the controls, with a way to let go of them.
    var showsRelease = true
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var asking: Asking?
    @State private var busy = false
    private struct Asking: Identifiable { let id = UUID(); var ids: [String] }

    var body: some View {
        let targets = flock.calm.targets, held = targets.filter(\.live.control.holding)
        VStack(spacing: 8) {
            if targets.isEmpty {
                row(flock.about.isEmpty ? "Waiting for the dashboard" : "Choose a duck first", symbol: "bird")
            }
            ForEach(DriveNotice.all(targets)) { notice in
                row(notice.reason, detail: detail(notice, among: targets.count), symbol: symbol(notice.way)) {
                    if let way = notice.way {
                        Button { help(notice, way) } label: { Text(name(notice, way)).font(.subheadline.weight(.semibold)).lineLimit(1) }
                            .buttonStyle(.glassProminent).disabled(busy)
                    }
                }
            }
            if showsRelease, !held.isEmpty {
                row(targets.count > 1 ? "You control \(held.map(\.name).formatted(.list(type: .and)))" : "You have the controls",
                    detail: held.allSatisfy(\.live.control.keep) ? "They stay on until you release them." : nil, symbol: "hand.raised.fill") {
                    Button("Release") { release(held.map(\.id)) }.font(.subheadline.weight(.semibold)).buttonStyle(.glass).disabled(busy)
                }
            }
        }
        .animation(.snappy, value: DriveNotice.all(targets).map(\.id))
        .sheet(item: $asking) { EnableSheet(ids: $0.ids) }
    }

    private func row(_ reason: String, detail: String? = nil, symbol: String, @ViewBuilder button: () -> some View = { EmptyView() }) -> some View {
        HStack(spacing: 12) {
            Image(systemName: symbol).font(.body.weight(.semibold)).foregroundStyle(Theme.amberText).frame(width: 24).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 1) {
                Text(reason).font(.subheadline.weight(.medium)).fixedSize(horizontal: false, vertical: true)
                if let detail, !detail.isEmpty { Text(detail).font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .accessibilityElement(children: .combine)
            button()
        }
        .padding(.leading, 14).padding(.trailing, 10).padding(.vertical, 9).frame(minHeight: 54)
        .glassEffect(.regular.tint(Theme.pane), in: .rect(cornerRadius: Theme.radius))
        .transition(.opacity.combined(with: .scale(scale: 0.96)))
    }
    private func detail(_ notice: DriveNotice, among count: Int) -> String {
        [count > 1 ? notice.ducks.map(\.name).formatted(.list(type: .and)) : "", notice.detail].filter { !$0.isEmpty }.joined(separator: " · ")
    }
    private func symbol(_ way: DriveNotice.Way?) -> String {
        switch way {
        case .enable: "lock.fill"
        case .takeBack, .takeOver: "person.2.fill"
        case .endGame: "gamecontroller.fill"
        case .getUp: "figure.fall"
        case .start: "power"
        case .openCare: "stethoscope"
        case nil: "exclamationmark.triangle.fill"
        }
    }
    private func name(_ notice: DriveNotice, _ way: DriveNotice.Way) -> LocalizedStringKey {
        switch way {
        case .enable: notice.asksFirst ? "Enable" : "Resume"
        case .takeBack: "Take back"
        case .takeOver: "Take over"
        case .endGame: "End game"
        case .getUp: "Get up"
        case .start: "Start"
        case .openCare: "Open Care"
        }
    }

    private func help(_ notice: DriveNotice, _ way: DriveNotice.Way) {
        let ids = notice.helps.map(\.id)
        switch way {
        case .enable, .takeBack, .takeOver:
            if notice.asksFirst { model.drive?.release(); asking = Asking(ids: ids) } else { model.enable(ids) }
        case .endGame: run { try await flock.send("play", ["on": false], to: { $0.live.online && !$0.live.games.isEmpty }, ids: ids) }
        case .getUp, .start:
            run {
                var said: [String] = []
                for id in ids { said.append(try await flock.api.getUp(id, peer: flock.peer)) }
                return said.joined(separator: ". ")
            }
        case .openCare: model.show(duck: ids[0]); model.go(.care)
        }
    }
    private func release(_ ids: [String]) { run { await flock.halt(ids, release: true) } }
    private func run(_ job: @escaping @MainActor () async throws -> String) {
        busy = true
        model.attempt { defer { busy = false }; return try await job() }
    }
}
