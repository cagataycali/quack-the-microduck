import Foundation

/// What a duck's body does at one moment, on top of standing or walking. Radians and metres.
struct DemoPose {
    /// Neck and head. Positive nod looks down, positive look turns left, positive tilt leans right.
    var neck = 0.0, nod = 0.0, look = 0.0, tilt = 0.0
    /// How far the beak is open, 0…1.
    var beak = 0.0
    /// The body: leaning forward and to the side, turned, bent in the knees (0…1), off the floor and moved from where it began.
    var lean = 0.0, sway = 0.0, spin = 0.0, crouch = 0.0, hop = 0.0, ahead = 0.0, side = 0.0
    /// Stepping on the spot, 0…1.
    var step = 0.0

    static let names: [String: (WritableKeyPath<DemoPose, Double>, Double)] = {
        let degrees = Double.pi / 180
        return ["neck": (\.neck, degrees), "nod": (\.nod, degrees), "look": (\.look, degrees), "tilt": (\.tilt, degrees), "beak": (\.beak, 1),
                "lean": (\.lean, degrees), "sway": (\.sway, degrees), "spin": (\.spin, degrees), "crouch": (\.crouch, 1),
                "hop": (\.hop, 1), "ahead": (\.ahead, 1), "side": (\.side, 1), "step": (\.step, 1)]
    }()
    init() {}
    init(_ json: JSON) {
        for (name, value) in json.object ?? [:] { if let (path, unit) = Self.names[name], let v = value.double { self[keyPath: path] = v * unit } }
    }
    func toward(_ b: DemoPose, _ t: Double) -> DemoPose {
        var mixed = self
        for (path, _) in Self.names.values { mixed[keyPath: path] += (b[keyPath: path] - self[keyPath: path]) * t }
        return mixed
    }
}

/// A short performance as key moments: an expression or a move. They are data, in Resources/demo.json.
struct DemoTrack {
    var keys: [(at: Double, pose: DemoPose)]
    /// Ends sitting down.
    var seats = false
    var seconds: Double { keys.last?.at ?? 0 }

    /// `[[0.4, {"nod": 20}], …]`. It starts from rest.
    init(_ json: JSON) {
        keys = [(0, DemoPose())] + (json["keys"].array ?? []).map { ($0[0].double ?? 0, DemoPose($0[1])) }
        seats = json["seats"].bool ?? false
    }
    func pose(at t: Double) -> DemoPose? {
        guard let next = keys.firstIndex(where: { $0.at >= t }) else { return nil }
        guard next > 0 else { return keys[0].pose }
        let a = keys[next - 1], b = keys[next], share = (t - a.at) / max(0.001, b.at - a.at)
        // Ease in and out of every key, as muscles do.
        return a.pose.toward(b.pose, share * share * (3 - 2 * share))
    }
}
