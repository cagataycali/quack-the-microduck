import QuackKit
import SwiftUI

/// The floor map with the duck on it, small enough for a corner. Watches the map while it is shown.
struct MapCanvas: View {
    @Environment(Flock.self) private var flock
    @Environment(\.colorScheme) private var scheme
    var duck: Duck
    @State private var id = "small map " + UUID().uuidString
    @State private var picture: MapPicture?
    @State private var pose: Pose?

    var body: some View {
        let grid = flock.grids[duck.id], now = MapStatus.pose(duck, grid: grid), status = MapStatus(duck, grid: grid)
        GeometryReader { box in
            let view = MapViewport(size: box.size)
            ZStack {
                Theme.stage
                if picture != nil || pose != nil {
                    MapPlot(camera: camera(grid, in: view), pose: now == nil ? nil : pose, view: view, scene: scene(grid, faded: now == nil))
                }
                if flock.focusID != duck.id {
                    note("Shown when \(duck.name) is chosen alone", "map")
                } else if picture == nil {
                    note(status.kind == .known ? "Drawing the map" : status.title, "map")
                } else if now == nil {
                    Text(status.title).font(.caption2.weight(.semibold)).foregroundStyle(Theme.amberText)
                        .padding(.horizontal, 7).padding(.vertical, 3).background(Theme.cream, in: .capsule)
                        .frame(maxHeight: .infinity, alignment: .bottom).padding(6)
                }
            }
        }
        .clipped()
        .task(id: PictureKey(grid, dark: scheme == .dark)) { if let grid { picture = await MapPictures.shared.draw(grid, dark: scheme == .dark) } }
        .onChange(of: now, initial: true) { _, new in
            guard let new else { return }
            withAnimation(pose == nil ? nil : .linear(duration: 0.18)) { pose = new.unwound(from: pose) }
        }
        .onAppear { flock.watch(id, .map) }
        .onDisappear { flock.watch(id, nil) }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Map of \(duck.name)")
        .accessibilityValue(status.title)
    }
    private func scene(_ grid: FloorGrid?, faded: Bool) -> MapScene {
        MapScene(picture: picture, route: (duck.live.map?.route ?? []).spots, places: duck.live.map?.places ?? [], faded: faded, small: true)
    }
    /// All of a small map; of a large one the part around the duck.
    private func camera(_ grid: FloorGrid?, in view: MapViewport) -> MapCamera {
        let whole = MapCamera.fitting(grid?.area ?? MapArea(around: pose?.spot ?? MapSpot(0, 0), radius: 1), in: view)
        let least = min(view.size.width, view.size.height) / 3.6
        guard whole.scale < least, let pose else { return whole }
        return MapCamera(x: pose.x, y: pose.y, scale: least)
    }
    private func note(_ text: String, _ symbol: String) -> some View {
        VStack(spacing: 5) {
            Image(systemName: symbol).font(.body)
            Text(text).font(.caption2).multilineTextAlignment(.center).minimumScaleFactor(0.8)
        }
        .foregroundStyle(Theme.sub).padding(8)
    }
}

/// Changes when the map has to be drawn again, not when the same map arrives once more.
struct PictureKey: Equatable {
    var key: MapPicture.Key?
    init(_ grid: FloorGrid?, dark: Bool) { key = grid.map { MapPicture.Key($0, dark: dark) } }
}
extension Pose {
    /// The same heading, counted on from the one before, so that a turn past the back does not spin the long way round.
    func unwound(from old: Pose?) -> Pose {
        guard let old else { return self }
        return Pose(x: x, y: y, yaw: old.yaw + remainder(yaw - old.yaw, 2 * .pi))
    }
}
extension [[Double]] {
    var spots: [MapSpot] { filter { $0.count == 2 }.map { MapSpot($0[0], $0[1]) } }
}
