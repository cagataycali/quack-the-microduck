import QuackKit
import SwiftUI

/// A small fact with a symbol, for example "Thinker on".
struct FactChip: View {
    enum Tone { case plain, good, warn }
    var text: String
    var symbol: String
    var tone = Tone.plain
    var body: some View {
        Label(text, systemImage: symbol)
            .font(.caption.weight(.medium))
            .foregroundStyle(tone == .good ? Theme.green : tone == .warn ? Theme.amberText : Theme.sub)
            .padding(.horizontal, 9).padding(.vertical, 5)
            .background(tone == .good ? Theme.mint : tone == .warn ? Theme.cream : Theme.base, in: .capsule)
    }
}

/// Puts views in rows and starts a new row when one is full, so big text wraps instead of being cut.
struct FlowRow: Layout {
    var spacing: CGFloat = 6
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        place(subviews, width: proposal.width ?? .infinity).size
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        for (view, frame) in zip(subviews, place(subviews, width: bounds.width).frames) {
            view.place(at: CGPoint(x: bounds.minX + frame.minX, y: bounds.minY + frame.minY), proposal: ProposedViewSize(frame.size))
        }
    }
    private func place(_ views: Subviews, width: CGFloat) -> (size: CGSize, frames: [CGRect]) {
        var frames: [CGRect] = [], x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0, widest: CGFloat = 0
        for view in views {
            var size = view.sizeThatFits(.unspecified)
            if size.width > width { size = view.sizeThatFits(ProposedViewSize(width: width, height: nil)) }
            if x > 0, x + size.width > width { x = 0; y += row + spacing; row = 0 }
            frames.append(CGRect(origin: CGPoint(x: x, y: y), size: size))
            x += size.width + spacing; row = max(row, size.height); widest = max(widest, x - spacing)
        }
        return (CGSize(width: min(widest, width), height: y + row), frames)
    }
}

/// What a list or card says about a duck. Small and equatable, because a duck's live state changes 15 times a second
/// and a card should only redraw when one of these does.
struct DuckFacts: Equatable, Identifiable {
    var id, name: String
    var color: Shell
    var isReal, online, warn: Bool
    /// One word: "Stand", "Fallen", "Offline".
    var mood: String
    /// What it performs or plays now, or "".
    var doing: String
    var battery: Int?
    /// Whether its motion is on, or who has the controls of an older dashboard. Nil when nothing is worth saying.
    var controls: String?
    var controlsTone = FactChip.Tone.plain
    /// Why it is offline or cannot move.
    var trouble: String
    var canEnable, canTake, canRelease, versionsDiffer: Bool
    /// It walks, performs or plays now.
    var moves: Bool
    /// A command goes to it now.
    var meant: Bool

    init(_ duck: Duck, meant: Bool = true) {
        let c = duck.live.control
        id = duck.id; name = duck.name; color = duck.color; isReal = duck.isReal; online = duck.live.online
        (mood, warn) = duck.mood
        doing = duck.performing.isEmpty ? (duck.live.games.first?.rawValue.titled ?? "") : duck.performing
        battery = online ? duck.battery : nil
        canEnable = duck.canEnable
        canTake = duck.live.online && !c.armed && (c.blocked ?? "").isEmpty
        canRelease = duck.canRelease
        versionsDiffer = duck.versionsDiffer
        moves = duck.live.online && (c.driving || c.effect != nil || c.combo != nil || !duck.live.games.isEmpty)
        self.meant = meant
        trouble = online ? (c.blocked ?? "") : duck.live.error
        if !online {
            controls = nil
        } else if c.busy {
            controls = c.guest ? "\(c.holder ?? "A friend") has the controls" : "Another screen has the controls"
            controlsTone = .warn
        } else if !c.armed, trouble.isEmpty, mood != "Motion off" {
            // Motion on is the usual case, and needs no words.
            controls = "Motion off"
        }
    }
    /// The line under the name.
    var status: String {
        if !online { return trouble.isEmpty ? mood : trouble }
        if warn { return trouble.isEmpty || trouble == mood ? mood : "\(mood) · \(trouble)" }
        return doing.isEmpty ? mood : doing
    }
}

/// A part that shows how a duck moves. It alone is built again with every reading, 15 times a second, and not the screen
/// around it.
struct Moving<Content: View>: View {
    var id: String?
    @ViewBuilder var content: (Duck) -> Content
    @Environment(Flock.self) private var flock
    var body: some View { if let id, let duck = flock.duck(id) { content(duck) } }
}

extension Flock {
    var facts: [DuckFacts] {
        let meant = Set(calm.targets.map(\.id))
        return calm.ducks.map { known(DuckFacts($0, meant: meant.contains($0.id))) }
    }
    func facts(_ id: String) -> DuckFacts? {
        calm.duck(id).map { duck in known(DuckFacts(duck, meant: calm.targets.contains { $0.id == id })) }
    }
    /// Before the first word from the dashboard nobody knows that a duck is offline.
    private func known(_ facts: DuckFacts) -> DuckFacts {
        guard connection == .off || connection == .connecting else { return facts }
        var facts = facts
        facts.mood = "Connecting…"; facts.warn = false; facts.trouble = ""
        return facts
    }
}

extension AppModel {
    /// Chooses who commands go to and remembers a single duck like every other way of opening one.
    func mean(_ ids: Set<String>) {
        guard let flock else { return }
        if ids.count == 1, let id = ids.first { show(duck: id) } else { flock.mean(ids) }
    }
    func toggle(_ id: String) {
        guard let flock else { return }
        mean(Set(flock.targets.map(\.id)).symmetricDifference([id]))
    }
}
