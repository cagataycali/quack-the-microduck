import QuackKit
import SwiftUI

/// Whether the ducks may move: one switch for everybody who is signed in, and for agents. Off also stops them.
/// A menu, so that a thumb that slips changes nothing.
struct DriveMotion: View {
    var ducks: [Duck]
    @Environment(AppModel.self) private var model
    @State private var asking: Asking?
    private struct Asking: Identifiable { let id = UUID(); var ids: [String] }

    var body: some View {
        let on = ducks.filter(\.canRelease), off = ducks.filter(\.canEnable)
        if !on.isEmpty || !off.isEmpty {
            Menu {
                if !on.isEmpty {
                    item("Switch motion off", on) { model.attempt { await model.flock?.halt(on.map(\.id), release: true) ?? "" } }
                }
                if !off.isEmpty {
                    item("Switch motion on", off) {
                        let ids = off.map(\.id)
                        // A person looks at a real duck before it may move.
                        if off.contains(where: \.isReal) { model.drive?.release(); asking = Asking(ids: ids) } else { model.enable(ids) }
                    }
                }
            } label: {
                Image(systemName: "power").foregroundStyle(off.isEmpty ? AnyShapeStyle(.tint) : AnyShapeStyle(Theme.amberText))
            }
            .accessibilityLabel("Motion").accessibilityValue(off.isEmpty ? "On" : on.isEmpty ? "Off" : "On for some")
            .sheet(item: $asking) { EnableSheet(ids: $0.ids) }
        }
    }
    private func item(_ title: LocalizedStringKey, _ meant: [Duck], _ act: @escaping () -> Void) -> some View {
        Button(action: act) {
            Text(title)
            Text(ducks.count > 1 ? meant.map(\.name).formatted(.list(type: .and)) : String(localized: "For everybody who is signed in"))
            Image(systemName: "power")
        }
    }
}
