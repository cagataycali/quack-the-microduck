import Foundation

/// Numbers and names of the robot, as a person says them. The same words as the dashboard's Care page.
public enum CareWords {
    /// Shown when an answer was lost on the way: the robot may have done it or not.
    public static let away = "Connection lost before confirmation. Check the current state before trying again."

    /// Why it is offline. The server's reasons are sentences for people, except the one for a duck that fell silent.
    static func offline(_ reason: String) -> String {
        switch reason {
        case "": "The dashboard cannot reach it. Is it switched on and near?"
        case "Stale robot telemetry": "It stopped answering. Is it still switched on and near its Wi-Fi?"
        default: reason
        }
    }
    public static func span(_ seconds: Double) -> String {
        guard seconds.isFinite else { return "—" }
        let (minutes, hours, days) = (seconds / 60, seconds / 3600, seconds / 86400)
        return days >= 2 ? "\(Int(near: days)) days" : hours >= 1.5 ? String(format: hours < 10 ? "%.1f h" : "%.0f h", hours)
            : minutes >= 1.5 ? "\(Int(near: minutes)) min" : "\(Int(near: seconds)) s"
    }
    public static func size(_ bytes: Double) -> String {
        bytes >= 1e9 ? String(format: bytes >= 1e10 ? "%.0f GB" : "%.1f GB", bytes / 1e9) : bytes >= 1e6 ? String(format: bytes > 1e7 ? "%.0f MB" : "%.1f MB", bytes / 1e6) : String(format: "%.0f kB", bytes / 1e3)
    }
    public static func day(_ ts: Double) -> String { Date(timeIntervalSince1970: ts).formatted(date: .abbreviated, time: .shortened) }
    public static func number(_ value: Double, _ unit: String = "") -> String {
        let digits = value == value.rounded() ? 0 : abs(value) < 10 ? 2 : 1
        let text = value.formatted(.number.precision(.fractionLength(0...digits)))
        return unit.isEmpty ? text : unit.hasPrefix("°") ? text + (unit == "°C" ? " °C" : unit) : text + " " + unit
    }
    /// "left_hip_yaw" or "ground-pick" → "Left hip yaw", "Ground pick"
    public static func spoken(_ key: String) -> String { key.replacingOccurrences(of: "-", with: " ").titled }
    /// Any value in one line.
    public static func plain(_ j: JSON) -> String {
        switch j {
        case .number(let v): return v.formatted(.number.precision(.fractionLength(0...4)).grouping(.never))
        case .array(let v): return v.isEmpty ? "—" : v.map(plain).joined(separator: " · ")
        case .object(let v): return v.isEmpty ? "—" : v.sorted { $0.key < $1.key }.map { "\(spoken($0.key)) \(plain($0.value))" }.joined(separator: " / ")
        default: return j.text
        }
    }
    /// Three numbers a person typed, for a motion's command. Nil when it is anything else.
    public static func triple(_ text: String) -> [Double]? {
        let parts = text.split { $0 == " " || $0 == ";" || $0.isNewline || $0 == "," }.map { Double($0) }
        return parts.count == 3 && parts.allSatisfy { $0?.isFinite == true } ? parts.compactMap { $0 } : nil
    }
}
