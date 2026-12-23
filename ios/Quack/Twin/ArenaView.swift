import QuackKit
import SceneKit
import SwiftUI

/// All ducks on one floor, each moving as it does. A tap on a duck calls `open` with its id.
struct ArenaView: View {
    var ducks: [Duck]
    /// The ducks a command goes to.
    var meant: Set<String>
    var headroom: CGFloat = 0
    var open: (String) -> Void
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var still
    var body: some View {
        Surface(ducks: ducks, meant: meant, headroom: headroom, open: open, dark: scheme == .dark, still: still).background(Theme.stage)
    }
    private struct Surface: UIViewRepresentable {
        var ducks: [Duck]
        var meant: Set<String>
        var headroom: CGFloat
        var open: (String) -> Void
        var dark, still: Bool
        func makeUIView(context: Context) -> ArenaSurface {
            let view = ArenaSurface()
            Task { if let meshes = await DuckMeshes.load() { view.open(meshes) } }
            return view
        }
        func updateUIView(_ view: ArenaSurface, context: Context) { view.headroom = headroom; view.show(ducks, meant: meant, dark: dark, still: still, open: open) }
        static func dismantleUIView(_ view: ArenaSurface, coordinator: ()) { view.close() }
    }
}

final class ArenaSurface: StageSurface {
    @MainActor private final class Bird {
        let figure: DuckFigure
        var glide: DuckGlide
        let ring = SCNNode()
        let tag = UIButton(configuration: .filled())
        var spot = SIMD2<Float>.zero
        var words = ""
        init(_ figure: DuckFigure, _ pose: DuckPose) { self.figure = figure; glide = DuckGlide(pose) }
    }
    private var meshes: DuckMeshes?
    private var birds: [String: Bird] = [:]
    private var ducks: [Duck] = [], meant: Set<String> = []
    private var chosen: (String) -> Void = { _ in }
    private var middle = SIMD2<Float>.zero, radius: Float = 0.3, framed = false

    init() {
        super.init(stage: DuckStage(reach: 0.6), start: DuckStage.View(azimuth: -0.5, tilt: 0.5), interactive: true)
        stage.open()
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(tap(_:))))
    }
    required init?(coder: NSCoder) { fatalError("Made in code only") }

    func open(_ meshes: DuckMeshes) {
        self.meshes = meshes
        show(ducks, meant: meant, dark: dark, still: still, open: chosen)
        reveal()
    }
    func show(_ ducks: [Duck], meant: Set<String>, dark: Bool, still: Bool, open: @escaping (String) -> Void) {
        light(dark: dark)
        self.ducks = ducks; self.meant = meant; self.still = still; chosen = open
        guard let meshes else { return }
        let now = CACurrentMediaTime(), ids = Set(ducks.map(\.id))
        for (id, bird) in birds where !ids.contains(id) {
            bird.figure.node.removeFromParentNode(); bird.ring.removeFromParentNode(); bird.tag.removeFromSuperview()
            birds[id] = nil; dirty = true
        }
        for duck in ducks {
            let pose = DuckPose(duck.live, rest: meshes.model.rest)
            let bird = birds[duck.id] ?? add(duck, pose, simple: ducks.count > 2)
            bird.glide.aim(pose, at: now)
            if bird.figure.paint(duck.about.color, away: !duck.live.online) { dirty = true }
            name(bird, duck, meant.contains(duck.id))
            if bird.glide.moving { wake() }
        }
        calm = birds.values.allSatisfy(\.glide.isCalm)
        if dirty { wake() }
    }
    private func add(_ duck: Duck, _ pose: DuckPose, simple: Bool) -> Bird {
        let bird = Bird(DuckFigure(meshes!, simple: simple), pose)
        stage.room.addChildNode(bird.figure.node)
        let tube = SCNTube(innerRadius: 0.098, outerRadius: 0.104, height: 0.0006)
        tube.firstMaterial?.lightingModel = .constant
        bird.ring.geometry = tube; bird.ring.castsShadow = false
        bird.ring.simdOrientation = simd_quatf(angle: .pi / 2, axis: [1, 0, 0])
        stage.room.addChildNode(bird.ring)
        let id = duck.id
        bird.tag.addAction(UIAction { [weak self] _ in self?.chosen(id) }, for: .primaryActionTriggered)
        addSubview(bird.tag)
        birds[id] = bird; dirty = true
        return bird
    }
    /// The name over a duck. Set only when it changes, because laying a button out costs more than moving it.
    private func name(_ bird: Bird, _ duck: Duck, _ meant: Bool) {
        let mood = duck.mood, words = [duck.name, mood.text, "\(mood.warn)", "\(meant)", "\(dark)", traitCollection.preferredContentSizeCategory.rawValue].joined(separator: "|")
        guard words != bird.words else { return }
        bird.words = words; dirty = true
        let ink = mood.warn ? duck.live.online ? UIColor(Theme.amber) : UIColor(Theme.sub) : UIColor(Theme.green)
        bird.ring.geometry?.firstMaterial?.diffuse.contents = ink.resolvedColor(with: traitCollection)
        bird.ring.opacity = meant ? 0.75 : 0
        var look = UIButton.Configuration.filled()
        look.cornerStyle = .capsule
        look.baseBackgroundColor = UIColor(Theme.paper).withAlphaComponent(0.92)
        look.contentInsets = NSDirectionalEdgeInsets(top: 5, leading: 10, bottom: 5, trailing: 11)
        var text = AttributedString(duck.name)
        text.font = UIFontMetrics(forTextStyle: .footnote).scaledFont(for: .systemFont(ofSize: 13, weight: .semibold), maximumPointSize: 22)
        text.foregroundColor = UIColor(meant ? Theme.ink : Theme.sub)
        look.attributedTitle = text
        look.image = UIImage(systemName: "circle.fill", withConfiguration: UIImage.SymbolConfiguration(pointSize: 7))?.withTintColor(ink, renderingMode: .alwaysOriginal)
        look.imagePadding = 6
        bird.tag.configuration = look
        bird.tag.accessibilityLabel = "\(duck.name), \(mood.text)"
        bird.tag.accessibilityHint = "Opens this duck"
        bird.tag.sizeToFit()
    }

    override func advance(to now: Double, by dt: Double) -> Bool {
        guard !birds.isEmpty else { return false }
        var changed = dirty
        dirty = false
        for duck in ducks { if birds[duck.id]?.glide.step(to: now) == true { changed = true } }
        let all = ducks.compactMap { birds[$0.id] }, homes = DuckRoom.spots(all.count)
        let spots = DuckRoom.parted(zip(all, homes).map { $0.glide.now.place + $1 })
        let round = DuckRoom.circle(spots), k = framed && !still ? Self.ease(dt, 0.5) : 1
        framed = true
        if simd_distance(round.middle, middle) + abs(round.radius - radius) > 0.002 {
            middle += (round.middle - middle) * k; radius += (round.radius - radius) * k
            changed = true
        }
        guard changed else { return false }
        for (bird, spot) in zip(all, spots) {
            bird.spot = spot
            bird.figure.apply(bird.glide.now)
            bird.figure.node.simdPosition += SIMD3(spot, 0)
            bird.ring.simdPosition = SIMD3(spot, 0.001)
        }
        stage.see(group: middle, radius: radius, view, aspect: aspect, headroom: covered)
        for (i, bird) in all.enumerated() {
            let at = stage.project(SIMD3(bird.spot, 0.31), in: bounds.size)
            bird.tag.center = CGPoint(x: at.x.rounded(), y: at.y.rounded())
            // The nearest duck's name lies on top.
            bird.tag.layer.zPosition = 1000 - CGFloat(simd_distance(stage.camera.simdPosition, SIMD3(bird.spot, 0))) * 100 - CGFloat(i) * 0.001
        }
        return true
    }
    @objc private func tap(_ g: UITapGestureRecognizer) {
        let at = g.location(in: self)
        let near = birds.map { id, bird in
            let p = stage.project(SIMD3(bird.spot, 0.14), in: bounds.size)
            return (id, hypot(p.x - at.x, p.y - at.y))
        }.min { $0.1 < $1.1 }
        if let near, near.1 < 80 { chosen(near.0) }
    }
}
