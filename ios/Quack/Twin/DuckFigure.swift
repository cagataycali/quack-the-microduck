import QuackKit
import SceneKit

/// The duck's meshes, read once and shared by every view that shows a duck.
final class DuckMeshes: @unchecked Sendable {
    let model: DuckModel
    fileprivate let shapes: [SCNGeometry]

    private static let loading = Task.detached(priority: .userInitiated) { () -> DuckMeshes? in
        guard let url = Bundle.main.url(forResource: "duck", withExtension: "bin"), let data = try? Data(contentsOf: url, options: .mappedIfSafe),
              let model = try? DuckModel(data) else { return nil }
        return DuckMeshes(model)
    }
    /// Nil only when the app was built without its model.
    static func load() async -> DuckMeshes? { await loading.value }

    init(_ model: DuckModel) {
        self.model = model
        shapes = model.pieces.map { piece in
            SCNGeometry(sources: [
                SCNGeometrySource(piece.positions, .vertex), SCNGeometrySource(piece.normals, .normal), SCNGeometrySource(piece.colors, .color),
            ], elements: [SCNGeometryElement(indices: piece.triangles, primitiveType: .triangles)])
        }
    }
}
private extension SCNGeometrySource {
    convenience init(_ values: [SIMD3<Float>], _ semantic: Semantic) {
        self.init(data: values.withUnsafeBytes { Data($0) }, semantic: semantic, vectorCount: values.count, usesFloatComponents: true,
                  componentsPerVector: 3, bytesPerComponent: 4, dataOffset: 0, dataStride: MemoryLayout<SIMD3<Float>>.stride)
    }
}

/// One duck in a scene. Its node stands on the floor where z is up; `apply` moves it.
@MainActor
final class DuckFigure {
    let node = SCNNode()
    let model: DuckModel
    private var bones: [SCNNode] = []
    private let finishes = Dictionary(uniqueKeysWithValues: DuckModel.Finish.allCases.map { ($0, DuckFigure.material($0)) })
    private var painted: (Shell, Bool)?

    /// `simple` leaves out the parts nobody sees from a distance.
    init(_ meshes: DuckMeshes, simple: Bool = false) {
        model = meshes.model
        for bone in model.bones {
            let joint = SCNNode()
            joint.simdPosition = bone.place.position; joint.simdOrientation = bone.place.rotation
            (bone.parent.map { bones[$0] } ?? node).addChildNode(joint)
            bones.append(joint)
        }
        for (piece, shape) in zip(model.pieces, meshes.shapes) where !(simple && piece.fine) {
            // A copy shares the mesh and has its own materials.
            let geometry = shape.copy() as! SCNGeometry
            geometry.materials = [finishes[piece.finish]!]
            bones[piece.bone].addChildNode(SCNNode(geometry: geometry))
        }
        apply(DuckPose(joints: model.rest))
    }

    /// `roams` puts it where it stands in the room; otherwise it stays in the middle.
    func apply(_ pose: DuckPose, roams: Bool = false) {
        for (bone, joint) in zip(model.bones, bones) where bone.joint != nil { joint.simdOrientation = bone.place.rotation * model.turn(bone, pose.joints) }
        let root = model.root(pose)
        node.simdPosition = root.position + (roams ? SIMD3(pose.place, 0) : .zero)
        node.simdOrientation = root.rotation
    }
    /// `away` greys it: an offline duck is a memory, not a live picture.
    @discardableResult
    func paint(_ color: Shell, away: Bool = false) -> Bool {
        guard painted.map({ $0 != (color, away) }) ?? true else { return false }
        painted = (color, away)
        finishes[.shell]!.diffuse.contents = away ? CGColor.hex(0xB9BFBA) : color.cgColor
        for m in finishes.values { m.multiply.contents = CGColor(gray: away ? 0.72 : 1, alpha: 1) }
        finishes[.painted]!.diffuse.contents = away ? CGColor.hex(0x9AA39D) : CGColor(gray: 1, alpha: 1)
        return true
    }

    private static func material(_ finish: DuckModel.Finish) -> SCNMaterial {
        let m = SCNMaterial()
        m.lightingModel = .physicallyBased
        m.diffuse.contents = CGColor(gray: 1, alpha: 1)
        let (roughness, metalness): (Double, Double) = switch finish {
        case .shell: (0.40, 0)
        case .painted: (0.46, 0)
        case .metal: (0.30, 0.75)
        case .glass: (0.08, 0.1)
        }
        m.roughness.contents = roughness; m.metalness.contents = metalness
        return m
    }
}
extension Shell {
    /// The shell's plastic. The same colours as the dashboard's 3D view.
    var cgColor: CGColor {
        switch self {
        case .cream: .hex(0xFFEFD0)
        case .sky: .hex(0x86C9EE)
        case .lavender: .hex(0xC1B0EE)
        case .graphite: .hex(0x44454A)
        }
    }
}
extension CGColor {
    static func hex(_ v: UInt32, _ alpha: CGFloat = 1) -> CGColor {
        CGColor(srgbRed: CGFloat(v >> 16 & 255) / 255, green: CGFloat(v >> 8 & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: alpha)
    }
}
