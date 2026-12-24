import SwiftUI
import QuackKit
import UIKit

/// Follows one finger on a round pad and tells where it is, in shares of the radius from the middle: right and up are positive.
/// Says nil the moment the finger is gone for any reason: lifted, taken by the system, the pad switched off or removed.
/// SwiftUI's own gestures do not promise that, and a duck must never walk on without a finger.
struct DrivePad: UIViewRepresentable {
    var enabled: Bool
    var moved: (CGPoint?) -> Void
    func makeUIView(context: Context) -> Pad { Pad() }
    func updateUIView(_ pad: Pad, context: Context) {
        pad.moved = moved
        pad.isUserInteractionEnabled = enabled
        // Not inside the update itself: letting go changes what is being drawn.
        if !enabled, pad.held { Task { pad.lose() } }
    }
    static func dismantleUIView(_ pad: Pad, coordinator: ()) { pad.lose() }

    final class Pad: UIView {
        var moved: (CGPoint?) -> Void = { _ in }
        private weak var finger: UITouch?
        private(set) var held = false
        private var watch: CADisplayLink?

        override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
            guard !held, let touch = touches.first else { return }
            finger = touch; held = true
            watch = CADisplayLink(target: self, selector: #selector(check))
            watch?.preferredFrameRateRange = .init(minimum: 10, maximum: 30, preferred: 20)
            watch?.add(to: .main, forMode: .common)
            tell(touch)
        }
        override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) { if let finger, touches.contains(finger) { tell(finger) } }
        override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) { if let finger, touches.contains(finger) { lose() } }
        override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) { lose() }
        override func willMove(toWindow window: UIWindow?) { super.willMove(toWindow: window); if window == nil { lose() } }

        /// The last line of defence: a finger the system forgot to report is not a finger.
        @objc private func check() {
            guard let finger, finger.phase != .ended, finger.phase != .cancelled, window != nil, UIApplication.shared.applicationState == .active else { return lose() }
        }
        private func tell(_ touch: UITouch) {
            let at = touch.location(in: self), radius = max(1, min(bounds.width, bounds.height) / 2)
            moved(CGPoint(x: (at.x - bounds.midX) / radius, y: (bounds.midY - at.y) / radius))
        }
        func lose() {
            watch?.invalidate(); watch = nil
            guard held else { return }
            held = false; finger = nil
            moved(nil)
        }
    }
}

/// A thumb stick made of glass. The small dot shows what the duck really does.
struct DriveStickView: View {
    enum Kind: Hashable {
        case walk, turn, look
        var name: LocalizedStringKey { switch self { case .walk: "Walk"; case .turn: "Turn"; case .look: "Look" } }
        var symbol: String { switch self { case .walk: "arrow.up.and.down.and.arrow.left.and.right"; case .turn: "arrow.left.and.right"; case .look: "eye.fill" } }
        /// Up, right, down, left.
        var marks: [String?] {
            switch self {
            case .walk, .look: ["chevron.up", "chevron.right", "chevron.down", "chevron.left"]
            case .turn: [nil, "arrow.clockwise", nil, "arrow.counterclockwise"]
            }
        }
        /// Steps for people who cannot hold and drag, in the dashboard's words. They end by themselves.
        var steps: [String] {
            let walk = DriveCombo.basics[0].steps
            return switch self { case .walk: Array(walk.prefix(4)); case .turn: Array(walk.suffix(2)); case .look: DriveCombo.basics[1].steps }
        }
    }
    var kind: Kind
    var size: CGFloat
    var enabled: Bool
    /// The drive ended while the finger still holds, by Stop or by itself. The stick then lies in its middle and is not green.
    var ended = false
    /// What the duck does now, −1…1 to the right and up.
    var real: (Duck) -> CGPoint?
    var moved: (CGPoint?) -> Void
    var step: (String) -> Void
    @State private var thumb: CGPoint?
    @State private var feel = DriveFeel()
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(Flock.self) private var flock

    var body: some View {
        let knob = size * 0.4, reach = (size - knob) / 2 - 3
        let at = ended ? .zero : place(thumb), held = thumb != nil && !ended
        ZStack {
            Circle().fill(.clear).glassEffect(.regular, in: .circle)
            ForEach(0..<4, id: \.self) { i in
                if let mark = kind.marks[i] {
                    let way = [CGPoint(x: 0, y: 1), CGPoint(x: 1, y: 0), CGPoint(x: 0, y: -1), CGPoint(x: -1, y: 0)][i]
                    let toward = max(0, at.x * way.x + at.y * way.y)
                    Image(systemName: mark).font(.system(size: size * 0.095, weight: .bold))
                        .foregroundStyle(toward > 0.3 ? AnyShapeStyle(Theme.green) : AnyShapeStyle(.secondary))
                        .offset(x: way.x * size * 0.4, y: -way.y * size * 0.4)
                        .opacity(toward > 0.85 ? 0 : 1)
                }
            }
            Circle().fill(held ? AnyShapeStyle(Theme.green) : AnyShapeStyle(.background.opacity(0.9)))
                .shadow(color: .black.opacity(0.22), radius: 6, y: 3)
                .overlay { Image(systemName: kind.symbol).font(.system(size: knob * 0.34, weight: .semibold)).foregroundStyle(held ? AnyShapeStyle(Theme.onGreen) : AnyShapeStyle(.primary)) }
                .frame(width: knob, height: knob)
                .offset(x: at.x * reach, y: -at.y * reach)
                .animation(held || still ? nil : .snappy(duration: 0.28, extraBounce: 0.15), value: held)
            Moving(id: flock.calm.focus?.id) { duck in
                if let real = real(duck), hypot(real.x, real.y) > 0.04 {
                    Circle().fill(Theme.amber).stroke(.white, lineWidth: 2).frame(width: 14, height: 14)
                        .offset(x: real.x * reach, y: -real.y * reach)
                        .animation(.linear(duration: 0.1), value: real)
                        .transition(.opacity)
                }
            }
        }
        .frame(width: size, height: size)
        .overlay {
            DrivePad(enabled: enabled) { point in
                thumb = point
                feel.moved(point.map { kind == .turn ? abs($0.x) : hypot($0.x, $0.y) })
                moved(point)
            }
        }
        .opacity(enabled ? 1 : 0.45)
        .accessibilityElement()
        .accessibilityLabel(kind.name)
        .accessibilityHint("Hold and drag, or choose a short step from the actions.")
        .accessibilityActions { if enabled { ForEach(kind.steps, id: \.self) { name in Button(name.titled) { step(name) } } } }
    }
    /// The knob stays on the pad, and a turning stick on its line.
    private func place(_ p: CGPoint?) -> CGPoint {
        guard let p else { return .zero }
        let x = p.x, y = kind == .turn ? 0 : p.y, much = max(1, hypot(x, y))
        return CGPoint(x: x / much, y: y / much)
    }
}

/// What a stick feels like: a soft start, a firm edge, a light let go.
@MainActor final class DriveFeel {
    private enum Zone { case off, rest, on, full }
    private var zone = Zone.off
    private let soft = UIImpactFeedbackGenerator(style: .soft), firm = UIImpactFeedbackGenerator(style: .rigid)
    func moved(_ reach: Double?) {
        let next: Zone = if let reach { reach > (zone == .full ? 0.9 : 0.98) ? .full : reach > 0.15 ? .on : .rest } else { .off }
        guard next != zone else { return }
        defer { zone = next }
        guard AppPreferences.haptics else { return }
        switch (zone, next) {
        case (_, .full): firm.impactOccurred(intensity: 0.7)
        case (.off, .on), (.rest, .on): soft.impactOccurred(intensity: 0.8)
        case (.on, .off), (.full, .off): soft.impactOccurred(intensity: 0.5)
        case (.off, .rest): soft.prepare(); firm.prepare()
        default: break
        }
    }
}
