import Foundation

/// How old a widget's news is, in words. A widget is redrawn rarely, so it says its age instead of pretending to be live.
struct Age: Equatable {
    var minutes: Int
    init(_ date: Date, now: Date) { minutes = max(0, Int(now.timeIntervalSince(date) / 60)) }
    var text: String {
        switch minutes {
        case ..<2: "Just now"
        case ..<60: "\(minutes) min ago"
        case ..<1440: "\(minutes / 60) h ago"
        default: minutes < 2880 ? "Yesterday" : "\(minutes / 1440) days ago"
        }
    }
    /// Too old to say how a duck is.
    var isStale: Bool { minutes >= 45 }

    /// The moments at which the words change, for a timeline that is not reloaded in time.
    static func moments(from now: Date) -> [Date] {
        ([0, 2, 5, 10, 15, 20, 30, 45] + Array(stride(from: 60, through: 720, by: 60))).map { now.addingTimeInterval(Double($0) * 60) }
    }
}
