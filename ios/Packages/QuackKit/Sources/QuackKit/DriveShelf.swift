import Foundation
import Observation

/// Steps that run one after another, in the dashboard's own words.
public struct DriveCombo: Codable, Hashable, Sendable, Identifiable {
    public var id = UUID()
    public var name: String
    public var steps: [String]
    public var times: Int
    public init(name: String = "", steps: [String] = [], times: Int = 1) { self.name = name; self.steps = steps; self.times = times }

    /// The basics every duck understands. Moves, expressions and sounds come from the duck itself.
    public static let basics: [(title: String, steps: [String])] = [
        ("Walk", ["walk forward 1", "walk back 1", "walk left 1", "walk right 1", "turn left", "turn right"]),
        ("Look", ["look left", "look right", "look up", "look down", "look ahead"]),
        ("Posture", ["sit", "stand", "wait 1"]),
    ]
    public static let most = 60
    /// Every step in the order it runs.
    public var all: [String] { Array(repeatElement(steps, count: max(1, times)).joined().prefix(Self.most)) }
    /// How often these steps fit.
    public var mostTimes: Int { max(1, min(10, Self.most / max(1, steps.count))) }
    public mutating func add(_ step: String) {
        let step = step.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !step.isEmpty, steps.count < Self.most else { return }
        steps.append(String(step.prefix(60)))
        times = min(times, mostTimes)
    }
    public mutating func move(from: IndexSet, to: Int) {
        let moved = from.map { steps[$0] }, before = from.count { $0 < to }
        for i in from.sorted(by: >) { steps.remove(at: i) }
        steps.insert(contentsOf: moved, at: to - before)
    }
}

/// Something the person pinned to the Drive screen.
public struct DrivePin: Codable, Hashable, Sendable, Identifiable {
    public enum Kind: String, Codable, Sendable { case face, move, sound, combo }
    public var kind: Kind
    /// The name on the dashboard, or a combo's own name.
    public var name: String
    public var steps: [String]
    public var id: String { kind.rawValue + " " + name }
    public init(_ kind: Kind, _ name: String, steps: [String] = []) { self.kind = kind; self.name = name; self.steps = steps }
}

/// The person's pins and combos, kept on this phone.
@MainActor @Observable
public final class DriveShelf {
    /// Nil until the person changes them: then the screen offers some of what the duck can do.
    public private(set) var pins: [DrivePin]?
    public private(set) var combos: [DriveCombo]
    @ObservationIgnored private let store: UserDefaults

    public init(_ store: UserDefaults = .standard) {
        func read<T: Decodable>(_ key: String) -> T? { store.data(forKey: key).flatMap { try? JSONDecoder().decode(T.self, from: $0) } }
        self.store = store
        pins = read("drivePins"); combos = read("driveCombos") ?? []
    }
    private func save(_ value: some Encodable, _ key: String) { store.set(try? JSONEncoder().encode(value), forKey: key) }

    /// A few things to start with, one kind after the other, from what the duck itself offers.
    public static func usual(faces: [String], moves: [String], sounds: [String]) -> [DrivePin] {
        let kinds: [[DrivePin]] = [faces.prefix(3).map { DrivePin(.face, $0) }, sounds.prefix(2).map { DrivePin(.sound, $0) }, moves.prefix(2).map { DrivePin(.move, $0) }]
        return kinds.flatMap { $0 }
    }
    public func isPinned(_ pin: DrivePin, among shown: [DrivePin]) -> Bool { (pins ?? shown).contains { $0.id == pin.id } }
    /// `shown` is what the row offers now, so that the first change starts from it.
    public func toggle(_ pin: DrivePin, among shown: [DrivePin]) {
        var all = pins ?? shown
        if let at = all.firstIndex(where: { $0.id == pin.id }) { all.remove(at: at) } else { all.append(pin) }
        pins = all; save(all, "drivePins")
    }
    /// Saves under its name; the same name again replaces it.
    public func save(_ combo: DriveCombo) {
        combos.removeAll { $0.id == combo.id || $0.name.localizedCaseInsensitiveCompare(combo.name) == .orderedSame }
        combos.append(combo)
        save(combos, "driveCombos")
    }
    public func remove(_ combo: DriveCombo) {
        combos.removeAll { $0.id == combo.id }
        save(combos, "driveCombos")
        if let pins, pins.contains(where: { $0.kind == .combo && $0.name == combo.name }) {
            let left = pins.filter { !($0.kind == .combo && $0.name == combo.name) }
            self.pins = left; save(left, "drivePins")
        }
    }
}
