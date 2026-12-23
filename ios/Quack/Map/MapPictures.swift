import QuackKit
import SwiftUI

/// Map pictures that are drawn already. A grid is drawn once, away from the main thread, and shared by every view of it.
@MainActor @Observable
final class MapPictures {
    static let shared = MapPictures()
    private var ready: [MapPicture.Key: MapPicture] = [:]
    @ObservationIgnored private var order: [MapPicture.Key] = []
    @ObservationIgnored private var drawing: Set<MapPicture.Key> = []

    func draw(_ grid: FloorGrid?, dark: Bool) async -> MapPicture? {
        guard let grid else { return nil }
        let key = MapPicture.Key(grid, dark: dark)
        if let done = ready[key] { return done }
        let look = UITraitCollection(userInterfaceStyle: dark ? .dark : .light)
        let floor = UIColor(MapColor.floor).resolvedColor(with: look).cgColor, wall = UIColor(MapColor.wall).resolvedColor(with: look).cgColor
        let picture = await Task.detached(priority: .userInitiated) { MapPicture.draw(grid, floor: floor, wall: wall) }.value
        if ready[key] == nil {
            ready[key] = picture; order.append(key)
            // Light and dark of the newest map, and the one before it while the change shows.
            while order.count > 4 { ready[order.removeFirst()] = nil }
        }
        return picture
    }
}

enum MapColor {
    static let floor = Theme.mint.mix(with: Theme.green, by: 0.1)
    static let wall = Theme.ink.mix(with: Theme.green, by: 0.22)
}

/// A symbol for what the detector calls a thing. Anything it learns later gets the plain mark.
enum SightingIcon {
    private static let known = [
        "person": "figure.stand", "cat": "cat.fill", "dog": "dog.fill", "bird": "bird.fill", "chair": "chair.fill", "couch": "sofa.fill",
        "bed": "bed.double.fill", "dining table": "table.furniture.fill", "toilet": "toilet.fill", "tv": "tv.fill", "laptop": "laptopcomputer",
        "keyboard": "keyboard.fill", "mouse": "computermouse.fill", "cell phone": "iphone", "remote": "av.remote.fill", "book": "book.fill",
        "clock": "clock.fill", "potted plant": "leaf.fill", "vase": "camera.macro", "cup": "cup.and.saucer.fill", "wine glass": "wineglass.fill",
        "bottle": "waterbottle.fill", "fork": "fork.knife", "knife": "fork.knife", "spoon": "fork.knife", "oven": "oven.fill",
        "microwave": "microwave.fill", "refrigerator": "refrigerator.fill", "sink": "sink.fill", "backpack": "backpack.fill",
        "handbag": "handbag.fill", "suitcase": "suitcase.fill", "umbrella": "umbrella.fill", "sports ball": "soccerball", "skateboard": "skateboard.fill",
        "surfboard": "surfboard.fill", "bicycle": "bicycle", "car": "car.fill", "bus": "bus.fill", "truck": "truck.box.fill", "teddy bear": "teddybear.fill",
        "scissors": "scissors", "cake": "birthday.cake.fill", "carrot": "carrot.fill", "horse": "pawprint.fill", "sheep": "pawprint.fill",
        "cow": "pawprint.fill", "bear": "pawprint.fill",
    ]
    static func symbol(_ label: String) -> String { known[label.lowercased()] ?? "eye.fill" }
}
/// SwiftUI has a Grid of its own.
typealias FloorGrid = QuackKit.Grid
