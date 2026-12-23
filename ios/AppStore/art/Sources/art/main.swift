// The page's header and the search result in the App Store: the app on a phone, and the app's own 3D ducks around it.
//   art <what> <screen.png> <result.png> [guide]        what: header (3840 × 1646) or search (3840 × 2560)
// `guide` marks the area that Apple shows on every device; everything important has to be inside.
// No words: the store puts the name beside it, and pictures without words need no translation.
import AppKit
import QuackKit
import SceneKit

let args = CommandLine.arguments
guard args.count > 3, let screen = NSImage(contentsOfFile: args[2])?.cgImage(forProposedRect: nil, context: nil, hints: nil) else { print("art <header|search> <screen.png> <result.png> [guide]"); exit(1) }
let search = args[1] == "search", w: CGFloat = 3840, h: CGFloat = search ? 2560 : 1646
/// Apple counts from the top.
let safe = search ? CGRect(x: 836, y: h - 765 - 1030, width: 2168, height: 1030) : CGRect(x: 1097, y: h - 493 - 661, width: 1646, height: 661)
let space = CGColorSpace(name: CGColorSpace.sRGB)!
let c = CGContext(data: nil, width: Int(w), height: Int(h), bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
c.interpolationQuality = .high
func rounded(_ r: CGRect, _ radius: CGFloat) -> CGPath { CGPath(roundedRect: r, cornerWidth: radius, cornerHeight: radius, transform: nil) }

/// The same green as the pictures below it, and a floor for the feet.
func ground(horizon: CGFloat) {
    func ramp(_ from: UInt32, _ to: UInt32) -> CGGradient { CGGradient(colorsSpace: space, colors: [CGColor.hex(from), .hex(to)] as CFArray, locations: [0, 1])! }
    c.drawLinearGradient(ramp(0x4AD592, 0x15995D), start: CGPoint(x: 0, y: h), end: CGPoint(x: 0, y: horizon), options: [.drawsAfterEndLocation])
    let glow = CGGradient(colorsSpace: space, colors: [CGColor.hex(0xD9FFE9, 0.55), .hex(0xD9FFE9, 0)] as CFArray, locations: [0, 1])!
    c.drawRadialGradient(glow, startCenter: CGPoint(x: w / 2, y: safe.midY), startRadius: 0, endCenter: CGPoint(x: w / 2, y: safe.midY), endRadius: w * 0.36, options: [])
    // The floor: dots every step, as in the app, smaller and closer towards the back.
    c.saveGState()
    c.clip(to: CGRect(x: 0, y: 0, width: w, height: horizon))
    c.drawLinearGradient(ramp(0x18A163, 0x006B3C), start: CGPoint(x: 0, y: horizon), end: .zero, options: [])
    for row in 1...26 {
        let deep = 1 / (1 + CGFloat(26 - row) * 0.22), y = horizon * (1 - deep), gap = 300 * deep, r = 10 * deep
        for n in -40...40 {
            let x = w / 2 + (CGFloat(n) + (row % 2 == 0 ? 0.5 : 0)) * gap
            c.setFillColor(CGColor.hex(0xE6FFF1, 0.34 * min(1, deep * 1.6))); c.fillEllipse(in: CGRect(x: x - r, y: y - r * 0.5, width: r * 2, height: r))
        }
    }
    c.restoreGState()
}

/// A phone, as far as anybody can see from the front: a rim, round corners and the camera's black spot.
func phone(_ box: CGRect) {
    let short = min(box.width, box.height), rim = short * 0.022, corner = short * 0.135, lies = box.width > box.height
    c.saveGState()
    c.setShadow(offset: CGSize(width: 0, height: -h * 0.02), blur: 120, color: CGColor(gray: 0, alpha: 0.5))
    c.addPath(rounded(box.insetBy(dx: -rim, dy: -rim), corner + rim)); c.setFillColor(CGColor.hex(0x0E1511)); c.fillPath()
    c.restoreGState()
    c.addPath(rounded(box.insetBy(dx: -rim * 0.82, dy: -rim * 0.82), corner + rim * 0.82)); c.setStrokeColor(CGColor.hex(0x55635B)); c.setLineWidth(rim * 0.22); c.strokePath()
    c.saveGState()
    c.addPath(rounded(box, corner)); c.clip(); c.draw(screen, in: box)
    c.restoreGState()
    let across = short * 0.2155, high = short * 0.0833, off = short * 0.0318
    let spot = lies ? CGRect(x: box.minX + off, y: box.midY - across / 2, width: high, height: across) : CGRect(x: box.midX - across / 2, y: box.maxY - off - high, width: across, height: high)
    c.addPath(rounded(spot, high / 2)); c.setFillColor(CGColor(gray: 0, alpha: 1)); c.fillPath()
}

/// One duck, `tall` from its feet to the top of its head, standing at `at`.
@MainActor func duck(_ meshes: DuckMeshes, _ color: Shell, at: CGPoint, tall: CGFloat, azimuth: Float, tilt: Float = 0.12, pose change: (inout [Float]) -> Void = { _ in }) {
    let stage = DuckStage(), figure = DuckFigure(meshes)
    var joints = meshes.model.rest; change(&joints)
    let pose = DuckPose(joints: joints)
    stage.bare(dark: false); figure.paint(color); figure.apply(pose); stage.room.addChildNode(figure.node)
    var view = DuckStage.View.front; view.azimuth = azimuth; view.tilt = tilt; view.zoom = 0.9
    let side = tall * 1.5
    stage.see(view, aspect: 1)
    let renderer = SCNRenderer(device: MTLCreateSystemDefaultDevice(), options: nil)
    renderer.scene = stage.scene; renderer.pointOfView = stage.camera
    let image = renderer.snapshot(atTime: 0, with: CGSize(width: side * 1.5, height: side * 1.5), antialiasingMode: .multisampling4X)
    guard let shot = image.cgImage(forProposedRect: nil, context: nil, hints: nil) else { print("no duck"); exit(1) }
    // Where the duck is in its picture, so that its feet stand exactly at `at`.
    let foot = stage.project(SIMD3(0.01, 0, 0), in: CGSize(width: 1, height: 1)), top = stage.project(SIMD3(0.01, 0, 0.27), in: CGSize(width: 1, height: 1))
    let scale = tall / (foot.y - top.y), box = CGRect(x: at.x - foot.x * scale, y: at.y - (1 - foot.y) * scale, width: scale, height: scale)
    c.draw(shot, in: box)
}

@MainActor func draw() async {
    guard let meshes = await DuckMeshes.load() else { print("duck.bin is missing beside the program"); exit(1) }
    let shape = CGFloat(screen.width) / CGFloat(screen.height)
    if search {
        ground(horizon: h * 0.34)
        let wide = safe.width * 1.02, box = CGRect(x: w / 2 - wide / 2, y: safe.midY - wide / shape / 2, width: wide, height: wide / shape)
        phone(box)
        duck(meshes, .sky, at: CGPoint(x: 560, y: 560), tall: 880, azimuth: -0.2)
        duck(meshes, .lavender, at: CGPoint(x: w - 540, y: 600), tall: 840, azimuth: -0.98)
        duck(meshes, .cream, at: CGPoint(x: w / 2 + 30, y: 200), tall: 880, azimuth: -0.5)
    } else {
        ground(horizon: h * 0.36)
        let wide = safe.width * 0.94, box = CGRect(x: w / 2 - wide / 2, y: safe.midY - wide / shape / 2, width: wide, height: wide / shape)
        phone(box)
        duck(meshes, .sky, at: CGPoint(x: 850, y: 310), tall: 720, azimuth: -0.2)
        duck(meshes, .lavender, at: CGPoint(x: w - 830, y: 320), tall: 700, azimuth: -0.98)
        duck(meshes, .cream, at: CGPoint(x: w / 2 + 20, y: 130), tall: 700, azimuth: -0.5)
    }
    if args.contains("guide") { c.setStrokeColor(CGColor(srgbRed: 1, green: 0, blue: 0.3, alpha: 1)); c.setLineWidth(8); c.stroke(safe) }
    try! NSBitmapImageRep(cgImage: c.makeImage()!).representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: args[3]))
    print(args[3], Int(w), Int(h)); exit(0)
}
Task { @MainActor in await draw() }
RunLoop.main.run()
