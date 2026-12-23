#if DEBUG
import SceneKit
import UIKit

/// Counts what a 3D view really draws. Shown over it with the launch argument `-fps YES`.
@MainActor
final class StageMeter: NSObject, SCNSceneRendererDelegate {
    private let label = UILabel()
    private nonisolated(unsafe) var frames = 0
    private var beat: Timer?

    func watch(_ view: StageSurface) {
        guard UserDefaults.standard.bool(forKey: "fps") else { return }
        view.picture.delegate = self
        label.font = .monospacedDigitSystemFont(ofSize: 11, weight: .bold)
        label.textColor = .systemPink
        label.frame = CGRect(x: 12, y: 120, width: 200, height: 16)
        view.addSubview(label)
        beat = Timer.scheduledTimer(withTimeInterval: 2, repeats: true) { [weak self] _ in
            MainActor.assumeIsolated {
                guard let self else { return }
                let bodies = Self.bodies.sorted { $0.key < $1.key }.map { "\($0.key) \($0.value / 2)" }.joined(separator: " ")
                self.label.text = "\(self.frames / 2) fps"
                NSLog("%@", "QUACK-FPS \(self.frames / 2) bodies/s \(bodies)")
                self.frames = 0; Self.bodies = [:]
            }
        }
    }
    nonisolated func renderer(_ renderer: any SCNSceneRenderer, didRenderScene scene: SCNScene, atTime time: TimeInterval) { frames += 1 }

    /// How often SwiftUI worked out a part of the screen again: `let _ = StageMeter.count("now")` in its body.
    private static var bodies: [String: Int] = [:]
    static func count(_ name: String) { bodies[name, default: 0] += 1 }
}
#endif
