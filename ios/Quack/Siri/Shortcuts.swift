import AppIntents

/// What people can say without setting anything up. Rules that only the full build checks: every phrase holds the app's
/// name, at most one parameter, and an app has at most ten of these. Names come from the catalog, so call
/// `updateAppShortcutParameters` when ducks, moves or places change (`SiriLink` does).
struct QuackShortcuts: AppShortcutsProvider {
    static var appShortcuts: [AppShortcut] {
        AppShortcut(intent: StopDucks(), phrases: [
            "Stop \(.applicationName)", "\(.applicationName) stop", "Tell \(.applicationName) to stop", "Make \(.applicationName) stop",
            "Halt \(.applicationName)", "Freeze \(.applicationName)", "Stop my duck with \(.applicationName)", "Stop \(\.$duck) with \(.applicationName)",
        ], shortTitle: "Stop", systemImageName: "stop.fill")
        AppShortcut(intent: WalkDuck(), phrases: [
            "Walk \(.applicationName)", "Make \(.applicationName) walk", "Tell \(.applicationName) to walk",
            "Make \(.applicationName) walk \(\.$way)", "Tell \(.applicationName) to walk \(\.$way)", "\(.applicationName) walk \(\.$way)",
            "Make \(.applicationName) go \(\.$way)", "Tell \(.applicationName) to go \(\.$way)", "Move \(.applicationName) \(\.$way)", "Walk \(.applicationName) \(\.$way)",
        ], shortTitle: "Walk", systemImageName: "figure.walk")
        AppShortcut(intent: TurnDuck(), phrases: [
            "Turn \(.applicationName)", "Turn \(.applicationName) \(\.$way)", "Make \(.applicationName) turn \(\.$way)",
            "Tell \(.applicationName) to turn \(\.$way)", "\(.applicationName) turn \(\.$way)",
        ], shortTitle: "Turn", systemImageName: "arrow.turn.up.left")
        AppShortcut(intent: LookDuck(), phrases: [
            "Move \(.applicationName)'s head", "Tell \(.applicationName) to look \(\.$way)", "Make \(.applicationName) look \(\.$way)",
            "\(.applicationName) look \(\.$way)", "Turn \(.applicationName)'s head \(\.$way)",
        ], shortTitle: "Look", systemImageName: "eye.fill")
        AppShortcut(intent: DoAction(), phrases: [
            "Make \(.applicationName) do something", "Make \(.applicationName) \(\.$action)", "Tell \(.applicationName) to \(\.$action)",
            "Make \(.applicationName) do \(\.$action)", "\(.applicationName) \(\.$action)",
        ], shortTitle: "Do something", systemImageName: "sparkles")
        AppShortcut(intent: SendDuck(), phrases: [
            "Send \(.applicationName) somewhere", "Send \(.applicationName) to \(\.$place)", "Tell \(.applicationName) to go to \(\.$place)",
            "Make \(.applicationName) go to \(\.$place)", "Tell \(.applicationName) to go to the \(\.$place)", "Send \(.applicationName) to the \(\.$place)",
        ], shortTitle: "Send to a place", systemImageName: "mappin.and.ellipse")
        AppShortcut(intent: AskWhatDuckSees(), phrases: [
            "Ask \(.applicationName) what it sees", "What does \(.applicationName) see", "What can \(.applicationName) see", "What is \(.applicationName) looking at",
            "Look through \(.applicationName)", "Show me what \(.applicationName) sees",
        ], shortTitle: "What do you see", systemImageName: "camera.viewfinder")
        AppShortcut(intent: TellDuck(), phrases: [
            "Tell \(.applicationName) something", "Ask \(.applicationName) something", "Ask \(.applicationName)", "Tell \(.applicationName)",
            "Give \(.applicationName) an order", "Message \(.applicationName)",
        ], shortTitle: "Tell it something", systemImageName: "text.bubble.fill")
        AppShortcut(intent: CheckDucks(), phrases: [
            "How is \(.applicationName)", "How is \(.applicationName) doing", "Check \(.applicationName)", "Check on \(.applicationName)",
            "\(.applicationName) battery", "What is \(.applicationName)'s battery", "Is \(.applicationName) charged",
        ], shortTitle: "How is it", systemImageName: "battery.75percent")
        AppShortcut(intent: TalkWithDuck(), phrases: [
            "Talk to \(.applicationName)", "Talk with \(.applicationName)", "Call \(.applicationName)", "Start a call with \(.applicationName)", "Let me talk to \(.applicationName)",
        ], shortTitle: "Talk", systemImageName: "phone.fill")
    }
    static let shortcutTileColor: ShortcutTileColor = .lime
}
