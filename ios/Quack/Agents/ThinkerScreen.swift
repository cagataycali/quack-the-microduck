import QuackKit
import SwiftUI

/// One duck's Thinker: whether it lives by itself, how often it thinks, what it may do, and what it thought.
struct ThinkerScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var agents: AgentsModel
    var open: (AgentsScreen.Page) -> Void
    @State private var chosen: String?
    /// A change that waits for a yes.
    @State private var asked: (text: String, new: ThinkerSettings)?
    @State private var askingMotion = false
    /// What was just switched, so the switch does not jump back while the dashboard answers.
    @State private var sent: ThinkerSettings?

    private var duck: Duck? { chosen.flatMap(flock.duck) ?? flock.focus ?? flock.ducks.first }
    var body: some View {
        List {
            ProblemSection(text: agents.problem)
            if let info = agents.info, let duck, let thinker = info.thinkers[duck.id] {
                let rules = ThinkerRules(agents: info, duck: duck, settings: model.settings)
                if flock.about.count > 1 { ducks(info, duck) }
                now(rules, thinker)
                rhythm(rules, thinker)
                may(rules, thinker)
                if rules.showsSenses { senses(rules, thinker) }
                live(rules)
                past(thinker)
            }
        }
        .waits(for: agents)
        .navigationTitle("Thinker").navigationBarTitleDisplayMode(.inline)
        .confirmationDialog("Are you sure?", isPresented: .init { asked != nil } set: { if !$0 { asked = nil } }, titleVisibility: .visible, presenting: asked) { asked in
            Button("Turn on") { save(asked.new) }
            Button("Cancel", role: .cancel) {}
        } message: { Text($0.text) }
        .confirmationDialog("Switch motion on?", isPresented: $askingMotion, titleVisibility: .visible) {
            Button("Switch motion on", action: allowMotion)
            Button("Cancel", role: .cancel) {}
        } message: { Text("\(duck?.name ?? "The duck") can then move at any time, also when no phone or browser is connected. Clear the floor and stay near.") }
    }

    private func ducks(_ info: AgentsInfo, _ duck: Duck) -> some View {
        Section {
            ScrollView(.horizontal) {
                HStack(spacing: 8) {
                    ForEach(flock.ducks) { one in
                        let on = one.id == duck.id
                        Button { withAnimation(.snappy) { chosen = one.id; sent = nil } } label: {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(one.name).font(.subheadline.weight(.semibold))
                                Text(info.thinkers[one.id]?.words ?? "Loading").font(.caption).opacity(0.85)
                            }
                            .foregroundStyle(on ? Theme.onGreen : Theme.ink).padding(.horizontal, 14).padding(.vertical, 9)
                            .background(on ? Theme.green : Theme.paper, in: .rect(cornerRadius: 14))
                        }
                        .buttonStyle(.plain).accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
            }
            .scrollIndicators(.hidden)
        }
        .listRowBackground(Color.clear).listRowInsets(.init())
    }
    private func now(_ rules: ThinkerRules, _ thinker: ThinkerInfo) -> some View {
        Section {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    Image(systemName: thinker.on || !thinker.live.isEmpty ? "lightbulb.fill" : "lightbulb").foregroundStyle(Theme.amber)
                        .symbolEffect(.pulse, isActive: thinker.thinking || thinker.listening)
                    Text(thinker.words).font(.headline).fontDesign(.rounded).contentTransition(.numericText())
                    Spacer()
                    if thinker.on, !thinker.senses {
                        Button("Think now") { agents.act { try await flock.api.thinkNow(rules.duck.id); return nil } }
                            .buttonStyle(.bordered).buttonBorderShape(.capsule).disabled(!rules.canThinkNow || agents.busy)
                    }
                }
                if !thinker.last.isEmpty {
                    MarkdownText(thinker.last).font(.subheadline)
                    if thinker.lastAt > 0 { Text(Date(timeIntervalSince1970: thinker.lastAt), format: .relative(presentation: .named)).font(.caption).foregroundStyle(Theme.sub) }
                } else {
                    Text("\(rules.duck.name) can greet people, look at new things, explore its map and rest when the battery is low, all by itself.").font(.subheadline).foregroundStyle(Theme.sub)
                }
            }
            .padding(.vertical, 4)
            if !thinker.error.isEmpty { Label(thinker.error, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText) }
        }
    }
    private func rhythm(_ rules: ThinkerRules, _ thinker: ThinkerInfo) -> some View {
        let now = sent ?? thinker.settings
        return Section {
            if let hint = rules.think { HintRow(hint: hint) }
            Toggle("Think in the background", isOn: value(rules, now, \.on) { if !$0.on { $0.senses = false } }).disabled(rules.think != nil && !now.on)
            Picker("How often", selection: value(rules, now, \.minutes) { $0.senses = false }) {
                ForEach(ThinkerSettings.paces, id: \.self) { Text(pace($0)).tag($0) }
            }
        } footer: {
            let turns = ThinkerSettings.turnsADay(now.minutes)
            Text(now.minutes == 0 ? "Up to \(turns) turns a day, also while Quack is closed. Your provider bills each one."
                : "About \(turns) turns a day, also while Quack is closed. Your provider bills each one.")
        }
        .disabled(agents.busy)
    }
    private func may(_ rules: ThinkerRules, _ thinker: ThinkerInfo) -> some View {
        let now = sent ?? thinker.settings
        return Section("\(rules.duck.name) may") {
            Toggle("Gesture and move", isOn: value(rules, now, \.gestures))
            if let hint = rules.gestures { HintRow(hint: hint, action: hint.fix == .controls ? "Switch motion on" : nil) { askingMotion = true } }
            Toggle("Speak out loud", isOn: value(rules, now, \.speak))
            if let hint = rules.speak { HintRow(hint: hint, action: hint.fix == .voice ? "Open Voice" : nil) { open(.voice) } }
            Toggle("Message me on Telegram", isOn: value(rules, now, \.telegram))
            if let hint = rules.telegram { HintRow(hint: hint, action: "Open Telegram") { open(.telegram) } }
            if now.telegram, rules.duck.isReal { Toggle("Send a photo along", isOn: value(rules, now, \.photos)) }
        }
        .disabled(agents.busy)
    }
    private func senses(_ rules: ThinkerRules, _ thinker: ThinkerInfo) -> some View {
        let now = sent ?? thinker.settings
        return Section {
            Toggle("Use its own camera and microphone", isOn: value(rules, now, \.senses) { $0.on = $0.senses; $0.minutes = 0 }).disabled(rules.senses != nil)
            if let hint = rules.senses { HintRow(hint: hint, action: hint.fix == .voice ? "Open Voice" : nil) { open(.voice) } }
        } footer: {
            Text(flock.api.dashboard.isDemo ? "With your own duck this sends four-second clips with sound to OpenAI all the time. The demo sends nothing."
                 : "\(rules.duck.name) sends four-second clips with sound to OpenAI all the time, also while Quack is closed. It does what people near it ask, and can walk by itself.")
        }
        .disabled(agents.busy)
    }
    private func live(_ rules: ThinkerRules) -> some View {
        Section {
            NavigationLink(value: Screen.live) {
                Label { Text("Watch and listen live") } icon: { Image(systemName: "eye.fill").foregroundStyle(Theme.green) }
            }
        } footer: { Text(rules.live ?? "Wave or say hello, and \(rules.duck.name) answers with a gesture and a line.") }
    }
    @ViewBuilder private func past(_ thinker: ThinkerInfo) -> some View {
        let old = thinker.thoughts.filter { $0.text != thinker.last }
        if !old.isEmpty {
            Section("Earlier thoughts") {
                ForEach(old) { row in
                    VStack(alignment: .leading, spacing: 4) {
                        MarkdownText(row.text).font(.subheadline)
                        Text(row.date, format: .relative(presentation: .named)).font(.caption).foregroundStyle(Theme.sub)
                    }
                    .padding(.vertical, 2)
                }
            }
        }
    }
    private func pace(_ minutes: Int) -> LocalizedStringKey {
        switch minutes {
        case 0: "All the time"
        case 60: "Every hour"
        case let m where m % 60 == 0: "Every \(m / 60) hours"
        default: "Every \(minutes) minutes"
        }
    }

    /// A switch of the settings. `also` changes what goes with it.
    private func value<V>(_ rules: ThinkerRules, _ now: ThinkerSettings, _ path: WritableKeyPath<ThinkerSettings, V>, also: @escaping (inout ThinkerSettings) -> Void = { _ in }) -> Binding<V> {
        Binding { now[keyPath: path] } set: { new in
            var next = now
            next[keyPath: path] = new; also(&next)
            want(next, instead: now, rules.question(before: next))
        }
    }
    /// One question at most: about the AI service with the costs in it the first time, later only about the costs.
    private func want(_ next: ThinkerSettings, instead old: ThinkerSettings, _ costs: String?) {
        Task {
            if let sharing = try? await flock.api.unasked(thinker: next, instead: old) {
                if await model.allows(sharing, note: costs ?? "") { save(next) }
            } else if let costs { asked = (costs, next) } else { save(next) }
        }
    }
    private func save(_ new: ThinkerSettings) {
        guard let id = duck?.id else { return }
        sent = new
        Task { await agents.change { try await flock.api.set(thinker: new, for: id) }; sent = nil }
    }
    private func allowMotion() {
        guard let id = duck?.id else { return }
        // `enable` leaves out ducks whose motion is on already. With an older dashboard it must also stay on.
        model.attempt { try await flock.send("arm", ["keep": true], to: { $0.live.online }, ids: [id]) }
    }
}
