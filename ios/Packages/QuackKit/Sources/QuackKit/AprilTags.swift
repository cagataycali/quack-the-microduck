import CoreGraphics
import Foundation

/// A printed square with a number that the dashboard found in a camera picture. Points are pixels of that picture.
public struct AprilTag: Hashable, Sendable {
    public var id: Int
    /// What the tag stands for. Only tags of the printed set have a name and a distance.
    public var name: String?
    /// Metres from the camera.
    public var distance: Double?
    /// The tag's own top left, top right, bottom right and bottom left.
    public var corners: [CGPoint]
    public var center: CGPoint
    /// The tips of the arrows X, Y and Z. Nil without a calibrated lens.
    public var axes: [CGPoint]?
    /// When a picture last showed it, and whether the newest one missed it.
    public var at = 0.0
    public var late = false

    public init(id: Int, name: String? = nil, distance: Double? = nil, corners: [CGPoint] = [], center: CGPoint = .zero, axes: [CGPoint]? = nil) {
        self.id = id; self.name = name; self.distance = distance; self.corners = corners; self.center = center; self.axes = axes
    }
    /// "Sock basket", or "Tag 42" for one that has no name.
    public var title: String { name ?? "Tag \(id)" }
    /// "198 Sock basket", as it stands on the picture.
    public var label: String { [String(id), name].compactMap(\.self).joined(separator: " ") }
    /// "198 Sock basket · 39 cm".
    public func label(far: Bool) -> String { label + (far ? distance.map { " · " + MapLength.words($0) } ?? "" : "") }
}

extension AprilTag: Decodable {
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: Name.self)
        id = try c.decode(Int.self, forKey: Name("id"))
        name = c.get(Name("name")).flatMap { (name: String) in name.isEmpty ? nil : name }
        distance = c.get(Name("distance_m"))
        corners = c.get(Name("corners_px"), [])
        if corners.count != 4 { corners = [] }
        axes = c.get(Name("axes_px")).flatMap { (tips: [CGPoint]) in tips.count == 3 ? tips : nil }
        if let known: CGPoint = c.get(Name("center_px")) { center = known } else if !corners.isEmpty {
            center = CGPoint(x: corners.map(\.x).reduce(0, +) / 4, y: corners.map(\.y).reduce(0, +) / 4)
        } else { throw DecodingError.dataCorrupted(.init(codingPath: c.codingPath, debugDescription: "A tag without a place")) }
    }
}

/// The tags of one picture.
public struct TagReading: Hashable, Sendable {
    /// Where the printed bar of the sock lane should lie, once its four floor tags agree.
    public struct Lane: Hashable, Sendable, Decodable {
        public var bar: [CGPoint]
        public var center: CGPoint
        enum CodingKeys: String, CodingKey { case bar = "bar_px", center = "center_px" }
    }
    /// The picture's size in pixels. A pixel's coordinates are those of its middle, so the picture begins at -0.5.
    public var size: CGSize
    public var tags: [AprilTag]
    public var issue: String?
    public var lane: Lane?

    public init(size: CGSize, tags: [AprilTag], issue: String? = nil, lane: Lane? = nil) {
        self.size = size; self.tags = tags; self.issue = issue; self.lane = lane
    }

    /// Seconds that a tag stays, fading out, after the last picture that showed it.
    public static let hold = 0.4

    /// What a detector finds comes and goes from one picture to the next, also when nothing moves. One picture that misses
    /// a tag must not make it blink, and the arrows follow without trembling. The same as `steady` in the dashboard.
    public static func steady(_ last: TagReading?, _ next: TagReading?, now: Double) -> TagReading? {
        var last = last
        if let next, last?.size != next.size { last = nil }
        var before = (last?.tags ?? []).filter { now - $0.at < hold }
        let tags = (next?.tags ?? []).map { tag in
            var new = tag
            new.at = now; new.late = false
            let same = before.indices.filter { before[$0].id == tag.id }.min { before[$0].center.distance(to: tag.center) < before[$1].center.distance(to: tag.center) }
            guard let same else { return new }
            let old = before.remove(at: same)
            // Relative to the middle, so that the arrows do not lag behind a tag that moves.
            if let tips = tag.axes, let was = old.axes {
                new.axes = zip(tips, was).map { tip, was in
                    CGPoint(x: tag.center.x + (tip.x - tag.center.x + was.x - old.center.x) / 2, y: tag.center.y + (tip.y - tag.center.y + was.y - old.center.y) / 2)
                }
            }
            return new
        }
        let late = before.map { var one = $0; one.late = true; return one }
        guard var out = next else {
            guard var kept = last, !late.isEmpty else { return nil }
            kept.tags = late
            return kept
        }
        out.tags = (tags + late).enumerated().sorted { ($0.element.id, $0.offset) < ($1.element.id, $1.offset) }.map(\.element)
        // Without its fourth tag the lane is gone for a picture too.
        if out.lane == nil, out.issue == "incomplete", !late.isEmpty, let lane = last?.lane { out.lane = lane; out.issue = nil }
        return out
    }

    /// The tag under a finger: the nearest one of those within `reach` pixels, or around the finger.
    public func tag(at point: CGPoint, reach: Double) -> AprilTag? {
        tags.filter { tag in
            max(abs(tag.center.x - point.x), abs(tag.center.y - point.y)) <= reach || tag.outline.contains(point)
        }.min { $0.center.distance(to: point) < $1.center.distance(to: point) }
    }
    /// What the command `aim` needs to look at the middle of a tag: −1…1 across and down the picture, and its shape.
    public func aim(at tag: AprilTag) -> (x: Double, y: Double, aspect: Double) {
        func share(_ pixel: Double, of all: Double) -> Double { min(1, max(-1, (2 * pixel + 1) / all - 1)) }
        return (share(tag.center.x, of: size.width), share(tag.center.y, of: size.height), size.width / size.height)
    }
}

extension TagReading: Decodable {
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: Name.self)
        size = try c.decode(CGSize.self, forKey: Name("size"))
        guard size.width > 0, size.height > 0 else { throw DecodingError.dataCorrupted(.init(codingPath: c.codingPath, debugDescription: "An empty picture")) }
        tags = c.get(Name("tags"), [Maybe<AprilTag>]()).compactMap(\.value)
        issue = c.get(Name("issue")); lane = c.get(Name("lane"))
    }
}

/// What comes before a picture that was asked for with its tags.
struct TagHeader: Decodable {
    var reading: TagReading?
    /// The dashboard cannot read tags now, for example without OpenCV.
    var unavailable: Bool
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: Name.self)
        reading = c.get(Name("apriltags")); unavailable = c.get(Name("unavailable"), false)
    }
}

/// Where the number and the name of each tag go: below it, and further down when another one is there already.
public enum TagLabels {
    /// `room` is what can be seen of the picture. Everything in the same units.
    public static func places(_ tags: [[CGPoint]], sizes: [CGSize], in room: CGRect) -> [CGRect] {
        var taken: [CGRect] = []
        for (corners, size) in zip(tags, sizes) {
            let xs = corners.map(\.x), ys = corners.map(\.y), step = size.height + 2
            let middle = ((xs.min() ?? 0) + (xs.max() ?? 0)) / 2
            var y = (ys.max() ?? 0) + 4
            if y + size.height > room.maxY { y = max(room.minY, (ys.min() ?? 0) - size.height - 4) }
            var place = CGRect(origin: CGPoint(x: max(room.minX, min(room.maxX - size.width, middle - size.width / 2)), y: y), size: size)
            while taken.contains(where: { $0.intersects(place) }) { place.origin.y += step }
            taken.append(place)
        }
        return taken
    }
    /// Where a button of this size goes that belongs to a tag: under its label, or over all of it when there is no room.
    public static func buttons(_ tags: [[CGPoint]], labels: [CGRect], size: CGSize, in room: CGRect) -> [CGRect] {
        var taken: [CGRect] = []
        for (corners, label) in zip(tags, labels) {
            let xs = corners.map(\.x), ys = corners.map(\.y), top = min(label.minY, ys.min() ?? 0)
            let middle = ((xs.min() ?? 0) + (xs.max() ?? 0)) / 2, below = label.minY >= ys.max() ?? 0 && label.maxY + size.height <= room.maxY
            var place = CGRect(origin: CGPoint(x: max(room.minX, min(room.maxX - size.width, middle - size.width / 2)), y: below ? label.maxY : max(room.minY, top - size.height)), size: size)
            // Two of them never share a place, or a finger would hit the wrong one.
            while let other = taken.first(where: { $0.intersects(place) }) { place.origin.y = below ? other.maxY : other.minY - size.height }
            taken.append(place)
        }
        return taken
    }
}

extension AprilTag {
    var outline: CGPath {
        let path = CGMutablePath()
        if !corners.isEmpty { path.addLines(between: corners); path.closeSubpath() }
        return path
    }
}
extension CGPoint {
    func distance(to other: CGPoint) -> Double { hypot(x - other.x, y - other.y) }
}
/// One of a list that may hold something this app does not understand. The rest of the list stays.
struct Maybe<T: Decodable>: Decodable {
    var value: T?
    init(from decoder: Decoder) throws { value = try? T(from: decoder) }
}
