import QuackKit
import SwiftUI

/// What was asked and done, in order. A tap moves everything to that moment.
struct RunSteps: View {
    let player: RunPlayer
    @State private var all = false
    var body: some View {
        let steps = player.detail.steps, shown = all ? steps : Array(steps.prefix(12))
        if !steps.isEmpty {
            VStack(alignment: .leading, spacing: 12) {
                Text("What happened").font(.title3.bold()).fontDesign(.rounded).padding(.horizontal, 4).accessibilityAddTraits(.isHeader)
                VStack(spacing: 0) {
                    ForEach(shown) { step in RunStepRow(step: step, now: player.step == step.id) { player.pause(); player.seek(step.t) } }
                    if steps.count > shown.count { Button("Show all \(steps.count)") { withAnimation { all = true } }.padding(12) }
                }
                .padding(.vertical, 6).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
            }
        }
    }
}

private struct RunStepRow: View {
    let step: RunStep
    let now: Bool
    let go: () -> Void
    @State private var open = false
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Button(action: go) {
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    Text(Replay.clock(step.t)).font(.footnote).monospacedDigit().foregroundStyle(Theme.sub).frame(minWidth: 34, alignment: .trailing)
                    VStack(alignment: .leading, spacing: 3) {
                        if !step.thought.isEmpty { Text("“\(step.thought)”").font(.subheadline).foregroundStyle(Theme.sub) }
                        Text(step.text).font(step.isPart ? .subheadline : .body.weight(.medium)).foregroundStyle(Theme.ink)
                        let more = [step.tool.isEmpty ? nil : "By the agent's tool \(step.tool)", step.seconds >= 0.5 ? "for \(CareWords.number((step.seconds * 10).rounded() / 10)) s" : nil].compactMap { $0 }.joined(separator: ", ")
                        if !more.isEmpty { Text(more).font(.caption).foregroundStyle(Theme.sub) }
                        if !step.result.isEmpty {
                            Label(step.result, systemImage: step.ok == false ? "exclamationmark.triangle.fill" : "arrow.turn.down.right").font(.caption).foregroundStyle(step.ok == false ? Theme.amberText : Theme.sub).lineLimit(4)
                        }
                    }
                    Spacer(minLength: 0)
                }
                .padding(.leading, step.isPart ? 14 : 0).contentShape(.rect)
            }
            .buttonStyle(.plain).accessibilityElement(children: .combine).accessibilityHint("Moves the run to this moment").accessibilityAddTraits(now ? .isSelected : [])
            if !step.reasoning.isEmpty {
                DisclosureGroup("Reasoning", isExpanded: $open) { Text(step.reasoning).font(.footnote).foregroundStyle(Theme.sub).frame(maxWidth: .infinity, alignment: .leading).textSelection(.enabled) }
                    .font(.footnote).padding(.leading, 46)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 9)
        .background(now ? Theme.mint : .clear).animation(.snappy(duration: 0.2), value: now)
    }
}
