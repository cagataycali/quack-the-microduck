import Foundation

/// How the map is doing, in words.
public struct MapStatus: Hashable, Sendable {
    public enum Kind: Sendable { case waiting, empty, looking, known, lost, trouble }
    public var kind: Kind
    public var title: String
    /// What it means or what helps. Empty when the title says it all.
    public var detail: String

    /// The robot's own reasons for not knowing where it is.
    static let reasons = [
        "boot": "It has not recognised the room yet.", "carried": "Someone carried it.", "bumped": "It was bumped.",
        "sat": "It just stood up.", "fell": "It fell.", "contradiction": "The room looks different.",
    ]
    public init(kind: Kind, title: String, detail: String = "") { self.kind = kind; self.title = title; self.detail = detail }

    public init(_ duck: Duck, grid: Grid?) {
        let map = duck.live.map, seen = map?.seen, stops = seen?.keyframes ?? grid?.keyframes.count ?? 0
        if !duck.live.online {
            self.init(kind: .trouble, title: "Offline", detail: grid == nil ? duck.live.error : "This is the map as it was last seen.")
        } else if let trouble = map?.trouble {
            let old = (map?.age ?? 0) > 3
            self.init(kind: .trouble, title: old ? "Stale" : "No map", detail: old ? "The last reading is \(MapAge.words(map?.age ?? 0, ago: false)) old. \(trouble.titled)." : trouble.titled)
        } else if seen == nil || grid == nil {
            self.init(kind: .waiting, title: "Waiting for the map")
        } else if let lost = seen?.lost {
            self.init(kind: .lost, title: "Lost", detail: Self.reasons[lost] ?? "Let it look around.")
        } else if seen?.collecting == true {
            self.init(kind: .looking, title: "Looking around", detail: Self.stops(stops))
        } else if grid?.hasSeen != true {
            self.init(kind: .empty, title: "Nothing mapped yet", detail: "\(duck.name) draws its map where it stops and looks around.")
        } else {
            self.init(kind: .known, title: Self.stops(stops), detail: "")
        }
    }
    static func stops(_ n: Int) -> String { n == 1 ? "1 stop" : "\(n) stops" }

    /// Where the duck is, or nil while it does not know. Never the old place of a lost duck.
    public static func pose(_ duck: Duck, grid: Grid?) -> Pose? {
        guard duck.live.online, let map = duck.live.map, map.trouble == nil else { return nil }
        return map.seen?.pose ?? (map.seen?.lost == nil ? grid?.pose : nil)
    }
}

public enum MapAge {
    /// "just now", "40 s ago", "5 min ago", "3 h ago".
    public static func words(_ seconds: Double, ago: Bool = true) -> String {
        let s = max(0, seconds), tail = ago ? " ago" : ""
        if s < 5, ago { return "just now" }
        if s < 90 { return "\(Int(near: s)) s\(tail)" }
        if s < 5400 { return "\(Int(near: s / 60)) min\(tail)" }
        if s < 172_800 { return "\(Int(near: s / 3600)) h\(tail)" }
        return "\(Int(near: s / 86400)) days\(tail)"
    }
    /// 1 when new, fading to 0.45 after half an hour, when the dashboard stops showing it.
    public static func strength(_ seconds: Double) -> Double { 1 - 0.55 * min(1, max(0, seconds / 1800)) }
}

public enum MapLength {
    /// "35 cm" or "1.8 m".
    public static func words(_ metres: Double) -> String {
        metres < 0.995 ? "\(Int(near: metres * 100)) cm" : metres < 9.95 ? String(format: "%.1f m", metres) : "\(Int(near: metres)) m"
    }
    public static func ruler(_ metres: Double) -> String { metres < 1 ? "\(Int(near: metres * 100)) cm" : "\(Int(metres)) m" }
    /// "1.20, −0.40", with a real minus sign.
    public static func coordinates(_ spot: MapSpot) -> String {
        [spot.x, spot.y].map { v in
            let text = String(format: "%.2f", abs(v))
            return (v < 0 && text != "0.00" ? "−" : "") + text
        }.joined(separator: ", ")
    }
}

/// Going somewhere: the words the dashboard understands as a step of a combo.
public enum MapTrip {
    public static let explore = "explore", lookAround = "look all around"

    public static func step(to spot: MapSpot) -> String {
        func number(_ v: Double) -> String { let t = String(format: "%.2f", v); return t == "-0.00" ? "0.00" : t }
        return "go to \(number(spot.x)) \(number(spot.y))"
    }
    /// By name when the dashboard would find just this place, so that it says the name too; otherwise by its coordinates.
    public static func step(to place: Place) -> String {
        let name = place.name.lowercased()
        return plain(name) ? "go to \(name)" : step(to: place.spot)
    }
    /// By name, the duck stops politely short of a person or an animal. The dashboard then picks the newest sighting whose
    /// name fits, unless a place's name does, so this is only for the one it would pick.
    public static func step(to seen: Sighting, among all: [Sighting], places: [Place]) -> String {
        let label = seen.label.lowercased(), stem = label.hasSuffix("s") ? String(label.dropLast()) : label
        let place = places.contains { let n = $0.name.lowercased(); return n.contains(label) || label.contains(n) }
        let newest = all.filter { $0.label.contains(stem) || stem.contains($0.label) }.max { $0.last < $1.last }
        return !place && plain(label) && newest == seen ? "go to \(label)" : step(to: seen.spot)
    }
    /// Words the dashboard reads as a name, not as a direction or a number.
    static func plain(_ name: String) -> Bool {
        let taken = ["forward", "forwards", "ahead", "back", "backward", "backwards", "left", "right"]
        return name.count <= 40 && !taken.contains(name) && name.range(of: "^[a-z][a-z0-9_-]*( [a-z0-9_-]+)*$", options: .regularExpression) != nil
            && !["the ", "your ", "my "].contains { name.hasPrefix($0) }
    }

    // Only agents can name places, so these are sentences for the agent.
    public static func name(_ spot: MapSpot, _ name: String, duck: String) -> String {
        "Name the spot at x \(String(format: "%.2f", spot.x)), y \(String(format: "%.2f", spot.y)) on \(duck)'s map “\(clean(name))”. Do not walk there."
    }
    public static func forget(_ place: Place, duck: String) -> String { "Forget the place “\(place.name)” on \(duck)'s map. Do not walk." }
    /// A name as the dashboard keeps it: single spaces, at most 40 letters.
    public static func clean(_ name: String) -> String {
        String(name.split(whereSeparator: \.isWhitespace).joined(separator: " ").filter { !"“”\"".contains($0) }.prefix(40))
    }

    /// Metres of path still ahead.
    public static func length(_ route: [[Double]]) -> Double {
        let spots = route.filter { $0.count == 2 }.map { MapSpot($0[0], $0[1]) }
        return zip(spots, spots.dropFirst()).reduce(0) { $0 + $1.0.distance(to: $1.1) }
    }
}

extension Depth {
    public struct Nearest: Hashable, Sendable {
        public var metres: Double
        public var index: Int
        /// "ahead", "to the left, low"…
        public var side: String
    }
    /// There is a distance for every row and column. Compared without multiplying, which could be too large.
    public var isWhole: Bool { rows > 0 && cols > 0 && mm.count.isMultiple(of: cols) && mm.count / cols == rows }
    /// The nearest thing the sensor sees. The first value is up and to the left, as the duck sees it.
    public var nearest: Nearest? {
        guard isWhole, let least = mm.compactMap({ $0 }).min() else { return nil }
        // A level floor fills a whole row with nearly the same distance. The middle one speaks for it, or the answer would jump about.
        let middle = Double(cols - 1) / 2
        let equal = mm.enumerated().compactMap { i, v in v.flatMap { $0 <= least + 30 ? (i, $0) : nil } }
        guard let found = equal.min(by: { abs(Double($0.0 % cols) - middle) < abs(Double($1.0 % cols) - middle) }) else { return nil }
        let across = (Double(found.0 % cols) + 0.5) / Double(cols), down = (Double(found.0 / cols) + 0.5) / Double(rows)
        let side = across < 0.3 ? "to the left" : across > 0.7 ? "to the right" : "ahead"
        let height = down < 0.3 ? ", high up" : down > 0.7 ? ", low down" : ""
        return Nearest(metres: least / 1000, index: found.0, side: side + height)
    }
    /// 0 far away … 1 right in front, bending so that near things stand out, as on the dashboard.
    public static func nearness(_ mm: Double) -> Double { 1 - pow(min(1, max(0, (mm - 80) / 2400)), 0.6) }
}

/// How near another duck is, from how strongly it is heard. Walls and bodies change that a lot, so it is said in words.
extension Heard {
    public var nearness: String {
        guard let rssi else { return "in range" }
        return rssi >= -60 ? "right beside it" : rssi >= -70 ? "nearby" : rssi >= -80 ? "across the room" : "far away"
    }
    /// By name when it is one of ours.
    public func name(among flock: [About], besides duck: String) -> String {
        flock.first { $0.id != duck && $0.beacon == id }?.name ?? "Duck " + String(format: "%04X", id)
    }
}

extension Flock {
    /// The one duck that is shown, without reading how it is: views that only need this are not redrawn with every reading.
    public var focusID: String? { about.count == 1 ? about[0].id : open.flatMap { id in about.first { $0.id == id }?.id } }
}
