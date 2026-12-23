import Foundation

func demoWrap(_ angle: Double) -> Double { atan2(sin(angle), cos(angle)) }

/// The floor map a duck draws itself. It grows wherever the duck stops and looks, like the real one's.
struct DemoMap {
    static let res = 0.05, view = 45.0 * .pi / 180, reach = 3.5, eye = 0.12
    let x0: Double, y0: Double, width: Int, height: Int
    private(set) var cells: [UInt8]
    private(set) var stops: [Pose] = []
    /// Rises with every change, so the drawing is only sent when it is new.
    private(set) var version = 0
    private var still = 0.0
    private let walls: [DemoSolid]
    static let unseen = UInt8(ascii: "?"), floor = UInt8(ascii: "."), wall = UInt8(ascii: "#")

    init(_ room: DemoRoom, seen: [(x: Double, y: Double)] = []) {
        x0 = room.x.lowerBound - 0.2; y0 = room.y.lowerBound - 0.2
        width = Int(((room.x.upperBound - room.x.lowerBound + 0.4) / Self.res).rounded(.up))
        height = Int(((room.y.upperBound - room.y.lowerBound + 0.4) / Self.res).rounded(.up))
        cells = Array(repeating: Self.unseen, count: width * height)
        walls = room.solids.filter { $0.z0 < Self.eye && $0.z1 > Self.eye }
        for (x, y) in seen { for turn in 0..<8 { look(x, y, Double(turn) * .pi / 4) } }
    }
    mutating func wipe() -> Int {
        let gone = stops.count
        cells = Array(repeating: Self.unseen, count: cells.count); stops = []; still = 0; version += 1
        return gone
    }
    /// Collects a stop when the duck has stood still long enough at a new spot. Returns whether it is collecting now.
    mutating func survey(_ dt: Double, _ x: Double, _ y: Double, _ gaze: Double, moving: Bool) -> Bool {
        still = moving ? 0 : still + dt
        guard still >= 0.15, !stops.contains(where: { hypot($0.x - x, $0.y - y) < 0.25 && abs(demoWrap(gaze - $0.yaw)) < 0.4 }) else { return false }
        if still < 0.9 { return true }
        look(x, y, gaze)
        return false
    }
    private mutating func look(_ x: Double, _ y: Double, _ gaze: Double) {
        stops.append(Pose(x: x, y: y, yaw: demoWrap(gaze)))
        for i in 0..<90 {
            let side = gaze + (Double(i) / 89 - 0.5) * Self.view, dx = cos(side), dy = sin(side)
            var far = Self.reach
            for wall in walls { if let t = wall.hit(x, y, Self.eye, dx, dy, 0), t < far { far = t } }
            var at = 0.0
            while at < far { mark(x + at * dx, y + at * dy, Self.floor); at += Self.res / 2 }
            if far < Self.reach { mark(x + (far + 0.01) * dx, y + (far + 0.01) * dy, Self.wall) }
        }
        version += 1
    }
    private mutating func mark(_ x: Double, _ y: Double, _ what: UInt8) {
        let col = Int((x - x0) / Self.res), row = Int((y - y0) / Self.res)
        guard col >= 0, col < width, row >= 0, row < height else { return }
        if cells[row * width + col] != Self.wall { cells[row * width + col] = what }
    }
    func json(_ pose: Pose) -> JSON {
        func place(_ p: Pose) -> JSON { ["x": .reading(p.x), "y": .reading(p.y), "yaw": .reading(p.yaw)] }
        return ["res_m": .number(Self.res), "origin": .readings([x0, y0]), "width": .number(Double(width)), "height": .number(Double(height)),
                "cells": .string(String(decoding: cells, as: UTF8.self)), "keyframes": .array(stops.map(place)), "pose": place(pose)]
    }
}

/// Finds a way on a duck's map, as the dashboard's `navigate.py` does: clear of walls, happier on floor it has seen.
struct DemoPlanner {
    let map: DemoMap
    private var price: [Double]
    static let clearance = 0.13

    init(_ map: DemoMap) {
        self.map = map
        price = map.cells.map { $0 == DemoMap.floor ? 1 : $0 == DemoMap.wall ? .infinity : 3 }
        let reach = Int((Self.clearance / DemoMap.res).rounded(.up))
        for at in map.cells.indices where map.cells[at] == DemoMap.wall {
            let col = at % map.width, row = at / map.width
            for r in max(0, row - reach)...min(map.height - 1, row + reach) {
                for c in max(0, col - reach)...min(map.width - 1, col + reach) where hypot(Double(c - col), Double(r - row)) * DemoMap.res <= Self.clearance {
                    if price[r * map.width + c] < 12 { price[r * map.width + c] = 12 }
                }
            }
        }
    }
    private func cell(_ x: Double, _ y: Double) -> Int {
        let col = min(map.width - 1, max(0, Int((x - map.x0) / DemoMap.res))), row = min(map.height - 1, max(0, Int((y - map.y0) / DemoMap.res)))
        return row * map.width + col
    }
    private func centre(_ at: Int) -> (x: Double, y: Double) {
        (map.x0 + (Double(at % map.width) + 0.5) * DemoMap.res, map.y0 + (Double(at / map.width) + 0.5) * DemoMap.res)
    }
    /// What it costs to reach every cell from a start, and where each was reached from. Ends early at `goal`.
    private func costs(_ start: Int, to goal: Int? = nil) -> (best: [Double], came: [Int]) {
        var best = Array(repeating: Double.infinity, count: price.count), came = Array(repeating: -1, count: price.count)
        var heap = DemoHeap()
        best[start] = 0; heap.push(0, start)
        while let (spent, at) = heap.pop() {
            if at == goal { break }
            if spent > best[at] + 1e-9 { continue }
            let col = at % map.width, row = at / map.width
            for dr in -1...1 {
                for dc in -1...1 where dr != 0 || dc != 0 {
                    let c = col + dc, r = row + dr
                    guard c >= 0, c < map.width, r >= 0, r < map.height else { continue }
                    let next = r * map.width + c, cost = price[next]
                    if cost == .infinity { continue }
                    if dr != 0, dc != 0, price[row * map.width + c] == .infinity || price[r * map.width + col] == .infinity { continue }
                    let total = best[at] + cost * (dr != 0 && dc != 0 ? 1.41421 : 1)
                    if total < best[next] { best[next] = total; came[next] = at; heap.push(total, next) }
                }
            }
        }
        return (best, came)
    }
    /// The points to walk through, where it ends, and whether that is exactly the goal.
    func route(_ ax: Double, _ ay: Double, _ bx: Double, _ by: Double) throws -> (points: [(x: Double, y: Double)], end: (x: Double, y: Double), exact: Bool) {
        let start = cell(ax, ay)
        var goal = cell(bx, by)
        let exact = price[goal] <= 3 && bx > map.x0 && by > map.y0
        if !exact {
            let near = price.indices.filter { price[$0] <= 3 }.map { (hypot(centre($0).x - bx, centre($0).y - by), $0) }.filter { $0.0 <= 0.6 }.min { $0.0 < $1.0 }
            guard let near else { throw DemoRefused("That spot is inside a wall or furniture on the map, with no open floor near it") }
            goal = near.1
        }
        let (best, came) = costs(start, to: goal)
        guard best[goal] < .infinity else { throw DemoRefused("The map shows no way there") }
        var cells = [goal]
        while let last = cells.last, last != start, came[last] >= 0 { cells.append(came[last]) }
        cells.reverse()
        // Leave out the corners a straight line can cut for the same price.
        var kept: [Int] = [], at = 0
        while at < cells.count - 1 {
            var next = at + 1
            for far in stride(from: cells.count - 1, to: at + 1, by: -1) where line(cells[at], cells[far]) <= best[cells[far]] - best[cells[at]] + 0.5 { next = far; break }
            kept.append(cells[next]); at = next
        }
        let end = exact ? (x: bx, y: by) : centre(goal)
        return (kept.dropLast().map(centre) + [end], end, exact)
    }
    private func line(_ a: Int, _ b: Int) -> Double {
        let from = centre(a), to = centre(b), length = hypot(to.x - from.x, to.y - from.y) / DemoMap.res, steps = max(1, Int(length * 2))
        var total = 0.0
        for i in 1...steps {
            let t = Double(i) / Double(steps), cost = price[cell(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)]
            if cost == .infinity { return .infinity }
            total += cost * length / Double(steps)
        }
        return total
    }
    /// The most promising open edge of the map: large and near.
    func frontier(_ x: Double, _ y: Double, avoid: [(x: Double, y: Double)]) -> (x: Double, y: Double)? {
        let w = map.width
        var edge = Set(price.indices.filter { at in
            guard price[at] == 1, at % w > 0, at % w < w - 1, at >= w, at < price.count - w else { return false }
            return [at - 1, at + 1, at - w, at + w].contains { map.cells[$0] == DemoMap.unseen }
        })
        let (best, _) = costs(cell(x, y))
        var found: (score: Double, at: Int)?
        for seed in edge.sorted() where edge.contains(seed) {
            edge.remove(seed)
            var group = [seed], next = 0
            while next < group.count {
                let at = group[next]; next += 1
                for step in [-1, 1, -w, w, -w - 1, -w + 1, w - 1, w + 1] where edge.remove(at + step) != nil { group.append(at + step) }
            }
            guard group.count >= 4 else { continue }
            let points = group.map(centre), mx = points.map(\.x).reduce(0, +) / Double(group.count), my = points.map(\.y).reduce(0, +) / Double(group.count)
            let target = group.min { hypot(centre($0).x - mx, centre($0).y - my) < hypot(centre($1).x - mx, centre($1).y - my) }!
            let spot = centre(target)
            guard best[target] < .infinity, !avoid.contains(where: { hypot($0.x - spot.x, $0.y - spot.y) < 0.4 }) else { continue }
            let score = Double(group.count) * DemoMap.res / (1 + best[target] * DemoMap.res)
            if score > found?.score ?? 0 { found = (score, target) }
        }
        return found.map { centre($0.at) }
    }
}

/// The smallest first.
private struct DemoHeap {
    private var items: [(Double, Int)] = []
    mutating func push(_ key: Double, _ value: Int) {
        items.append((key, value))
        var i = items.count - 1
        while i > 0, items[(i - 1) / 2].0 > items[i].0 { items.swapAt(i, (i - 1) / 2); i = (i - 1) / 2 }
    }
    mutating func pop() -> (Double, Int)? {
        guard let top = items.first else { return nil }
        let last = items.removeLast()
        if items.isEmpty { return top }
        items[0] = last
        var i = 0
        while true {
            var least = i
            for child in [2 * i + 1, 2 * i + 2] where child < items.count && items[child].0 < items[least].0 { least = child }
            if least == i { return top }
            items.swapAt(i, least); i = least
        }
    }
}
