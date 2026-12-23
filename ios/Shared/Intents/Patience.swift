import AppIntents
import QuackKit

typealias StepProgress = @MainActor (Int, Int) -> Void

/// A trip or a long combination. iOS gives an intent 30 seconds; from iOS 27 it may ask for more while its progress moves.
protocol PatientIntent: ProgressReportingIntent {}
extension ComboDuck: PatientIntent {}
extension SendDuck: PatientIntent {}
@available(iOS 27.0, watchOS 27.0, *) extension ComboDuck: LongRunningIntent, CancellableIntent {}
@available(iOS 27.0, watchOS 27.0, *) extension SendDuck: LongRunningIntent, CancellableIntent {}

extension PatientIntent {
    /// Runs `job` with the seconds it may take and where to report its steps.
    func patiently(_ job: @escaping (Double, @escaping StepProgress) async throws -> Errand) async throws -> Errand {
        guard #available(iOS 27.0, watchOS 27.0, *), let long = self as? any LongRunningIntent & CancellableIntent else { return try await job(24) { _, _ in } }
        let progress = progress
        return try await long.performBackgroundTask {
            try await job(170) { at, count in
                progress.totalUnitCount = Int64(count) * 1000
                // A slow creep inside each step: a progress that stands still ends the intent.
                let start = Int64(at) * 1000
                progress.completedUnitCount = progress.completedUnitCount < start ? start : min(start + 990, progress.completedUnitCount + 1)
            }
        } onCancel: { _ in Task { _ = try? await Remote.stop() } }
    }
}
