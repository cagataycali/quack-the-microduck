import CoreGraphics
import Foundation

/// What the finder sees in the camera picture: the things somebody typed, or everything it knows. Only a dashboard that has
/// a finder sends it.
public struct Found: Codable, Hashable, Sendable {
    public enum State: String, Codable, Sendable { case looking, ok, unavailable }
    /// Empty means everything.
    public var words: [String]
    public var state: State
    public var boxes: [Seen]
    /// The duck has moved since, so the boxes are not where the things are.
    public var moved: Bool
    /// The dashboard takes no longer text in its own field.
    public static let longest = 360

    public init(words: [String] = [], state: State = .ok, boxes: [Seen] = [], moved: Bool = false) {
        self.words = words; self.state = state; self.boxes = boxes; self.moved = moved
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        words = c.get(.words, []); state = c.get(.state, .ok); moved = c.get(.moved, false)
        boxes = c.get(.boxes, [Maybe<Seen>]()).compactMap(\.value)
    }

    /// What it found, in a few words. The same as in the dashboard.
    public var finding: String {
        if state == .unavailable { return "No answer. These are the usual boxes." }
        if state == .looking { return "Looking…" }
        if moved { return "Looking again…" }
        var seen: [(label: String, count: Int)] = []
        for box in boxes {
            if let i = seen.firstIndex(where: { $0.label == box.label }) { seen[i].count += 1 } else { seen.append((box.label, 1)) }
        }
        if seen.isEmpty { return words.isEmpty ? "Nothing it knows" : "Not in the picture" }
        return seen.map { $0.count > 1 ? "\($0.count) × \($0.label)" : $0.label }.joined(separator: ", ")
    }
    /// "sock,  red ball" → ["sock", "red ball"]
    public static func words(in text: String) -> [String] {
        text.split(separator: ",").map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }.filter { !$0.isEmpty }
    }
}

extension Live {
    /// The boxes to draw: the finder's, as long as it answers, otherwise those of the camera watch.
    public var shownBoxes: [Seen] {
        guard let found, found.state != .unavailable else { return sees }
        return found.moved ? [] : found.boxes
    }
}

/// Follows each box from one look to the next, so that it glides to its new place instead of jumping or blinking. The same
/// as `follow` in the dashboard.
public struct BoxTrail: Sendable {
    public struct Box: Hashable, Sendable, Identifiable {
        public var id: Int
        public var seen: Seen
        /// When it was last there, and whether the newest look missed it.
        public var at: Double
        public var late = false
    }
    /// Seconds that a missed box stays, fading out.
    public static let keep = 1.2
    public private(set) var boxes: [Box] = []
    private var ids = 0
    public init() {}

    public mutating func follow(_ sees: [Seen], now: Double) {
        var before = boxes.filter { now - $0.at < Self.keep }
        let here = sees.filter { $0.box.count == 4 }.map { seen -> Box in
            let same = before.indices.filter { before[$0].seen.label == seen.label && Self.shared(before[$0].seen.box, seen.box) > 0.1 }
                .max { Self.shared(before[$0].seen.box, seen.box) < Self.shared(before[$1].seen.box, seen.box) }
            if let same { return Box(id: before.remove(at: same).id, seen: seen, at: now) }
            ids += 1
            return Box(id: ids, seen: seen, at: now)
        }
        let gone = before.filter { old in !here.contains { Self.shared(old.seen.box, $0.seen.box) > 0.3 } }
        boxes = here + gone.map { var one = $0; one.late = true; return one }
    }
    /// How much of two boxes is the same, 0…1.
    static func shared(_ a: [Double], _ b: [Double]) -> Double {
        let both = max(0, min(a[2], b[2]) - max(a[0], b[0])) * max(0, min(a[3], b[3]) - max(a[1], b[1]))
        let all = (a[2] - a[0]) * (a[3] - a[1]) + (b[2] - b[0]) * (b[3] - b[1]) - both
        return all == 0 ? 0 : both / all
    }
}

/// Puts the names of recognised things into the picture so that no two overlap. Beside things that stand close together there is
/// not room for every name. What finds none keeps its frame, and VoiceOver still says all of them.
public enum BoxNames {
    public struct Item: Sendable {
        public var id: Int
        /// Its frame, and how much room its name needs.
        public var box: CGRect, size: CGSize
        public init(id: Int, box: CGRect, size: CGSize) { self.id = id; self.box = box; self.size = size }
        /// In the corner of a large frame, over or under a small one so that the thing stays in sight. Best first. A narrow
        /// thing that is tall, such as a shelf, takes its name inside before it has none.
        func choices(in room: CGRect) -> [CGPoint] {
            // Only the part in sight counts: a shelf may reach over the edge of the picture.
            let box = box.intersection(room)
            guard !box.isNull else { return [] }
            let gap = 4.0, w = size.width, h = size.height, right = box.maxX - w
            let over = box.minY - h - gap, under = box.maxY + gap
            let outside = [CGPoint(x: box.minX, y: over), CGPoint(x: box.minX, y: under), CGPoint(x: right, y: over), CGPoint(x: right, y: under)]
            let inside = [CGPoint(x: box.minX + gap, y: box.minY + gap), CGPoint(x: right - gap, y: box.minY + gap), CGPoint(x: box.minX + gap, y: box.maxY - h - gap)]
            guard box.width >= w + gap * 2, box.height >= 40 else { return outside }
            return box.width >= 130 ? inside + outside : box.height >= h * 4 ? outside + inside : outside
        }
    }
    /// Where each name goes, by id. `room` is the part of the picture in sight, `taken` what lies over it. The thing that has been
    /// in the picture longest chooses first, so names do not swap places while the duck looks on.
    public static func place(_ items: [Item], in room: CGRect, avoiding taken: [CGRect] = []) -> [Int: CGRect] {
        var placed: [Int: CGRect] = [:], used = taken
        for item in items.sorted(by: { $0.id < $1.id }) {
            let spots = item.choices(in: room).lazy.map { at in
                // At the side of the picture a name moves in as far as it must.
                CGRect(origin: CGPoint(x: min(max(at.x, room.minX + 2), room.maxX - item.size.width - 2), y: at.y), size: item.size)
            }
            guard let spot = spots.first(where: { spot in room.contains(spot) && !used.contains { $0.insetBy(dx: 1.5, dy: 1.5).intersects(spot) } }) else { continue }
            placed[item.id] = spot; used.append(spot)
        }
        return placed
    }
}
