#if DEBUG
import ActivityKit
import AppIntents
import QuackKit
import SwiftUI

/// Runs intents the way Siri does and shows what they answer: `-screen siri -runIntent walk,turn,status`, or `all`.
struct IntentLab: View {
    var names: String
    /// Outside the view, because starting a game opens another screen and would end a task of this one.
    @State private var run = LabRun.shared
    private var results: [LabRun.Result] { run.results }
    private static let all: [(String, @MainActor () async throws -> String)] = [
        ("status", { try await CheckDucks().perform().value ?? "" }),
        ("walk", { try await WalkDuck(.forward, seconds: 1).perform().value ?? "" }),
        ("metres", { try await WalkDuck(.backward, metres: 4).perform().value ?? "" }),
        ("turn", { try await TurnDuck(.right, degrees: 45).perform().value ?? "" }),
        ("look", { try await LookDuck(.down).perform().value ?? "" }),
        ("sit", { try await SeatDuck(.sit).perform().value ?? "" }),
        ("sitagain", { try await SeatDuck(.sit).perform().value ?? "" }),
        ("stand", { try await SeatDuck(.stand).perform().value ?? "" }),
        ("express", { let i = ExpressDuck(); i.expression = ExpressionEntity(id: ExpressionEntity.names()[0]); return try await i.perform().value ?? "" }),
        ("sound", { let i = SoundDuck(); i.sound = SoundEntity(id: SoundEntity.names()[0]); return try await i.perform().value ?? "" }),
        ("move", { let i = RunMove(); i.move = MoveEntity(id: MoveEntity.names().first ?? "nothing learned"); return try await i.perform().value ?? "" }),
        ("combo", { let i = ComboDuck(); i.steps = "look left, wait 1 and then look ahead"; return try await i.perform().value ?? "" }),
        ("badcombo", { let i = ComboDuck(); i.steps = "fly to the moon"; return try await i.perform().value ?? "" }),
        ("action", { try await DoAction(ActionEntity.usual(1)!, duck: nil).perform().value ?? "" }),
        ("light", { let i = LightDuck(); i.color = LightColorEntity(id: LightColorEntity.names()[1]); return try await i.perform().value ?? "" }),
        ("place", { let i = SendDuck(); i.place = PlaceEntity(id: PlaceEntity.names().first ?? "the moon"); return try await i.perform().value ?? "" }),
        ("play", { let i = PlayWithDuck(); i.game = .ball; return try await i.perform().value ?? "" }),
        ("endgame", { try await EndGame().perform().value ?? "" }),
        ("noendgame", { try await EndGame().perform().value ?? "" }),
        ("card", { try await Task.sleep(for: .seconds(3)); return Activity<DuckActivity>.activities.map { "\($0.attributes.kind.title): \($0.content.state.line)" }.joined() }),
        ("endcard", { _ = try await EndActivity(.game).perform(); try await Task.sleep(for: .seconds(1)); return "\(Activity<DuckActivity>.activities.count) cards, \(AppModel.shared.flock?.ducks.filter { !$0.live.games.isEmpty }.count ?? -1) games" }),
        ("see", { try await AskWhatDuckSees().perform().value ?? "" }),
        ("tell", { try await TellDuck("Look left then chirp").perform().value ?? "" }),
        ("thinker", { let i = SwitchThinker(duck: nil); i.value = true; return try await i.perform().value ?? "" }),
        ("stop", { try await StopDucks().perform().value ?? "" }),
    ]
    var body: some View {
        List {
            ForEach(results.indices, id: \.self) { i in
                HStack(alignment: .firstTextBaseline) {
                    Image(systemName: results[i].ok ? "checkmark.circle.fill" : "xmark.circle.fill").foregroundStyle(results[i].ok ? Theme.green : Theme.amber)
                    Text(results[i].name).bold().frame(width: 84, alignment: .leading)
                    Text(results[i].text)
                }
                .font(.caption).listRowInsets(.init(top: 2, leading: 10, bottom: 2, trailing: 8))
            }
        }
        .environment(\.defaultMinListRowHeight, 10).listStyle(.plain)
        .navigationTitle("Ducks \(DuckEntity.all().count), actions \(ActionEntity.names().count), places \(PlaceEntity.names().count)").navigationBarTitleDisplayMode(.inline)
        .task { run.start(names, Self.all) }
    }
}
@MainActor @Observable
final class LabRun {
    struct Result { var name, text: String; var ok: Bool }
    static let shared = LabRun()
    private(set) var results: [Result] = []
    @ObservationIgnored private var job: Task<Void, Never>?
    func start(_ names: String, _ all: [(String, @MainActor () async throws -> String)]) {
        guard job == nil else { return }
        job = Task {
            try? await AppDoor.linked()
            try? await Task.sleep(for: .seconds(UserDefaults.standard.double(forKey: "labWait")))
            for (name, work) in all where names == "all" || names.split(separator: ",").contains(Substring(name)) {
                let start = ContinuousClock.now
                var text = "", ok = true
                do { text = try await work() } catch {
                    ok = false
                    text = (error as? any CustomLocalizedStringResourceConvertible).map { String(localized: $0.localizedStringResource) } ?? error.localizedDescription
                }
                let time = (ContinuousClock.now - start).formatted(.units(allowed: [.seconds], fractionalPart: .show(length: 1)))
                results.append(Result(name: name, text: "\(text)  [\(time)]", ok: ok))
                if AppModel.shared.tab != .flock { try? await Task.sleep(for: .seconds(2)); AppModel.shared.go(.siri) }
            }
        }
    }
}
#endif
