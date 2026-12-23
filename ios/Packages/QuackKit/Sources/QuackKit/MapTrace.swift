import CoreGraphics
import Foundation

/// Turns the map's square cells into smooth outlines, in cells from the grid's corner with y up.
public enum MapTrace {
    /// Walls keep their place and thickness; only the stairs are smoothed away.
    public static func walls(_ grid: Grid, cols: Range<Int>, rows: Range<Int>) -> [[CGPoint]] {
        outline(field(cols, rows) { grid.cell(col: $0, row: $1) == .wall }.blurred(side: 1.0 / 8), at: 0.35)
    }
    /// The seen floor, running under the walls so that no gap shows between them.
    public static func floor(_ grid: Grid, cols: Range<Int>, rows: Range<Int>) -> [[CGPoint]] {
        outline(field(cols, rows) { grid.cell(col: $0, row: $1) != .unseen }.blurred(side: 1.0 / 4).blurred(side: 1.0 / 4), at: 0.4)
    }

    struct Field {
        var col0, row0, width, height: Int
        var values: [Double]
        subscript(x: Int, y: Int) -> Double {
            x >= 0 && y >= 0 && x < width && y < height ? values[y * width + x] : 0
        }
        /// Each value takes `side` from either neighbour, first along rows and then along columns.
        func blurred(side: Double) -> Field {
            var once = self, twice = self
            let middle = 1 - 2 * side
            for y in 0..<height { for x in 0..<width { once.values[y * width + x] = self[x, y] * middle + (self[x - 1, y] + self[x + 1, y]) * side } }
            for y in 0..<height { for x in 0..<width { twice.values[y * width + x] = once[x, y] * middle + (once[x, y - 1] + once[x, y + 1]) * side } }
            return twice
        }
    }
    static func field(_ cols: Range<Int>, _ rows: Range<Int>, _ inside: (Int, Int) -> Bool) -> Field {
        // An empty rim closes every outline.
        let c0 = cols.lowerBound - 2, r0 = rows.lowerBound - 2, w = cols.count + 4, h = rows.count + 4
        var values = [Double](repeating: 0, count: w * h)
        for r in rows { for c in cols where inside(c, r) { values[(r - r0) * w + c - c0] = 1 } }
        return Field(col0: c0, row0: r0, width: w, height: h, values: values)
    }

    /// Marching squares: closed outlines around everything above `level`, holes included. Fill them with the even-odd rule.
    static func outline(_ f: Field, at level: Double) -> [[CGPoint]] {
        // An edge between two samples has a number; an outline goes from edge to edge.
        func flat(_ x: Int, _ y: Int) -> Int { (y * f.width + x) * 2 }
        func upright(_ x: Int, _ y: Int) -> Int { (y * f.width + x) * 2 + 1 }
        var next: [Int: Int] = [:], order: [Int] = []
        func join(_ a: Int, _ b: Int) { next[a] = b; order.append(a) }
        for y in 0..<f.height - 1 {
            for x in 0..<f.width - 1 {
                let a = f[x, y], b = f[x + 1, y], c = f[x + 1, y + 1], d = f[x, y + 1]
                let kind = (a > level ? 1 : 0) + (b > level ? 2 : 0) + (c > level ? 4 : 0) + (d > level ? 8 : 0)
                if kind == 0 || kind == 15 { continue }
                let low = flat(x, y), high = flat(x, y + 1), left = upright(x, y), right = upright(x + 1, y)
                // The inside stays on the left hand.
                switch kind {
                case 1: join(low, left)
                case 2: join(right, low)
                case 3: join(right, left)
                case 4: join(high, right)
                case 6: join(high, low)
                case 7: join(high, left)
                case 8: join(left, high)
                case 9: join(low, high)
                case 11: join(right, high)
                case 12: join(left, right)
                case 13: join(low, right)
                case 14: join(left, low)
                default:
                    // Two corners across: together when the middle is inside too.
                    let together = (a + b + c + d) / 4 > level
                    if kind == 5 {
                        if together { join(low, right); join(high, left) } else { join(low, left); join(high, right) }
                    } else {
                        if together { join(right, high); join(left, low) } else { join(right, low); join(left, high) }
                    }
                }
            }
        }
        func point(_ edge: Int) -> CGPoint {
            let at = edge / 2, x = at % f.width, y = at / f.width, up = edge % 2 == 1
            let from = f[x, y], to = up ? f[x, y + 1] : f[x + 1, y]
            let t = (level - from) / (to - from)
            // A sample stands for the middle of its cell.
            return CGPoint(x: Double(f.col0 + x) + 0.5 + (up ? 0 : t), y: Double(f.row0 + y) + 0.5 + (up ? t : 0))
        }
        var loops: [[CGPoint]] = []
        for start in order {
            guard var edge = next.removeValue(forKey: start) else { continue }
            var loop = [point(start)]
            while edge != start {
                loop.append(point(edge))
                guard let following = next.removeValue(forKey: edge) else { break }
                edge = following
            }
            if loop.count > 2 { loops.append(loop) }
        }
        return loops
    }

    /// A soft curve through the middles of an outline's sides.
    public static func path(_ loops: [[CGPoint]], transform: CGAffineTransform = .identity) -> CGPath {
        let path = CGMutablePath()
        for loop in loops where loop.count > 2 {
            func middle(_ i: Int) -> CGPoint {
                let a = loop[i], b = loop[(i + 1) % loop.count]
                return CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2)
            }
            path.move(to: middle(loop.count - 1), transform: transform)
            for i in loop.indices { path.addQuadCurve(to: middle(i), control: loop[i], transform: transform) }
            path.closeSubpath()
        }
        return path
    }
}

/// The map as a picture: drawn once for a grid, then only moved and scaled.
public struct MapPicture: @unchecked Sendable {
    public var image: CGImage
    public var area: MapArea

    /// Everything the picture depends on. The robot sends the same map again every second or two with another pose.
    public struct Key: Hashable, Sendable {
        var cells: [UInt8], origin: [Double], width: Int, res: Double, dark: Bool
        public init(_ grid: Grid, dark: Bool) { cells = grid.cells; origin = grid.origin; width = grid.width; res = grid.res; self.dark = dark }
    }

    public static func draw(_ grid: Grid, floor: CGColor, wall: CGColor, longest: Int = 2200) -> MapPicture? {
        let (cols, rows) = grid.seenArea
        let cell = CGFloat(min(36, max(3, longest / max(cols.count, rows.count, 1))))
        let width = Int(cell) * cols.count, height = Int(cell) * rows.count
        // A picture this large would take the app's memory.
        guard grid.hasSeen, width < 16_000, height < 16_000, let space = CGColorSpace(name: CGColorSpace.sRGB),
              let c = CGContext(data: nil, width: width, height: height, bitsPerComponent: 8, bytesPerRow: 0, space: space,
                                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else { return nil }
        // A bitmap context has y up, as the map does.
        let place = CGAffineTransform(a: cell, b: 0, c: 0, d: cell, tx: -CGFloat(cols.lowerBound) * cell, ty: -CGFloat(rows.lowerBound) * cell)
        c.setShouldAntialias(true)
        c.saveGState()
        c.setShadow(offset: .zero, blur: cell * 1.6, color: floor)
        c.setFillColor(floor)
        c.addPath(MapTrace.path(MapTrace.floor(grid, cols: cols, rows: rows), transform: place))
        c.fillPath(using: .evenOdd)
        c.restoreGState()
        c.setFillColor(wall)
        c.addPath(MapTrace.path(MapTrace.walls(grid, cols: cols, rows: rows), transform: place))
        c.fillPath(using: .evenOdd)
        return c.makeImage().map { MapPicture(image: $0, area: grid.area) }
    }
}
