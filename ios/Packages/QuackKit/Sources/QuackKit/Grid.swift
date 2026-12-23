import Foundation

/// The duck's floor map. Row 0 is the lowest y, so +y points up on screen.
public struct Grid: Codable, Hashable, Sendable {
    public enum Cell: UInt8, Sendable { case unseen = 63, floor = 46, wall = 35 }
    public var res: Double
    public var origin: [Double]
    public var width, height: Int
    public let cells: [UInt8]
    public var keyframes: [Pose]
    public var pose: Pose?
    /// Whether anything was seen, and the first and last column and row where. Found once, because the map's screen asks
    /// with every reading and a map can have a million cells.
    private let seen: [Int]?

    enum CodingKeys: String, CodingKey { case origin, width, height, cells, keyframes, pose; case res = "res_m" }
    public init(res: Double, origin: [Double], width: Int, height: Int, cells: String, keyframes: [Pose] = [], pose: Pose? = nil) {
        self.res = res; self.origin = origin; self.width = width; self.height = height
        self.cells = Array(cells.utf8); self.keyframes = keyframes; self.pose = pose
        seen = Self.edges(self.cells, width)
    }
    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        res = try c.decode(Double.self, forKey: .res)
        origin = try c.decode([Double].self, forKey: .origin)
        width = try c.decode(Int.self, forKey: .width); height = try c.decode(Int.self, forKey: .height)
        cells = Array(try c.decode(String.self, forKey: .cells).utf8)
        keyframes = c.get(.keyframes, []); pose = c.get(.pose)
        // Sizes are compared without multiplying them: a wrong one would be too large for that. Beyond these lengths the
        // way across the map can no longer be counted in cells.
        guard origin.count == 2, origin.allSatisfy({ abs($0) < 1e5 }), (0.001...10).contains(res), width > 0, height > 0,
              cells.count.isMultiple(of: width), cells.count / width == height else {
            throw DecodingError.dataCorruptedError(forKey: .cells, in: c, debugDescription: "The map does not add up")
        }
        seen = Self.edges(cells, width)
    }
    private static func edges(_ cells: [UInt8], _ width: Int) -> [Int]? {
        guard width > 0 else { return nil }
        var c0 = Int.max, c1 = -1, r0 = -1, r1 = -1, start = 0, row = 0
        while start < cells.count {
            let line = cells[start..<min(start + width, cells.count)], some = { (v: UInt8) in v != Cell.unseen.rawValue }
            if let first = line.firstIndex(where: some), let last = line.lastIndex(where: some) {
                c0 = min(c0, first - start); c1 = max(c1, last - start); r1 = row
                if r0 < 0 { r0 = row }
            }
            start += width; row += 1
        }
        return c1 < 0 ? nil : [c0, c1, r0, r1]
    }
    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(res, forKey: .res); try c.encode(origin, forKey: .origin)
        try c.encode(width, forKey: .width); try c.encode(height, forKey: .height)
        try c.encode(String(decoding: cells, as: UTF8.self), forKey: .cells)
        try c.encode(keyframes, forKey: .keyframes); try c.encodeIfPresent(pose, forKey: .pose)
    }

    public func cell(col: Int, row: Int) -> Cell {
        guard (0..<width).contains(col), (0..<height).contains(row) else { return .unseen }
        return Cell(rawValue: cells[row * width + col]) ?? .unseen
    }
    /// The cell under a point in metres.
    public func cell(x: Double, y: Double) -> (col: Int, row: Int) {
        (Int(near: ((x - origin[0]) / res).rounded(.down)), Int(near: ((y - origin[1]) / res).rounded(.down)))
    }
    /// The seen part of the map in cells, with a little room around it.
    public var seenArea: (cols: Range<Int>, rows: Range<Int>) {
        guard let seen else { return (0..<width, 0..<height) }
        let pad = max(2, Int(near: 0.3 / res))
        return (seen[0] - pad..<seen[1] + pad + 1, seen[2] - pad..<seen[3] + pad + 1)
    }
    /// False until the duck has looked around once.
    public var hasSeen: Bool { seen != nil }
    /// Square metres of floor seen.
    public var floorArea: Double { Double(cells.count { $0 == Cell.floor.rawValue }) * res * res }
}
