import Foundation

/// What a pinned favourite sends and when it may be played: the dashboard's own rules for each kind.
extension DrivePin {
    public var action: String {
        switch kind { case .face: "express"; case .sound: "sound"; case .move: "move"; case .combo: "combo" }
    }
    public var parameters: [String: JSON] { kind == .combo ? ["steps": .array(steps.map(JSON.string))] : ["name": .string(name)] }
    public func label(on duck: About) -> String { kind == .move ? duck.moves.first { $0.name == name }?.label ?? name.titled : name.titled }

    /// The duck knows it. Sounds belong to the dashboard, and combinations are checked by it step by step.
    public func isKnown(to duck: About, sounds: [String]) -> Bool {
        switch kind {
        case .face: duck.expressions.contains(name)
        case .move: duck.moves.contains { $0.name == name }
        case .sound: sounds.contains(name)
        case .combo: !steps.isEmpty
        }
    }
    public func isAble(_ duck: Duck) -> Bool {
        switch kind {
        case .face: duck.free && duck.about.expressions.contains(name)
        case .sound: duck.ready
        case .move: duck.ready && !duck.live.games.contains(.solo) && duck.about.moves.contains { $0.name == name }
        case .combo: duck.free
        }
    }
    /// Why to ask a person before it is played, or nil. `sitting` are the expressions that also sit the duck down.
    public func warning(on duck: About, sitting: [String]) -> String? {
        switch kind {
        case .face where sitting.contains(name): "\(duck.name) also sits down for this one. Check that nothing is behind it."
        case .move where duck.mode == .robot && duck.moves.first { $0.name == name }?.trusted == false: "It fell over in its rehearsal. Play it on \(duck.name) anyway?"
        case .combo where duck.mode == .robot: Steps.question(before: steps, name: duck.name, moves: duck.moves)?.errorDescription
        default: nil
        }
    }
}
extension DriveShelf {
    /// What a row of favourites shows for this duck: the person's pins it knows, or a few of its own to start with.
    public func shown(on duck: About, sounds: [String]) -> [DrivePin] {
        guard let pins else { return Self.usual(faces: duck.expressions, moves: duck.moves.filter(\.trusted).map(\.name), sounds: sounds) }
        return pins.filter { $0.isKnown(to: duck, sounds: sounds) }
    }
    public func shown(on duck: Duck, sounds: [String]) -> [DrivePin] { shown(on: duck.about, sounds: sounds) }
}
