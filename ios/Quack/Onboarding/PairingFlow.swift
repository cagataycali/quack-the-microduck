import QuackKit
import SwiftUI
import UIKit

/// Where the person is on the way from "what is this" to a paired phone.
@MainActor @Observable
final class PairingFlow {
    enum Step: Equatable {
        case welcome, scan
        /// A link opened from outside, or one that would replace a dashboard: nothing is sent before a yes.
        case ask(PairingLink)
        case working(PairingLink)
        case failed(PairingLink, PairingProblem)
        case paired
        /// Short pages after pairing, both optional.
        case siri, controls
    }
    private(set) var step = Step.welcome
    /// Waits for the person to answer iOS about the local network.
    private(set) var waitsForNetwork = false
    /// Counts for haptics.
    private(set) var pairedCount = 0
    private(set) var failedCount = 0
    @ObservationIgnored private var job: Task<Void, Never>?

    func show(_ step: Step) {
        job?.cancel(); job = nil; waitsForNetwork = false
        withAnimation(.snappy(duration: 0.45)) { self.step = step }
    }

    /// Trades the code for a key and connects. The code works once, so this runs only on a scan or a tap.
    func pair(_ link: PairingLink, in model: AppModel) {
        show(.working(link))
        // A set link keeps the onboarding on screen while the app connects behind it.
        model.pairing = link
        job = Task {
            do {
                if link.isLocal { try await reach(link) }
                let dashboard = try await link.claim()
                // From here the code is used up: finish even if the person taps away.
                model.connect(dashboard)
                withAnimation(.snappy(duration: 0.45)) { step = .paired }
                pairedCount += 1
            } catch is CancellationError {} catch {
                guard !Task.isCancelled else { return }
                var problem = error as? PairingProblem ?? .unreachable(link.place)
                if case .unreachable = problem {
                    switch await link.path(within: 1.5) {
                    case .offline: problem = .offline
                    case .denied: problem = .localNetwork(link.place)
                    default: break
                    }
                }
                guard !Task.isCancelled else { return }
                failedCount += 1
                withAnimation(.snappy(duration: 0.45)) { step = .failed(link, problem) }
            }
        }
    }

    /// The first contact on a private network makes iOS ask, and it fails until the person has answered.
    private func reach(_ link: PairingLink) async throws {
        var left = 3
        while left > 0 {
            let path = await link.path(within: 2)
            try Task.checkCancellation()
            if path == .ready { waitsForNetwork = false; return }
            // The question of iOS makes the app inactive; that time does not count.
            waitsForNetwork = UIApplication.shared.applicationState != .active
            if !waitsForNetwork { left -= 1 }
            if left == 0 { throw path == .denied ? PairingProblem.localNetwork(link.place) : path == .offline ? .offline : .unreachable(link.place) }
        }
    }
}
