import QuackKit
import SwiftUI

/// Everything about a duck's own health, body and software. Pushed inside another tab's NavigationStack.
struct CareScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        // Who is chosen, without reading how it is now.
        let about = flock.about.count == 1 ? flock.about.first : flock.about.first { $0.id == flock.open }
        Group {
            if let about { CareHome(about: about).id(about.id) } else { CareChooser() }
        }
        .navigationTitle("Care")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { DuckPicker() } }
        #if DEBUG
        .onAppear { if let id = UserDefaults.standard.string(forKey: "careDuck") { model.show(duck: id) } }
        #endif
    }
}

/// With the whole flock shown there is no one duck to look after yet.
private struct CareChooser: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        if flock.about.isEmpty {
            if flock.connection == .open { ContentUnavailableView("No ducks yet", systemImage: "heart", description: Text("Add a duck on the Flock tab. Its health and settings appear here.")) }
            else { ProgressView("Connecting…").frame(maxWidth: .infinity, maxHeight: .infinity).background(Theme.stage) }
        } else {
            List {
                Section {
                    ForEach(flock.ducks) { duck in
                        Button { withAnimation(.snappy) { model.show(duck: duck.id) } } label: {
                            HStack(spacing: 14) {
                                PixelDuck(shell: duck.color).frame(width: 40, height: 40)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(duck.name).font(.headline).foregroundStyle(Theme.ink)
                                    Text(CareAdvice.list(duck).first?.title ?? "All is well").font(.subheadline).foregroundStyle(Theme.sub)
                                }
                                Spacer(minLength: 8)
                                BatteryLabel(percent: duck.battery).font(.subheadline)
                                Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).accessibilityHidden(true)
                            }
                            .padding(.vertical, 6)
                        }
                    }
                } header: { Text("Who needs care?") }
                .listRowBackground(Theme.paper)
            }
            .scrollContentBackground(.hidden).background(Theme.stage)
        }
    }
}
