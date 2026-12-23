import ActivityKit
import Foundation

/// The call or live session on the Lock Screen and in the Dynamic Island. How it looks is in the widget extension.
@MainActor
final class CallActivity {
    private var activity: Activity<DuckActivity>?
    private var shown: DuckActivity.ContentState
    private var wanted: DuckActivity.ContentState
    private var job: Task<Void, Never>?

    init(_ kind: DuckActivity.Kind, duck: String, name: String, line: String, battery: Int?) {
        shown = .init(line: line, battery: battery); wanted = shown
        guard ActivityAuthorizationInfo().areActivitiesEnabled else { return }
        activity = try? Activity.request(attributes: DuckActivity(duck: duck, name: name, kind: kind, started: .now),
                                         content: .init(state: shown, staleDate: nil))
    }
    func update(line: String, battery: Int?, speaking: Bool) {
        wanted = .init(line: String(line.suffix(180)), battery: battery, speaking: speaking)
        guard let activity, wanted != shown, job == nil else { return }
        // Words arrive many times a second; the Lock Screen gets the newest at most once a second.
        job = Task { [weak self] in
            if let self { self.shown = self.wanted; await activity.update(.init(state: self.shown, staleDate: nil)) }
            try? await Task.sleep(for: .seconds(1))
            guard let self, !Task.isCancelled else { return }
            self.job = nil
            self.update(line: self.wanted.line, battery: self.wanted.battery, speaking: self.wanted.speaking)
        }
    }
    /// `reason` stays on the Lock Screen for a moment. Without one it goes at once.
    func end(_ reason: String = "") {
        job?.cancel()
        guard let activity else { return }
        self.activity = nil
        let last = DuckActivity.ContentState(line: reason, battery: shown.battery)
        Task { await activity.end(.init(state: last, staleDate: nil), dismissalPolicy: reason.isEmpty ? .immediate : .after(.now + 20)) }
    }
    /// Nothing runs right after the app began, so what is still shown is left over from one that was closed.
    static func clear(_ kind: DuckActivity.Kind) {
        for old in Activity<DuckActivity>.activities where old.attributes.kind == kind { Task { await old.end(nil, dismissalPolicy: .immediate) } }
    }
}
