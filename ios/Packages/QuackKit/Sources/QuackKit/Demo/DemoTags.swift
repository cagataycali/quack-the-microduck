import CoreGraphics
import Foundation

/// Two pretend AprilTags, always at the same place in the picture, so that they can be seen and picked without a duck.
enum DemoTags {
    static let size = CGSize(width: 640, height: 480)
    static let all = [
        AprilTag(id: 42, corners: [.init(x: 452, y: 236), .init(x: 512, y: 243), .init(x: 508, y: 304), .init(x: 449, y: 296)], center: .init(x: 480.3, y: 269.7),
                 axes: [.init(x: 540, y: 276.9), .init(x: 483.7, y: 208.9), .init(x: 466.2, y: 291.5)]),
        AprilTag(id: 198, name: "Sock basket", distance: 0.624, corners: [.init(x: 122, y: 214), .init(x: 198, y: 206), .init(x: 201, y: 283), .init(x: 126, y: 290)], center: .init(x: 161.7, y: 248.3),
                 axes: [.init(x: 237.5, y: 240.6), .init(x: 158.2, y: 171.6), .init(x: 184.4, y: 270.9)]),
    ]
    /// What the dashboard says before a picture that was asked for with its tags. See `/ws/video` in `app/server.py`.
    static func header(at time: Double, waited: Double) -> JSON {
        let points = { (all: [CGPoint]) in JSON.array(all.map { [.number($0.x), .number($0.y)] }) }
        let tags = all.map { tag -> JSON in
            ["id": .number(Double(tag.id)), "corners_px": points(tag.corners), "center_px": [.number(tag.center.x), .number(tag.center.y)], "axes_px": tag.axes.map(points) ?? .null,
             "name": .maybe(tag.name), "distance_m": tag.distance.map(JSON.number) ?? .null]
        }
        return ["frame_time": .number(time), "frame_age_ms": 12.5, "wait_ms": .number((waited * 1000).rounded()), "unavailable": false,
                "apriltags": ["size": [.number(size.width), .number(size.height)], "tags": .array(tags), "lens_corrected": true, "lane": .null, "issue": "incomplete"]]
    }

    /// Draws them into a picture whose origin is at the lower left. The pattern only looks like a tag: nobody reads it.
    static func paint(on page: CGContext, wide: Double, tall: Double) {
        let scale = wide / size.width
        for tag in all {
            /// A point of the tag, 0…1 to its right and down.
            func at(_ u: Double, _ v: Double) -> CGPoint {
                let c = tag.corners, top = (x: c[0].x + (c[1].x - c[0].x) * u, y: c[0].y + (c[1].y - c[0].y) * u), low = (x: c[3].x + (c[2].x - c[3].x) * u, y: c[3].y + (c[2].y - c[3].y) * u)
                return CGPoint(x: (top.x + (low.x - top.x) * v + 0.5) * scale, y: tall - (top.y + (low.y - top.y) * v + 0.5) * scale)
            }
            func fill(_ from: (Double, Double), _ to: (Double, Double), _ gray: Double) {
                page.setFillColor(CGColor(gray: gray, alpha: 1)); page.beginPath()
                page.addLines(between: [at(from.0, from.1), at(to.0, from.1), at(to.0, to.1), at(from.0, to.1)]); page.closePath(); page.fillPath()
            }
            fill((-0.16, -0.16), (1.16, 1.16), 0.97)
            fill((0, 0), (1, 1), 0.08)
            for cell in 0..<36 where ((UInt64(truncatingIfNeeded: tag.id) &* 2_654_435_761) >> (cell + 1)) & 1 == 1 {
                let x = Double(cell % 6 + 1) / 8, y = Double(cell / 6 + 1) / 8
                fill((x, y), (x + 0.125, y + 0.125), 0.97)
            }
        }
    }
}

/// What a pretend duck looks for in its picture.
struct DemoLook { var words: [String] = [], since = -Double.infinity }

/// The finder of the dashboard, `app/finder.py`, in its words.
extension DemoWorld {
    /// The distances with their places in the picture, as `lidar.spots` in the dashboard finds them.
    func depthJSON(_ d: DemoDuck, _ t: Double) -> JSON {
        let zones = d.zones(), all = sensor(.depth, d, t)
        return all.with(["seen": all["seen"].with(["mm": .array(zones.map { $0.mm.map(JSON.number) ?? .null }), "at": .array(zones.map { $0.at.map { .readings([$0.x, $0.y]) } ?? .null })])])
    }
    /// Somebody held a sticker to its head four minutes before the demo began.
    func scannedJSON(_ d: DemoDuck) -> JSON {
        guard d.isReal else { return .null }
        return ["uid": "04a2243e5d8000", "place": "head", "kind": "text", "records": [["type": "text", "value": "dance for me"]],
                "at": .number((Date().timeIntervalSince1970 - (now - began) - 240).rounded())]
    }
    /// Nil for a simulated duck: it has no picture to look in.
    func foundJSON(_ d: DemoDuck) -> JSON? {
        guard d.isReal else { return nil }
        // Its first answer takes a moment.
        let ready = d.online && now - d.look.since > 1.2
        let boxes = d.sees.compactMap { seen in Self.named(seen.label, d.look.words).map { JSON.object(["label": .string($0), "box": .readings(seen.box)]) } }
        return ["words": .strings(d.look.words), "state": ready ? "ok" : "looking", "boxes": .array(ready ? boxes : []), "age_ms": ready ? 640 : .null, "moved": false]
    }
    /// The finder calls a thing as the person did.
    private static func named(_ label: String, _ words: [String]) -> String? {
        words.isEmpty ? label : words.first { label.lowercased().contains($0.lowercased()) || $0.lowercased().contains(label.lowercased()) }
    }
    func lookAnswer(_ r: DemoRequest) throws -> JSON {
        guard r.body.object?.count == 1, let all = r.body["words"].array, all.count <= 20, all.allSatisfy({ $0.string != nil }) else { throw DemoRefused("Invalid request", status: 422) }
        let d = try need(r.path[1])
        guard d.isReal else { throw DemoRefused("Looking for things by name is not set up for this duck") }
        var words: [String] = []
        for word in all.compactMap(\.string) {
            let clean = String(word.map { "<>|".contains($0) || $0.isNewline ? " " : $0 }).split(separator: " ").joined(separator: " ")
            if clean.count > 60 { throw DemoRefused("Use at most 60 characters for one thing") }
            if !clean.isEmpty, !words.contains(where: { $0.lowercased() == clean.lowercased() }) { words.append(clean) }
        }
        if words.count > 6 { throw DemoRefused("Look for at most 6 things at once") }
        d.look = DemoLook(words: words, since: now)
        return foundJSON(d) ?? .null
    }
}
