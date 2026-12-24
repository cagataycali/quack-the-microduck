import QuackKit
import SwiftUI

/// The control room: every duck at a glance, who is meant, and the way to everything else.
struct FlockScreen: View {
    var body: some View { TabStack(tab: .flock) { FlockBoard() } }
}

private struct FlockBoard: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var query = ""
    @State private var searching = false
    @State private var agents: AgentsInfo?
    @State private var friends: [Friend] = []
    /// The one duck whose picture is live. Nil until the first duck is known, "" when the person closed it.
    @State private var watched: String?
    @State private var sheet: FlockSheet?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                LinkNotice()
                if !flock.about.isEmpty {
                    if flock.about.count > 1, flock.connection == .open { FlockGroup(ask: handle) }
                    LazyVGrid(columns: [GridItem(.adaptive(minimum: 320), spacing: 14, alignment: .top)], spacing: 14) {
                        ForEach(flock.about) { duck in
                            FlockCard(id: duck.id, several: flock.about.count > 1, agents: agents, watched: $watched, ask: handle)
                        }
                    }
                    if flock.about.count == 1 { addMore }
                }
                BrowseTiles(friends: friends, agents: agents)
            }
            .padding(.horizontal, 16).padding(.bottom, 24)
            .frame(maxWidth: 1100).frame(maxWidth: .infinity)
        }
        .startsAtBottomForPictures()
        .background(Theme.stage)
        .overlay { if searching { FlockSearch(query: query, edit: { sheet = .edit($0) }, add: { sheet = .add }) } }
        .navigationTitle("Flock")
        .toolbarTitleDisplayMode(.inlineLarge)
        .navigationSubtitle(subtitle)
        .searchable(text: $query, isPresented: $searching, placement: .navigationBarDrawer(displayMode: .always), prompt: "Ducks, moves, places, settings")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) { Button("Add a duck", systemImage: "plus") { sheet = .add } }
            ToolbarSpacer(.fixed, placement: .topBarTrailing)
            ToolbarItem(placement: .topBarTrailing) {
                Menu("More", systemImage: "ellipsis") {
                    ScanCodeButton()
                    Button("Invite a friend", systemImage: "person.badge.plus") { model.go(.friends) }
                    Button("Settings", systemImage: "gearshape") { model.go(.settings) }
                }
            }
        }
        .sheet(item: $sheet) { sheet in
            switch sheet {
            case .add: AddDuckSheet()
            case .edit(let id): DuckEditor(id: id)
            case .enable(let ids): EnableSheet(ids: ids)
            }
        }
        .task(id: flock.connection == .open) { await refresh() }
        .onChange(of: flock.about.map(\.id), initial: true) { _, ids in
            if watched == nil || !(watched!.isEmpty || ids.contains(watched!)) { watched = flock.focus?.id ?? ids.first }
        }
        .onChange(of: watched) { _, now in if now == nil { watched = "" } }
        .task {
            #if DEBUG
            let args = UserDefaults.standard
            if let text = args.string(forKey: "flockSearch") { searching = true; query = text }
            try? await Task.sleep(for: .seconds(1))
            switch args.string(forKey: "flockSheet") {
            case "add": sheet = .add
            case "edit": sheet = .edit(args.string(forKey: "duck") ?? flock.about.last?.id ?? "")
            case "enable": sheet = .enable(flock.facts.filter(\.online).map(\.id))
            default: break
            }
            #endif
        }
    }

    private var subtitle: String {
        guard flock.connection == .open, !flock.about.isEmpty else { return "" }
        let online = flock.about.count { flock.calm.duck($0.id)?.online == true }
        return flock.about.count == 1 ? (online == 1 ? "Online" : "Offline") : "\(online) of \(flock.about.count) online"
    }
    private var addMore: some View {
        Button { sheet = .add } label: {
            Label("Add another duck", systemImage: "plus.circle.fill").font(.body.weight(.medium))
                .frame(maxWidth: .infinity, minHeight: 52)
                .overlay { RoundedRectangle(cornerRadius: Theme.radius).strokeBorder(Theme.line, style: StrokeStyle(lineWidth: 1.5, dash: [6, 5])) }
                .contentShape(.rect)
        }
        .buttonStyle(.plain).foregroundStyle(Theme.green)
    }
    /// Agents and friends have no live message of their own, so this asks while the screen is shown.
    private func refresh() async {
        guard flock.connection == .open else { return }
        while !Task.isCancelled {
            if let found = try? await flock.api.agents(), found != agents { agents = found }
            if let found = try? await flock.api.friends(), found != friends { friends = found }
            try? await Task.sleep(for: .seconds(5))
        }
    }
    private func handle(_ request: FlockRequest) {
        switch request {
        case .open(let id): model.show(duck: id); model.go(.duck)
        case .care(let id): model.show(duck: id); model.go(.care)
        case .telemetry(let id): model.show(duck: id); model.go(.telemetry)
        case .edit(let id): sheet = .edit(id)
        case .stop(let ids): model.attempt { await flock.halt(ids) }
        case .release(let ids): model.attempt { await flock.halt(ids, release: true) }
        case .enable(let ids):
            // Only something that can move in a room needs a yes.
            if ids.contains(where: { flock.duck($0)?.isReal == true }) { sheet = .enable(ids) } else { model.enable(ids) }
        }
    }
}

enum FlockSheet: Identifiable, Hashable {
    case add, edit(String), enable([String])
    var id: Self { self }
}

/// Says why nothing is live, and what helps.
private struct LinkNotice: View {
    @Environment(Flock.self) private var flock
    var body: some View {
        switch flock.connection {
        case .open: EmptyView()
        case .signedOut:
            notice("No longer paired", "The owner removed this phone from \(place). Scan a new code to see your ducks.", symbol: "iphone.slash", scan: true) { EmptyView() }
        case .off, .connecting:
            notice("Connecting to \(place)", flock.api.dashboard.isDemo ? "They wake up inside the app." : flock.api.dashboard.url.host() ?? "", symbol: "antenna.radiowaves.left.and.right") { ProgressView() }
        case .lost:
            notice("\(place) is out of reach", "The app keeps trying. Check this phone's connection and that the dashboard runs.", symbol: "wifi.exclamationmark", scan: true) { ProgressView() }
        }
    }
    private var place: String { flock.api.dashboard.dashboard }
    private func notice(_ title: String, _ text: String, symbol: String, scan: Bool = false, @ViewBuilder _ action: () -> some View) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Image(systemName: symbol).font(.title3).foregroundStyle(Theme.amberText).frame(width: 28)
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.headline)
                Text(text).font(.subheadline).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
                if scan { ScanCodeButton().buttonStyle(.borderedProminent).buttonBorderShape(.capsule).padding(.top, 8) }
            }
            Spacer(minLength: 0)
            action()
        }
        .padding(16)
        .background(Theme.cream, in: .rect(cornerRadius: Theme.radius))
    }
}

/// The ways to the rest of the app.
private struct BrowseTiles: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dynamicTypeSize) private var type
    var friends: [Friend]
    var agents: AgentsInfo?
    var body: some View {
        let columns = type.isAccessibilitySize ? [GridItem(.flexible())] : [GridItem(.adaptive(minimum: 155), spacing: 12)]
        LazyVGrid(columns: columns, spacing: 12) {
            tile(.care, "Care", "heart.fill", flock.calm.focus.map { "For \($0.name)" } ?? "Health, Wi-Fi, updates")
            tile(.moves, "Moves", "figure.dance", moves)
            tile(.runs, "Runs", "record.circle", "What your ducks did")
            tile(.friends, "Friends", "person.2.fill", company)
            tile(.agents, "Agents", "brain", minds)
            tile(.settings, "Settings", "gearshape.fill", flock.api.dashboard.dashboard)
        }
    }
    private func tile(_ screen: Screen, _ title: LocalizedStringKey, _ symbol: String, _ detail: String) -> some View {
        NavigationLink(value: screen) {
            VStack(alignment: .leading, spacing: 10) {
                Image(systemName: symbol).font(.body.weight(.semibold)).foregroundStyle(Theme.green)
                    .frame(width: 38, height: 38).background(Theme.mint, in: .rect(cornerRadius: 11))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.headline).fontDesign(.rounded).foregroundStyle(Theme.ink)
                    Text(detail).font(.caption).foregroundStyle(Theme.sub).lineLimit(type.isAccessibilitySize ? 3 : 1)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
            .overlay { RoundedRectangle(cornerRadius: Theme.radius).strokeBorder(Theme.line) }
            .contentShape(.rect(cornerRadius: Theme.radius))
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .combine)
    }
    private var moves: String {
        let known = Set(flock.about.flatMap { $0.moves.map(\.name) }).count
        return known == 0 ? "Find and teach" : "\(known) learned"
    }
    private var company: String {
        let here = friends.filter(\.online)
        if let one = here.first { return here.count == 1 ? "\(one.name) is here" : "\(here.count) are here" }
        return friends.isEmpty ? "Invite someone" : "\(friends.count) invited"
    }
    private var minds: String {
        guard let agents, !agents.locked else { return "Voice, Thinker, memory" }
        let thinking = agents.thinkers.values.count(where: \.on)
        if agents.voice.active || agents.voice.devices.contains(where: \.active) { return "In a call" }
        return thinking > 0 ? "Thinker on for \(thinking)" : "Voice, Thinker, memory"
    }
}

extension View {
    /// `-bottom YES` shows the end of a long screen in a screenshot.
    @ViewBuilder func startsAtBottomForPictures() -> some View {
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "bottom") {
            // Lists ignore the scroll anchor, so the picture scrolls what UIKit made of them.
            defaultScrollAnchor(.bottom).task {
                try? await Task.sleep(for: .seconds(3))
                let windows = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }
                var views: [UIView] = windows, last: UICollectionView?
                while let view = views.popLast() { if let list = view as? UICollectionView, list.window != nil { last = list }; views += view.subviews }
                for _ in 0..<3 {
                    if let last { last.setContentOffset(CGPoint(x: 0, y: max(0, last.contentSize.height - last.bounds.height + last.adjustedContentInset.bottom)), animated: false) }
                    try? await Task.sleep(for: .milliseconds(400))
                }
            }
        } else { self }
        #else
        self
        #endif
    }
}
