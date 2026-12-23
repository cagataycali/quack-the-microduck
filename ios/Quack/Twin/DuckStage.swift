import QuackKit
import SceneKit

/// The studio a duck stands in: soft light from everywhere, a sun for the shadow, a rim light, and a floor.
/// Inside `room` z is up, as in the robot's own world.
@MainActor
final class DuckStage {
    /// From where the duck is seen.
    struct View: Equatable {
        /// Radians around the duck and above the floor.
        var azimuth: Float = -0.58, tilt: Float = 0.245
        var zoom: Float = 1
        static let front = View()
        mutating func turn(_ x: Float, _ y: Float) { azimuth -= x * 0.009; tilt = min(1.45, max(0.03, tilt + y * 0.007)) }
        mutating func scale(_ by: Float) { zoom = min(2.4, max(0.6, zoom * by)) }
        func mixed(_ other: View, _ k: Float) -> View {
            View(azimuth: azimuth + remainderf(other.azimuth - azimuth, 2 * .pi) * k, tilt: tilt + (other.tilt - tilt) * k, zoom: zoom + (other.zoom - zoom) * k)
        }
    }
    let scene = SCNScene()
    let room = SCNNode()
    let camera = SCNNode()
    private let sun = SCNNode(), rim = SCNNode(), contact = SCNNode(), glow = SCNNode(), dots = SCNNode(), ball = SCNNode(), dot = SCNNode()
    private let ground = SCNNode()

    /// `reach` is half the width of the floor that gets shadows, in metres.
    init(reach: Float = 0.3) {
        room.simdOrientation = simd_quatf(angle: -.pi / 2, axis: [1, 0, 0])
        scene.rootNode.addChildNode(room)
        scene.lightingEnvironment.contents = Studio.light

        let lens = SCNCamera()
        lens.fieldOfView = 30; lens.projectionDirection = .vertical; lens.zNear = 0.02; lens.zFar = 20
        camera.camera = lens
        room.addChildNode(camera)

        let light = SCNLight()
        light.type = .directional
        light.castsShadow = true
        light.shadowMode = .forward
        light.shadowMapSize = CGSize(width: 2048, height: 2048)
        light.shadowSampleCount = 16
        light.shadowRadius = 9
        light.automaticallyAdjustsShadowProjection = false
        light.orthographicScale = CGFloat(reach)
        light.zNear = 0.05; light.zFar = 6
        light.color = CGColor.hex(0xFFF8E6)
        sun.light = light
        sun.simdPosition = simd_normalize([0.17, 0.33, 0.86]) * 2.5
        sun.simdOrientation = Self.looking(from: sun.simdPosition, at: .zero)
        room.addChildNode(sun)
        let back = SCNLight()
        back.type = .directional; back.color = CGColor.hex(0xE2EFFF)
        rim.light = back
        rim.simdPosition = [-0.32, -0.28, 0.42]
        rim.simdOrientation = Self.looking(from: rim.simdPosition, at: .zero)
        room.addChildNode(rim)

        ground.geometry = Self.plane(Double(reach) * 10) { $0.lightingModel = .shadowOnly; $0.writesToDepthBuffer = false }
        flat(glow, 1.5, Studio.spot, at: 0.0002)
        flat(contact, 0.29, Studio.contact, at: 0.0006)
        dots.geometry = Self.plane(2.4) {
            $0.lightingModel = .constant; $0.writesToDepthBuffer = false; $0.blendMode = .alpha
            $0.shaderModifiers = [.surface: Studio.dots]
        }
        dots.simdPosition.z = 0.0004
        for (i, node) in [glow, ground, dots, contact].enumerated() { node.castsShadow = false; node.renderingOrder = i - 10; room.addChildNode(node) }
        toy(ball, 0x8A3FD1); toy(dot, 0xFF2418)
        look(dark: false)
        see(.front, aspect: 1)
        slide(to: .zero)
    }

    func look(dark: Bool, clear: Bool = false) {
        // A solid backdrop is cheaper to show, and shadows only add up right on one.
        scene.background.contents = clear ? CGColor(gray: 0, alpha: 0) : dark ? CGColor.hex(0x111714) : .hex(0xF3F6F3)
        scene.lightingEnvironment.intensity = dark ? 0.9 : 1.38
        sun.light?.intensity = dark ? 800 : 900
        sun.light?.shadowColor = dark ? CGColor(gray: 0, alpha: 0.6) : CGColor.hex(0x102916, 0.17)
        rim.light?.intensity = dark ? 1100 : 500
        glow.opacity = dark ? 0.075 : 0
        contact.opacity = dark ? 0.9 : 0.42
        dots.opacity = dark ? 0.34 : 0.55
    }

    /// Only the duck and the spot under its feet, on nothing: for pictures that lie on something else.
    func bare(dark: Bool) {
        look(dark: dark, clear: true)
        dots.isHidden = true; glow.isHidden = true; ground.isHidden = true
    }

    // MARK: Camera

    /// Frames a duck in the middle, however wide the view is. `aim` moves the middle, for example towards a ball,
    /// and `around` turns with the duck. `headroom` is the part of the height, 0…1, that something else covers at the top.
    func see(_ view: View, aspect: Float, aim: SIMD2<Float> = .zero, around: Float = 0, headroom: Float = 0) {
        let half = tanf(15 * .pi / 180) * 0.83
        let away = simd_length(aim), across = away * 0.53
        let r = max(0.675, (0.113 + across) / (half * max(0.2, aspect)), (0.143 + across * sinf(view.tilt)) / half / (1 - headroom)) / view.zoom
        put(around: SIMD3(0.009 + aim.x * 0.47, aim.y * 0.47, 0.136 + r * tanf(15 * .pi / 180) * headroom), view.azimuth + around, min(1.45, view.tilt + min(0.41, away * 1.6)), r)
    }
    /// Frames a group on the floor.
    func see(group middle: SIMD2<Float>, radius: Float, _ view: View, aspect: Float, headroom: Float = 0) {
        let wide = atanf(tanf(15 * .pi / 180) * max(0.2, aspect)), tall = 15 * Float.pi / 180
        let r = max((radius + 0.15) / sinf(min(wide, 0.5)), (radius * sinf(view.tilt) + 0.2) / tanf(tall) / (1 - headroom)) / view.zoom
        put(around: SIMD3(middle, 0.12 + r * tanf(tall) * headroom), view.azimuth, view.tilt, r)
        let sunny = max(0.3, radius + 0.35)
        if abs(Float(sun.light!.orthographicScale) - sunny) > 0.02 { sun.light!.orthographicScale = CGFloat(sunny) }
        sun.simdPosition = simd_normalize([0.17, 0.33, 0.86]) * 2.5 + SIMD3(middle, 0)
    }
    /// Where a point of the room is in a view of this size.
    func project(_ point: SIMD3<Float>, in size: CGSize) -> CGPoint {
        let p = camera.simdOrientation.inverse.act(point - camera.simdPosition), depth = max(0.01, -p.z) * tanf(15 * .pi / 180)
        return CGPoint(x: size.width / 2 + CGFloat(p.x / depth) * size.height / 2, y: size.height / 2 - CGFloat(p.y / depth) * size.height / 2)
    }
    func put(around middle: SIMD3<Float>, _ azimuth: Float, _ tilt: Float, _ distance: Float) {
        let way = SIMD3(cosf(azimuth) * cosf(tilt), sinf(azimuth) * cosf(tilt), sinf(tilt))
        camera.simdPosition = middle + way * distance
        camera.simdOrientation = Self.looking(from: camera.simdPosition, at: middle)
    }
    static func looking(from: SIMD3<Float>, at: SIMD3<Float>) -> simd_quatf {
        let forward = simd_normalize(at - from), side = simd_normalize(simd_cross(forward, abs(forward.z) > 0.999 ? [0, 1, 0] : [0, 0, 1]))
        return simd_quatf(simd_float3x3(side, simd_cross(side, forward), -forward))
    }

    // MARK: Floor and toys

    /// Slides the floor under a duck that stays in the middle, so that a walk looks like one.
    func slide(to place: SIMD2<Float>) {
        dots.geometry?.firstMaterial?.setValue(NSValue(scnVector3: SCNVector3(SIMD3(place, 0))), forKey: "slide")
    }
    /// The feet's soft dark spot. It fades when the duck is in the air.
    func ground(_ pose: DuckPose, dark: Bool) {
        contact.opacity = CGFloat((dark ? 0.9 : 0.42) * max(0, 1 - max(0, pose.height ?? 0) * 12))
        contact.simdOrientation = simd_quatf(angle: pose.heading, axis: [0, 0, 1])
    }
    /// Hides what belongs to a single duck, for a scene with many.
    func open() { contact.isHidden = true; glow.scale = SCNVector3(3, 3, 1) }
    /// The ball and the laser's dot of a game, seen from the duck.
    func play(ball at: SIMD2<Float>?, dot spot: SIMD2<Float>?) {
        ball.isHidden = at == nil; dot.isHidden = spot == nil
        if let at { ball.simdPosition = SIMD3(at, 0) }
        if let spot { dot.simdPosition = SIMD3(spot, 0) }
    }
    private func toy(_ node: SCNNode, _ hue: UInt32) {
        let round: SCNGeometry
        if node === ball { round = SCNSphere(radius: 0.03) } else { round = SCNCylinder(radius: 0.014, height: 0.001) }
        let m = round.firstMaterial!
        m.diffuse.contents = CGColor.hex(hue)
        if node === ball { m.lightingModel = .physicallyBased; m.roughness.contents = 0.42 } else { m.lightingModel = .constant }
        let shape = SCNNode(geometry: round)
        if node === ball { shape.simdPosition.z = 0.03 } else { shape.simdOrientation = simd_quatf(angle: .pi / 2, axis: [1, 0, 0]); shape.simdPosition.z = 0.001 }
        let ring = SCNNode(geometry: SCNTube(innerRadius: 0.046, outerRadius: 0.05, height: 0.0006))
        ring.geometry?.firstMaterial?.lightingModel = .constant
        ring.geometry?.firstMaterial?.diffuse.contents = CGColor.hex(hue)
        ring.simdOrientation = simd_quatf(angle: .pi / 2, axis: [1, 0, 0]); ring.opacity = 0.7; ring.castsShadow = false
        node.addChildNode(shape); node.addChildNode(ring)
        node.isHidden = true
        room.addChildNode(node)
    }
    private func flat(_ node: SCNNode, _ size: Double, _ picture: CGImage, at height: Float) {
        node.geometry = Self.plane(size) {
            $0.lightingModel = .constant; $0.diffuse.contents = picture; $0.writesToDepthBuffer = false; $0.blendMode = .alpha
            $0.diffuse.mipFilter = .linear; $0.diffuse.maxAnisotropy = 8
        }
        node.simdPosition.z = height
    }
    private static func plane(_ size: Double, _ set: (SCNMaterial) -> Void) -> SCNPlane {
        let plane = SCNPlane(width: size, height: size)
        set(plane.firstMaterial!)
        return plane
    }
}

/// The pictures the studio is made of, drawn once.
private enum Studio {
    private static func draw(_ w: Int, _ h: Int, _ paint: (CGContext) -> Void) -> CGImage {
        let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                          bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
        paint(c)
        return c.makeImage()!
    }
    private static func round(_ size: Int, _ stops: [(CGFloat, CGColor)]) -> CGImage {
        draw(size, size) { c in
            let g = CGGradient(colorsSpace: nil, colors: stops.map(\.1) as CFArray, locations: stops.map(\.0))!
            let m = CGPoint(x: size / 2, y: size / 2)
            c.drawRadialGradient(g, startCenter: m, startRadius: 0, endCenter: m, endRadius: CGFloat(size) / 2, options: [])
        }
    }
    static let contact = round(256, [(0, .hex(0x0C140E, 0.75)), (0.35, .hex(0x0C140E, 0.42)), (0.7, .hex(0x0C140E, 0.1)), (1, .hex(0x0C140E, 0))])
    static let spot = round(256, [(0, .hex(0xBFE8CF, 1)), (0.4, .hex(0xBFE8CF, 0.42)), (1, .hex(0xBFE8CF, 0))])
    /// Small dots every ten centimetres that fade away from the middle. Drawn by the GPU, so they stay sharp while they slide.
    static let dots = """
    #pragma arguments
    float3 slide;
    #pragma transparent
    #pragma body
    float2 at = (_surface.diffuseTexcoord - 0.5) * float2(2.4, -2.4);
    float2 cell = (fract((at + slide.xy) / 0.1) - 0.5) * 0.1;
    float edge = max(length(fwidth(at)), 0.0002);
    float dot = 1.0 - smoothstep(0.0022 - edge * 0.5, 0.0022 + edge, length(cell));
    float fade = 1.0 - smoothstep(0.12, 1.0, length(at));
    _surface.diffuse = float4(0.20, 0.30, 0.24, 1.0);
    _surface.transparent = float4(1.0, 1.0, 1.0, dot * fade);
    """
    /// A white room with a large soft light above and two windows, wrapped around the scene. It is what the plastic reflects.
    static let light = draw(512, 256) { c in
        let g = CGGradient(colorsSpace: nil, colors: [CGColor.hex(0x8F9A92), .hex(0xB3BBB4), .hex(0xC9CDC8), .hex(0xF4F2EC)] as CFArray, locations: [0, 0.46, 0.55, 1])!
        c.drawLinearGradient(g, start: .zero, end: CGPoint(x: 0, y: 256), options: [])
        c.setShadow(offset: .zero, blur: 26, color: .hex(0xFFFFFF))
        c.setFillColor(.hex(0xFFFFFF))
        c.fill(CGRect(x: 60, y: 190, width: 150, height: 50))
        c.fill(CGRect(x: 300, y: 150, width: 46, height: 76))
        c.fill(CGRect(x: 420, y: 140, width: 30, height: 90))
    }
}
