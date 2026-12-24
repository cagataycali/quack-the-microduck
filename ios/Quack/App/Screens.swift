import SwiftUI

extension Screen {
    /// The view of a screen that is pushed inside a tab. Use it in `.navigationDestination(for: Screen.self) { $0.view }`.
    @ViewBuilder var view: some View {
        switch self {
        case .duck, .drive, .map, .talk, .flock: EmptyView()
        case .pair: OnboardingScreen(inside: true)
        case .call: CallScreen()
        case .live: LiveScreen()
        case .agents: AgentsScreen()
        case .care: CareScreen()
        case .moves: MovesScreen()
        case .runs: RunsScreen()
        case .friends: FriendsScreen()
        case .settings: SettingsScreen()
        case .telemetry: TelemetryScreen()
        case .siri: SiriScreen()
        }
    }
}

/// A tab's navigation. Opens the screen a link, widget or Siri asked for.
struct TabStack<Content: View>: View {
    @Environment(AppModel.self) private var model
    let tab: Screen
    @ViewBuilder var content: Content
    @State private var path: [Screen] = []
    var body: some View {
        NavigationStack(path: $path) { content.navigationDestination(for: Screen.self) { $0.view } }
            .onChange(of: model.asked, initial: true) { _, asked in
                guard let asked, asked.tab == tab else { return }
                // The tab itself was asked for: what lies over its first page goes.
                path = asked == tab ? [] : [asked]; model.asked = nil
            }
    }
}
