import Foundation

/// A solid thing that stands in a room: a box, an upright round column, a ball, or a limb between two points.
struct DemoSolid {
    enum Form { case box, column(Double), cone(Double), ball(Double), limb([Double], [Double], Double) }
    /// A coloured rectangle painted on one side, such as a window or a drawer. `side` is "-x", "+x", "-y" or "+y".
    struct Decal { var side: String; var from, to, low, high: Double; var rgb: Int }
    var form: Form
    var x0, y0, z0, x1, y1, z1: Double
    var rgb: Int
    var decals: [Decal] = []
    /// Its place in `DemoRoom.things`, or -1 for walls and what nobody would name.
    var thing = -1

    static func box(_ x: ClosedRange<Double>, _ y: ClosedRange<Double>, _ z: ClosedRange<Double>, _ rgb: Int, _ decals: [Decal] = []) -> DemoSolid {
        DemoSolid(form: .box, x0: x.lowerBound, y0: y.lowerBound, z0: z.lowerBound, x1: x.upperBound, y1: y.upperBound, z1: z.upperBound, rgb: rgb, decals: decals)
    }
    static func column(_ x: Double, _ y: Double, _ r: Double, _ z: ClosedRange<Double>, _ rgb: Int) -> DemoSolid {
        DemoSolid(form: .column(r), x0: x - r, y0: y - r, z0: z.lowerBound, x1: x + r, y1: y + r, z1: z.upperBound, rgb: rgb)
    }
    static func cone(_ x: Double, _ y: Double, _ r: Double, _ top: Double, _ rgb: Int) -> DemoSolid {
        DemoSolid(form: .cone(r), x0: x - r, y0: y - r, z0: 0, x1: x + r, y1: y + r, z1: top, rgb: rgb)
    }
    static func ball(_ x: Double, _ y: Double, _ z: Double, _ r: Double, _ rgb: Int) -> DemoSolid {
        DemoSolid(form: .ball(r), x0: x - r, y0: y - r, z0: z - r, x1: x + r, y1: y + r, z1: z + r, rgb: rgb)
    }
    static func limb(_ a: [Double], _ b: [Double], _ r: Double, _ rgb: Int) -> DemoSolid {
        DemoSolid(form: .limb(a, b, r), x0: min(a[0], b[0]) - r, y0: min(a[1], b[1]) - r, z0: max(0, min(a[2], b[2]) - r),
                  x1: max(a[0], b[0]) + r, y1: max(a[1], b[1]) + r, z1: max(a[2], b[2]) + r, rgb: rgb)
    }
    var x: Double { (x0 + x1) / 2 }
    var y: Double { (y0 + y1) / 2 }

    /// How far along the ray `(ox, oy, oz) + t·(dx, dy, dz)` it is hit first, or nil.
    func hit(_ ox: Double, _ oy: Double, _ oz: Double, _ dx: Double, _ dy: Double, _ dz: Double) -> Double? {
        if case .column(let r) = form { return round(r, ox, oy, oz, dx, dy, dz) }
        if case .cone(let r) = form { return round(r, ox, oy, oz, dx, dy, dz) }
        var near = 1e-6, far = Double.infinity
        if abs(dx) > 1e-9 { let a = (x0 - ox) / dx, b = (x1 - ox) / dx; near = max(near, min(a, b)); far = min(far, max(a, b)) } else if ox < x0 || ox > x1 { return nil }
        if abs(dy) > 1e-9 { let a = (y0 - oy) / dy, b = (y1 - oy) / dy; near = max(near, min(a, b)); far = min(far, max(a, b)) } else if oy < y0 || oy > y1 { return nil }
        if abs(dz) > 1e-9 { let a = (z0 - oz) / dz, b = (z1 - oz) / dz; near = max(near, min(a, b)); far = min(far, max(a, b)) } else if oz < z0 || oz > z1 { return nil }
        return near <= far ? near : nil
    }
    private func round(_ r: Double, _ ox: Double, _ oy: Double, _ oz: Double, _ dx: Double, _ dy: Double, _ dz: Double) -> Double? {
        let flat = dx * dx + dy * dy
        guard flat > 1e-9 else { return nil }
        let cx = x - ox, cy = y - oy, along = (cx * dx + cy * dy) / flat, beside = cx * cx + cy * cy - along * along * flat
        guard along > 0, beside < r * r else { return nil }
        let near = along - ((r * r - beside) / flat).squareRoot(), z = oz + near * dz
        return near > 0 && z >= z0 && z <= z1 ? near : nil
    }
    /// How far a point on the floor is outside of it.
    func gap(_ px: Double, _ py: Double) -> Double {
        switch form {
        case .column(let r), .cone(let r), .ball(let r): return hypot(px - x, py - y) - r
        default: return hypot(max(x0 - px, 0, px - x1), max(y0 - py, 0, py - y1))
        }
    }
}

/// Something in a room with a name that a camera could recognise.
struct DemoThing { var label: String; var x, y: Double }
/// A flat part of the floor: a room, a rug.
struct DemoPatch { var x: ClosedRange<Double>; var y: ClosedRange<Double>; var rgb: Int; var planks = false; var tiles = false }

/// The world a duck lives in. Biscuit has a furnished flat; the simulated ducks have the practice room every simulated duck has.
struct DemoRoom {
    var x: ClosedRange<Double>, y: ClosedRange<Double>
    var solids: [DemoSolid] = []
    var things: [DemoThing] = []
    var floor: [DemoPatch] = []
    var places: [(name: String, x: Double, y: Double)] = []
    /// Where a duck stood and looked around before, so the map is not empty.
    var known: [(x: Double, y: Double)] = []
    var ball = (x: 0.3, y: -0.85), dot = (x: 0.4, y: 0.8)
    /// What a duck can walk into. Computed once.
    private(set) var low: [DemoSolid] = []

    init(x: ClosedRange<Double>, y: ClosedRange<Double>) { self.x = x; self.y = y }

    mutating func add(_ label: String? = nil, _ solids: DemoSolid...) {
        let at = label == nil ? -1 : things.count
        if let label {
            things.append(DemoThing(label: label, x: ((solids.map(\.x0).min() ?? 0) + (solids.map(\.x1).max() ?? 0)) / 2,
                                    y: ((solids.map(\.y0).min() ?? 0) + (solids.map(\.y1).max() ?? 0)) / 2))
        }
        self.solids += solids.map { var one = $0; one.thing = at; return one }
        low = self.solids.filter { $0.z0 < 0.3 }
    }
    /// The nearest thing a ray meets, and how far that is. `among` limits what is looked at.
    func hit(_ ox: Double, _ oy: Double, _ oz: Double, _ dx: Double, _ dy: Double, _ dz: Double, far: Double = 40, among: [DemoSolid]? = nil) -> (Double, DemoSolid?) {
        var best = far, found: DemoSolid?
        for solid in among ?? solids { if let t = solid.hit(ox, oy, oz, dx, dy, dz), t < best { best = t; found = solid } }
        return (best, found)
    }
    func free(_ px: Double, _ py: Double, _ room: Double = 0.1) -> Bool {
        guard px > x.lowerBound + room, px < x.upperBound - room, py > y.lowerBound + room, py < y.upperBound - room else { return false }
        return !low.contains { $0.gap(px, py) < room }
    }
    /// Whether a duck can walk straight from one point to another.
    func clear(_ ax: Double, _ ay: Double, _ bx: Double, _ by: Double, _ room: Double = 0.13) -> Bool {
        let n = max(1, Int(hypot(bx - ax, by - ay) / 0.08))
        return (0...n).allSatisfy { let t = Double($0) / Double(n); return free(ax + (bx - ax) * t, ay + (by - ay) * t, room) }
    }
}

extension DemoRoom {
    /// The same room, cones included, in which the real dashboard simulates its ducks.
    static let practice: DemoRoom = {
        var room = DemoRoom(x: -2...2, y: -2...2)
        room.add(nil, .box(-2.05...(-2), -2.05...2.05, 0...0.3, 0xC9D2CF), .box(2...2.05, -2.05...2.05, 0...0.3, 0xC9D2CF),
                 .box(-2.05...2.05, -2.05...(-2), 0...0.3, 0xC9D2CF), .box(-2.05...2.05, 2...2.05, 0...0.3, 0xC9D2CF))
        for (x, y) in [(0.55, 0.31), (0.55, -0.31), (1.05, -0.45), (1.05, 0.09), (1.57, 0.03), (1.57, 0.57), (-0.85, -0.82), (-0.34, 1.45), (-1.25, 1.23)] {
            room.add(nil, .cone(x, y, 0.055, 0.194, 0xE77B2F))
        }
        room.floor = [DemoPatch(x: -2...2, y: -2...2, rgb: 0xDFE4E3, tiles: true)]
        room.places = [("blue circle", -1, 0), ("orange circle", -0.15, -1.29), ("start", 0, 0)]
        room.known = [(0, 0), (-0.9, 0.3)]
        return room
    }()

    static let flat: DemoRoom = {
        var room = DemoRoom(x: -2.4...4.4, y: -2.2...3.2)
        typealias D = DemoSolid.Decal
        let paint = 0xEFE9DD, warm = 0xF2E3CF, cool = 0xDDE8E4, wood = 0xB98B5E, dark = 0x7A5A3E, white = 0xF6F4EF
        // Outer walls, with windows and pictures on their inner sides.
        room.add(nil, .box(-2.5...(-2.4), -2.3...1.1, 0...2.4, cool, [D(side: "+x", from: -1.25, to: 0.05, low: 1.0, high: 2.0, rgb: 0xBFE3F2)]))
        room.add(nil, .box(-2.5...(-2.4), 1.1...3.3, 0...2.4, warm))
        room.add(nil, .box(4.4...4.5, -2.3...3.3, 0...2.4, paint, [D(side: "-x", from: 0.4, to: 0.9, low: 1.0, high: 1.6, rgb: 0xE8A54B)]))
        room.add(nil, .box(-2.4...1.5, -2.3...(-2.2), 0...2.4, cool, [D(side: "+y", from: -2.0, to: -1.2, low: 0.9, high: 1.5, rgb: 0xF1C75B), D(side: "+y", from: -1.9, to: -1.3, low: 1.0, high: 1.4, rgb: 0x3C7A89)]))
        room.add(nil, .box(1.5...4.4, -2.3...(-2.2), 0...2.4, 0xF3EBD9, [D(side: "+y", from: 2.3, to: 3.4, low: 1.15, high: 1.95, rgb: 0xC9E8F5)]))
        room.add(nil, .box(-2.4...4.4, 3.2...3.3, 0...2.4, warm, [D(side: "-y", from: 0.5, to: 1.6, low: 1.0, high: 1.9, rgb: 0xC9E8F5), D(side: "-y", from: -2.1, to: -1.1, low: 1.0, high: 1.8, rgb: 0xBFE3F2)]))
        // Inner walls, with gaps where the doors are.
        for (from, to) in [(-2.2, -1.5), (-0.5, 0.3), (1.05, 1.15)] { room.add(nil, .box(1.45...1.55, from...to, 0...2.4, paint)) }
        for (from, to) in [(1.55, 3.25), (4.1, 4.4)] { room.add(nil, .box(from...to, 0.15...0.25, 0...2.4, 0xE9DFC9)) }
        for (from, to) in [(-2.4, -1.75), (-0.85, 1.45), (1.55, 1.65), (2.4, 3.15), (3.95, 4.4)] { room.add(nil, .box(from...to, 1.05...1.15, 0...2.4, paint)) }
        room.add(nil, .box(-0.35...(-0.25), 1.15...3.2, 0...2.4, warm), .box(2.55...2.65, 1.15...3.2, 0...2.4, 0xD9E6EA))

        // Living room.
        room.add("couch", .box(-2.36...(-1.5), -1.55...0.3, 0.05...0.38, 0x3F7F86), .box(-2.36...(-2.12), -1.55...0.3, 0.38...0.78, 0x397379),
                 .box(-2.12...(-1.5), -1.55...(-1.38), 0.38...0.58, 0x397379), .box(-2.12...(-1.5), 0.13...0.3, 0.38...0.58, 0x397379),
                 .box(-2.12...(-1.98), -1.2...(-0.8), 0.38...0.7, 0xE98B6D), .box(-2.12...(-1.98), -0.4...(-0.02), 0.38...0.7, 0xF1C75B))
        for (x, y) in [(-1.12, -0.9), (-1.12, -0.24), (-0.58, -0.9), (-0.58, -0.24)] { room.add(nil, .box(x...(x + 0.045), y...(y + 0.045), 0...0.36, dark)) }
        room.add(nil, .box(-1.15...(-0.5), -0.95...(-0.16), 0.36...0.4, wood))
        room.add(nil, .box(-0.6...0.8, -2.18...(-1.82), 0...0.4, wood, [D(side: "+y", from: -0.55, to: 0.07, low: 0.06, high: 0.35, rgb: 0xA97C51), D(side: "+y", from: 0.13, to: 0.75, low: 0.06, high: 0.35, rgb: 0xA97C51)]))
        room.add("tv", .box(-0.45...0.65, -2.08...(-2.02), 0.46...1.08, 0x20262B, [D(side: "+y", from: -0.41, to: 0.61, low: 0.5, high: 1.04, rgb: 0x34596B)]))
        let spines = [0xD96C4F, 0x3C7A89, 0xE8A54B, 0x6E8F5E, 0x8A6BB0, 0xD9C7A5]
        room.add("book", .box(0.15...1.3, 0.8...1.04, 0...1.9, 0xC79A6B, (0..<3).flatMap { shelf in
            (0..<9).map { i in
                let x = 0.2 + Double(i) * 0.118, low = 0.08 + Double(shelf) * 0.45
                return D(side: "-y", from: x, to: x + 0.095, low: low, high: low + 0.24 + Double((i * 5 + shelf * 3) % 4) * 0.03, rgb: spines[(i * 7 + shelf * 2) % 6])
            }
        }))
        room.add("potted plant", .column(-2.1, 0.78, 0.13, 0...0.27, 0xC9714B), .limb([-2.1, 0.78, 0.25], [-1.95, 0.62, 0.72], 0.045, 0x4E8A55), .limb([-2.1, 0.78, 0.25], [-2.24, 0.68, 0.86], 0.05, 0x3E7647),
                 .limb([-2.1, 0.78, 0.25], [-2.06, 0.92, 0.95], 0.05, 0x5B9A62), .limb([-2.1, 0.78, 0.25], [-1.92, 0.86, 0.58], 0.04, 0x6CAB6E))
        room.add("cat", .limb([0.98, -1.3, 0.09], [1.2, -1.38, 0.09], 0.085, 0xD98E4A), .ball(0.88, -1.24, 0.13, 0.062, 0xE39B57),
                 .limb([0.86, -1.2, 0.18], [0.86, -1.2, 0.2], 0.016, 0xC57B3B), .limb([0.88, -1.29, 0.18], [0.88, -1.29, 0.2], 0.016, 0xC57B3B),
                 .limb([1.28, -1.38, 0.05], [1.12, -1.52, 0.03], 0.022, 0xC57B3B))

        // Kitchen.
        room.add("oven", .box(2.62...3.2, -2.18...(-1.62), 0...0.86, 0xE4E6E3, [D(side: "+y", from: 2.68, to: 3.14, low: 0.14, high: 0.58, rgb: 0x23292D), D(side: "+y", from: 2.7, to: 3.12, low: 0.64, high: 0.67, rgb: 0x9AA3A3)]))
        room.add(nil, .box(1.7...2.62, -2.18...(-1.62), 0...0.86, 0x86A89A, [D(side: "+y", from: 1.74, to: 2.14, low: 0.12, high: 0.8, rgb: 0x7A9D8F), D(side: "+y", from: 2.18, to: 2.58, low: 0.12, high: 0.8, rgb: 0x7A9D8F)]),
                 .box(3.2...3.7, -2.18...(-1.62), 0...0.86, 0x86A89A, [D(side: "+y", from: 3.24, to: 3.66, low: 0.12, high: 0.8, rgb: 0x7A9D8F)]), .box(1.68...3.72, -2.19...(-1.58), 0.86...0.9, 0xEDE3D2))
        room.add("refrigerator", .box(3.76...4.36, -2.16...(-1.52), 0...1.82, 0xDDE3E6, [D(side: "+y", from: 3.79, to: 4.33, low: 0.05, high: 1.05, rgb: 0xE9EEF0), D(side: "+y", from: 3.79, to: 4.33, low: 1.09, high: 1.78, rgb: 0xE9EEF0), D(side: "+y", from: 3.83, to: 3.86, low: 0.7, high: 1.0, rgb: 0x9AA3A3)]))
        room.add("dining table", .box(2.7...2.75, -0.9...(-0.85), 0...0.7, dark), .box(3.55...3.6, -0.9...(-0.85), 0...0.7, dark), .box(2.7...2.75, -0.3...(-0.25), 0...0.7, dark),
                 .box(3.55...3.6, -0.3...(-0.25), 0...0.7, dark), .box(2.65...3.65, -0.95...(-0.2), 0.7...0.74, wood))
        for (x, y, back) in [(2.95, -1.22, -1.22), (4.0, -0.75, -0.75)] {
            let seat = 0xE8A54B
            room.add("chair", .box(x...(x + 0.035), y...(y + 0.035), 0...0.43, dark), .box((x + 0.3)...(x + 0.335), y...(y + 0.035), 0...0.43, dark), .box(x...(x + 0.035), (y + 0.3)...(y + 0.335), 0...0.43, dark),
                     .box((x + 0.3)...(x + 0.335), (y + 0.3)...(y + 0.335), 0...0.43, dark), .box((x - 0.02)...(x + 0.355), (y - 0.02)...(y + 0.355), 0.43...0.47, seat), .box(x...(x + 0.335), back...(back + 0.03), 0.47...0.88, seat))
        }
        room.add("bowl", .column(1.72, -0.28, 0.075, 0...0.055, 0x4C8DB5))
        room.add("person", .limb([2.2, -1.36, 0.06], [2.2, -1.38, 0.78], 0.062, 0x3B4A66), .limb([2.4, -1.36, 0.06], [2.4, -1.38, 0.78], 0.062, 0x3B4A66), .limb([2.2, -1.29, 0.035], [2.2, -1.4, 0.035], 0.045, white), .limb([2.4, -1.29, 0.035], [2.4, -1.4, 0.035], 0.045, white),
                 .limb([2.3, -1.39, 0.88], [2.3, -1.39, 1.3], 0.17, 0xD96C4F), .limb([2.1, -1.36, 1.32], [2.05, -1.42, 0.95], 0.05, 0xD96C4F), .limb([2.5, -1.36, 1.32], [2.55, -1.42, 0.95], 0.05, 0xD96C4F), .ball(2.3, -1.38, 1.63, 0.11, 0xE8B894), .ball(2.3, -1.42, 1.68, 0.11, 0x4A3527))

        // Hall, bedroom, study and bathroom.
        room.add("suitcase", .box(4.05...4.33, 0.35...0.8, 0.04...0.66, 0x5677A8, [D(side: "-x", from: 0.4, to: 0.75, low: 0.2, high: 0.23, rgb: 0x47648F), D(side: "-x", from: 0.4, to: 0.75, low: 0.4, high: 0.43, rgb: 0x47648F)]))
        room.add("bed", .box(0.4...1.45, 1.75...3.17, 0.12...0.3, wood), .box(0.42...1.43, 1.72...3.1, 0.3...0.5, 0xF3EFE6), .box(0.4...1.45, 1.7...2.6, 0.5...0.56, 0x7C93C3), .box(0.4...1.45, 3.12...3.18, 0.3...0.95, wood),
                 .box(0.5...1.35, 2.72...3.05, 0.5...0.62, white))
        room.add("teddy bear", .ball(2.25, 2.75, 0.13, 0.125, 0xB07B4A), .ball(2.23, 2.74, 0.31, 0.09, 0xB9854F), .ball(2.2, 2.81, 0.39, 0.032, 0xA06C3D), .ball(2.2, 2.67, 0.39, 0.032, 0xA06C3D), .limb([2.17, 2.85, 0.05], [2.05, 2.88, 0.05], 0.045, 0xB9854F), .limb([2.17, 2.65, 0.05], [2.05, 2.62, 0.05], 0.045, 0xB9854F))
        room.add(nil, .box(-2.36...(-2.31), 2.6...2.65, 0...0.7, dark), .box(-1.25...(-1.2), 2.6...2.65, 0...0.7, dark), .box(-2.38...(-1.17), 2.56...3.17, 0.7...0.74, wood), .box(-1.7...(-1.2), 2.7...3.15, 0.12...0.7, 0xC79A6B))
        room.add("chair", .column(-1.95, 2.35, 0.03, 0.06...0.44, 0x555B60), .column(-1.95, 2.35, 0.2, 0.0...0.05, 0x555B60), .box(-2.15...(-1.75), 2.15...2.55, 0.44...0.5, 0x6E8F5E), .box(-2.12...(-1.78), 2.13...2.17, 0.5...0.95, 0x6E8F5E))
        room.add("backpack", .box(-0.72...(-0.42), 2.7...2.92, 0...0.42, 0xD96C4F, [D(side: "-y", from: -0.68, to: -0.46, low: 0.05, high: 0.2, rgb: 0xC45C41)]))
        room.add("toilet", .column(4.05, 2.7, 0.18, 0...0.4, white), .box(4.2...4.38, 2.5...2.9, 0...0.78, white))
        room.add(nil, .box(2.66...3.3, 1.7...3.18, 0...0.52, 0xFBFBF9))

        room.floor = [DemoPatch(x: -2.4...1.5, y: -2.2...1.1, rgb: 0xD9B98C, planks: true), DemoPatch(x: 1.5...4.4, y: -2.2...0.2, rgb: 0xE6E2D8, tiles: true),
                      DemoPatch(x: 1.5...4.4, y: 0.2...1.1, rgb: 0xCFAE82, planks: true), DemoPatch(x: -2.4...2.6, y: 1.1...3.2, rgb: 0xD9BD97, planks: true),
                      DemoPatch(x: 2.6...4.4, y: 1.1...3.2, rgb: 0xC5D6D8, tiles: true), DemoPatch(x: -1.45...0.75, y: -1.25...0.62, rgb: 0xEFE3CE),
                      DemoPatch(x: -1.37...0.67, y: -1.17...0.54, rgb: 0xE28570), DemoPatch(x: -1.31...0.61, y: -1.11...0.48, rgb: 0xF3EAD9), DemoPatch(x: 1.75...2.45, y: 1.35...1.85, rgb: 0x9FB6C9)]
        room.places = [("bookshelf", 0.75, 0.5), ("charging spot", 0, 0), ("hall", 2.6, 0.65), ("kitchen", 2.05, -0.95), ("sofa", -1.25, 0.2)]
        room.known = [(0, 0), (-0.9, 0.55), (0.9, -0.55), (1.9, -0.8), (2.3, 0.65)]
        room.ball = (0.62, -0.72); room.dot = (0.7, 0.2)
        return room
    }()
}
