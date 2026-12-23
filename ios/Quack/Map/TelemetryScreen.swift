import QuackKit
import SwiftUI

/// How the duck is: first in one sentence and four numbers, and everything else for whoever unfolds it.
/// Pushed inside another tab's NavigationStack, so it has none of its own.
struct TelemetryScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        Group {
            if let id = flock.focusID { TelemetryBoard(id: id).id(id) } else {
                DuckChooser(title: "Whose telemetry?", text: "Joints, sensors and recordings come from one duck at a time.", readings: true)
            }
        }
        .navigationTitle("Telemetry").navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { DuckPicker() } }
    }
}

private struct TelemetryBoard: View {
    @Environment(Flock.self) private var flock
    var id: String
    /// A copy taken a few times a second. The live values change too fast to read and would redraw the whole page.
    @State private var duck: Duck?
    @State private var readings = Readings()
    @State private var open: Set<Topic> = []
    enum Topic: String, CaseIterable { case ready, walking, balance, joints, nearby, pad, diagnostics }

    var body: some View {
        ScrollViewReader { reader in
            ScrollView {
                if let duck {
                    VStack(spacing: 14) {
                        CheckupHeader(checkup: Checkup(duck), real: duck.isReal)
                        ReadingTiles(duck: duck, readings: readings)
                        if duck.live.online { topics(duck) }
                        RecordingsCard(id: id, about: duck.about, online: duck.live.online, running: duck.live.recording).id("recordings")
                    }
                    .padding(.horizontal, 16).padding(.bottom, 28).frame(maxWidth: 680).frame(maxWidth: .infinity)
                }
            }
            #if DEBUG
            .task { await rehearse(reader) }
            #endif
        }
        .background(Theme.stage)
        .task {
            while !Task.isCancelled {
                if let now = flock.duck(id) {
                    if duck != now { duck = now }
                    // Twice a second is plenty for a line a minute long.
                    if Date.now.timeIntervalSince(readings[.battery].last?.time ?? readings[.loop].last?.time ?? .distantPast) > 0.45 { readings.add(now.live, at: .now) }
                }
                try? await Task.sleep(for: .milliseconds(250))
            }
        }
    }

    @ViewBuilder private func topics(_ duck: Duck) -> some View {
        topic(.ready, "Ready to move", "checklist", ReadyRows.summary(duck)) { ReadyRows(duck: duck) }
        topic(.walking, "Walking", "figure.walk", WalkRows.summary(duck)) { WalkRows(duck: duck) }
        topic(.balance, "Balance", "gyroscope", BalanceRows.summary(duck)) { BalanceRows(duck: duck) }
        topic(.joints, "Joints", "point.topleft.down.to.point.bottomright.curvepath", duck.live.joints.map { "\($0.count) motors" } ?? "Not reported") { JointRows(duck: duck) }
        if !duck.live.nearby.isEmpty { topic(.nearby, "Ducks nearby", "dot.radiowaves.left.and.right", NearbyRows.summary(duck, flock.about)) { NearbyRows(duck: duck, flock: flock.about) } }
        if duck.isReal { topic(.pad, "Its gamepad", "gamecontroller", "The one paired with the robot") { PadRows(duck: duck) } }
        topic(.diagnostics, "Diagnostics", "stethoscope", "Everything the sensors say") { DiagnosticRows(duck: duck) }
    }
    private func topic(_ which: Topic, _ title: LocalizedStringKey, _ symbol: String, _ summary: String, @ViewBuilder _ content: @escaping () -> some View) -> some View {
        FoldingCard(title: title, symbol: symbol, summary: summary, open: Binding { open.contains(which) } set: { if $0 { open.insert(which) } else { open.remove(which) } }, content: content).id(which)
    }

    #if DEBUG
    /// Unfolds topics for a picture: -unfold ready,walking or all, and scrolls to the first of them.
    private func rehearse(_ reader: ScrollViewProxy) async {
        guard let wish = UserDefaults.standard.string(forKey: "unfold") else { return }
        try? await Task.sleep(for: .seconds(1.5))
        let topics = wish == "all" ? Topic.allCases : wish.split(separator: ",").compactMap { Topic(rawValue: String($0)) }
        open = Set(topics)
        try? await Task.sleep(for: .seconds(0.8))
        if let first = topics.first { reader.scrollTo(first, anchor: .top) } else { reader.scrollTo("recordings", anchor: .bottom) }
    }
    #endif
}

private struct CheckupHeader: View {
    var checkup: Checkup
    var real: Bool
    var body: some View {
        HStack(spacing: 14) {
            Image(systemName: checkup.well ? "heart.fill" : "exclamationmark")
                .font(.system(size: 22, weight: .bold)).foregroundStyle(checkup.well ? Theme.onGreen : Theme.amberText)
                .frame(width: 52, height: 52).background(checkup.well ? Theme.green : Theme.cream, in: .circle)
                .contentTransition(.symbolEffect(.replace)).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(checkup.title).font(.system(.title2, design: .rounded, weight: .bold))
                Text(checkup.detail).font(.subheadline).foregroundStyle(Theme.sub).contentTransition(.numericText())
                if !real { Text("Simulated").font(.caption.weight(.medium)).foregroundStyle(Theme.sub) }
            }
            Spacer(minLength: 0)
        }
        .padding(.vertical, 12).padding(.horizontal, 4)
        .animation(.snappy, value: checkup)
        .accessibilityElement(children: .combine)
    }
}

/// A card that says the main thing while folded.
struct FoldingCard<Content: View>: View {
    var title: LocalizedStringKey
    var symbol: String
    var summary: String
    @Binding var open: Bool
    @ViewBuilder var content: () -> Content
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { withAnimation(.snappy) { open.toggle() } } label: {
                HStack(spacing: 12) {
                    Image(systemName: symbol).font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.green).frame(width: 28)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(title).font(.system(.headline, design: .rounded)).foregroundStyle(Theme.ink)
                        if !open { Text(summary).font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.leading).lineLimit(2) }
                    }
                    Spacer(minLength: 0)
                    Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).rotationEffect(.degrees(open ? 90 : 0))
                }
                .padding(16).contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityElement(children: .combine).accessibilityAddTraits(.isButton)
            .accessibilityValue(open ? "Unfolded" : "Folded")
            if open {
                VStack(alignment: .leading, spacing: 12) { content() }
                    .padding(.horizontal, 16).padding(.bottom, 18).transition(.opacity)
            }
        }
        .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        .clipShape(.rect(cornerRadius: Theme.radius))
    }
}

/// One fact on a line; below each other when the text is large.
struct Fact: View {
    var label: String
    var value: String
    var warn = false
    init(_ label: String, _ value: String, warn: Bool = false) { self.label = label; self.value = value; self.warn = warn }
    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(alignment: .firstTextBaseline) { name.fixedSize(); Spacer(minLength: 12); number.fixedSize() }
            VStack(alignment: .leading, spacing: 2) { name; number.frame(maxWidth: .infinity, alignment: .leading) }
        }
        .font(.subheadline).accessibilityElement(children: .combine)
    }
    private var name: some View { Text(label).foregroundStyle(Theme.sub) }
    private var number: some View {
        HStack(spacing: 5) {
            if warn { Image(systemName: "exclamationmark.triangle.fill").font(.caption).foregroundStyle(Theme.amber) }
            Text(value).fontWeight(.medium).monospacedDigit().foregroundStyle(warn ? Theme.amberText : Theme.ink)
        }
    }
}
