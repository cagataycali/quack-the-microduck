import CoreGraphics
import Foundation
import ImageIO

/// One picture from a duck's camera: where it looked from and what lay about. Drawn away from the demo's clock.
struct DemoShot: Sendable {
    var eye: DemoEye, room: DemoRoom
    var ball: (x: Double, y: Double)?
    var dot: (x: Double, y: Double)?
    /// With the two pretend AprilTags in it. Pictures of the demo's past have none.
    var tagged = false

    func jpeg(wide: Int = 640) -> Data {
        guard let image = image(wide: wide) else { return Data() }
        let out = NSMutableData()
        guard let file = CGImageDestinationCreateWithData(out, "public.jpeg" as CFString, 1, nil) else { return Data() }
        CGImageDestinationAddImage(file, image, [kCGImageDestinationLossyCompressionQuality: 0.72] as CFDictionary)
        return CGImageDestinationFinalize(file) ? out as Data : Data()
    }
    func image(wide: Int) -> CGImage? {
        let tall = wide * 3 / 4
        guard let page = CGContext(data: nil, width: wide, height: tall, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue) else { return nil }
        var brush = DemoBrush(page: page, eye: eye, wide: Double(wide), tall: Double(tall))
        brush.paint(room, ball: ball, dot: dot)
        if tagged { DemoTags.paint(on: page, wide: Double(wide), tall: Double(tall)) }
        return page.makeImage()
    }
}

/// Draws a room from far to near. Flat shaded faces with soft light: simple, friendly and cheap.
private struct DemoBrush {
    typealias P = (x: Double, y: Double, z: Double)
    let page: CGContext, eye: DemoEye, wide, tall: Double
    static let near = 0.03

    private func color(_ rgb: Int, _ light: Double = 1, _ alpha: Double = 1, far: Double = 0) -> CGColor {
        // Things further away take on a little of the warm light in the room.
        let haze = min(0.28, far * 0.045)
        func part(_ shift: Int, _ air: Double) -> CGFloat { let v = Double((rgb >> shift) & 255) / 255 * light; return CGFloat(min(1, max(0, v + (air - v) * haze))) }
        return CGColor(srgbRed: part(16, 0.95), green: part(8, 0.92), blue: part(0, 0.86), alpha: alpha)
    }
    private func at(_ p: (ahead: Double, left: Double, up: Double)) -> CGPoint {
        let v = DemoEye.picture(p)
        return CGPoint(x: v.x * wide, y: (1 - v.y) * tall)
    }
    /// The part of a flat shape in front of the camera, in the picture.
    private func outline(_ corners: [P]) -> [CGPoint] {
        let seen = corners.map { eye.see($0.x, $0.y, $0.z) }
        guard seen.contains(where: { $0.ahead > Self.near }) else { return [] }
        var out: [CGPoint] = []
        for (i, a) in seen.enumerated() {
            let b = seen[(i + 1) % seen.count]
            if a.ahead > Self.near { out.append(at(a)) }
            if (a.ahead > Self.near) != (b.ahead > Self.near) {
                let t = (Self.near - a.ahead) / (b.ahead - a.ahead)
                out.append(at((Self.near, a.left + (b.left - a.left) * t, a.up + (b.up - a.up) * t)))
            }
        }
        return out
    }
    private func fill(_ corners: [P], _ color: CGColor) {
        let points = outline(corners)
        guard points.count > 2 else { return }
        page.beginPath(); page.addLines(between: points); page.closePath()
        page.setFillColor(color); page.fillPath()
    }
    private func line(_ a: P, _ b: P, _ color: CGColor, _ width: Double) {
        let points = outline([a, b])
        guard points.count >= 2 else { return }
        page.setStrokeColor(color); page.setLineWidth(width)
        page.strokeLineSegments(between: Array(points.prefix(2)))
    }
    private func far(_ s: DemoSolid) -> Double {
        let x = min(max(eye.x, s.x0), s.x1), y = min(max(eye.y, s.y0), s.y1), z = min(max(eye.z, s.z0), s.z1)
        return ((x - eye.x) * (x - eye.x) + (y - eye.y) * (y - eye.y) + (z - eye.z) * (z - eye.z)).squareRoot()
    }

    mutating func paint(_ room: DemoRoom, ball: (x: Double, y: Double)?, dot: (x: Double, y: Double)?) {
        page.setShouldAntialias(true); page.setLineJoin(.round)
        page.setFillColor(color(0xF7F3EA)); page.fill(CGRect(x: 0, y: 0, width: wide, height: tall))
        floor(room)
        var solids = room.solids
        if let ball { solids.append(.ball(ball.x, ball.y, 0.03, 0.03, 0xF08A24)) }
        for solid in solids where solid.z0 < 0.12 && solid.z1 < 2.3 { shadow(solid) }
        for solid in order(solids) { draw(solid) }
        if let dot { laser(dot) }
        // A small lens is darker towards its edges.
        let edge = [CGColor(gray: 0, alpha: 0), CGColor(gray: 0, alpha: 0.2)] as CFArray
        if let shade = CGGradient(colorsSpace: CGColorSpaceCreateDeviceGray(), colors: edge, locations: [0.55, 1]) {
            let middle = CGPoint(x: wide / 2, y: tall / 2)
            page.drawRadialGradient(shade, startCenter: middle, startRadius: 0, endCenter: middle, endRadius: wide * 0.64, options: .drawsAfterEndLocation)
        }
    }

    private func floor(_ room: DemoRoom) {
        for part in room.floor {
            fill([(part.x.lowerBound, part.y.lowerBound, 0), (part.x.upperBound, part.y.lowerBound, 0), (part.x.upperBound, part.y.upperBound, 0), (part.x.lowerBound, part.y.upperBound, 0)], color(part.rgb))
            guard part.planks || part.tiles else { continue }
            let step = part.planks ? 0.13 : 0.3
            // Lines further away than this would only flicker.
            func reach(_ range: ClosedRange<Double>, _ middle: Double) -> ClosedRange<Double>? {
                let low = max(range.lowerBound, middle - 2.6), high = min(range.upperBound, middle + 2.6)
                return low < high ? low...high : nil
            }
            guard let xs = reach(part.x, eye.x), let ys = reach(part.y, eye.y) else { continue }
            for n in Int((ys.lowerBound / step).rounded(.up))...max(Int((ys.lowerBound / step).rounded(.up)), Int(ys.upperBound / step)) {
                let y = Double(n) * step, near = abs(y - eye.y)
                guard ys.contains(y) else { continue }
                line((xs.lowerBound, y, 0), (xs.upperBound, y, 0), color(0x6B4F33, 1, 0.2 * (1 - near / 2.7)), 1.1)
                guard part.planks else { continue }
                // Boards end at different places in each row.
                for joint in stride(from: xs.lowerBound.rounded(.down) + Double((n * 7 % 5 + 5) % 5) * 0.23, through: xs.upperBound, by: 1.15) where xs.contains(joint) && abs(joint - eye.x) < 1.8 {
                    line((joint, y, 0), (joint, min(y + step, ys.upperBound), 0), color(0x6B4F33, 1, 0.2), 1.1)
                }
            }
            guard part.tiles else { continue }
            for n in Int((xs.lowerBound / step).rounded(.up))...max(Int((xs.lowerBound / step).rounded(.up)), Int(xs.upperBound / step)) where xs.contains(Double(n) * step) {
                let x = Double(n) * step
                line((x, ys.lowerBound, 0), (x, ys.upperBound, 0), color(0x5F6C6C, 1, 0.2 * (1 - abs(x - eye.x) / 2.7)), 1.1)
            }
        }
    }
    /// Where something stands, the floor is darker around it.
    private func shadow(_ s: DemoSolid) {
        guard far(s) < 4 else { return }
        for (wider, dark) in [(0.05, 0.07), (0.022, 0.1)] {
            let cut = min(wider, min(s.x1 - s.x0, s.y1 - s.y0) / 2 + wider) * 0.8
            let x0 = s.x0 - wider, x1 = s.x1 + wider, y0 = s.y0 - wider, y1 = s.y1 + wider
            var corners: [P] = [(x0 + cut, y0, 0), (x1 - cut, y0, 0), (x1, y0 + cut, 0), (x1, y1 - cut, 0), (x1 - cut, y1, 0), (x0 + cut, y1, 0), (x0, y1 - cut, 0), (x0, y0 + cut, 0)]
            if case .box = s.form {} else {
                let r = (s.x1 - s.x0) / 2 + wider * 0.7, q = (s.y1 - s.y0) / 2 + wider * 0.7
                corners = (0..<14).map { let a = Double($0) / 7 * .pi; return (s.x + r * cos(a), s.y + q * sin(a), 0) }
            }
            fill(corners, CGColor(srgbRed: 0.22, green: 0.15, blue: 0.1, alpha: dark))
        }
    }

    // MARK: Order

    /// From far to near. Two things that stand clear of each other always have a plane between them, and the one on the
    /// camera's side of it is drawn later. Distance decides only for things that touch or overlap.
    private func order(_ all: [DemoSolid]) -> [DemoSolid] {
        var seen: [(solid: DemoSolid, frame: CGRect, far: Double)] = []
        for s in all {
            var corners: [CGPoint] = [], behind = false
            for x in [s.x0, s.x1] { for y in [s.y0, s.y1] { for z in [s.z0, s.z1] {
                let p = eye.see(x, y, z)
                if p.ahead > Self.near { corners.append(at(p)) } else { behind = true }
            } } }
            guard let first = corners.first else { continue }
            var frame = corners.dropFirst().reduce(CGRect(origin: first, size: .zero)) { $0.union(CGRect(origin: $1, size: .zero)) }
            // It passes beside the camera, so its corners do not say where it ends.
            if behind { frame = CGRect(x: 0, y: 0, width: wide, height: tall) }
            guard frame.insetBy(dx: -1, dy: -1).intersects(CGRect(x: 0, y: 0, width: wide, height: tall)) else { continue }
            seen.append((s, frame, far(s)))
        }
        seen.sort { $0.far > $1.far }
        var after = [[Int]](repeating: [], count: seen.count)
        for i in seen.indices { for j in seen.indices where j > i && seen[i].frame.intersects(seen[j].frame) {
            switch hides(seen[i].solid, seen[j].solid) {
            case true?: after[i].append(j)
            case false?: after[j].append(i)
            case nil: break
            }
        } }
        // `after[i]` holds what has to be on the page before i.
        var out: [DemoSolid] = [], mark = [Int](repeating: 0, count: seen.count)
        func visit(_ i: Int) {
            guard mark[i] == 0 else { return }
            mark[i] = 1
            for j in after[i] { visit(j) }
            mark[i] = 2
            out.append(seen[i].solid)
        }
        for i in seen.indices { visit(i) }
        return out
    }
    /// True when `a` can only be in front of `b`, false when it can only be behind it, nil when it makes no difference.
    private func hides(_ a: DemoSolid, _ b: DemoSolid) -> Bool? {
        var front = false, back = false
        for (a0, a1, b0, b1, e) in [(a.x0, a.x1, b.x0, b.x1, eye.x), (a.y0, a.y1, b.y0, b.y1, eye.y), (a.z0, a.z1, b.z0, b.z1, eye.z)] {
            if a1 <= b0 + 1e-6 { if e <= b0 { front = true }; if e >= a1 { back = true } }
            if b1 <= a0 + 1e-6 { if e >= b1 { front = true }; if e <= a0 { back = true } }
        }
        if front != back { return front }
        return front ? nil : far(a) < far(b)
    }

    // MARK: Things

    private func draw(_ s: DemoSolid) {
        switch s.form {
        case .box: box(s)
        case .column(let r): round(s, r, r)
        case .cone(let r): round(s, r, r * 0.12)
        case .ball(let r): ball((s.x, s.y, (s.z0 + s.z1) / 2), r, s.rgb)
        case .limb(let a, let b, let r): limb((a[0], a[1], a[2]), (b[0], b[1], b[2]), r, s.rgb)
        }
    }
    private func box(_ s: DemoSolid) {
        let away = far(s), wall = s.z1 > 2.3
        func side(_ name: String, _ light: Double, _ point: (Double, Double) -> P, _ range: ClosedRange<Double>) {
            func rect(_ from: Double, _ to: Double, _ low: Double, _ high: Double, _ rgb: Int, _ light: Double) {
                fill([point(from, low), point(to, low), point(to, high), point(from, high)], color(rgb, light, far: away))
            }
            rect(range.lowerBound, range.upperBound, s.z0, s.z1, s.rgb, light)
            if wall {
                rect(range.lowerBound, range.upperBound, 0, 0.075, 0xFFFDF8, light)
                rect(range.lowerBound, range.upperBound, 0, 0.012, 0xB9A78E, light)
            }
            for d in s.decals where d.side == name {
                // A frame around it, lighter for a window and darker for a door.
                if wall { rect(d.from - 0.035, d.to + 0.035, d.low - 0.035, d.high + 0.035, 0xFFFDF8, light * 0.98) }
                rect(d.from, d.to, d.low, d.high, d.rgb, light)
            }
        }
        if eye.x < s.x0 { side("-x", 0.9, { (s.x0, $0, $1) }, s.y0...s.y1) }
        if eye.x > s.x1 { side("+x", 0.95, { (s.x1, $0, $1) }, s.y0...s.y1) }
        if eye.y < s.y0 { side("-y", 1, { ($0, s.y0, $1) }, s.x0...s.x1) }
        if eye.y > s.y1 { side("+y", 0.85, { ($0, s.y1, $1) }, s.x0...s.x1) }
        if eye.z > s.z1 { fill([(s.x0, s.y0, s.z1), (s.x1, s.y0, s.z1), (s.x1, s.y1, s.z1), (s.x0, s.y1, s.z1)], color(s.rgb, 1.08, far: away)) }
        if eye.z < s.z0 { fill([(s.x0, s.y0, s.z0), (s.x1, s.y0, s.z0), (s.x1, s.y1, s.z0), (s.x0, s.y1, s.z0)], color(s.rgb, 0.6, far: away)) }
    }
    private func round(_ s: DemoSolid, _ low: Double, _ high: Double) {
        let n = 18, away = far(s)
        func ring(_ i: Int, _ r: Double, _ z: Double) -> P { let a = Double(i) / Double(n) * 2 * .pi; return (s.x + r * cos(a), s.y + r * sin(a), z) }
        for i in 0..<n {
            let a = (Double(i) + 0.5) / Double(n) * 2 * .pi
            guard (eye.x - s.x) * cos(a) + (eye.y - s.y) * sin(a) > (low + high) / 2 * 0.9 else { continue }
            let shade = color(s.rgb, 0.93 - 0.12 * sin(a) - 0.06 * cos(a), far: away)
            fill([ring(i, low, s.z0), ring(i + 1, low, s.z0), ring(i + 1, high, s.z1), ring(i, high, s.z1)], shade)
        }
        if eye.z > s.z1 { fill((0..<n).map { ring($0, high, s.z1) }, color(s.rgb, 1.1, far: away)) }
        // A white band makes a cone a traffic cone.
        if high < low {
            let z0 = s.z0 + (s.z1 - s.z0) * 0.45, z1 = s.z0 + (s.z1 - s.z0) * 0.65
            for i in 0..<n {
                let a = (Double(i) + 0.5) / Double(n) * 2 * .pi
                guard (eye.x - s.x) * cos(a) + (eye.y - s.y) * sin(a) > 0 else { continue }
                fill([ring(i, low * 0.61, z0), ring(i + 1, low * 0.61, z0), ring(i + 1, low * 0.43, z1), ring(i, low * 0.43, z1)], color(0xFDFBF5, 0.95 - 0.1 * sin(a), far: away))
            }
        }
    }
    private func size(_ r: Double, _ ahead: Double) -> Double { r / ahead / DemoEye.tangent * tall / 2 }
    private func ball(_ p: P, _ r: Double, _ rgb: Int) {
        let seen = eye.see(p.x, p.y, p.z)
        guard seen.ahead > max(Self.near, r * 0.6) else { return }
        let c = at(seen), radius = size(r, seen.ahead)
        page.saveGState(); defer { page.restoreGState() }
        page.addEllipse(in: CGRect(x: c.x - radius, y: c.y - radius, width: radius * 2, height: radius * 2)); page.clip()
        let shades = [color(rgb, 1.14, far: seen.ahead), color(rgb, 1, far: seen.ahead), color(rgb, 0.74, far: seen.ahead)] as CFArray
        guard let shade = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: shades, locations: [0, 0.5, 1]) else { return }
        let light = CGPoint(x: c.x - radius * 0.3, y: c.y + radius * 0.38)
        page.drawRadialGradient(shade, startCenter: light, startRadius: 0, endCenter: light, endRadius: radius * 1.45, options: .drawsAfterEndLocation)
    }
    /// A rounded stick: legs, arms, leaves and tails.
    private func limb(_ a: P, _ b: P, _ r: Double, _ rgb: Int) {
        var p = eye.see(a.x, a.y, a.z), q = eye.see(b.x, b.y, b.z)
        guard max(p.ahead, q.ahead) > 0.08 else { return }
        func cut(_ p: (ahead: Double, left: Double, up: Double), _ q: (ahead: Double, left: Double, up: Double)) -> (ahead: Double, left: Double, up: Double) {
            guard p.ahead < 0.08 else { return p }
            let t = (0.08 - p.ahead) / (q.ahead - p.ahead)
            return (0.08, p.left + (q.left - p.left) * t, p.up + (q.up - p.up) * t)
        }
        (p, q) = (cut(p, q), cut(q, p))
        let c = at(p), d = at(q), ahead = (p.ahead + q.ahead) / 2
        func capsule(_ part: Double, _ dx: Double, _ dy: Double, _ color: CGColor) {
            let r0 = size(r, p.ahead) * part, r1 = size(r, q.ahead) * part, away = hypot(d.x - c.x, d.y - c.y)
            let c = CGPoint(x: c.x + dx * r0, y: c.y + dy * r0), d = CGPoint(x: d.x + dx * r1, y: d.y + dy * r1)
            page.setFillColor(color); page.beginPath()
            if away < abs(r0 - r1) + 0.01 {
                let r = max(r0, r1), m = r0 > r1 ? c : d
                page.addEllipse(in: CGRect(x: m.x - r, y: m.y - r, width: 2 * r, height: 2 * r))
            } else {
                // The outline runs along the lines that touch both circles.
                let way = atan2(d.y - c.y, d.x - c.x), lean = acos((r0 - r1) / away)
                page.addArc(center: c, radius: r0, startAngle: way + lean, endAngle: way - lean + 2 * .pi, clockwise: false)
                page.addArc(center: d, radius: r1, startAngle: way - lean, endAngle: way + lean, clockwise: false)
                page.closePath()
            }
            page.fillPath()
        }
        capsule(1, 0, 0, color(rgb, 0.8, far: ahead))
        capsule(0.78, -0.14, 0.16, color(rgb, 0.98, far: ahead))
        capsule(0.4, -0.28, 0.32, color(rgb, 1.1, far: ahead))
    }
    private func laser(_ dot: (x: Double, y: Double)) {
        let seen = eye.see(dot.x, dot.y, 0.002)
        guard seen.ahead > 0.05 else { return }
        let c = at(seen), r = max(2.5, size(0.012, seen.ahead))
        for (wider, alpha) in [(4.0, 0.12), (2.2, 0.3), (1.0, 0.95)] {
            page.setFillColor(CGColor(srgbRed: 1, green: wider == 1 ? 0.35 : 0.1, blue: wider == 1 ? 0.3 : 0.12, alpha: alpha))
            page.fillEllipse(in: CGRect(x: c.x - r * wider, y: c.y - r * wider * 0.6, width: 2 * r * wider, height: 2 * r * wider * 0.6))
        }
    }
}
