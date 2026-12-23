import QuackKit
import SwiftUI

/// What every page of Care works with: the duck it is about, how it is reached, and the desk that does the work.
/// It holds who the duck is, not how it is now: that changes 15 times a second, and only the small views that show it
/// should be drawn again.
@MainActor struct Care {
    let about: About
    var links: API.Links?
    let desk: CareDesk
    let refresh: () -> Void

    var id: String { about.id }
    var name: String { about.name }
    var isReal: Bool { about.mode == .robot }
    /// How it is now. Reading it makes a view follow every change.
    var duck: Duck { desk.flock.duck(about.id) ?? Duck(about: about) }
    /// The management link answers. Some changes only go that way.
    var isNear: Bool { links?.radio == true }
    var isBluetooth: Bool { links?.link == "bluetooth" }

    func ask(_ call: String, _ params: JSON = [:]) async throws -> JSON { try await desk.ask(id, call, params) }
    /// Does something that goes on when the page closes, and shows how it ended on the page and as a message elsewhere.
    func run(_ doing: String, on topic: CareTopic, _ work: @escaping @MainActor () async throws -> String) { desk.start(doing, id, topic, work) }
    func isBusy(_ topic: CareTopic) -> Bool { desk.job(id, topic) != nil }
}

/// A page that shows one answer of the robot: the last one at once, then the new one, and what went wrong with a way to try again.
struct Reading<Content: View>: View {
    let care: Care
    let call: String
    var params: JSON = [:]
    /// Asks again this often while the page is open.
    var every: Double?
    @ViewBuilder var content: (JSON) -> Content
    @State private var trouble: String?
    @State private var round = 0

    var body: some View {
        let answer = care.desk.last(care.id, call, params)
        Group {
            if let trouble {
                Section {
                    Label { Text(trouble) } icon: { Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Theme.amber) }
                    Button("Try again") { round += 1 }
                } footer: { if let answer { Text("Below is what it said \(answer.date, format: .relative(presentation: .named)).") } }
            }
            if let answer { content(answer.json) }
            else if trouble == nil {
                Section { HStack(spacing: 12) { ProgressView(); Text("Asking \(care.name)…").foregroundStyle(Theme.sub) }.accessibilityElement(children: .combine) }
            }
        }
        .task(id: "\(care.id) \(call) \(params.hashValue) \(round) \(every ?? 0)") {
            while !Task.isCancelled {
                do { try await care.ask(call, params); trouble = nil }
                catch is CancellationError { return } catch { trouble = error.localizedDescription }
                guard let every else { return }
                try? await Task.sleep(for: .seconds(every))
            }
        }
    }
}

/// What a page is doing now, or how the last thing ended.
struct JobNote: View {
    let care: Care
    let topic: CareTopic
    var body: some View {
        let job = care.desk.job(care.id, topic), note = care.desk.note(care.id, topic)
        if job != nil || note != nil {
            Section {
                if let job {
                    HStack(spacing: 12) {
                        ProgressView()
                        VStack(alignment: .leading, spacing: 2) {
                            Text(job.doing + "…").font(.body.weight(.medium))
                            Text(job.since, style: .timer).font(.caption).monospacedDigit().foregroundStyle(Theme.sub)
                        }
                    }
                    .accessibilityElement(children: .combine)
                } else if let note {
                    HStack(alignment: .firstTextBaseline, spacing: 10) {
                        Image(systemName: note.bad ? "exclamationmark.triangle.fill" : "checkmark.circle.fill").foregroundStyle(note.bad ? Theme.amber : Theme.green)
                        Text(note.text).frame(maxWidth: .infinity, alignment: .leading)
                        Button { withAnimation { care.desk.clearNote(care.id, topic) } } label: { Image(systemName: "xmark").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).frame(width: 32, height: 32) }
                            .buttonStyle(.plain).accessibilityLabel("Close this message")
                    }
                }
            }
            .haptic(trigger: note) { _, now in now.map { $0.bad ? .warning : .success } }
        }
    }
}

/// A name and what it is. Stands under each other when the text is large.
struct FactRow: View {
    let label, value: String
    init(_ label: String, _ value: String?) { self.label = label; self.value = value ?? "—" }
    init(_ fact: CareFact) { label = fact.label; value = fact.value }
    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .firstTextBaseline, spacing: 16) { name.fixedSize(); Spacer(minLength: 0); said.multilineTextAlignment(.trailing).fixedSize() }
            VStack(alignment: .leading, spacing: 2) { name; said }
        }
        .accessibilityElement(children: .combine)
    }
    private var name: some View { Text(label).foregroundStyle(Theme.ink) }
    private var said: some View { Text(value).foregroundStyle(Theme.sub).monospacedDigit().textSelection(.enabled) }
}

/// Something that is not as it should be, in small letters under what it is about.
struct SmallWarning: View {
    let text: String
    init(_ text: String) { self.text = text }
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 5) { Image(systemName: "exclamationmark.triangle.fill").accessibilityHidden(true); Text(text) }.font(.footnote).foregroundStyle(Theme.amberText)
    }
}

/// Facts that few people need, folded away.
struct MoreFacts: View {
    let title: String
    let facts: [CareFact]
    var body: some View { if !facts.isEmpty { DisclosureGroup(title) { ForEach(facts) { FactRow($0) } } } }
}

/// The look of every Care page: a list on the duck's stage.
struct CarePage<Content: View>: View {
    let topic: CareTopic
    @ViewBuilder var content: Content
    var body: some View {
        List { content.listRowBackground(Theme.paper) }
            .scrollContentBackground(.hidden)
            .background(Theme.stage)
            .pictured()
            .navigationTitle(topic.title)
            .navigationBarTitleDisplayMode(.inline)
    }
}

extension CareTopic {
    var title: String {
        switch self {
        case .health: "Health"; case .power: "Power"; case .lifetime: "Lifetime"; case .diagnostics: "Diagnostics"
        case .policies: "Policies"; case .gamepad: "Gamepad"; case .photos: "Photos"; case .tags: "Tags"; case .recognition: "Recognition"
        case .looks: "Name and looks"; case .wifi: "Wi-Fi"; case .account: "Account and privacy"
        case .updates: "Software updates"; case .system: "Operating system"; case .services: "Services and logs"; case .report: "Support report"
        }
    }
    var symbol: String {
        switch self {
        case .health: "heart.fill"; case .power: "power"; case .lifetime: "book.closed.fill"; case .diagnostics: "waveform.path.ecg"
        case .policies: "brain"; case .gamepad: "gamecontroller.fill"; case .photos: "photo.on.rectangle.angled"; case .tags: "wave.3.right"; case .recognition: "eye.fill"
        case .looks: "paintpalette.fill"; case .wifi: "wifi"; case .account: "person.crop.circle"
        case .updates: "arrow.down.circle.fill"; case .system: "cpu.fill"; case .services: "list.bullet.rectangle.fill"; case .report: "doc.text.fill"
        }
    }
    /// What a person finds there, for the first page and for a simulated duck.
    var about: String {
        switch self {
        case .health: "Battery, temperatures and sensors"; case .power: "Start, rest, restart and shut down"
        case .lifetime: "Everything it has done so far"; case .diagnostics: "Live sensor values and video sending"
        case .policies: "The networks it walks and stands with"; case .gamepad: "A gamepad that talks to the robot"
        case .photos: "Pictures it took and keeps"; case .tags: "Stickers that start something"; case .recognition: "Seeing ducks and people"
        case .looks: "The robot's own name, shell and stickers"; case .wifi: "Its network, and others in reach"; case .account: "Hugging Face and usage data"
        case .updates: "Versions of the robot's programs"; case .system: "The system under the programs"; case .services: "Every program and its log"
        case .report: "A file for people who help you"
        }
    }
}

extension View {
    /// `-scrollTo 0…1` opens a page further down, for pictures of what lies below.
    @ViewBuilder func pictured() -> some View {
        #if DEBUG
        if let at = UserDefaults.standard.string(forKey: "scrollTo").flatMap(Double.init) { defaultScrollAnchor(UnitPoint(x: 0.5, y: at)) } else { self }
        #else
        self
        #endif
    }
}
