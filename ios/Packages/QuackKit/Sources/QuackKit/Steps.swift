import Foundation

/// Steps in the dashboard's own words (`app/steps.py`), from what a person asked for.
public enum Steps {
    /// The dashboard walks as long as it is told. Nobody may be watching when Siri asks, so a walk stays short.
    public static let walk = 0.5...10.0, turn = 10.0...360.0

    /// `way` is forward, backward, left or right. Metres win over seconds, and without either it is a few steps.
    public static func walk(_ way: String, seconds: Double? = nil, metres: Double? = nil, speed: Double) -> String {
        // Backward and sideways the dashboard walks at three quarters of its speed forward.
        let pace = max(0.05, way == "forward" ? speed : speed * 0.75)
        let time = metres.map { abs($0) / pace } ?? seconds ?? 2
        return "walk \(way) \(plain(time.isFinite ? min(max(time, walk.lowerBound), walk.upperBound) : 2))"
    }
    /// The longest distance a walk may ask for.
    public static func reach(_ way: String, speed: Double) -> Double { walk.upperBound * (way == "forward" ? speed : speed * 0.75) }
    public static func turn(_ way: String, degrees: Double? = nil) -> String {
        "turn \(way) \(plain(min(max(degrees ?? 90, turn.lowerBound), turn.upperBound))) degrees"
    }
    public static func look(_ way: String, degrees: Double? = nil) -> String {
        guard way != "ahead", let degrees, degrees > 0 else { return "look \(way)" }
        return "look \(way) \(plain(degrees)) degrees"
    }
    /// By name when the dashboard can read the name, so a place that moved is still found; else by where it was.
    public static func go(to place: Place) -> String {
        let name = place.name.lowercased()
        let readable = name.wholeMatch(of: #/[a-z][a-z0-9_ \-]{0,39}/#) != nil && !["left", "right", "back", "forward", "backward", "ahead"].contains(name)
        return readable ? "go to \(name)" : String(format: "go to %.2f %.2f", locale: Locale(identifier: "en_US_POSIX"), place.x, place.y)
    }
    /// "walk forward 2, look left and then chirp" → three steps.
    public static func split(_ text: String) -> [String] {
        text.replacing(#/(?i)\s*(?:,|;|\n|→|>|\bthen\b|\band\b)\s*/#, with: ",").split(separator: ",")
            .map { $0.trimmingCharacters(in: CharacterSet(charactersIn: " .!")) }.filter { !$0.isEmpty }
    }
    private static func plain(_ v: Double) -> String { v == v.rounded() ? String(Int(near: v)) : String(format: "%.1f", locale: Locale(identifier: "en_US_POSIX"), v) }
}
