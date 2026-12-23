import Foundation
import Observation

/// Sends what a slider or stick asks for: at most one update in 70 ms, one at a time, and always the last.
/// While it is held, and a moment after, it shows what the person asked; then what the duck really does.
@MainActor @Observable
public final class DriveDial<Value: Equatable & Sendable> {
    /// What the person asks for now, or nil.
    public private(set) var held: Value?
    @ObservationIgnored private var next: Value?
    @ObservationIgnored private var pump: Task<Void, Never>?
    @ObservationIgnored private var rest: Task<Void, Never>?
    @ObservationIgnored private let every: Duration
    @ObservationIgnored private let linger: Duration
    @ObservationIgnored private let send: @MainActor (Value) async throws -> Void
    @ObservationIgnored private let failed: @MainActor (Error) -> Void
    /// How it waits. Tests turn the clock by hand.
    @ObservationIgnored var wait: @MainActor (Duration) async -> Void = { try? await Task.sleep(for: $0) }

    public init(every: Duration = .milliseconds(70), linger: Duration = .milliseconds(650),
                send: @escaping @MainActor (Value) async throws -> Void, failed: @escaping @MainActor (Error) -> Void = { _ in }) {
        self.every = every; self.linger = linger; self.send = send; self.failed = failed
    }
    public func change(_ value: Value) {
        held = value; next = value
        rest?.cancel()
        rest = Task { [weak self, linger, wait] in
            await wait(linger)
            if !Task.isCancelled { self?.held = nil }
        }
        guard pump == nil else { return }
        pump = Task { [weak self] in
            while let self, let value = self.next, !Task.isCancelled {
                self.next = nil
                do { try await self.send(value) } catch {
                    // One message for the whole gesture. The next touch tries again.
                    if !Task.isCancelled { self.next = nil; self.held = nil; self.failed(error) }
                }
                await self.wait(self.every)
            }
            if !Task.isCancelled { self?.pump = nil }
        }
    }
    /// Forgets what was asked, for example when the controls are switched off.
    public func drop() {
        pump?.cancel(); pump = nil
        rest?.cancel(); rest = nil
        next = nil; held = nil
    }
}
