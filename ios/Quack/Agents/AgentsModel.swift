import QuackKit
import SwiftUI

/// The agents' settings while a screen shows them: read every few seconds, changed one at a time.
@MainActor @Observable
final class AgentsModel {
    private(set) var info: AgentsInfo?
    /// Why the last thing failed, in the dashboard's words.
    var problem = ""
    /// Something is being changed.
    private(set) var busy = false
    /// Rises with each change, so an older reading cannot undo it on screen.
    @ObservationIgnored private var turn = 0

    func watch(_ api: API) async {
        while !Task.isCancelled {
            let mine = turn
            do {
                let new = try await api.agents()
                if mine == turn { if info != new { info = new }; if info != nil, offline { problem = ""; offline = false } }
            } catch { if !Task.isCancelled, mine == turn { problem = error.localizedDescription; offline = true } }
            try? await Task.sleep(for: .seconds(2.5))
        }
    }
    /// The problem is only that nothing could be read, so the next reading clears it.
    @ObservationIgnored private var offline = false

    /// Returns true when the dashboard took it.
    @discardableResult
    func change(_ job: @escaping () async throws -> AgentsInfo?) async -> Bool {
        guard !busy else { return false }
        turn += 1; busy = true; problem = ""; offline = false
        defer { turn += 1; busy = false }
        do { if let new = try await AppModel.shared.sharing(job) { info = new }; return true }
        catch { if !(error is CancellationError) { problem = error.localizedDescription }; return false }
    }
    func act(_ job: @escaping () async throws -> AgentsInfo?) { Task { await change(job) } }
}
