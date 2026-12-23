import QuackKit
import SwiftUI

/// Something to ask before the duck does it.
struct DriveQuestion: Identifiable {
    let id = UUID()
    var title, message, yes: String
    var job: @MainActor () -> Void
}

/// What the trays and the pinned favourites do. The rules are the dashboard's own.
extension DriveDeck {
    private var model: AppModel { .shared }
    private var targets: [Duck] { model.flock?.calm.targets ?? [] }

    func canShow(_ face: String) -> (Duck) -> Bool { { $0.free && $0.expressions.contains(face) && !$0.control.driving } }
    func canDo(_ move: String) -> (Duck) -> Bool { { d in d.ready && !d.live.games.contains(.solo) && d.moves.contains { $0.name == move } && !d.control.driving } }

    func express(_ face: String) {
        let go: @MainActor () -> Void = { [self] in model.send("express", ["name": .string(face)], to: canShow(face), quiet: true) }
        guard model.settings?.withPosture.contains(face) == true else { return go() }
        question = DriveQuestion(title: "\(face.titled) also sits the duck down", message: "Check the space around \(names(targets.filter(canShow(face)))) first.", yes: "Play it", job: go)
    }
    func perform(_ move: Move) {
        ask(about: [move.name], then: { [self] in model.send("move", ["name": .string(move.name)], to: canDo(move.name)) })
    }
    func sound(_ name: String) { model.send("sound", ["name": .string(name)], quiet: true) }
    func run(_ steps: [String]) {
        guard !steps.isEmpty else { return }
        ask(about: steps, then: { [self] in model.send("combo", ["steps": .array(steps.map(JSON.string))], to: { $0.free && !$0.control.driving }, quiet: true) })
    }
    func play(_ pin: DrivePin) {
        switch pin.kind {
        case .face: express(pin.name)
        case .sound: sound(pin.name)
        case .move: if let move = targets.lazy.flatMap(\.moves).first(where: { $0.name == pin.name }) { perform(move) }
        case .combo: run(pin.steps)
        }
    }
    func canPlay(_ pin: DrivePin) -> Bool {
        switch pin.kind {
        case .face: targets.contains(where: canShow(pin.name))
        case .sound: targets.contains(where: \.ready)
        case .move: targets.contains(where: canDo(pin.name))
        case .combo: targets.contains { $0.free && !$0.control.driving }
        }
    }
    /// A real duck asks before a move that fell over in its rehearsal, and before it goes somewhere by itself.
    private func ask(about steps: [String], then go: @escaping @MainActor () -> Void) {
        let doubts = targets.filter(\.ready).compactMap { Steps.question(before: steps, on: $0) }
        guard let first = doubts.first else { return go() }
        question = DriveQuestion(title: first.title, message: doubts.map(\.text).joined(separator: " "), yes: "Go on", job: go)
    }
    func start(_ game: DriveGame) {
        let able = targets.filter(game.canStart), real = able.filter(\.isReal)
        let go: @MainActor () -> Void = { [self] in model.send("play", ["name": .string(game.name.rawValue), "on": true, "alone": .bool(game.alone)], to: game.canStart) }
        guard game.walks, !real.isEmpty else { return go() }
        question = DriveQuestion(title: "\(game.label): is the floor clear?", message: "\(names(real)) will walk without you until you end the game or press Stop. There must be no stairs or edges.", yes: "Start", job: go)
    }
    func endGames() { model.send("play", ["on": false], to: { $0.live.online && !$0.live.games.isEmpty }) }
    func names(_ ducks: [Duck]) -> String { ducks.map(\.name).formatted(.list(type: .and)) }
}
