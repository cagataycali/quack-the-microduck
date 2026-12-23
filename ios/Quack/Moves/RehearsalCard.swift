import QuackKit
import SwiftUI

/// The move in the dashboard's physics simulator: ask for it, watch it in 3D, and read whether the duck stayed up.
struct RehearsalCard: View {
    var trainer: MoveTrainer
    var body: some View {
        MoveCard(title: "Rehearsal") {
            if let practice = trainer.practice {
                if practice.length > 0 { Replay(practice: practice).id(practice) }
                Verdict(practice: practice)
            } else if case .rehearsing(let since) = trainer.phase {
                Waiting(text: "Running it with a simulated duck", detail: "Usually a few seconds, at most a minute or two.", since: since)
                Button("Stop waiting") { trainer.cancel() }.buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.sub)
            } else {
                Text("Watch a simulated duck do it first. The dashboard runs the real physics and says whether it stays up. No duck moves.")
                    .font(.subheadline).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
                if trainer.policy.endless { MoveOptionsForm(trainer: trainer) }
                Button { trainer.rehearse() } label: { Label("Rehearse", systemImage: "play.fill").font(.body.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 34) }
                    .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.green)
                    .disabled(trainer.busy)
            }
            if trainer.practice != nil, trainer.policy.endless {
                DisclosureGroup("Try it another way") { MoveOptionsForm(trainer: trainer).padding(.top, 10).disabled(trainer.busy) }
                    .font(.subheadline.weight(.medium)).tint(Theme.green)
            }
        }
    }
}

/// Something that takes a while, and for how long already.
struct Waiting: View {
    var text: LocalizedStringKey
    var detail: LocalizedStringKey
    var since: Date
    var body: some View {
        HStack(alignment: .top, spacing: 14) {
            ProgressView().padding(.top, 2)
            VStack(alignment: .leading, spacing: 3) {
                Text(text).font(.body.weight(.semibold))
                Text(detail).font(.footnote).foregroundStyle(Theme.sub)
            }
            Spacer(minLength: 0)
            Text(since, style: .timer).font(.footnote.monospacedDigit()).foregroundStyle(Theme.sub).frame(maxWidth: 52, alignment: .trailing).multilineTextAlignment(.trailing)
        }
        .accessibilityElement(children: .combine)
    }
}

/// What the rehearsal showed, in words.
private struct Verdict: View {
    var practice: Practice
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Label {
                Text(practice.ok ? "It stayed up" : "It fell over").font(.title3.bold()).fontDesign(.rounded)
            } icon: {
                Image(systemName: practice.ok ? "checkmark.circle.fill" : "exclamationmark.triangle.fill")
            }
            .foregroundStyle(practice.ok ? Theme.green : Theme.amberText)
            let facts = [MoveFacts.length(practice.seconds)] + practice.facts
            Text(facts.joined(separator: MoveFacts.dot).sentence).font(.subheadline).foregroundStyle(Theme.sub).monospacedDigit()
        }
        .accessibilityElement(children: .combine)
    }
}

/// Plays the rehearsal in the 3D twin, with a slider to look at any moment.
private struct Replay: View {
    @Environment(\.accessibilityReduceMotion) private var still
    var practice: Practice
    @State private var playing = false
    @State private var at = 0.0
    /// When the running play began, as if it had started at zero.
    @State private var began = Date.now

    var body: some View {
        VStack(spacing: 10) {
            TimelineView(.animation(minimumInterval: 1 / 30, paused: !playing)) { now in
                let time = playing ? min(practice.length, now.date.timeIntervalSince(began)) : at
                VStack(spacing: 10) {
                    if let duck = practice.duck(at: time) {
                        TwinView(duck: duck).aspectRatio(1.25, contentMode: .fit)
                            .clipShape(.rect(cornerRadius: 18, style: .continuous))
                            .overlay(alignment: .topLeading) { FilmTag(text: "Simulated", symbol: "cube").padding(10) }
                            .accessibilityLabel("The rehearsal in 3D")
                    }
                    HStack(spacing: 12) {
                        Button { toggle(time) } label: {
                            Image(systemName: playing ? "pause.fill" : "play.fill").font(.title3).contentTransition(.symbolEffect(.replace)).frame(width: 44, height: 44).contentShape(.rect)
                        }
                        .buttonStyle(.plain).foregroundStyle(Theme.green)
                        .accessibilityLabel(playing ? "Pause" : "Play")
                        Slider(value: Binding { time } set: { at = $0; playing = false }, in: 0...max(0.1, practice.length)).tint(Theme.green)
                            .accessibilityLabel("Moment").accessibilityValue(MoveFacts.length(time))
                        Text(MoveFacts.length(time)).font(.footnote.monospacedDigit()).foregroundStyle(Theme.sub).frame(minWidth: 44, alignment: .trailing)
                    }
                }
                .onChange(of: time >= practice.length) { _, over in if over, playing { playing = false; at = practice.length } }
            }
        }
        .onAppear { if !still, practice.length > 0 { began = .now; playing = true } }
    }
    private func toggle(_ time: Double) {
        if playing { at = time; playing = false } else {
            let from = time >= practice.length - 0.05 ? 0 : time
            began = Date.now.addingTimeInterval(-from)
            playing = true
        }
    }
}

/// How long, and in which direction, for a move that runs until it is stopped.
private struct MoveOptionsForm: View {
    @Bindable var trainer: MoveTrainer
    private static let axes: [LocalizedStringKey] = ["Forward", "Left", "Turn left"]
    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("This move runs until it is told to stop, so choose for how long.").font(.footnote).foregroundStyle(Theme.sub)
            Stepper(value: $trainer.options.seconds, in: 0.5...60, step: 0.5) { line("Seconds", trainer.options.seconds) }
            ForEach(0..<3, id: \.self) { axis in
                Stepper(value: Binding { trainer.options.command[axis] } set: { trainer.options.command[axis] = ($0 * 10).rounded() / 10 }, in: -5...5, step: 0.1) {
                    line(Self.axes[axis], trainer.options.command[axis])
                }
            }
        }
        .font(.subheadline)
    }
    private func line(_ name: LocalizedStringKey, _ value: Double) -> some View {
        HStack { Text(name); Spacer(); Text(value, format: .number.precision(.fractionLength(1))).monospacedDigit().foregroundStyle(Theme.sub).padding(.trailing, 8) }
    }
}
