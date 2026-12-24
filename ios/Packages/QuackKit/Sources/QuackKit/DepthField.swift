import CoreGraphics
import Foundation

/// What the distance sensor in the head says about the camera picture: the zones that hit something in it, and how far
/// apart they are. Places count in heights of the picture, so that a step to the side is as long as one down.
/// The same arithmetic as `distance.ts` in the dashboard.
public struct DepthField: Hashable, Sendable {
    public struct Hit: Hashable, Sendable { var index: Int; public var mm, x, y: Double }
    public var hits: [Hit]
    public var gap, aspect: Double
    private var rows, cols: Int

    /// Nil without places in the picture. `aspect`: the picture's width by its height.
    public init?(_ seen: Depth, aspect: Double) {
        guard seen.isWhole, let at = seen.at else { return nil }
        let spots = seen.mm.enumerated().map { i, mm -> Hit? in
            guard let mm, i < at.count, let spot = at[i] else { return nil }
            return Hit(index: i, mm: mm, x: spot.x * aspect, y: spot.y)
        }
        let gaps = spots.indices.compactMap { i -> Double? in
            guard i % seen.cols < seen.cols - 1, let here = spots[i], let next = spots[i + 1] else { return nil }
            return hypot(next.x - here.x, next.y - here.y)
        }
        guard let gap = Self.share(gaps, 0.5), gap > 0 else { return nil }
        hits = spots.compactMap(\.self); self.gap = gap; self.aspect = aspect; rows = seen.rows; cols = seen.cols
    }
    private static func share(_ values: [Double], _ part: Double) -> Double? {
        values.isEmpty ? nil : values.sorted()[Int(Double(values.count - 1) * part)]
    }
    public var nearest: Double { hits.map(\.mm).min() ?? 0 }

    /// How far away things are at a place, from the zones around it. `sure` goes from 1 to 0 where the sensor's view ends.
    public func measure(_ x: Double, _ y: Double) -> (mm: Double, sure: Double)? {
        var sum = 0.0, all = 0.0
        for hit in hits {
            let apart = ((hit.x - x) * (hit.x - x) + (hit.y - y) * (hit.y - y)) / (gap * gap)
            guard apart <= 7 else { continue }
            let weight = exp(-apart)
            // Between a near and a far thing there is nothing halfway, so the near one counts more.
            sum += weight / hit.mm
            all += weight
        }
        return all > 0 ? (all / sum, min(1, max(0, (all - 0.8) / 1.4))) : nil
    }
    /// How far away a thing in a box is (left, top, right and bottom, 0…1), or nil where the sensor does not look. Around
    /// a thing the box also has some of what is behind it, so the nearer zones in it count.
    public func inBox(_ box: [Double]) -> Double? {
        guard box.count == 4 else { return nil }
        let left = box[0] * aspect, right = box[2] * aspect
        let inside = hits.filter { $0.x >= left && $0.x <= right && $0.y >= box[1] && $0.y <= box[3] }
        if let near = Self.share(inside.map(\.mm), 0.25) { return near }
        guard let at = measure((left + right) / 2, (box[1] + box[3]) / 2), at.sure > 0.5 else { return nil }
        return at.mm
    }
    /// The nearest distance in each ninth of what the sensor sees, at the middle of that ninth.
    public func ninths() -> [(key: Int, mm: Double, x: Double, y: Double)] {
        Dictionary(grouping: hits) { $0.index / cols * 3 / rows * 3 + $0.index % cols * 3 / cols }.sorted { $0.key < $1.key }.map { key, all in
            (key, all.map(\.mm).min() ?? 0, all.map(\.x).reduce(0, +) / Double(all.count), all.map(\.y).reduce(0, +) / Double(all.count))
        }
    }

    /// A soft blue, stronger the nearer it is, and none where the sensor does not look. Small, to be stretched over the picture.
    public func wash(width: Int = 64) -> CGImage? {
        let height = max(1, Int((Double(width) / aspect).rounded()))
        var bytes = [UInt8](repeating: 0, count: width * height * 4)
        for row in 0..<height { for col in 0..<width {
            guard let at = measure((Double(col) + 0.5) / Double(width) * aspect, (Double(row) + 0.5) / Double(height)) else { continue }
            // 72 of 255 is the most, so that the picture stays the picture.
            let opacity = 72 * Depth.nearness(at.mm) * at.sure
            for (k, part) in [24, 78, 255, 255.0].enumerated() { bytes[(row * width + col) * 4 + k] = UInt8((part * opacity / 255).rounded()) }
        } }
        return CGDataProvider(data: Data(bytes) as CFData).flatMap {
            CGImage(width: width, height: height, bitsPerComponent: 8, bitsPerPixel: 32, bytesPerRow: width * 4, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                    bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.premultipliedLast.rawValue), provider: $0, decode: nil, shouldInterpolate: true, intent: .defaultIntent)
        }
    }
}

/// A distance written on the picture.
public struct DepthMark: Hashable, Sendable, Identifiable {
    public var id: Int
    public var mm: Double
    public var at: CGPoint
    /// The nearest of all, which is marked.
    public var isNearest: Bool
}
extension DepthField {
    /// One for each ninth, on a picture of this size. `room` is what can be seen of it, and `taken` what lies on it: the
    /// numbers there are left out. Only the nearest one is always there, if need be a little beside its spot.
    public func marks(in size: CGSize, font: Double, room: CGRect, taken: [CGRect]) -> [DepthMark] {
        var parts = ninths().map { DepthMark(id: $0.key, mm: $0.mm, at: CGPoint(x: $0.x * size.height, y: $0.y * size.height), isNearest: false) }
        guard var first = parts.min(by: { $0.mm < $1.mm }), let n = parts.firstIndex(of: first) else { return [] }
        func open(_ p: CGPoint) -> Bool {
            !taken.contains { p.x > $0.minX - font * 1.9 && p.x < $0.maxX + font * 1.9 && p.y > $0.minY - font * 0.8 && p.y < $0.maxY + font * 0.8 }
        }
        let inside = room.insetBy(dx: min(font * 2, room.width / 2), dy: min(font, room.height / 2))
        first.isNearest = true
        first.at = CGPoint(x: min(inside.maxX, max(inside.minX, first.at.x)), y: min(inside.maxY, max(inside.minY, first.at.y)))
        var beside: [CGPoint] = []
        // On a phone held sideways the controls leave little room, so it looks further than the dashboard has to.
        for far in [0, 1.8, 3.6, 5.4, 7.2] { for side in [0, 1.8, -1.8, 3.6, -3.6, 5.4, -5.4, 7.2, -7.2] { for way in [-1.0, 1] {
            let p = CGPoint(x: first.at.x + side * font, y: first.at.y + way * far * font)
            let isInside = p.x >= inside.minX && p.x <= inside.maxX && p.y >= inside.minY && p.y <= inside.maxY
            if isInside, open(p) { beside.append(p) }
        } } }
        if let near = beside.min(by: { $0.distance(to: first.at) < $1.distance(to: first.at) }) { first.at = near }
        parts.remove(at: n)
        // Last, so that it lies on top.
        return parts.filter { inside.contains($0.at) && open($0.at) } + [first]
    }
}

extension Depth {
    /// A sensor trembles by a centimetre or two. Small changes come in slowly, large ones at once.
    public func settled(after old: Depth?) -> Depth {
        guard let old, old.mm.count == mm.count else { return self }
        var out = self
        out.mm = zip(old.mm, mm).map { before, now in
            guard let before, let now, abs(now - before) <= before * 0.12 else { return now }
            return before + (now - before) * 0.2
        }
        return out
    }
}

/// Remembers the measurement before, to take the trembling out of the next one. Asked for every picture, it works only
/// when there is something new.
@MainActor public final class DepthTrail {
    private var duck = "", aspect = 0.0
    private var raw, seen: Depth?
    private var made: (field: DepthField, wash: CGImage?)?
    public init() {}
    public func measured(_ now: Depth?, of id: String, aspect shape: Double) -> (field: DepthField, wash: CGImage?)? {
        guard let now else { raw = nil; seen = nil; made = nil; return nil }
        guard now != raw || id != duck || shape != aspect else { return made }
        seen = now.settled(after: id == duck ? seen : nil)
        raw = now; duck = id; aspect = shape
        made = seen.flatMap { DepthField($0, aspect: shape) }.map { ($0, $0.wash()) }
        return made
    }
}
extension Live {
    /// Why there are no distances on the picture. Nil when there are some.
    public var depthNote: String? {
        if let trouble = depth?.trouble, depth?.seen == nil { return trouble }
        guard let at = depth?.seen?.at else { return depth?.trouble ?? "Measuring…" }
        return at.contains { $0 != nil } ? nil : "Nothing in reach"
    }
}
