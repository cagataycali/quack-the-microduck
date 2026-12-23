import CoreGraphics
import Foundation

extension Sighting {
    public var isAlive: Bool { ["person", "cat", "dog", "bird", "horse", "sheep", "cow", "bear", "duck"].contains(label.lowercased()) }
}

/// Things of one kind that the camera saw close together, shown as one mark.
public struct SightingGroup: Hashable, Sendable, Identifiable {
    /// The newest of them.
    public var newest: Sighting
    public var count: Int
    public var id: String { "\(newest.label) \(newest.x) \(newest.y)" }
    public var title: String {
        let name = newest.label == "tv" ? "TV" : newest.label.titled
        return count > 1 ? "\(name) ×\(count)" : name
    }

    /// Joins what would overlap at this zoom. `radius` is in metres.
    public static func groups(_ all: [Sighting], within radius: Double) -> [SightingGroup] {
        var found: [SightingGroup] = []
        for one in all.sorted(by: { ($0.last, $0.label) > ($1.last, $1.label) }) {
            if let i = found.firstIndex(where: { $0.newest.label == one.label && $0.newest.spot.distance(to: one.spot) <= radius }) {
                found[i].count += 1
            } else { found.append(SightingGroup(newest: one, count: 1)) }
        }
        return found
    }
}

extension SightingGroup {
    /// Which of them have room for a symbol and a name at this zoom. The others stay dots until the map is larger, so a home
    /// full of furniture remains a map. People and animals come first, then what was seen last.
    public static func clear(_ groups: [SightingGroup], scale: Double, room: Double = 64) -> Set<String> {
        var kept: [SightingGroup] = []
        let order = groups.sorted { ($0.newest.isAlive ? 1 : 0, $0.newest.last) > ($1.newest.isAlive ? 1 : 0, $1.newest.last) }
        for one in order where !kept.contains(where: { $0.newest.spot.distance(to: one.newest.spot) * scale < room }) { kept.append(one) }
        return Set(kept.map(\.id))
    }
}

/// Puts names beside their marks so that no two overlap. What finds no room stays a mark without a name until the map is
/// larger. Works in points at one zoom, so names do not jump while the map is dragged.
public enum MapLabels {
    public struct Item: Sendable {
        public var id: String
        public var at: CGPoint
        public var size: CGSize
        /// How far the mark reaches from its point.
        public var radius: CGFloat
        /// Lower comes first and gets the better room.
        public var rank: Int
        public init(id: String, at: CGPoint, size: CGSize, radius: CGFloat = 5, rank: Int = 0) {
            self.id = id; self.at = at; self.size = size; self.radius = radius; self.rank = rank
        }
        var mark: CGRect { CGRect(x: at.x - radius, y: at.y - radius, width: radius * 2, height: radius * 2) }
        /// Beside, under, over and at the corners, best first.
        var choices: [CGRect] {
            let gap = radius + 3, w = size.width, h = size.height
            let right = at.x + gap, left = at.x - gap - w, middle = at.x - w / 2
            let over = at.y - gap - h, under = at.y + gap, level = at.y - h / 2
            return [(right, level), (left, level), (middle, under), (middle, over), (right - 2, under - 4), (left + 2, under - 4),
                    (right - 2, over + 4), (left + 2, over + 4)].map { CGRect(x: $0.0, y: $0.1, width: w, height: h) }
        }
    }

    /// Where each name goes, by id. Names without room are left out.
    public static func place(_ items: [Item], avoiding blocked: [CGRect] = []) -> [String: CGRect] {
        var placed: [String: CGRect] = [:], taken = blocked
        let order = items.enumerated().sorted { ($0.element.rank, $0.offset) < ($1.element.rank, $1.offset) }.map(\.element)
        for item in order {
            let free = item.choices.filter { choice in !taken.contains { $0.intersects(choice) } }
            // Covering another mark is worse than standing on the second-best side, but better than no name for a place.
            func covered(_ r: CGRect) -> Int { items.count { $0.id != item.id && $0.mark.intersects(r) } }
            guard let best = free.enumerated().min(by: { (covered($0.element), $0.offset) < (covered($1.element), $1.offset) })?.element,
                  item.rank == 0 || covered(best) == 0 else { continue }
            placed[item.id] = best
            taken.append(best)
        }
        return placed
    }
}

/// What lies under a finger.
public enum MapHit: Hashable, Sendable {
    case place(Place), sighting(SightingGroup), duck

    public static func find(near point: CGPoint, camera: MapCamera, view: MapViewport, places: [Place], groups: [SightingGroup],
                            duck: MapSpot?, reach: CGFloat = 24) -> MapHit? {
        var best: (hit: MapHit, far: CGFloat)?
        func offer(_ hit: MapHit, _ spot: MapSpot, bonus: CGFloat) {
            let p = camera.point(spot, in: view), far = hypot(p.x - point.x, p.y - point.y)
            if far <= reach, far - bonus < best?.far ?? .infinity { best = (hit, far - bonus) }
        }
        // A named place is the likelier target when marks lie on top of each other.
        places.forEach { offer(.place($0), $0.spot, bonus: 3) }
        groups.forEach { offer(.sighting($0), $0.newest.spot, bonus: 0) }
        if let duck { offer(.duck, duck, bonus: 0) }
        return best?.hit
    }
}
