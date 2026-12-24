import Foundation
import Observation

/// A suggestion above the ask bar. A tap sends `say` as if the person had typed it.
public struct Chip: Hashable, Sendable, Identifiable {
    public var label, say: String
    public var id: Chip { self }
    public init(_ label: String, say: String? = nil) { self.label = label; self.say = say ?? label }
}

/// What the agents suggest while they work, for the whole flock and for each duck. Empty with a dashboard that is older
/// than this, and until an agent has suggested something.
public struct Chips: Equatable, Sendable {
    public var all: [Chip] = []
    public var ducks: [String: [Chip]] = [:]
    /// Those for the duck that is asked, or for the flock when there are several.
    public func suggested(for duck: String?) -> [Chip] {
        if let duck, let own = ducks[duck], !own.isEmpty { own } else { all }
    }
}

extension Chips {
    /// Reads what makes sense and leaves out the rest: the words come from a model.
    init(_ json: JSON) {
        func read(_ list: JSON?) -> [Chip] {
            var known = Set<Chip>()
            return (list?.array ?? []).compactMap { one in
                guard let label = one["label"].string, !label.isEmpty else { return nil }
                let chip = Chip(label, say: one["say"].string.flatMap { $0.isEmpty ? nil : $0 })
                return known.insert(chip).inserted ? chip : nil
            }
        }
        all = read(json["all"]); ducks = (json["ducks"].object ?? [:]).mapValues(read)
    }
}

extension API {
    /// Takes the suggestions away, those of a duck and of the flock, or only the flock's. Everybody sees that.
    public func clearChips(_ duck: String?) async throws {
        let _: JSON = try await call("DELETE", "/api/chips", query: duck.map { ["duck": $0] } ?? [:])
    }
}

/// The suggestions as they stand on the screen. New ones wait while somebody is about to take one.
@MainActor @Observable
public final class SteadyChips {
    public enum Hand: Hashable, Sendable { case finger, scroll, voiceOver }

    /// Nil before the first ones have come.
    public private(set) var shown: [Chip]?
    @ObservationIgnored private var next: [Chip]?
    @ObservationIgnored private var hands: Set<Hand> = []
    @ObservationIgnored private var changed: ContinuousClock.Instant?
    @ObservationIgnored private var letting: Task<Void, Never>?
    @ObservationIgnored private var touched: ContinuousClock.Instant?
    /// How long the finger that has just been lifted was there.
    @ObservationIgnored private var rested: Duration?
    private let linger, settle, press: Duration

    /// `linger`: a lifted finger may still tap, or come back. `settle`: a tap on its way to an old suggestion must not
    /// send the new one. `press`: a finger that stays longer wants the menu, so it never sends, even when none has opened.
    public init(linger: Duration = .milliseconds(300), settle: Duration = .milliseconds(400), press: Duration = .milliseconds(800)) {
        self.linger = linger; self.settle = settle; self.press = press
    }

    public func offer(_ chips: [Chip]) {
        guard shown != nil else { shown = chips; return }
        next = chips == shown ? nil : chips
        show()
    }
    public func hold(_ hand: Hand, _ on: Bool) {
        letting?.cancel(); letting = nil
        if hand == .finger {
            if on { touched = touched ?? .now; rested = nil } else if let since = touched { rested = .now - since; touched = nil }
        }
        if on { hands.insert(hand); return }
        hands.remove(hand)
        guard hands.isEmpty else { return }
        letting = Task { [linger] in
            try? await Task.sleep(for: linger)
            guard !Task.isCancelled else { return }
            letting = nil; rested = nil; show()
        }
    }
    /// A tap now was meant for what stands there.
    public var isReady: Bool {
        (changed.map { .now - $0 >= settle } ?? true) && (touched.map { .now - $0 } ?? rested ?? .zero) < press
    }

    private func show() {
        guard hands.isEmpty, letting == nil, let next else { return }
        shown = next; self.next = nil; changed = .now
    }
}
