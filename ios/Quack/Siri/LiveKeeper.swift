import ActivityKit
import QuackKit
import UIKit

/// The Live Activity while a duck plays a game or is driven. Calls and live sessions show their own.
@MainActor
final class LiveKeeper {
    private var activity: Activity<DuckActivity>?
    private var shown: DuckActivity.ContentState?
    private var lastDriven = Date.distantPast
    private var leaving: Task<Void, Never>?
    /// iOS lets an app run on for about half a minute after the person leaves.
    private static let grace = 22.0

    func keep(_ model: AppModel) {
        let flock = model.flock.flatMap { $0.connection == .open ? $0 : nil }
        if model.drive?.active == true { lastDriven = .now }
        let player = flock?.targets.first { !$0.live.games.isEmpty }
        // Written only when it changes: views follow this set.
        if (player != nil) != model.awake.contains("game") { if player == nil { model.awake.remove("game") } else { model.awake.insert("game") } }
        // Something else that kept the app awake, such as a call or the watch, has ended.
        if UIApplication.shared.applicationState == .background { left(model) }
        // Between two pushes of the stick the card stays.
        let driving = flock != nil && Date.now.timeIntervalSince(lastDriven) < 20
        guard let flock, let duck = player ?? (driving ? flock.targets.first : nil) else { return end(link: flock != nil) }
        let kind: DuckActivity.Kind = player != nil ? .game : .drive
        if let activity, activity.attributes.kind != kind || activity.attributes.duck != duck.id { end(link: true) }
        let news = DriveGame.news(duck).first
        let state = DuckActivity.ContentState(line: leaving != nil ? "Come back to Quack soon, or the game ends" : kind == .drive ? "Driving" : [news?.title, news?.detail].compactMap { $0?.isEmpty == false ? $0 : nil }.joined(separator: " · "), battery: duck.battery)
        guard state != shown else { return }
        shown = state
        if let activity { Task { await activity.update(.init(state: state, staleDate: .now + 60)) } }
        else if ActivityAuthorizationInfo().areActivitiesEnabled, UIApplication.shared.applicationState == .active {
            activity = try? Activity.request(attributes: DuckActivity(duck: duck.id, name: duck.name, kind: kind, started: .now), content: .init(state: state, staleDate: .now + 60))
        }
    }
    /// The dashboard ends a game when its player leaves. A look at a message should not end it, so the link stays for as
    /// long as iOS allows, with End on the Lock Screen. During a call it stays anyway.
    func left(_ model: AppModel) {
        guard model.awake == ["game"], leaving == nil else { return }
        var time = UIBackgroundTaskIdentifier.invalid
        func go() {
            model.awake.remove("game")
            if UIApplication.shared.applicationState == .background, !model.keepsAwake { model.flock?.stop() }
            keep(model)
        }
        func done() { guard time != .invalid else { return }; UIApplication.shared.endBackgroundTask(time); time = .invalid }
        time = UIApplication.shared.beginBackgroundTask { [weak self] in self?.leaving?.cancel(); go(); done() }
        leaving = Task {
            defer { leaving = nil }
            try? await Task.sleep(for: .seconds(Self.grace))
            guard time != .invalid else { return }
            go()
            // The goodbye to the dashboard and the last words on the card still have to get out.
            try? await Task.sleep(for: .seconds(1.5))
            done()
        }
    }
    func back() { leaving?.cancel() }
    private func end(link: Bool) {
        guard let activity else { return }
        let last = DuckActivity.ContentState(line: link ? "It ended" : "Quack was closed, so it ended", battery: shown?.battery)
        self.activity = nil; shown = nil
        Task { await activity.end(.init(state: last, staleDate: nil), dismissalPolicy: link ? .immediate : .after(.now + 60)) }
    }
    /// Left over from an app that was closed.
    static func clear() {
        for old in Activity<DuckActivity>.activities where [.game, .drive].contains(old.attributes.kind) { Task { await old.end(nil, dismissalPolicy: .immediate) } }
    }
}
