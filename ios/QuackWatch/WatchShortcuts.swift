import AppIntents

/// What people can say to the watch without setting anything up, and what the Action button of an Ultra can run.
/// The intents are the phone's own; here `Remote.phone` carries them to it. Stop goes straight to the dashboard.
struct WatchShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: StopDucks(), phrases: [
            "Stop \(.applicationName)", "\(.applicationName) stop", "Tell \(.applicationName) to stop", "Make \(.applicationName) stop",
            "Halt \(.applicationName)", "Freeze \(.applicationName)", "Stop \(\.$duck) with \(.applicationName)",
        ], shortTitle: "Stop", systemImageName: "stop.fill")
        AppShortcut(intent: WalkDuck(), phrases: [
            "Walk \(.applicationName)", "Make \(.applicationName) walk", "Tell \(.applicationName) to walk",
            "Make \(.applicationName) walk \(\.$way)", "Tell \(.applicationName) to walk \(\.$way)", "\(.applicationName) walk \(\.$way)",
            "Make \(.applicationName) go \(\.$way)", "Move \(.applicationName) \(\.$way)",
        ], shortTitle: "Walk", systemImageName: "figure.walk")
        AppShortcut(intent: TurnDuck(), phrases: [
            "Turn \(.applicationName)", "Turn \(.applicationName) \(\.$way)", "Make \(.applicationName) turn \(\.$way)",
        ], shortTitle: "Turn", systemImageName: "arrow.turn.up.left")
        AppShortcut(intent: LookDuck(), phrases: [
            "Move \(.applicationName)'s head", "Tell \(.applicationName) to look \(\.$way)", "Make \(.applicationName) look \(\.$way)", "\(.applicationName) look \(\.$way)",
        ], shortTitle: "Look", systemImageName: "eye.fill")
        AppShortcut(intent: DoAction(), phrases: [
            "Make \(.applicationName) do something", "Make \(.applicationName) \(\.$action)", "Tell \(.applicationName) to \(\.$action)",
        ], shortTitle: "Do something", systemImageName: "sparkles")
        AppShortcut(intent: AskWhatDuckSees(), phrases: [
            "Ask \(.applicationName) what it sees", "What does \(.applicationName) see", "Show me what \(.applicationName) sees",
        ], shortTitle: "What do you see", systemImageName: "camera.viewfinder")
        AppShortcut(intent: TellDuck(), phrases: [
            "Tell \(.applicationName) something", "Ask \(.applicationName) something", "Ask \(.applicationName)", "Tell \(.applicationName)",
        ], shortTitle: "Tell it something", systemImageName: "text.bubble.fill")
        AppShortcut(intent: CheckDucks(), phrases: [
            "How is \(.applicationName)", "Check \(.applicationName)", "Check on \(.applicationName)", "\(.applicationName) battery",
        ], shortTitle: "How is it", systemImageName: "battery.75percent")
    }
    static let shortcutTileColor: ShortcutTileColor = .lime
}
