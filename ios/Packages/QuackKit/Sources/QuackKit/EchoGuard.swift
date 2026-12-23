import Foundation

/// Tells a person who talks over the duck from the duck's own voice in the microphone. The same rule as the dashboard's.
public struct EchoGuard: Sendable {
    public enum Verdict: Sendable, Equatable {
        /// Pass it on.
        case open
        /// Only the duck's own voice.
        case echo
        /// The person began to talk over the duck: stop the duck, then pass it on.
        case interrupt
    }
    /// The phone takes the duck's voice out of the microphone itself. Then everything is passed on, and this only notices
    /// the interruption, sooner and more exactly than the speech model could.
    public var cancelled: Bool
    private var level: Float = 0
    private var loud = 0.0, spoke = 0.0
    private var speaking = false, open = false

    public init(cancelled: Bool = false) { self.cancelled = cancelled }

    /// `level` is the loudness of a piece of `seconds`; `speaking` says whether the duck can be heard now.
    public mutating func check(level now: Float, seconds: Double, speaking duck: Bool) -> Verdict {
        guard duck else { speaking = false; open = false; return .open }
        if !speaking { speaking = true; loud = 0; spoke = 0 }
        if open { return .open }
        let quiet: Verdict = cancelled ? .open : .echo
        spoke += seconds
        if spoke < 0.5 {
            // Learn how loud the duck itself arrives here.
            level = max(level * 0.97, now)
            return quiet
        }
        if now > max(0.02, level * 2) {
            loud += seconds
            // One loud click is not a person.
            open = loud >= 0.2
            return open ? .interrupt : quiet
        }
        loud = max(0, loud - seconds)
        level = max(now, level * Float(pow(0.5, seconds / 1.5)))
        return quiet
    }
}
