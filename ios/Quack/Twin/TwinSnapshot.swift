import QuackKit
import SceneKit
import UIKit

/// A still picture of a duck with a clear background, for widgets, the Lock Screen and the watch, which cannot draw it live.
@MainActor
enum TwinSnapshot {
    /// `size` is in points. Without a pose the duck simply stands. Nil when the model or the GPU is missing.
    static func image(_ color: Shell, pose: DuckPose? = nil, away: Bool = false, dark: Bool = false, size: CGSize, scale: CGFloat = 3, view: DuckStage.View? = nil) async -> UIImage? {
        guard let meshes = await DuckMeshes.load(), let gpu = MTLCreateSystemDefaultDevice() else { return nil }
        let stage = DuckStage(), figure = DuckFigure(meshes, simple: size.width * scale < 300), pose = pose ?? DuckPose(joints: meshes.model.rest)
        stage.bare(dark: dark)
        figure.paint(color, away: away); figure.apply(pose)
        stage.room.addChildNode(figure.node)
        // The duck fills the picture: a widget has no room to waste.
        var view = view ?? .front
        view.azimuth += pose.heading; view.zoom *= 1.04
        stage.see(view, aspect: Float(size.width / size.height))
        let renderer = SCNRenderer(device: gpu, options: nil)
        renderer.scene = stage.scene; renderer.pointOfView = stage.camera
        let pixels = CGSize(width: size.width * scale, height: size.height * scale)
        guard let shot = renderer.snapshot(atTime: 0, with: pixels, antialiasingMode: .multisampling4X).cgImage else { return nil }
        return UIImage(cgImage: shot, scale: scale, orientation: .up)
    }

    /// Draws each duck once per look and leaves it where widgets find it (`Still.url`).
    static func keep(_ ducks: [Duck]) async {
        for duck in ducks {
            let still = Still(duck: duck.id, color: duck.about.color, away: !duck.live.online)
            guard let url = still.url, !FileManager.default.fileExists(atPath: url.path), let picture = await image(still.color, away: still.away, size: CGSize(width: 150, height: 170)),
                  let data = picture.pngData() else { continue }
            Still.forget(duck.id)
            try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
            try? data.write(to: url, options: .atomic)
        }
    }
}
