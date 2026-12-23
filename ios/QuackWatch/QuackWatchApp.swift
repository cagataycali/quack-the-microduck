import QuackKit
import SwiftUI

@main
struct QuackWatchApp: App {
    private let link = PhoneLink.shared
    @Environment(\.scenePhase) private var phase
    var body: some Scene {
        WindowGroup {
            root
                // Without a tint: the accent colour does it, and a tint would also fill the buttons beside the clock.
                .environment(link.model)
        }
        .onChange(of: phase, initial: true) { _, now in
            switch now {
            case .active: link.model.open()
            // The wrist went down: nobody looks, so nothing walks.
            case .inactive: link.model.hold.letGo()
            case .background: link.model.close(); link.showOnFace(now: true)
            @unknown default: break
            }
        }
        .backgroundTask(.watchConnectivity) { await link.collect() }
    }
    private var root: some View {
        #if DEBUG
        WatchRoot(path: WatchStage.path).sheet(isPresented: .constant(WatchStage.screen == "enable")) { WatchEnable() }
        #else
        WatchRoot()
        #endif
    }
}
