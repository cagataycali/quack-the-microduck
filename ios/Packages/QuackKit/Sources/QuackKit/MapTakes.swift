import Foundation

/// A telemetry recording: up to ten minutes of how a duck moved.
public struct Take: Codable, Hashable, Sendable, Identifiable {
    public var id: String
    public var ts, seconds: Double
    public var date: Date { Date(timeIntervalSince1970: ts) }
    public init(id: String, ts: Double, seconds: Double) { self.id = id; self.ts = ts; self.seconds = seconds }

    public struct Frame: Decodable, Hashable, Sendable {
        public var t: Double
        public var joints: [Double]?
        public var pose, mapPose: [Double]?
        public var body: [Double?]?
        public var policy, effect: String?
        public var move: [Double]?
        public var battery: Double?
        enum CodingKeys: String, CodingKey { case t, joints, pose, body, policy, effect, move, battery; case mapPose = "map_pose" }
        public init(from decoder: Decoder) throws {
            let c = try decoder.container(keyedBy: CodingKeys.self)
            t = try c.decode(Double.self, forKey: .t); joints = c.get(.joints); pose = c.get(.pose); mapPose = c.get(.mapPose)
            body = c.get(.body); policy = c.get(.policy); effect = c.get(.effect); move = c.get(.move); battery = c.get(.battery)
        }
        /// Where it was: on its map, or in the pretend room of a simulated duck.
        public var spot: MapSpot? { (mapPose ?? pose).flatMap { $0.count >= 2 ? MapSpot($0[0], $0[1]) : nil } }
        public var heading: Double? { (mapPose ?? pose).flatMap { $0.count >= 3 ? $0[2] : nil } }
    }
}

/// An opened recording.
public struct Replay: Hashable, Sendable {
    public var take: Take
    public var frames: [Take.Frame]
    public init(take: Take, frames: [Take.Frame]) { self.take = take; self.frames = frames }
    public var length: Double { frames.last?.t ?? 0 }

    /// The frame shown at a time: the last one that began by then.
    public func frame(at time: Double) -> Take.Frame? {
        guard !frames.isEmpty else { return nil }
        var low = 0, high = frames.count - 1
        while low < high {
            let middle = (low + high + 1) / 2
            if frames[middle].t <= time { low = middle } else { high = middle - 1 }
        }
        return frames[low]
    }
    /// The duck as it was then, for the view that shows it as it is now.
    public func duck(_ about: About, at time: Double) -> Duck {
        var live = Live()
        live.online = true
        if let f = frame(at: time) {
            live.joints = f.joints; live.simPose = f.pose; live.simBody = f.body; live.policy = f.policy
        }
        return Duck(about: about, live: live)
    }
    /// Metres walked. Small trembling while it stands does not count.
    public var walked: Double {
        var total = 0.0, last: MapSpot?
        for spot in frames.compactMap(\.spot) {
            guard let from = last else { last = spot; continue }
            let far = from.distance(to: spot)
            if far >= 0.03 { total += far; last = spot }
        }
        return total
    }
    public struct Chapter: Hashable, Sendable, Identifiable {
        public var start, seconds: Double
        public var name: String
        public var id: Double { start }
    }
    /// What it did, one after another: each stretch with the same move or way of walking.
    public func chapters(names: (String) -> String = { $0.titled }) -> [Chapter] {
        var found: [Chapter] = []
        for f in frames {
            guard let doing = f.effect ?? f.policy else { continue }
            let name = names(doing)
            if found.last?.name != name { found.append(Chapter(start: f.t, seconds: 0, name: name)) }
            found[found.count - 1].seconds = f.t - found[found.count - 1].start
        }
        return found.filter { $0.seconds >= 0.25 }
    }
    public static func clock(_ seconds: Double) -> String { let s = Int(near: max(0, seconds).rounded(.down)); return "\(s / 60):" + String(format: "%02d", s % 60) }
}

extension API {
    struct Takes: Decodable { var takes: [Take] }
    public func takes(_ duck: String) async throws -> [Take] { (try await get("/api/recordings", query: ["duck": duck]) as Takes).takes }
    /// Starts or ends a recording and returns the list as it is then.
    public func takes(_ duck: String, record on: Bool) async throws -> [Take] {
        (try await call("POST", on ? "/api/recordings" : "/api/recordings/stop", query: ["duck": duck], timeout: 30) as Takes).takes
    }
    public func delete(take id: String, duck: String) async throws -> [Take] { (try await call("DELETE", "/api/recordings/\(id)", query: ["duck": duck]) as Takes).takes }
    public func replay(_ take: Take, duck: String) async throws -> Replay {
        struct File: Decodable { var frames: [Take.Frame] }
        let raw = try await data("/api/recordings/\(take.id)", query: ["duck": duck], timeout: 60)
        return Replay(take: take, frames: try await Task.detached { try JSONDecoder().decode(File.self, from: raw).frames }.value)
    }
    /// The recording as a file, to share or keep.
    public func takeFile(_ take: Take, duck: String) async throws -> URL {
        let raw = try await data("/api/recordings/\(take.id)", query: ["duck": duck], timeout: 60)
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("\(duck)-\(take.id).json")
        try raw.write(to: url)
        return url
    }
}
