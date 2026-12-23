import QuackKit
import SwiftUI

/// Chooses ducks and teaches them the move, with every reason why one of them cannot learn now.
struct TeachCard: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var trainer: MoveTrainer
    /// Nil until the person touched it: then the ducks chosen elsewhere are meant.
    @State private var picked: Set<String>?
    /// Whom the last warning was about.
    @State private var warned: [String] = []

    private var chosen: [Duck] {
        let picked = picked ?? Set(flock.calm.targets.filter { trainer.known(by: $0.about) == nil }.map(\.id))
        return flock.calm.ducks.filter { picked.contains($0.id) }
    }
    private var able: [Duck] { chosen.filter { MoveLesson($0) == .ready } }
    private var fell: Bool { trainer.practice?.ok == false }

    var body: some View {
        MoveCard(title: "Teach it") {
            VStack(spacing: 14) {
                ForEach(flock.calm.ducks) { duck in
                    PupilRow(duck: duck, trainer: trainer, on: Binding {
                        chosen.contains { $0.id == duck.id }
                    } set: { on in
                        var all = Set(chosen.map(\.id))
                        if on { all.insert(duck.id) } else { all.remove(duck.id) }
                        picked = all
                    })
                }
            }
            .disabled(trainer.busy)
            if fell { MoveNote(text: warning) }
            progress
        }
        .confirmationDialog("\(trainer.policy.label) fell over in the rehearsal", isPresented: asking, titleVisibility: .visible) {
            Button("Put it on \(names(real)) anyway", role: .destructive) { begin(); trainer.teachAnyway(warned) }
            Button("Cancel", role: .cancel) { trainer.cancel() }
        } message: { Text("A fall can break a real duck. It will ask again every time before it runs this move.") }
        .onChange(of: trainer.phase, initial: true) { _, now in if case .asking(let ids) = now { warned = ids } }
        .haptic(trigger: trainer.results) { _, now in now.isEmpty ? nil : now.allSatisfy(\.ok) ? .success : .warning }
    }
    private var real: [Duck] {
        if case .asking(let ids) = trainer.phase { return ids.compactMap(flock.duck).filter(\.isReal) }
        return able.filter(\.isReal)
    }
    private var asking: Binding<Bool> {
        Binding { if case .asking = trainer.phase { true } else { false } } set: { shown in
            // The dialog may close before its button acts, so the question is taken back a moment later.
            if !shown { Task { if case .asking = trainer.phase { trainer.cancel() } } }
        }
    }
    private var warning: String {
        real.isEmpty ? "It fell over. A simulated duck can learn it all the same; do not expect it to work on a real one."
            : "It fell over. Teaching it to a real duck needs one more yes."
    }
    @ViewBuilder private var progress: some View {
        switch trainer.phase {
        case .teaching(let ids, let since):
            let ducks = ids.compactMap(flock.duck)
            Waiting(text: "Teaching \(names(ducks))", detail: ducks.contains(where: \.isReal) ? "A real duck fetches the move and starts its walking again. That can take minutes. Keep it standing on the floor; you can leave this page."
                    : "This takes a moment.", since: since)
        case .checking(let ids, let since):
            Waiting(text: "Looking whether \(names(ids.compactMap(flock.duck))) learned it", detail: "The connection broke while it was learning.", since: since)
        case .rehearsing where trainer.practice == nil:
            Text("The rehearsal comes first.").font(.footnote).foregroundStyle(Theme.sub)
        default:
            if let trouble = trainer.trouble { MoveNote(text: trouble) }
            if !trainer.results.isEmpty { VStack(alignment: .leading, spacing: 10) { ForEach(trainer.results) { ResultRow(outcome: $0) } } }
            // Everybody has just learned it: nothing is left to press.
            if !chosen.isEmpty || trainer.results.isEmpty {
                Button { begin(); trainer.teach(able.map(\.id)) } label: { Text(action).font(.body.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 36) }
                    .buttonStyle(.borderedProminent).buttonBorderShape(.capsule).tint(Theme.green).foregroundStyle(able.isEmpty ? Theme.sub : Theme.onGreen)
                    .disabled(able.isEmpty || trainer.busy)
            }
            if let hint { Text(hint).font(.footnote).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true) }
        }
    }
    private var action: LocalizedStringKey {
        let who = able.isEmpty ? chosen : able
        guard !who.isEmpty else { return "Choose a duck" }
        return fell && !real.isEmpty ? "Teach \(names(who)) anyway…" : "Teach \(names(who))"
    }
    private var hint: String? {
        let left = chosen.filter { MoveLesson($0) != .ready }
        if !left.isEmpty, !able.isEmpty { return "\(names(left)) cannot learn now and is left out." }
        if able.isEmpty { return nil }
        return trainer.practice == nil ? "It rehearses in the simulator first. If it falls there, a real duck does not learn it without asking you." : nil
    }
    private func names(_ ducks: [Duck]) -> String {
        ducks.count > 3 ? "\(ducks.count) ducks" : ducks.map(\.name).formatted(.list(type: .and))
    }
    /// Teaching can outlast this page and even the app's time on the screen.
    private func begin() {
        let title = trainer.policy.label, model = model, app = UIApplication.shared
        // Two lessons can go on at once, so each has its own.
        let lesson = "teaching " + trainer.policy.source
        model.awake.insert(lesson)
        var pass = UIBackgroundTaskIdentifier.invalid
        pass = app.beginBackgroundTask { app.endBackgroundTask(pass); pass = .invalid }
        trainer.onDone = { [weak trainer] in
            model.awake.remove(lesson)
            if pass != .invalid { app.endBackgroundTask(pass); pass = .invalid }
            guard let trainer else { return }
            let good = trainer.results.filter(\.ok).map(\.name), bad = trainer.results.filter { !$0.ok }.map(\.name)
            if !good.isEmpty { model.say("\(good.formatted(.list(type: .and))) learned \(title)") }
            else if !bad.isEmpty { model.say("\(bad.formatted(.list(type: .and))) did not learn \(title)", bad: true) }
        }
    }
}

/// A lesson that goes on while its page is closed.
struct LessonNotice: View {
    var trainer: MoveTrainer
    var body: some View {
        switch trainer.phase {
        case .teaching(_, let since), .checking(_, let since):
            Waiting(text: "Teaching \(trainer.policy.label)", detail: "It goes on while you look around.", since: since)
                .foregroundStyle(Theme.ink).padding(16)
                .background(Theme.mint, in: .rect(cornerRadius: Theme.radius, style: .continuous))
        default: EmptyView()
        }
    }
}

private struct PupilRow: View {
    var duck: Duck
    var trainer: MoveTrainer
    @Binding var on: Bool
    var body: some View {
        let lesson = MoveLesson(duck), knows = trainer.known(by: duck.about) != nil
        VStack(alignment: .leading, spacing: 8) {
            Toggle(isOn: $on) {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(spacing: 6) {
                        StatusDot(online: duck.live.online, warn: lesson != .ready)
                        Text(duck.name).font(.body.weight(.semibold))
                        Text(duck.isReal ? "Real" : "Simulated").font(.caption).foregroundStyle(Theme.sub)
                    }
                    if let line = lesson.reason ?? (knows ? "Knows it already" : trainer.outdated(on: duck.about) ? "Knows an earlier version" : nil) {
                        Text(line).font(.footnote).foregroundStyle(lesson == .ready ? Theme.sub : Theme.amberText).fixedSize(horizontal: false, vertical: true)
                    }
                }
            }
            .tint(Theme.green)
            if on { DuckHelp(duck: duck, way: lesson.way(duck)) }
        }
    }
}
private struct ResultRow: View {
    var outcome: Outcome
    var body: some View {
        Label {
            VStack(alignment: .leading, spacing: 2) {
                Text(outcome.name).font(.subheadline.weight(.semibold))
                Text(outcome.ok ? "Learned it" : outcome.text).font(.footnote).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
            }
        } icon: {
            Image(systemName: outcome.ok ? "checkmark.circle.fill" : "exclamationmark.triangle.fill").foregroundStyle(outcome.ok ? Theme.green : Theme.amberText)
        }
        .accessibilityElement(children: .combine)
        .accessibilityValue(outcome.ok ? "Learned" : "Not learned")
    }
}
