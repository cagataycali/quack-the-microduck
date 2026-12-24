import QuackKit
import SwiftUI

/// What can be asked now. The agents change it while they work; until they do, a few things that always fit stand here.
/// A tap sends it; holding it down lets you change it first.
struct Suggestions: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var edit: () -> Void
    @State private var steady = SteadyChips()
    @State private var place = ScrollPosition(edge: .leading)
    @AccessibilityFocusState private var spoken: Chip?

    var body: some View {
        let wanted = wanted
        ScrollView(.horizontal) {
            HStack(spacing: 8) { ForEach(steady.shown ?? wanted) { chip in button(chip).transition(.opacity) } }
                .animation(.smooth(duration: 0.25), value: steady.shown)
        }
        .scrollIndicators(.hidden).scrollClipDisabled().scrollPosition($place)
        // One height for all of them, so that a change does not move the bar.
        .fixedSize(horizontal: false, vertical: true)
        .gesture(FingerWatch { steady.hold(.finger, $0) })
        .onScrollPhaseChange { _, phase in steady.hold(.scroll, phase != .idle) }
        .onChange(of: spoken) { _, chip in steady.hold(.voiceOver, chip != nil) }
        .onChange(of: wanted, initial: true) { _, new in steady.offer(new) }
        // The likeliest one comes first, so new ones are shown from the start.
        .onChange(of: steady.shown) { place.scrollTo(edge: .leading) }
        .disabled(flock.connection == .signedOut)
    }
    private func button(_ chip: Chip) -> some View {
        Button { if steady.isReady { model.chat.send(chip) } } label: {
            ChipWidth(most: 300) { Text(chip.label).lineLimit(1) }
                .font(.subheadline.weight(.medium)).foregroundStyle(Theme.ink)
                .padding(.horizontal, 14).frame(minHeight: 36).contentShape(.capsule)
        }
        .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule)
        .accessibilityFocused($spoken, equals: chip)
        .accessibilityHint(chip.say == chip.label ? "" : "Sends “\(chip.say)”")
        .contextMenu {
            Section(chip.say == chip.label ? "" : "“\(chip.say)”") {
                Button("Edit first", systemImage: "pencil") { model.chat.draft = chip.say; edit() }
            }
            if !offered.isEmpty { Button("Clear suggestions", systemImage: "xmark", action: clear) }
        }
    }

    /// Somebody who left out all ducks but one talks to that one.
    private var duck: String? { let all = flock.calm.targets; return all.count == 1 ? all[0].id : nil }
    private var offered: [Chip] { flock.chips.suggested(for: duck) }
    private var wanted: [Chip] {
        var all = offered
        if all.isEmpty {
            all = ["Battery?", "Look left, then chirp", "What do you remember?", "Find moves hop"].map { Chip($0) }
            if model.chat.canSee(flock) { all.insert(Chip("What do you see?"), at: 1) }
        }
        let up = Chip("Get up")
        if flock.calm.targets.contains(where: \.fallen), !all.contains(up) { all.insert(up, at: 0) }
        return all
    }
    private func clear() { let duck = duck; model.attempt(quiet: true) { try await flock.api.clearChips(duck); return "" } }
}

/// As wide as its words, up to a limit; a longer one ends in "…". A scrolling row gives its content no width to go by.
private struct ChipWidth: Layout {
    var most: CGFloat
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let whole = subviews.first?.sizeThatFits(.unspecified) ?? .zero
        return whole.width > most ? subviews[0].sizeThatFits(ProposedViewSize(width: most, height: nil)) : whole
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        subviews.first?.place(at: bounds.origin, proposal: ProposedViewSize(bounds.size))
    }
}

/// Says when a finger is down, before a button or the scrolling has made up its mind, and takes nothing away from them.
private struct FingerWatch: UIGestureRecognizerRepresentable {
    var changed: (Bool) -> Void
    init(_ changed: @escaping (Bool) -> Void) { self.changed = changed }
    func makeUIGestureRecognizer(context: Context) -> Watcher { Watcher() }
    func updateUIGestureRecognizer(_ watcher: Watcher, context: Context) { watcher.changed = changed }

    final class Watcher: UIGestureRecognizer {
        var changed: ((Bool) -> Void)?
        init() { super.init(target: nil, action: nil); cancelsTouchesInView = false; delaysTouchesEnded = false }
        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent) { changed?(true) }
        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent) { leave(event) }
        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent) { leave(event) }
        private func leave(_ event: UIEvent) {
            if event.touches(for: self)?.allSatisfy({ $0.phase == .ended || $0.phase == .cancelled }) ?? true { state = .failed }
        }
        override func reset() { changed?(false) }
        override func canPrevent(_ other: UIGestureRecognizer) -> Bool { false }
        override func canBePrevented(by other: UIGestureRecognizer) -> Bool { false }
    }
}
