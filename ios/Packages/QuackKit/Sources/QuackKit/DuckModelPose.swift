import Foundation
import simd

/// How a duck stands in the room now: everything a 3D view needs to draw it.
public struct DuckPose: Equatable, Sendable {
    /// Radians, 15 joints in the order of `Live.joints`.
    public var joints: [Float]
    /// Where it stands and which way it looks. Only simulated ducks tell.
    public var place = SIMD2<Float>.zero
    public var heading: Float = 0
    /// The trunk's lean.
    public var lean = simd_quatf(ix: 0, iy: 0, iz: 0, r: 1)
    /// How far the trunk is above where it stands, or nil when the feet are on the floor.
    public var height: Float?

    public init(joints: [Float]) { self.joints = joints }
    /// `rest` stands in for a duck that sends no joints, for example one that is offline.
    public init(_ live: Live, rest: [Float]) {
        let sent = live.online ? live.joints?.map(Float.init) ?? [] : []
        joints = sent.count == rest.count && sent.allSatisfy(\.isFinite) ? sent : rest
        if let p = live.simPose, p.count == 3, p.allSatisfy(\.isFinite) { place = [Float(p[0]), Float(p[1])]; heading = Float(p[2]) }
        if let b = live.simBody, b.count == 5, let w = b[1], let x = b[2], let y = b[3], let z = b[4] {
            let q = simd_quatf(ix: Float(x), iy: Float(y), iz: Float(z), r: Float(w))
            if q.length > 0.5 { lean = q.normalized }
            height = b[0].map(Float.init)
        } else if live.online, let g = live.safety?.gravity, g.count == 3 {
            lean = Self.lean(gravity: SIMD3(Float(g[0]), Float(g[1]), Float(g[2])))
        }
    }
    /// The trunk's lean from the gravity it measures, so that a real duck that fell also lies down here.
    static func lean(gravity g: SIMD3<Float>) -> simd_quatf {
        guard simd_length(g) > 0.5 else { return .still }
        let g = simd_normalize(g)
        if g.z > 0.9999 { return simd_quatf(angle: .pi, axis: [1, 0, 0]) }
        return simd_quatf(from: g, to: [0, 0, -1])
    }
}

extension DuckModel {
    /// How far a bone has turned from its place.
    public func turn(_ bone: Bone, _ joints: [Float]) -> simd_quatf {
        guard let j = bone.joint, joints.indices.contains(j) else { return .still }
        return simd_quatf(angle: joints[j], axis: bone.axis)
    }
    /// Where the whole duck goes so that it stands on the floor. `place` is left out: a view may keep the duck in the middle.
    public func root(_ pose: DuckPose) -> Placement {
        let rotation = simd_quatf(angle: pose.heading, axis: [0, 0, 1]) * pose.lean
        if let height = pose.height {
            let trunk = rotation.act([0, 0, Self.trunk])
            return Placement(position: [-trunk.x, -trunk.y, Self.trunk + standing + height - trunk.z], rotation: rotation)
        }
        // Whatever is lowest touches the floor: the soles, or a side when it fell.
        let frames = frames(pose.joints)
        var lo = SIMD3<Float>(repeating: .infinity), hi = -lo
        for (bone, points) in hull {
            for point in points { let p = rotation.act(frames[bone](point)); lo = simd_min(lo, p); hi = simd_max(hi, p) }
        }
        guard lo.z.isFinite else { return Placement(position: .zero, rotation: rotation) }
        // A duck that lies down is long: keep its middle where it stood.
        let up = rotation.act([0, 0, 1]).z, lying = simd_smoothstep(0.1, 0.6, 1 - up), middle = (lo + hi) / 2 * lying
        return Placement(position: [-middle.x, -middle.y, -lo.z], rotation: rotation)
    }
    /// Where each bone is, seen from the root.
    func frames(_ joints: [Float]) -> [Placement] {
        var all: [Placement] = []
        for bone in bones {
            let turned = Placement(position: bone.place.position, rotation: bone.place.rotation * turn(bone, joints))
            guard let parent = bone.parent else { all.append(turned); continue }
            all.append(Placement(position: all[parent](turned.position), rotation: all[parent].rotation * turned.rotation))
        }
        return all
    }
}

/// Fills in the frames between the dashboard's 15 updates a second. A new pose is reached in about the time until the next
/// one comes, so a steady movement stays steady.
public struct DuckGlide: Sendable {
    public private(set) var now: DuckPose
    private var from, to: DuckPose
    private var began = 0.0, length = 0.0, heard: Double?, pace = 1 / 15.0
    /// There is something new to draw.
    public private(set) var moving = false

    public init(_ pose: DuckPose) { now = pose; from = pose; to = pose }

    /// For half a second it only swayed or looked around slowly: half as many pictures show that just as well.
    public var isCalm: Bool { quiet > 7 }
    private var quiet = 0
    private var isSlow: Bool {
        let turn = zip(from.joints, to.joints).map { abs($0 - $1) }.max() ?? 0, seconds = Float(max(length, 0.01))
        return turn / seconds < 0.35 && simd_distance(from.place, to.place) / seconds < 0.03 && abs(remainderf(to.heading - from.heading, 2 * .pi)) / seconds < 0.2
    }

    /// `at` is a steady clock in seconds. Changes too small to see are left out, so that a duck that stands still costs nothing.
    public mutating func aim(_ pose: DuckPose, at time: Double, jump: Bool = false) {
        if let heard, time - heard < 0.5 { pace += (min(max(time - heard, 0.04), 0.16) - pace) * 0.2 }
        heard = time
        // A new place far away is a new start, not a walk.
        if jump || simd_distance(pose.place, now.place) > 0.6 || (pose.height == nil) != (now.height == nil) {
            moving = moving || pose != now
            now = pose; from = pose; to = pose; length = 0
            return
        }
        guard Self.differs(pose, moving ? to : now) else { quiet += 1; return }
        _ = step(to: time)
        from = now; to = pose; began = time; length = pace * 1.1; moving = true
        quiet = isSlow ? quiet + 1 : 0
    }
    /// Moves on to `time`. False when nothing changed since the last frame.
    public mutating func step(to time: Double) -> Bool {
        guard moving else { return false }
        let k = length > 0 ? Float(min(1, max(0, (time - began) / length))) : 1
        if k >= 1 { now = to; moving = false; return true }
        now.joints = zip(from.joints, to.joints).map { $0 + ($1 - $0) * k }
        now.place = from.place + (to.place - from.place) * k
        now.heading = from.heading + remainderf(to.heading - from.heading, 2 * .pi) * k
        now.lean = simd_slerp(from.lean, to.lean, k)
        if let a = from.height, let b = to.height { now.height = a + (b - a) * k }
        return true
    }
    static func differs(_ a: DuckPose, _ b: DuckPose) -> Bool {
        zip(a.joints, b.joints).contains { abs($0 - $1) > 0.0008 } || simd_distance(a.place, b.place) > 0.0003
            || abs(remainderf(a.heading - b.heading, 2 * .pi)) > 0.001 || abs(simd_dot(a.lean.vector, b.lean.vector)) < 0.9999995
            || abs((a.height ?? 0) - (b.height ?? 0)) > 0.0002
    }
}
