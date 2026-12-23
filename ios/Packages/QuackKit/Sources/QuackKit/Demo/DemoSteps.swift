import Foundation

/// One step of a combo, read from the dashboard's own words. After `app/steps.py`.
struct DemoStep {
    enum Kind: String { case wait, head, drive, pose, mouth, light, sound, seat, express, move, go, explore, survey }
    var kind: Kind
    var label: String
    var name = ""
    var seconds = 0.0
    var x = 0.0, y = 0.0, turn = 0.0
    /// Radians to turn; 0 turns for a time.
    var angle = 0.0
    var yaw = 0.0, pitch = 0.0, roll = 0.0, height = 0.0, level = 1.0
    var on = true
    var isTrip: Bool { kind == .go || kind == .explore || kind == .survey }

    static let head: [String: ClosedRange<Double>] = ["neck": -90...60, "pitch": -90...90, "yaw": -170...170, "roll": -25...25]
    static let body: [String: ClosedRange<Double>] = ["height": -25...10, "roll": -15...15, "pitch": -15...15]
    static let top = 0.4, back = 0.3, rate = 1.0
    static let examples = "curious, chirp, look left, lean right, crouch, red light, walk forward 2, turn right 90 degrees, sit, wait 1"
    static let sounds = ["greet", "chirp", "coo", "inquire", "peck", "bwep", "wheee", "alarm"]
    static let lights = ["white", "red", "green", "blue", "yellow", "cyan", "magenta"]
    private static let ways: [String: (Double, Double)] = ["forward": (1, 0), "forwards": (1, 0), "ahead": (1, 0), "back": (-1, 0), "backward": (-1, 0),
                                                           "backwards": (-1, 0), "left": (0, 1), "right": (0, -1)]
    private static let heights: [String: Double] = ["crouch": -25, "crouch down": -25, "squat": -25, "get low": -25, "stretch": 10, "stretch up": 10,
                                                    "stand tall": 10, "straighten": 0, "straighten up": 0, "stand straight": 0]
    private static let leans: [String: (Double, Double)] = ["left": (-1, 0), "right": (1, 0), "forward": (0, 1), "forwards": (0, 1), "back": (0, -1),
                                                            "backward": (0, -1), "backwards": (0, -1)]

    static func read(_ text: String, faces: [String: DemoTrack]) throws -> DemoStep {
        var words = text.lowercased().map { $0.isLetter || $0.isNumber || "_.°-".contains($0) ? String($0) : " " }.joined()
            .split(separator: " ").map(String.init)
        while let first = words.first, words.count > 1, ["and", "then", "please", "now", "do", "does", "play", "act", "be", "feel", "show", "perform", "make", "say", "a", "an", "the", "some"].contains(first) { words.removeFirst() }
        let whole = words.joined(separator: " ")
        guard !whole.isEmpty, whole.count <= 60 else { throw DemoRefused("Write short steps such as \(examples)") }
        var value: Double?, unit = ""
        // A number at the end belongs to the step: "walk forward 2", "turn left 90 degrees", "wait 1.5s".
        var core = words.filter { $0 != "for" && $0 != "to" && $0 != "the" && $0 != "your" }
        if let at = core.lastIndex(where: { $0.first?.isNumber == true }), at >= core.count - 2 {
            let digits = core[at].prefix { $0.isNumber || $0 == "." }
            value = Double(digits); unit = String(core[at].dropFirst(digits.count)) + (at + 1 < core.count ? core[at + 1] : "")
            if ["", "s", "sec", "second", "seconds", "°", "deg", "degrees", "m"].contains(unit) { core.removeSubrange(at...) } else { value = nil }
        }
        func number(_ fallback: Double, most: Double = .infinity) -> Double { value.map { min(most, max(0.2, $0)) } ?? fallback }
        let first = core.first ?? "", rest = core.dropFirst().joined(separator: " ")

        if ["wait", "pause", "hold", "rest"].contains(first), rest.isEmpty {
            let s = number(1)
            return DemoStep(kind: .wait, label: "wait \(short(s)) s", seconds: s)
        }
        if ["look", "face", "glance"].contains(first) {
            switch rest {
            case "ahead", "forward", "forwards", "center", "centre", "straight", "straight ahead": return DemoStep(kind: .head, label: "look ahead", seconds: 0.5)
            case "left": return DemoStep(kind: .head, label: "look left", seconds: 0.5, yaw: number(35, most: 170))
            case "right": return DemoStep(kind: .head, label: "look right", seconds: 0.5, yaw: -number(35, most: 170))
            case "down": return DemoStep(kind: .head, label: "look down", seconds: 0.5, pitch: number(18, most: 90))
            case "up": return DemoStep(kind: .head, label: "look up", seconds: 0.5, pitch: -number(18, most: 90))
            case "all around", "around", "around room": return DemoStep(kind: .survey, label: "look all around")
            default: break
            }
        }
        if ["turn", "spin", "rotate"].contains(first), ["", "left", "right", "around", "around left", "around right"].contains(rest) {
            let right = rest.hasSuffix("right"), way = right ? "right" : "left"
            var angle = (first == "spin" ? 360 : rest.hasPrefix("around") ? 180 : 90) * Double.pi / 180
            if let value { angle = unit.hasPrefix("°") || unit.hasPrefix("d") || unit.isEmpty && value > 10 ? value * .pi / 180 : 0 }
            let seconds = (max(0.2, angle > 0 ? angle / rate : value ?? 1) * 10).rounded() / 10
            return DemoStep(kind: .drive, label: angle > 0 ? "turn \(way) \(Int((angle * 180 / .pi).rounded()))°" : "turn \(way) \(short(seconds)) s",
                            seconds: seconds, turn: right ? -1 : 1, angle: angle)
        }
        if ["walk", "go", "move", "step", "waddle", "march"].contains(first), let way = ways[rest.isEmpty ? "forward" : rest] {
            let s = number(2)
            return DemoStep(kind: .drive, label: "walk \(rest.isEmpty ? "forward" : rest) \(short(s)) s", seconds: s, x: way.0, y: way.1)
        }
        if ["go", "walk", "head", "navigate", "return", "move", "come"].contains(first), let to = words.firstIndex(of: "to") {
            let after = words[(to + 1)...]
            let spots = after.compactMap { Double($0.trimmingCharacters(in: .letters)) }
            if spots.count == 2 { return DemoStep(kind: .go, label: String(format: "go to (%.2f, %.2f)", spots[0], spots[1]), x: spots[0], y: spots[1]) }
            let place = after.drop { ["the", "your", "my"].contains($0) }.joined(separator: " ")
            if !place.isEmpty { return DemoStep(kind: .go, label: "go to \(place)", name: place) }
        }
        if first == "explore", ["", "room", "home", "house", "map"].contains(rest) { return DemoStep(kind: .explore, label: "explore") }
        if whole == "survey" || whole == "scan the room" { return DemoStep(kind: .survey, label: "look all around") }
        if first == "lean", let way = leans[rest] {
            let by = number(12, most: 15)
            return DemoStep(kind: .pose, label: "lean \(rest)", seconds: 0.9, pitch: way.1 * by, roll: way.0 * by)
        }
        if let height = heights[whole] { return DemoStep(kind: .pose, label: whole, seconds: 0.9, height: height) }
        if ["open", "close", "shut"].contains(first), ["beak", "mouth", "bill"].contains(rest) {
            return DemoStep(kind: .mouth, label: "\(first == "open" ? "open" : "close") beak", seconds: 0.4, level: first == "open" ? 1 : 0)
        }
        if words.contains(where: { ["light", "lights", "lamp", "flashlight"].contains($0) }), words.allSatisfy({ ["turn", "switch", "on", "off", "the", "light", "lights", "lamp", "flashlight"].contains($0) || lights.contains($0) }) {
            let off = words.contains("off"), color = words.first(where: lights.contains) ?? ""
            return DemoStep(kind: .light, label: off ? "light off" : "\(color.isEmpty ? "the" : color) light", name: color, seconds: 0.2, on: !off)
        }
        if first.hasPrefix("whe"), first.allSatisfy({ "whe".contains($0) }) { return DemoStep(kind: .sound, label: "wheee", name: "wheee", seconds: number(1.5)) }
        switch whole {
        case "sit", "sit down": return DemoStep(kind: .seat, label: "sit", name: "sit")
        case "stand", "stand up", "get up": return DemoStep(kind: .seat, label: "stand", name: "stand")
        default: break
        }
        if sounds.contains(whole) { return DemoStep(kind: .sound, label: whole, name: whole, seconds: 0.6) }
        let face = whole.replacingOccurrences(of: " ", with: "_").replacingOccurrences(of: "-", with: "_")
        if let track = faces[face] { return DemoStep(kind: .express, label: whole, name: face, seconds: track.seconds) }
        return DemoStep(kind: .move, label: whole, name: whole)
    }
    static func short(_ v: Double) -> String { v == v.rounded() ? "\(Int(v))" : String(format: "%g", (v * 100).rounded() / 100) }

    /// "look left, then chirp and wait 1" as its three steps.
    static func split(_ text: String) -> [String] {
        text.replacingOccurrences(of: "\\s*(?:,|;|\\n|→|>|\\bthen\\b|\\band\\b)\\s*", with: "|", options: [.regularExpression, .caseInsensitive])
            .split(separator: "|").map { $0.trimmingCharacters(in: CharacterSet(charactersIn: " .!?")) }.filter { !$0.isEmpty }
    }
    static func words(_ text: String) -> Set<String> {
        Set(text.lowercased().split { !$0.isLetter && !$0.isNumber }.map { w in
            guard w.count > 4 else { return String(w) }
            return w.replacingOccurrences(of: "(?:ping|ing|ed|s)$", with: "", options: .regularExpression)
        })
    }
    static func find(_ text: String, in moves: [DemoMove]) -> DemoMove? {
        let plain = { (s: String) in s.lowercased().split { !$0.isLetter && !$0.isNumber }.joined(separator: " ") }
        if let exact = moves.first(where: { plain($0.move.name) == plain(text) || plain($0.move.label) == plain(text) }) { return exact }
        let wanted = words(text).subtracting(["move", "trick", "a", "the", "to"])
        guard !wanted.isEmpty else { return nil }
        return moves.first { wanted.isSubset(of: words($0.move.name)) }
    }
}
