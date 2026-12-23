import QuackKit
import UIKit
import WidgetKit

/// Keeps the small state that widgets show up to date while the app runs: when something changed, at most every 30 seconds,
/// and when the person leaves.
@MainActor
final class GlanceKeeper {
    static let shared = GlanceKeeper()
    /// What the agents said last, from whoever asked.
    var agents: AgentsInfo?
    private var saved: [Glance.Bird]?
    private var shown: [Glance.Bird]?
    private var reloaded = Date.distantPast
    private var runner: Task<Void, Never>?
    private var leaving: Task<Void, Never>?

    /// Runs on while other tabs are open and until the app ends.
    func start() {
        guard runner == nil else { return }
        leaving = Task { [weak self] in
            for await _ in NotificationCenter.default.notifications(named: UIApplication.willResignActiveNotification).map({ _ in () }) { self?.keep(leaving: true) }
        }
        runner = Task { [weak self] in
            try? await Task.sleep(for: .seconds(4))
            while !Task.isCancelled {
                self?.keep()
                if let flock = AppModel.shared.flock {
                    // Drawing needs the GPU, which an app in the background may not use.
                    if flock.connection == .open, UIApplication.shared.applicationState == .active { await TwinSnapshot.keep(flock.ducks) }
                } else { Still.forget(); self?.saved = nil; self?.shown = nil }
                try? await Task.sleep(for: .seconds(30))
            }
        }
    }

    private func keep(leaving: Bool = false) {
        let model = AppModel.shared
        guard let flock = model.flock, let dashboard = model.dashboard, flock.connection == .open, !flock.about.isEmpty else { return }
        let birds = flock.ducks.map { duck in
            Glance.Bird(duck, thinker: agents?.thinkers[duck.id]?.on ?? false,
                        call: model.voice.isOn && flock.focus?.id == duck.id || agents?.voice.devices.first { $0.slug == duck.id }?.active == true)
        }
        if birds != saved { Glance(dashboard: dashboard.dashboard, birds: birds).save(); saved = birds }
        // The system allows few reloads, so only what a person would notice counts, and rarely.
        guard birds.map(\.rough) != shown?.map(\.rough), leaving || Date.now.timeIntervalSince(reloaded) > 300 else { return }
        shown = birds; reloaded = .now
        WidgetCenter.shared.reloadAllTimelines()
    }
}
private extension Glance.Bird {
    /// The same duck without the small changes: a percent of battery or a step of a combination.
    var rough: Glance.Bird {
        var b = self
        b.battery = battery.map { $0 / 10 * 10 }
        b.doing = doing.isEmpty ? "" : "busy"
        return b
    }
}
