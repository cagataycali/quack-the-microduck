import Foundation

/// Why some of the chosen ducks cannot be moved from here, in the dashboard's words, and the one thing that helps.
public struct DriveNotice: Identifiable, Equatable, Sendable {
    public enum Way: Equatable, Sendable {
        case enable
        /// Only older dashboards give the controls to one screen: a friend holds it, and the owner may take it back at any time.
        case takeBack
        /// The same with another of the owner's own screens.
        case takeOver
        case endGame, getUp, start, openCare
    }
    public var reason: String
    /// Who stopped it, when the dashboard knows.
    public var detail = ""
    public var ducks: [Duck]
    public var way: Way?
    /// The ducks the button is for.
    public var helps: [Duck] = []
    public var id: String { reason }
    /// A robot will be able to move once this is done, so a person checks the floor first.
    public var asksFirst: Bool { [.enable, .takeBack, .takeOver].contains(way) && helps.contains(where: \.isReal) }

    public static func all(_ ducks: [Duck]) -> [DriveNotice] {
        var order: [String] = [], groups: [String: [Duck]] = [:]
        for duck in ducks {
            guard let reason = obstacle(duck) else { continue }
            if groups[reason] == nil { order.append(reason) }
            groups[reason, default: []].append(duck)
        }
        return order.map { reason in
            let stuck = groups[reason]!
            var notice = DriveNotice(reason: reason, ducks: stuck)
            let playing = stuck.filter { blocked($0) && !$0.live.games.isEmpty }
            let asleep = stuck.filter { blocked($0) && $0.about.allowMotion && $0.live.readiness.enabled == false }
            let lying = stuck.filter {
                blocked($0) && $0.isReal && $0.live.online && $0.about.allowMotion && ($0.live.safety?.fallen != false || $0.live.readiness.homed == false)
            }
            let free = stuck.filter(\.canEnable)
            let elsewhere = stuck.filter { $0.live.online && !blocked($0) && !$0.live.control.armed && $0.live.control.busy && !$0.live.control.guest }
            (notice.way, notice.helps) = if !playing.isEmpty { (.endGame, playing) }
                else if !asleep.isEmpty { (.openCare, asleep) }
                else if !lying.isEmpty { (lying.contains { $0.live.safety?.fallen != false } ? .getUp : .start, lying) }
                else if !free.isEmpty { (free.contains { $0.live.control.busy } ? .takeBack : .enable, free) }
                else if !elsewhere.isEmpty { (.takeOver, elsewhere) }
                else { (nil, []) }
            if notice.way == .enable { notice.detail = stuck.lazy.map(\.live.control.pauseReason).first { !$0.isEmpty && $0 != reason } ?? "" }
            return notice
        }
    }
    private static func blocked(_ duck: Duck) -> Bool { !(duck.live.control.blocked ?? "").isEmpty }
    static func obstacle(_ duck: Duck) -> String? {
        let c = duck.live.control
        if let why = c.blocked, !why.isEmpty { return why }
        if c.armed { return nil }
        if c.busy { return c.guest ? "\(c.holder ?? "A friend") has control" : "Another of your screens has control" }
        return "Motion is off"
    }
}
