import QuackKit
import SceneKit
import SwiftUI

/// A 3D picture that moves only when it has to: its display link sleeps when nothing changes or nobody can see it.
/// It turns with a finger and comes closer with a pinch.
@MainActor
class StageSurface: UIView, UIGestureRecognizerDelegate {
    let picture = SCNView(frame: .zero, options: [SCNView.Option.preferredRenderingAPI.rawValue: SCNRenderingAPI.metal.rawValue])
    let stage: DuckStage
    let start: DuckStage.View
    private(set) var view: DuckStage.View
    var dark = false, still = false
    /// Something has to be drawn again.
    var dirty = true
    private var wanted: DuckStage.View?
    private var spin: Float = 0
    private var link: CADisplayLink?
    private var last = 0.0
    private var touched = false { didSet { if touched != oldValue { pace() } } }
    /// What it shows moves so slowly that fewer pictures are enough.
    var calm = false
    private var slow = false { didSet { if slow != oldValue { pace() } } }
    #if DEBUG
    private let meter = StageMeter()
    #endif

    init(stage: DuckStage, start: DuckStage.View, interactive: Bool) {
        self.stage = stage; self.start = start; view = start
        super.init(frame: .zero)
        picture.scene = stage.scene
        picture.pointOfView = stage.camera
        picture.antialiasingMode = .multisampling4X
        picture.rendersContinuously = false
        picture.isUserInteractionEnabled = false
        picture.alpha = 0
        addSubview(picture)
        isUserInteractionEnabled = interactive
        do {
            let turn = UIPanGestureRecognizer(target: self, action: #selector(turn(_:))), pinch = UIPinchGestureRecognizer(target: self, action: #selector(pinch(_:)))
            turn.maximumNumberOfTouches = 1
            for g in [turn, pinch] { g.delegate = self; addGestureRecognizer(g) }
        }
        #if DEBUG
        meter.watch(self)
        #endif
    }
    required init?(coder: NSCoder) { fatalError("Made in code only") }

    /// Moves everything on by `dt` seconds and places it when something changed, or when `dirty`. False when nothing did.
    func advance(to now: Double, by dt: Double) -> Bool { false }

    func light(dark: Bool) { if self.dark != dark || picture.alpha == 0 { self.dark = dark; stage.look(dark: dark); dirty = true } }
    func reveal() { UIView.animate(withDuration: 0.35) { self.picture.alpha = 1 } }
    /// How much of the way to go in `dt` seconds for a movement that takes about `seconds`.
    static func ease(_ dt: Double, _ seconds: Float) -> Float { 1 - expf(-Float(dt) / seconds) }
    /// Points at the top that something covers. It is reached softly, because a small picture may just be growing large.
    var headroom: CGFloat = 0 { didSet { if headroom != oldValue { dirty = true; wake() } } }
    private var roof: CGFloat?
    var covered: Float { Float(min(0.5, (roof ?? headroom) / max(1, bounds.height))) }
    var aspect: Float { Float(bounds.width / max(1, bounds.height)) }

    // MARK: Drawing

    func wake() {
        guard isSeen else { return }
        if link == nil {
            link = CADisplayLink(target: Beat { [weak self] in self?.beat() }, selector: #selector(Beat.tick))
            link?.add(to: .main, forMode: .common)
            pace()
        }
        if link?.isPaused == true { link?.isPaused = false }
    }
    func close() { link?.invalidate(); link = nil }
    private var isSeen: Bool {
        guard let window, !isHidden, bounds.width > 1, bounds.height > 1 else { return false }
        return convert(bounds, to: window).intersects(window.bounds)
    }
    private func pace() {
        let info = ProcessInfo.processInfo
        let tired = info.isLowPowerModeEnabled || info.thermalState == .serious || info.thermalState == .critical
        let top: Float = tired ? 30 : touched ? 120 : slow ? 30 : 60
        link?.preferredFrameRateRange = CAFrameRateRange(minimum: min(30, top), maximum: top, preferred: top)
        picture.preferredFramesPerSecond = Int(top)
    }
    private func beat() {
        let now = CACurrentMediaTime(), dt = min(0.1, max(0.001, now - last))
        last = now
        guard isSeen else { link?.isPaused = true; return }
        if orbit(dt) { dirty = true }
        SCNTransaction.begin()
        SCNTransaction.disableActions = true
        let moved = advance(to: now, by: dt)
        SCNTransaction.commit()
        slow = !touched && wanted == nil && abs(spin) <= 2 && (calm || bounds.width < 160)
        if !moved { link?.isPaused = true }
    }
    private func orbit(_ dt: Double) -> Bool {
        var moved = touched
        let gap = headroom - (roof ?? headroom)
        if abs(gap) > 0.5, !still { roof = (roof ?? headroom) + gap * CGFloat(Self.ease(dt, 0.12)); moved = true } else { roof = headroom }
        if let to = wanted {
            view = still ? to : view.mixed(to, Self.ease(dt, 0.12))
            if abs(view.azimuth - to.azimuth) + abs(view.tilt - to.tilt) + abs(view.zoom - to.zoom) < 0.002 { view = to; wanted = nil }
            moved = true
        }
        if abs(spin) > 2 {
            view.turn(spin * Float(dt), 0); spin *= expf(-Float(dt) / 0.32)
            moved = true
        }
        return moved
    }
    override func layoutSubviews() {
        super.layoutSubviews()
        picture.frame = bounds
        dirty = true; wake()
    }
    override func didMoveToWindow() {
        super.didMoveToWindow()
        dirty = true
        if window == nil { link?.isPaused = true } else { pace(); wake() }
    }
    /// A display link holds its target; this keeps it from holding the view.
    private final class Beat: NSObject {
        let run: () -> Void
        init(_ run: @escaping () -> Void) { self.run = run }
        @objc func tick() { run() }
    }

    // MARK: Fingers

    @objc func front() { spin = 0; wanted = start; wake() }
    @objc private func turn(_ g: UIPanGestureRecognizer) {
        switch g.state {
        case .began: touched = true; wanted = nil; spin = 0; wake()
        case .changed:
            let by = g.translation(in: self)
            g.setTranslation(.zero, in: self)
            view.turn(Float(by.x), Float(by.y))
        default:
            touched = false; dirty = true
            spin = still ? 0 : max(-1600, min(1600, Float(g.velocity(in: self).x)))
            wake()
        }
    }
    @objc private func pinch(_ g: UIPinchGestureRecognizer) {
        touched = g.state == .began || g.state == .changed
        wanted = nil; dirty = true
        view.scale(Float(g.scale)); g.scale = 1
        wake()
    }
    /// Inside a page that scrolls, a finger that goes up or down scrolls it.
    override func gestureRecognizerShouldBegin(_ g: UIGestureRecognizer) -> Bool {
        guard let pan = g as? UIPanGestureRecognizer, isInScroll else { return true }
        let v = pan.velocity(in: self)
        return abs(v.x) > abs(v.y)
    }
    func gestureRecognizer(_ g: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith other: UIGestureRecognizer) -> Bool {
        other.view === self && !(g is UITapGestureRecognizer) && !(other is UITapGestureRecognizer)
    }
    private var isInScroll: Bool {
        var up = superview
        while let one = up { if let scroll = one as? UIScrollView, scroll.isScrollEnabled { return true }; up = one.superview }
        return false
    }
}
