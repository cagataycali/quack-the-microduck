import QuackKit
import SwiftUI

@main
struct QuackApp: App {
    @State private var model = AppModel.shared
    @Environment(\.scenePhase) private var phase
    @AppStorage(AppPreferences.appearanceKey, store: AppPreferences.store) private var appearance = AppPreferences.Appearance.system
    init() { WatchLink.shared.start() }
    var body: some Scene {
        WindowGroup {
            RootView()
                .environment(model)
                .tint(Theme.green)
                .preferredColorScheme(appearance.scheme)
                .siriLink(model)
                .onOpenURL { model.open($0) }
                .onChange(of: phase) { _, now in model.active(now) }
        }
    }
}
