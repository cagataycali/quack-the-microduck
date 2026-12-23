import QuackKit
import SwiftUI

/// Pushed inside another tab's NavigationStack, so it has none of its own.
struct SettingsScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var sheet: FlockSheet?
    #if DEBUG
    @State private var picture = false
    #endif
    @AppStorage(AppPreferences.paceKey) private var pace = DriveDeck.Pace.normal
    @AppStorage(AppPreferences.hapticsKey, store: AppPreferences.store) private var haptics = true
    @AppStorage(AppPreferences.appearanceKey, store: AppPreferences.store) private var appearance = AppPreferences.Appearance.system
    @AppStorage(AppPreferences.firstKey, store: AppPreferences.store) private var first = Screen.duck

    var body: some View {
        List {
            Section {
                NavigationLink { DashboardPage() } label: { DashboardRow(dashboard: flock.api.dashboard, connection: flock.connection) }
                ScanCodeButton()
            } footer: { Text("The code is on your dashboard, under Settings → Phones.") }
            ducks
            AgentSections()
            app
            Section { NavigationLink(value: Screen.siri) { Label("Siri and Shortcuts", systemImage: "mic.fill") } } footer: { Text("What you can say, widgets, the Action button and your own shortcuts.") }
            demo
            about
        }
        .startsAtBottomForPictures()
        .scrollContentBackground(.hidden)
        .background(Theme.stage)
        .navigationTitle("Settings")
        .navigationBarTitleDisplayMode(.large)
        .refreshable { await model.loadSettings() }
        .task { if model.settings == nil { await model.loadSettings() } }
        #if DEBUG
        .navigationDestination(isPresented: $picture) { SettingsPicture() }
        .task { if UserDefaults.standard.string(forKey: "page") != nil { while model.settings == nil { try? await Task.sleep(for: .milliseconds(100)) }; picture = true } }
        #endif
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .add: AddDuckSheet()
            case .edit(let id): DuckEditor(id: id)
            case .enable(let ids): EnableSheet(ids: ids)
            }
        }
    }

    private var ducks: some View {
        Section("Ducks") {
            ForEach(flock.facts) { duck in
                Button { sheet = .edit(duck.id) } label: {
                    HStack(spacing: 12) {
                        DuckBadge(color: duck.color, size: 32)
                        VStack(alignment: .leading, spacing: 1) {
                            Text(duck.name).foregroundStyle(Theme.ink)
                            Text(line(duck)).font(.caption).foregroundStyle(duck.versionsDiffer ? Theme.amberText : Theme.sub)
                        }
                        Spacer()
                        Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary).accessibilityHidden(true)
                    }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
            }
            Button("Add a duck", systemImage: "plus") { sheet = .add }
        }
    }
    private func line(_ duck: DuckFacts) -> String {
        guard duck.isReal else { return "Simulated" }
        let about = flock.about.first { $0.id == duck.id }
        return [duck.online ? "Online" : "Offline", about?.version["daemon_version"].string, about?.allowMotion == false ? "only watching" : nil,
                duck.versionsDiffer ? "versions differ, check Care before moving it" : nil].compactMap(\.self).joined(separator: " · ")
    }

    private var app: some View {
        Section {
            Picker("Driving pace", selection: $pace) {
                ForEach(DriveDeck.Pace.allCases) { pace in Text(pace.name).tag(pace) }
            }
            Toggle("Sounds of simulated ducks", isOn: Binding { !DriveSpeaker.shared.muted } set: { DriveSpeaker.shared.muted = !$0 })
            Toggle("Haptics", isOn: $haptics)
            Picker("Appearance", selection: $appearance) { ForEach(AppPreferences.Appearance.allCases) { Text($0.name).tag($0) } }
            Picker("Opens with", selection: $first) {
                ForEach([Screen.duck, .drive, .map, .talk, .flock], id: \.self) { Text($0.rawValue.titled).tag($0) }
            }
        } header: { Text("This app") } footer: { Text("The pace is what Drive starts with when the app opens: up to \((pace.share * (model.settings?.reach.speed ?? Reach.usual.speed)).formatted(.number.precision(.fractionLength(1...2)))) metres a second.") }
    }

    private var demo: some View {
        Section {
            Toggle("Demo flock", isOn: Binding { flock.api.dashboard.isDemo } set: { model.demo($0) })
        } footer: {
            Text(flock.api.dashboard.isDemo ? "You are looking at pretend ducks. Nothing leaves this phone." : "Try things with pretend ducks inside the app. Your dashboard stays paired.")
        }
    }

    private var about: some View {
        Section {
            NavigationLink("Privacy") { PrivacyPage() }
            Link(destination: Links.support) { row("Help and contact", "questionmark.circle") }
            NavigationLink("Activity log") { ActivityPage() }
            NavigationLink("Credits and licences") { LicencesPage() }
            Link(destination: Links.docs) { row("Guide", "book") }
            Link(destination: Links.source) { row("Source code", "chevron.left.forwardslash.chevron.right") }
            LabeledContent("Version", value: Links.version)
        } header: { Text("About") } footer: { Text("Quack is an independent project. Pollen Robotics, the maker of MicroDuck, does not make or endorse it.") }
    }
    private func row(_ title: LocalizedStringKey, _ symbol: String) -> some View {
        HStack { Text(title).foregroundStyle(Theme.ink); Spacer(); Image(systemName: "arrow.up.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary) }
    }
}

#if DEBUG
/// `-page model` opens a page inside Settings for a screenshot.
private struct SettingsPicture: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        switch UserDefaults.standard.string(forKey: "page") {
        case "model": if let agent = model.settings?.agent { ModelPage(agent: agent) }
        case "dashboard": DashboardPage()
        case "personality": PersonalityPage(text: model.settings?.personality ?? "")
        case "activity": ActivityPage()
        case "privacy": PrivacyPage()
        default: LicencesPage()
        }
    }
}
#endif

enum Links {
    static let docs = URL(string: "https://cagataycali.github.io/quack-the-microduck/")!
    static let support = URL(string: "https://cagataycali.github.io/quack-the-microduck/ios-support/")!
    static let start = URL(string: "https://cagataycali.github.io/quack-the-microduck/ios-support/#what-you-need-for-your-own-ducks")!
    static let privacy = URL(string: "https://cagataycali.github.io/quack-the-microduck/ios-privacy/")!
    static let source = URL(string: "https://github.com/cagataycali/quack-the-microduck")!
    static var version: String {
        let info = Bundle.main.infoDictionary
        return "\(info?["CFBundleShortVersionString"] as? String ?? "1.0") (\(info?["CFBundleVersion"] as? String ?? "1"))"
    }
}

extension AppModel {
    /// Shows the pretend flock without touching the paired dashboard, and comes back to it.
    func demo(_ on: Bool) {
        voice.stop(); session.stop()
        if on {
            AppPreferences.store.set(AppPreferences.store.string(forKey: "lastDuck"), forKey: "duckBeforeDemo")
            connect(.demo, save: false)
        } else if let paired = Vault.load(), !paired.isDemo {
            AppPreferences.store.set(AppPreferences.store.string(forKey: "duckBeforeDemo"), forKey: "lastDuck")
            connect(paired, save: false)
        } else { disconnect() }
    }
}
