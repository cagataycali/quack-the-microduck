import AppIntents
import QuackKit
import SwiftUI

/// What Siri can do from now on, with things to say. The phrases live in `QuackShortcuts`.
struct SiriStep: View {
    var next: () -> Void
    private let phrases: [LocalizedStringKey] = ["How is Quack", "Ask Quack what it sees", "Make Quack walk", "Stop Quack"]
    var body: some View {
        StepCard {
            CardText(title: "Say it to Siri", text: "It works from now on, with nothing to set up. Always say the name Quack.")
            VStack(alignment: .leading, spacing: 8) {
                ForEach(Array(phrases.enumerated()), id: \.offset) { _, phrase in
                    Text(phrase).font(.body.weight(.medium)).foregroundStyle(Theme.ink)
                        .padding(.horizontal, 16).padding(.vertical, 10)
                        .background(Theme.mint, in: .rect(cornerRadius: 18))
                }
                Text("Start with “Hey Siri” or “Siri”. More phrases are in the Shortcuts app, where you can also build your own.")
                    .font(.footnote).foregroundStyle(Theme.sub).padding(.top, 4)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            ShortcutsLink().shortcutsLinkStyle(.automaticOutline)
        } buttons: { NextButton(title: "Continue", icon: nil, action: next) }
    }
}

/// Only with a real duck: who may move it while nobody watches this app, and what that asks of the room.
struct ControlsStep: View {
    var flock: Flock
    var next: () -> Void
    @State private var asks = false
    @State private var busy = false
    @State private var answer: (text: String, bad: Bool)?

    private var real: [Duck] { flock.calm.ducks.filter(\.isReal) }
    private var ready: [Duck] { real.filter(\.canEnable) }
    private var kept: Bool { !real.isEmpty && real.allSatisfy { $0.live.control.armed && $0.live.control.keep } }

    var body: some View {
        StepCard {
            CardText(title: "Who may move a real duck", text: "A real duck moves only while its motion is on. That is one switch for everybody who is signed in, and it stays on until somebody switches it off.")
            VStack(alignment: .leading, spacing: 14) {
                line("sparkles", "With motion on, **Siri, widgets and agents** can move the duck while this app is closed.")
                line("square.dashed", "Leave it on a **clear, level floor**, away from stairs, and keep people and pets in mind.")
                line("hand.raised.fill", "**Stop** ends walking, games and combos. A move that already runs plays to its end, and the motors stay on. It needs a connection.")
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            if let answer {
                Label(answer.text, systemImage: answer.bad ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
                    .font(.subheadline.weight(.medium)).foregroundStyle(answer.bad ? Theme.amberText : Theme.green)
            }
            if kept || ready.isEmpty {
                Text(kept ? "Motion is on." : "You can switch motion on under Drive when the duck is ready.")
                    .font(.footnote).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
            }
        } buttons: {
            if kept || ready.isEmpty { NextButton(title: "Done", icon: nil, action: next) } else {
                NextButton(title: busy ? "Switching on…" : "Switch motion on", icon: nil) { asks = true }.disabled(busy)
                OtherButton(title: "Not now", action: next)
            }
        }
        .confirmationDialog(question, isPresented: $asks, titleVisibility: .visible) {
            Button("Yes, switch motion on", action: enable)
        } message: { Text("The duck may stand up. Check that it is in sight on a clear, level floor, with people and pets away.") }
    }
    private var question: String { ready.count == 1 ? "Is \(ready[0].name) ready to move?" : "Are \(ready.count) ducks ready to move?" }

    private func line(_ icon: String, _ text: LocalizedStringKey) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 14) {
            Image(systemName: icon).font(.body.weight(.semibold)).foregroundStyle(Theme.green).frame(minWidth: 26).accessibilityHidden(true)
            Text(text).font(.subheadline).foregroundStyle(Theme.ink).fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }
    private func enable() {
        busy = true
        let ids = ready.map(\.id)
        Task {
            do { answer = (try await flock.enable(keep: true, ids: ids), false) } catch { answer = (error.localizedDescription, true) }
            busy = false
        }
    }
}
