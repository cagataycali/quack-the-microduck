import QuackKit
import SceneKit
import SwiftUI

/// The duck in 3D, moving as the real one does.
///
/// It draws only while something moves and somebody can see it. Turn it with a finger, pinch to come closer, double tap to
/// look from the front again.
struct TwinView: View {
    var duck: Duck
    /// Turn it with a finger.
    var interactive = true
    /// Points at the top that a toolbar covers: the duck stands below them.
    var headroom: CGFloat = 0
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var missing = false

    var body: some View {
        Surface(duck: duck, interactive: interactive, headroom: headroom, dark: scheme == .dark, still: still, missing: $missing)
            .overlay { if missing { ContentUnavailableView("No 3D view", systemImage: "cube.transparent", description: Text("The duck's model is missing from this copy of Quack.")) } }
            .background(Theme.stage)
            .accessibilityElement()
            .accessibilityLabel("\(duck.name) in 3D")
            .accessibilityValue(duck.live.online ? duck.performing.isEmpty ? duck.mood.text : duck.performing : "Offline. It shows how a duck stands, not where this one is.")
            .accessibilityAddTraits(.isImage)
    }

    private struct Surface: UIViewRepresentable {
        var duck: Duck
        var interactive: Bool
        var headroom: CGFloat
        var dark, still: Bool
        @Binding var missing: Bool
        func makeUIView(context: Context) -> TwinSurface {
            let view = TwinSurface(interactive: interactive)
            Task { if let meshes = await DuckMeshes.load() { view.open(meshes) } else { missing = true } }
            return view
        }
        func updateUIView(_ view: TwinSurface, context: Context) { view.isUserInteractionEnabled = interactive; view.headroom = headroom; view.show(duck, dark: dark, still: still) }
        static func dismantleUIView(_ view: TwinSurface, coordinator: ()) { view.close() }
    }
}

/// One duck on its stage.
final class TwinSurface: StageSurface {
    private var figure: DuckFigure?
    private var glide: DuckGlide?
    private var duck: Duck?
    /// The camera follows a duck that turns, slowly enough that the turn is seen.
    private var around: Float?
    /// The middle of the picture moves towards a ball or a laser's dot.
    private var aim = SIMD2<Float>.zero, goal = SIMD2<Float>.zero

    init(interactive: Bool) {
        super.init(stage: DuckStage(), start: .front, interactive: interactive)
        let front = UITapGestureRecognizer(target: self, action: #selector(front))
        front.numberOfTapsRequired = 2; front.delegate = self
        addGestureRecognizer(front)
    }
    required init?(coder: NSCoder) { fatalError("Made in code only") }

    func open(_ meshes: DuckMeshes) {
        let figure = DuckFigure(meshes)
        self.figure = figure
        stage.room.addChildNode(figure.node)
        if let duck { show(duck, dark: dark, still: still) }
        reveal()
    }
    func show(_ duck: Duck, dark: Bool, still: Bool) {
        let other = self.duck?.id != duck.id
        light(dark: dark)
        self.duck = duck; self.still = still
        guard let figure else { return }
        let pose = DuckPose(duck.live, rest: figure.model.rest)
        if glide == nil { glide = DuckGlide(pose) }
        glide!.aim(pose, at: CACurrentMediaTime(), jump: other)
        calm = glide!.isCalm
        if other { around = nil; dirty = true }
        if figure.paint(duck.about.color, away: !duck.live.online) { dirty = true }
        let toys = duck.toys
        goal = toys.ball ?? toys.dot ?? .zero
        if duck.live.simPose != nil, goal != .zero { goal -= pose.place }
        // The duck stays the main thing: a small picture shows only it, a large one leaves out a ball that is far away.
        let far = simd_length(goal), most: Float = bounds.width < 160 ? 0 : 0.8
        if far > most { goal *= most / far }
        if simd_distance(goal, aim) > 0.001 { dirty = true }
        if dirty || glide!.moving { wake() }
    }

    override func advance(to now: Double, by dt: Double) -> Bool {
        guard let figure, glide != nil, let duck else { return false }
        var changed = dirty
        dirty = false
        if glide!.step(to: now) { changed = true }
        let pose = glide!.now
        let behind = remainderf(pose.heading - (around ?? pose.heading), 2 * .pi)
        if around == nil { around = pose.heading } else if abs(behind) > 0.004, !still { around! += behind * Self.ease(dt, 1.1); changed = true }
        let way = goal - aim
        if simd_length(way) > 0.001 { aim += way * (still ? 1 : Self.ease(dt, 0.14)); changed = true }
        guard changed else { return false }
        figure.apply(pose)
        stage.ground(pose, dark: dark)
        stage.slide(to: pose.place)
        let toys = duck.toys, base = duck.live.simPose == nil ? .zero : pose.place
        stage.play(ball: toys.ball.map { $0 - base }, dot: toys.dot.map { $0 - base })
        stage.see(view, aspect: aspect, aim: aim, around: around ?? 0, headroom: covered)
        return true
    }
}

extension Duck {
    /// The ball and the laser's dot while their games run: in the room for a simulated duck, seen from itself for a real one.
    var toys: (ball: SIMD2<Float>?, dot: SIMD2<Float>?) {
        func at(_ v: [Double]?, _ i: Int) -> SIMD2<Float>? { v.flatMap { $0.count > i + 1 ? SIMD2(Float($0[i]), Float($0[i + 1])) : nil } }
        func target(_ game: String) -> SIMD2<Float>? { at(live.play[game]["target"].array?.compactMap(\.double), 0) }
        return (live.games.contains(.ball) ? live.simRoom == nil ? target("ball") : at(live.simRoom, 0) : nil,
                live.games.contains(.laser) ? live.simRoom == nil ? target("laser") : at(live.simRoom, 2) : nil)
    }
}
