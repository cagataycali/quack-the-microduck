import QuackKit
import SwiftUI

/// Finds everything the app can do, and every duck, move, sound, expression and place.
struct FlockSearch: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var query: String
    let edit: (String) -> Void
    let add: () -> Void
    @State private var asking: Found?

    struct Found: Identifiable {
        enum Kind: String, CaseIterable { case ducks = "Ducks", places = "Places", play = "Play", screens = "Open", controls = "Controls" }
        var kind: Kind
        var title, symbol: String
        var detail = ""
        var keywords = ""
        var shell: Shell?
        /// Asks before it runs, because it makes a duck do something.
        var question: String?
        var run: @MainActor () -> Void
        var id: String { kind.rawValue + title + detail }
    }

    var body: some View {
        let groups = found
        List {
            ForEach(groups, id: \.kind) { group in
                Section(group.kind.rawValue) {
                    ForEach(group.rows) { row in
                        Button { if row.question == nil { row.run() } else { asking = row } } label: { label(row) }
                            .buttonStyle(.plain)
                            .listRowBackground(Theme.paper)
                    }
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background(Theme.stage)
        .overlay {
            if groups.isEmpty, flock.connection != .open {
                ContentUnavailableView("Not connected", systemImage: "wifi.slash", description: Text("Ducks, moves and places can be found once the dashboard answers."))
            } else if groups.isEmpty {
                ContentUnavailableView("No matches", systemImage: "magnifyingglass", description: Text("Try a duck's name, a move, or a word like “battery” or “Wi-Fi”."))
            }
        }
        .confirmationDialog(asking?.title ?? "", isPresented: .init { asking != nil } set: { if !$0 { asking = nil } }, titleVisibility: .visible, presenting: asking) { row in
            Button("Play now") { row.run() }
        } message: { Text($0.question ?? "") }
        // The names of places only come while somebody watches the map.
        .onAppear { flock.watch("flock search", .map) }
        .onDisappear { flock.watch("flock search", nil) }
    }

    private func label(_ row: Found) -> some View {
        HStack(spacing: 12) {
            if let shell = row.shell { DuckBadge(color: shell, size: 32) } else {
                Image(systemName: row.symbol).foregroundStyle(Theme.green).frame(width: 32, height: 32).background(Theme.mint, in: .rect(cornerRadius: 9)).accessibilityHidden(true)
            }
            VStack(alignment: .leading, spacing: 1) {
                Text(row.title).foregroundStyle(Theme.ink)
                if !row.detail.isEmpty { Text(row.detail).font(.caption).foregroundStyle(Theme.sub).lineLimit(2) }
            }
            Spacer(minLength: 0)
            Image(systemName: row.question == nil ? "chevron.right" : "play.fill").font(.caption.weight(.semibold)).foregroundStyle(Theme.sub.opacity(0.7)).accessibilityHidden(true)
        }
        .contentShape(.rect)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isButton)
    }

    // MARK: What there is

    private struct Results { var kind: Found.Kind; var best: Int; var rows: [Found] }

    private var found: [Results] {
        let all = everything
        if query.trimmingCharacters(in: .whitespaces).isEmpty {
            return [Found.Kind.ducks, .screens].map { kind in Results(kind: kind, best: 0, rows: all.filter { $0.kind == kind }) }
        }
        var groups: [Results] = Found.Kind.allCases.compactMap { kind in
            var fits: [(score: Int, row: Found)] = []
            for row in all where row.kind == kind {
                let words = [kind.rawValue, row.detail, row.keywords].joined(separator: " ")
                if let score = Finder.score(query, title: row.title, keywords: words) { fits.append((score, row)) }
            }
            guard let best = fits.map(\.score).min() else { return nil }
            fits.sort { $0.score != $1.score ? $0.score < $1.score : $0.row.title < $1.row.title }
            return Results(kind: kind, best: best, rows: fits.map(\.row))
        }
        // The group with the best match comes first; equal ones keep their order.
        let order = Dictionary(uniqueKeysWithValues: Found.Kind.allCases.enumerated().map { ($1, $0) })
        groups.sort { $0.best != $1.best ? $0.best < $1.best : order[$0.kind]! < order[$1.kind]! }
        return groups
    }
    private var everything: [Found] { ducks + places + plays + screens + controls }

    private var ducks: [Found] {
        var rows: [Found] = flock.facts.map { duck in
            Found(kind: .ducks, title: duck.name, symbol: "bird", detail: duck.status, keywords: duck.isReal ? "real robot" : "simulated twin", shell: duck.color) {
                model.show(duck: duck.id); model.go(.duck)
            }
        }
        if rows.count > 1 { rows.insert(Found(kind: .ducks, title: "All ducks", symbol: "square.grid.2x2.fill", keywords: "flock everyone") { model.show(duck: nil); model.go(.duck) }, at: 0) }
        rows += flock.about.map { duck in
            Found(kind: .ducks, title: "\(duck.name) settings", symbol: "slider.horizontal.3", keywords: "rename colour color address network remove") { edit(duck.id) }
        }
        rows.append(Found(kind: .ducks, title: "Add a duck", symbol: "plus", keywords: "pair connect new simulated real setup code", run: add))
        return rows
    }
    private var places: [Found] {
        guard let duck = flock.focus else { return [] }
        return (duck.live.map?.places ?? []).map { place in
            Found(kind: .places, title: place.name, symbol: "mappin", detail: "On \(duck.name)'s map", keywords: "place room go") { model.go(.map) }
        }
    }
    private var plays: [Found] {
        let targets = flock.calm.targets, names = targets.map(\.name).formatted(.list(type: .and))
        guard !targets.isEmpty else { return [] }
        var rows: [Found] = []
        var seen = Set<String>()
        for move in targets.flatMap(\.about.moves) where seen.insert(move.name).inserted {
            let doubt = move.trusted ? "" : " It fell over in its rehearsal."
            rows.append(Found(kind: .play, title: move.label, symbol: "figure.dance", detail: "Move · \(move.seconds.formatted(.number.precision(.fractionLength(0...1)))) s", keywords: move.about,
                              question: "\(names) will do this now.\(doubt)") {
                model.send("move", ["name": .string(move.name)]) { d in d.ready && d.about.moves.contains { $0.name == move.name } }
            })
        }
        for name in FlockGroup.unique(targets.flatMap(\.about.expressions)) {
            let sits = model.settings?.withPosture.contains(name) == true ? " It ends sitting down." : ""
            rows.append(Found(kind: .play, title: name.titled, symbol: "face.smiling", detail: "Expression", keywords: "face emotion", question: "\(names) will play this expression now.\(sits)") {
                model.send("express", ["name": .string(name)]) { $0.free && $0.about.expressions.contains(name) }
            })
        }
        for name in model.settings?.sounds ?? [] {
            rows.append(Found(kind: .play, title: name.titled, symbol: "speaker.wave.2.fill", detail: "Sound", keywords: "noise audio", question: "\(names) will make this sound now.") {
                model.send("sound", ["name": .string(name)])
            })
        }
        return rows
    }
    private var screens: [Found] {
        func to(_ screen: Screen, _ title: String, _ symbol: String, _ detail: String, _ words: String = "") -> Found {
            Found(kind: .screens, title: title, symbol: symbol, detail: detail, keywords: words) { model.go(screen) }
        }
        return [
            to(.care, "Care", "heart.fill", "Health, Wi-Fi, photos, updates", "bluetooth firmware network tags volume battery temperature motors robot settings reboot"),
            to(.moves, "Find moves", "figure.dance", "Search, simulate and teach moves", "library policies videos hugging face gallery learn"),
            to(.runs, "Runs", "record.circle", "What your ducks did, for training data", "dataset history replay review export recordings"),
            to(.friends, "Friends", "person.2.fill", "Invite someone to your ducks", "guest share link visit"),
            to(.agents, "Agents", "brain", "Voice, Thinker, Telegram and memory", "notes microphone telegram thinker remember"),
            to(.call, "Voice call", "phone.fill", "Talk with the agent", "speak microphone"),
            to(.live, "Live session", "eye.fill", "The Thinker watches and answers", "camera thinker"),
            to(.talk, "Chat", "bubble.left.fill", "One conversation with every channel", "ask message talk"),
            to(.map, "Map", "map.fill", "Places, routes and what it saw", "wander explore go rooms depth"),
            to(.telemetry, "Telemetry", "waveform.path.ecg", "Signals and measurements", "battery temperature speed joints recording sensors nearby"),
            to(.pair, "Scan a dashboard's code", "qrcode.viewfinder", "Pair this phone again or with another dashboard", "qr pair pairing phone connect camera"),
            to(.siri, "Siri and Shortcuts", "mic.fill", "What you can say, widgets and the Action button", "siri shortcuts voice say widget action button control center lock screen"),
            to(.settings, "Settings", "gearshape.fill", "Dashboard, agent model and this app", "model provider key openai anthropic gemini reasoning effort personality appearance dark light haptics sounds demo licences about address phone forget"),
        ]
    }
    private var controls: [Found] {
        let rows: [(String, String, String)] = [
            ("Walk and turn", "gamecontroller.fill", "movement pad drive speed joystick gamepad keyboard"), ("Head", "arrow.up.and.down.and.arrow.left.and.right", "look yaw pitch tilt neck"),
            ("Body", "figure.stand", "beak height lean posture sit stand"), ("Expressions", "face.smiling", "faces emotions"), ("Combo", "list.number", "sequence steps"),
            ("Games", "soccerball", "play ball laser theremin solo follow"), ("Sounds", "speaker.wave.2.fill", "audio volume mute"), ("Light", "lightbulb.fill", "brightness led colour color flashlight"),
        ]
        return rows.map { title, symbol, words in Found(kind: .controls, title: title, symbol: symbol, detail: "In Drive", keywords: words) { model.go(.drive) } }
    }
}
