import Foundation
import simd

/// The duck's shape, read from `duck.bin`: the same file the dashboard's 3D view uses.
///
/// The file is "MDK1", the length of a JSON header, the header (bodies, parts and where each mesh starts), and the meshes:
/// positions as fractions of the mesh's box, normals, how open each point is to the light, and triangles.
/// The duck looks along +x, +y is its left and +z is up. Metres.
public struct DuckModel: Sendable {
    /// What a surface is made of. Only `shell` takes the duck's own colour.
    public enum Finish: Int, CaseIterable, Sendable { case shell, painted, metal, glass }
    public struct Placement: Sendable {
        public var position: SIMD3<Float>
        public var rotation: simd_quatf
        public func callAsFunction(_ p: SIMD3<Float>) -> SIMD3<Float> { rotation.act(p) + position }
    }
    /// A part of the skeleton: it sits at a fixed place on its parent and turns around one axis.
    public struct Bone: Sendable {
        public var parent: Int?
        public var place: Placement
        public var joint: Int?
        public var axis: SIMD3<Float>
    }
    /// Everything on one bone with the same finish, joined into one mesh so that a duck takes few draw calls.
    public struct Piece: Sendable {
        public var bone: Int
        public var finish: Finish
        /// Small parts that nobody misses from a distance.
        public var fine: Bool
        public var positions: [SIMD3<Float>] = []
        public var normals: [SIMD3<Float>] = []
        /// Linear light: the paint, darkened where the light cannot reach. White for the shell.
        public var colors: [SIMD3<Float>] = []
        public var triangles: [UInt32] = []
    }
    public enum Trouble: Error, Equatable { case notADuck, cutShort }

    public private(set) var bones: [Bone] = []
    public private(set) var pieces: [Piece] = []
    /// Joint angles of a duck that stands.
    public private(set) var rest: [Float] = []
    /// The outermost points of everything, on their bones: enough to find what touches the floor.
    private(set) var hull: [(bone: Int, points: [SIMD3<Float>])] = []
    /// How high the root is when the duck stands.
    private(set) var standing: Float = 0

    static let trunk: Float = 0.12
    static let beak = 9, head = 8
    static let beakPivot = SIMD3<Float>(-0.0013, 0, -0.018)

    // MARK: Reading

    struct Header: Decodable {
        struct Body: Decodable { var parent, joint: Int; var p, q: [Float] }
        struct Part: Decodable { var body: Int; var mesh: String; var p, q: [Float] }
        struct Mesh: Decodable { var offset, vertices, triangles: Int; var lo, span: [Float] }
        var bodies: [Body]
        var parts: [Part]
        var meshes: [String: Mesh]
        var joints: [String]
        var stand: [Float]
    }

    public init(_ data: Data) throws {
        let data = data.startIndex == 0 ? data : Data(data)
        guard data.count > 8, data.prefix(4) == Data("MDK1".utf8) else { throw Trouble.notADuck }
        let length = data.withUnsafeBytes { Int(UInt32(littleEndian: $0.loadUnaligned(fromByteOffset: 4, as: UInt32.self))) }
        guard 8 + length <= data.count else { throw Trouble.cutShort }
        guard let h = try? JSONDecoder().decode(Header.self, from: data[8..<8 + length]), h.joints.count == 15, h.stand.count == 15,
              h.bodies.enumerated().allSatisfy({ $1.p.count == 3 && $1.q.count == 4 && $1.parent < $0 && $1.joint < 15 }),
              h.parts.allSatisfy({ $0.p.count == 3 && $0.q.count == 4 && h.bodies.indices.contains($0.body) && h.meshes[$0.mesh] != nil })
        else { throw Trouble.notADuck }
        rest = h.stand
        bones = h.bodies.map { Bone(parent: $0.parent < 0 ? nil : $0.parent, place: Self.place($0.p, $0.q), joint: $0.joint < 0 ? nil : $0.joint, axis: [0, 0, 1]) }
        guard let head = bones.firstIndex(where: { $0.joint == Self.head }) else { throw Trouble.notADuck }
        // The file has no body for the beak; it hangs on the head and opens downwards.
        let beak = bones.count
        bones.append(Bone(parent: head, place: Placement(position: Self.beakPivot, rotation: .still), joint: Self.beak, axis: [0, 1, 0]))

        let meshes = try h.meshes.mapValues { try Shape(data, 8 + length, $0) }
        var made: [Int: Piece] = [:]
        for part in h.parts {
            let shape = meshes[part.mesh]!, look = Look(part.mesh)
            var place = Self.place(part.p, part.q), bone = part.body
            if part.mesh.hasPrefix("jaw") { bone = beak; place.position -= Self.beakPivot }
            let key = bone * 100 + look.finish.rawValue * 10 + (look.fine ? 1 : 0)
            var piece = made[key] ?? Piece(bone: bone, finish: look.finish, fine: look.fine)
            let first = UInt32(piece.positions.count)
            piece.positions += shape.positions.map { place($0) }
            piece.normals += shape.normals.map { place.rotation.act($0) }
            piece.colors += shape.light.map { look.paint * $0 }
            piece.triangles += shape.triangles.map { first + UInt32($0) }
            made[key] = piece
        }
        pieces = made.sorted { $0.key < $1.key }.map(\.value)
        hull = pieces.filter { !$0.fine }.map { ($0.bone, Self.outermost($0.positions)) }
        standing = root(DuckPose(joints: rest)).position.z
    }

    private struct Shape {
        var positions: [SIMD3<Float>] = [], normals: [SIMD3<Float>] = [], light: [Float] = [], triangles: [UInt16] = []
        init(_ data: Data, _ start: Int, _ m: Header.Mesh) throws {
            let n = m.vertices, base = start + m.offset
            guard m.lo.count == 3, m.span.count == 3, n > 0, m.triangles > 0, m.offset >= 0, base + n * 10 + m.triangles * 6 <= data.count else { throw Trouble.cutShort }
            let lo = SIMD3(m.lo), span = SIMD3(m.span)
            data.withUnsafeBytes { raw in
                func short(_ at: Int) -> UInt16 { UInt16(littleEndian: raw.loadUnaligned(fromByteOffset: at, as: UInt16.self)) }
                func signed(_ at: Int) -> Float { max(-1, Float(raw.load(fromByteOffset: at, as: Int8.self)) / 127) }
                for i in 0..<n {
                    let p = base + i * 6, q = base + n * 6 + i * 3
                    positions.append(lo + SIMD3(Float(short(p)), Float(short(p + 2)), Float(short(p + 4))) / 65535 * span)
                    // A few points of slivers have no direction of their own.
                    let normal = SIMD3(signed(q), signed(q + 1), signed(q + 2))
                    normals.append(simd_length(normal) > 0.1 ? simd_normalize(normal) : [0, 0, 1])
                    light.append(0.1 + 0.9 * powf(Float(raw[base + n * 9 + i]) / 255, 1.14))
                }
                triangles = (0..<m.triangles * 3).map { short(base + n * 10 + $0 * 2) }
            }
            guard triangles.allSatisfy({ $0 < n }) else { throw Trouble.notADuck }
        }
    }
    private static func place(_ p: [Float], _ q: [Float]) -> Placement {
        Placement(position: SIMD3(p), rotation: simd_normalize(simd_quatf(ix: q[0], iy: q[1], iz: q[2], r: q[3])))
    }
    /// The points that lie furthest out, seen from many sides.
    static func outermost(_ points: [SIMD3<Float>]) -> [SIMD3<Float>] {
        var found = Set<Int>()
        for i in 0..<90 {
            // Even steps around a ball.
            let z = 1 - (Float(i) + 0.5) / 45, r = (1 - z * z).squareRoot(), a = Float(i) * 2.399963
            let way = SIMD3(r * cosf(a), r * sinf(a), z)
            if let far = points.indices.max(by: { simd_dot(points[$0], way) < simd_dot(points[$1], way) }) { found.insert(far) }
        }
        return found.sorted().map { points[$0] }
    }

    /// How each printed part looks. The names come from the robot's own parts list.
    private struct Look {
        var finish = Finish.shell, paint = SIMD3<Float>(repeating: 1), fine = false
        init(_ mesh: String) {
            if mesh.hasPrefix("seeed_bearing") || mesh == "leg" {
                finish = .metal; paint = Self.linear(0xABAEB0); fine = mesh != "leg"
            } else if let hue = Self.paints[mesh] {
                finish = mesh == "lens" ? .glass : .painted; paint = Self.linear(hue)
            }
        }
        static let paints: [String: UInt32] = [
            "ankle_left": 0xFFA000, "ankle_right": 0xFFA000, "foot_left": 0xFFA000, "foot_right": 0xFFA000, "noenoeil": 0xFFA000,
            "bottom_head_shell": 0xFF8A0A, "jaw": 0xFF9910, "soft_mouth_top": 0xE85F09, "jaw_soft": 0xFF7B04,
            "lens": 0x17191A, "face_part": 0x535559, "m12_lens_holder": 0x292B2B, "bearing_roll": 0x292B2B,
            "sole_left": 0x353939, "sole_right": 0x353939, "trunk_base": 0x46474A, "np_f970": 0x36373A, "xl330": 0x323539,
            "neck_pitch": 0x36383D, "speaker": 0x222528, "yaw2roll": 0xD4D2CA, "yaw_roll_motion": 0xD3D2CE, "upper_leg_rigidity_plate": 0xBDBBB7,
        ]
        static func linear(_ hex: UInt32) -> SIMD3<Float> {
            func part(_ shift: UInt32) -> Float {
                let v = Float(hex >> shift & 255) / 255
                return v <= 0.04045 ? v / 12.92 : powf((v + 0.055) / 1.055, 2.4)
            }
            return [part(16), part(8), part(0)]
        }
    }
}

extension simd_quatf { static let still = simd_quatf(ix: 0, iy: 0, iz: 0, r: 1) }
