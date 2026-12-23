import AppIntents
import QuackKit
import SwiftUI

/// Everything a person can say, with names from their own ducks, and where else the same actions live.
struct SiriScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var catalog = Catalog.saved()
    var body: some View {
        #if DEBUG
        let args = UserDefaults.standard
        if let page = args.string(forKey: "gallery") { WidgetGallery(page: page) }
        else if let names = args.string(forKey: "runIntent") { IntentLab(names: names) }
        else { content }
        #else
        content
        #endif
    }

    private var content: some View {
        List {
            Section { SiriHero(phrases: sayings.map(\.phrase)).listRowInsets(EdgeInsets()).listRowBackground(Color.clear) }
            Section {
                ForEach(sayings) { SayingRow(saying: $0) }
            } header: { Text("Say this") } footer: {
                Text("Start with “Siri” and keep the name Quack in the sentence. Close to these words is good enough.")
            }
            #if SIRI_TOOLS
            Section {
                Label("“Quack, take two steps back, look at the floor and be curious”", systemImage: "quote.opening")
                Label("“Quack should be quiet and sit down”", systemImage: "quote.opening")
            } header: { Text("In your own words") } footer: { Text("Siri AI finds the right action by itself. It needs iOS 27.3 and a phone with Apple Intelligence.") }
            #endif
            Section {
                PlaceRow(title: "Action button", about: "Settings, Action Button, Controls or Shortcut. Stop or Talk fit well there.", symbol: "button.horizontal.top.press.fill")
                PlaceRow(title: "Control Center and Lock Screen", about: "Stop, Talk, a favourite action, and the Thinker.", symbol: "switch.2")
                PlaceRow(title: "Home Screen", about: "Widgets for the flock, for one duck with buttons, and for its camera.", symbol: "square.grid.2x2.fill")
                PlaceRow(title: "Shortcuts", about: "Every action, to combine with a time, a place or a tag.", symbol: "square.2.layers.3d.fill")
            } header: { Text("Also without words") }
            Section {
                ShortcutsLink().shortcutsLinkStyle(.automaticOutline).frame(maxWidth: .infinity).listRowBackground(Color.clear)
            } footer: {
                Text("Stop, looking around, sounds, the light and the battery also work while the phone is locked. Walking, the camera and the chat ask you to unlock it first.")
            }
        }
        .navigationTitle("Siri and Shortcuts")
        .navigationBarTitleDisplayMode(.inline)
        .task { try? await Task.sleep(for: .seconds(3)); catalog = Catalog.saved() }
    }

    private var sayings: [Saying] {
        var all = [
            Saying("Stop Quack", "Ends walking, games and combos", "stop.fill", danger: true) { try await StopDucks().perform().value ?? "" },
            Saying("Make Quack walk forward", "Also backward, left and right", "figure.walk", moves: true) { try await WalkDuck(.forward).perform().value ?? "" },
            Saying("Turn Quack around", "Also left and right", "arrow.uturn.left", moves: true) { try await TurnDuck(.around).perform().value ?? "" },
            Saying("Tell Quack to look down", "Also up, left, right and ahead", "eye.fill") { try await LookDuck(.down).perform().value ?? "" },
        ]
        if let action = ActionEntity.usual(0) {
            let more = ActionEntity.names().map(ActionEntity.init(id:)).filter { $0.id != action.id }.prefix(3).map { $0.label.lowercased() }
            all.append(Saying("Make Quack do \(action.label.lowercased())", more.isEmpty ? "Any expression, move or sound" : "Also \(more.formatted(.list(type: .or)))", "face.smiling") { try await DoAction(action, duck: nil).perform().value ?? "" })
        }
        if let place = catalog.places.first { all.append(Saying("Send Quack to \(place.name)", "Any place you named on the map", "mappin.and.ellipse")) }
        all += [
            Saying("Ask Quack what it sees", "Shows the camera picture", "camera.viewfinder"),
            Saying("How is Quack", "Mood and battery", "battery.75percent") { try await CheckDucks().perform().value ?? "" },
            Saying("Tell Quack something", "Siri asks what, then say anything", "text.bubble.fill"),
            Saying("Talk to Quack", "Opens a voice call", "phone.fill"),
        ]
        return all
    }
}

private struct Saying: Identifiable {
    var phrase, about, symbol: String
    var danger = false, moves = false
    var job: (@MainActor () async throws -> String)?
    var id: String { phrase }
    init(_ phrase: String, _ about: String, _ symbol: String, danger: Bool = false, moves: Bool = false, job: (@MainActor () async throws -> String)? = nil) {
        self.phrase = phrase; self.about = about; self.symbol = symbol; self.danger = danger; self.moves = moves; self.job = job
    }
}
private struct SayingRow: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dynamicTypeSize) private var size
    var saying: Saying
    @State private var running = false
    @State private var asking = false
    var body: some View {
        let row = size.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 10)) : AnyLayout(HStackLayout(spacing: 14))
        row {
            RowSymbol(name: saying.symbol, ink: saying.danger ? Theme.stop : Theme.green, tile: (saying.danger ? Theme.stop : Theme.green).opacity(0.12))
            RowText(title: "“\(saying.phrase)”", about: saying.about)
            if saying.job != nil {
                Button("Try", action: tryIt).font(.subheadline.weight(.semibold)).buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.green)
                    .opacity(running ? 0 : 1).overlay { if running { ProgressView() } }.disabled(running)
                    .accessibilityLabel("Try “\(saying.phrase)” now")
            }
        }
        .padding(.vertical, 4)
        .confirmationDialog("A real duck will move. Is there room around it?", isPresented: $asking, titleVisibility: .visible) { Button("Go") { run() } }
    }
    private func tryIt() {
        if saying.moves, model.flock?.targets.contains(where: \.isReal) == true { asking = true } else { run() }
    }
    private func run() {
        guard let job = saying.job else { return }
        running = true
        model.attempt { defer { running = false }; return try await job() }
    }
}
private struct PlaceRow: View {
    @Environment(\.dynamicTypeSize) private var size
    var title, about, symbol: String
    var body: some View {
        let row = size.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 10)) : AnyLayout(HStackLayout(spacing: 14))
        row {
            RowSymbol(name: symbol, ink: Theme.amberText, tile: Theme.amber.opacity(0.14))
            RowText(title: title, about: about)
        }
        .padding(.vertical, 4).accessibilityElement(children: .combine)
    }
}
private struct RowSymbol: View {
    var name: String
    var ink, tile: Color
    var body: some View {
        Image(systemName: name).font(.system(size: 17, weight: .semibold)).foregroundStyle(ink).frame(width: 38, height: 38).background(tile, in: .circle).accessibilityHidden(true)
    }
}
private struct RowText: View {
    var title, about: String
    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title).font(.body.weight(.semibold)).fontDesign(.rounded).foregroundStyle(Theme.ink)
            Text(about).font(.subheadline).foregroundStyle(Theme.sub)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// The duck listens to one sentence after another.
private struct SiriHero: View {
    var phrases: [String]
    @State private var at = 0
    @State private var quacks = 0
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.dynamicTypeSize) private var size
    var body: some View {
        VStack(spacing: 0) {
            Text("“\(phrases[at % max(1, phrases.count)])”").font(.title3.weight(.bold)).fontDesign(.rounded).foregroundStyle(Theme.ink)
                .multilineTextAlignment(.center).padding(.horizontal, 18).padding(.vertical, 14).frame(maxWidth: 320)
                .background(Theme.paper, in: .rect(cornerRadius: 22))
                .contentTransition(.opacity).id(at).transition(.blurReplace)
                .frame(minHeight: size.isAccessibilitySize ? 150 : 84, alignment: .bottom)
            Image(systemName: "arrowtriangle.down.fill").font(.system(size: 20)).foregroundStyle(Theme.paper).offset(y: -7).accessibilityHidden(true)
            PixelDuck(shell: AppModel.shared.flock?.focus?.color ?? .cream, animated: true, quacks: quacks, bust: true).frame(height: 116)
        }
        .padding(.top, 18).frame(maxWidth: .infinity)
        .background(LinearGradient(colors: [Theme.mint, Theme.cream], startPoint: .topLeading, endPoint: .bottomTrailing))
        .clipShape(.rect(cornerRadius: Theme.radius + 6))
        .accessibilityElement(children: .ignore).accessibilityLabel("Say “\(phrases.first ?? "Stop Quack")” to Siri")
        .task {
            guard !still else { return }
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(3.2))
                withAnimation(.snappy) { at = (at + 1) % max(1, phrases.count) }
                quacks += 1
            }
        }
    }
}
