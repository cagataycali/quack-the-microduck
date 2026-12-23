import QuackKit
import SwiftUI

/// The map under a finger: drag, pinch, double tap and tap. Fills whatever it is given.
struct MapBoard: View {
    @Environment(Flock.self) private var flock
    @Environment(\.colorScheme) private var scheme
    @Environment(\.accessibilityReduceMotion) private var still
    var id: String
    @Bindable var state: MapState
    @State private var picture: MapPicture?
    @State private var pose: Pose?
    @State private var gaze: Double?
    /// Where the duck was before it got lost.
    @State private var last: Pose?
    @State private var drag = CGSize.zero
    @State private var pinch = 1.0

    var body: some View {
        let grid = flock.grids[id]
        if let duck = flock.duck(id) {
            let now = MapStatus.pose(duck, grid: grid), scene = scene(duck, grid, now)
            MapPlot(camera: state.camera, pose: now == nil ? nil : pose, gaze: now == nil ? nil : gaze, view: state.view, scene: scene)
                .contentShape(.rect)
                .gesture(dragging(grid))
                .simultaneousGesture(pinching)
                .onTapGesture(count: 2) { zoom(by: 2, around: $0) }
                .onTapGesture { pick($0, scene) }
                .accessibilityElement()
                .accessibilityLabel("Map of \(duck.name)’s home. Up is the map’s y direction.")
                .accessibilityChildren { spoken(duck, scene) }
                .accessibilityZoomAction { zoom(by: $0.direction == .zoomIn ? 2 : 0.5, around: state.view.centre) }
                .task(id: PictureKey(grid, dark: scheme == .dark)) {
                    guard let grid else { return }
                    picture = await MapPictures.shared.draw(grid, dark: scheme == .dark)
                }
                .onChange(of: now, initial: true) { _, new in move(to: new, duck) }
                .onChange(of: whole(duck, grid), initial: true) { _, area in if let area, state.framing == .whole { state.fit(area) } }
                .onChange(of: state.view) { _, _ in if let area = whole(duck, grid), state.framing == .whole { state.fit(area, animated: false) } }
                .onChange(of: state.framing) { _, framing in
                    if framing == .whole, let area = whole(duck, grid) { state.fit(area) }
                    if framing == .follow, let pose { follow(pose) }
                }
        }
    }

    private func scene(_ duck: Duck, _ grid: FloorGrid?, _ now: Pose?) -> MapScene {
        let map = duck.live.map
        let pin: MapSpot? = if case .spot(let s) = state.picked { s } else { nil }
        return MapScene(
            picture: picture, stops: (grid?.keyframes ?? []).map(\.spot), route: (map?.route ?? []).spots, places: map?.places ?? [],
            groups: SightingGroup.groups(map?.sightings ?? [], within: 24 / MapPlot.step(state.camera.scale)),
            pin: pin, ghost: now == nil ? last : nil, faded: map == nil || map?.trouble != nil)
    }

    // MARK: Moving

    private func move(to new: Pose?, _ duck: Duck) {
        guard let new else { return }
        let next = new.unwound(from: pose), head = duck.live.joints.flatMap { $0.count > 7 ? $0[7] : nil }
        // Readings come up to 15 times a second from here but only 4 from the robot; gliding between them hides the steps.
        withAnimation(pose == nil || still ? nil : .linear(duration: 0.2)) {
            pose = next; gaze = head
            if state.framing == .follow { state.camera = state.camera.centred(on: next.spot) }
        }
        last = new
        if case .duck = state.picked, state.framing == .follow { return }
    }
    private func follow(_ pose: Pose) {
        withAnimation(.smooth(duration: 0.5)) { state.camera = MapCamera(x: pose.x, y: pose.y, scale: max(state.camera.scale, 150)) }
    }
    private func dragging(_ grid: FloorGrid?) -> some Gesture {
        DragGesture(minimumDistance: 6)
            .onChanged { v in
                state.framing = .free
                state.camera = state.camera.moved(by: CGSize(width: v.translation.width - drag.width, height: v.translation.height - drag.height))
                drag = v.translation
            }
            .onEnded { v in
                let rest = CGSize(width: v.predictedEndTranslation.width - v.translation.width, height: v.predictedEndTranslation.height - v.translation.height)
                drag = .zero
                let glide = still ? state.camera : state.camera.moved(by: CGSize(width: rest.width * 0.6, height: rest.height * 0.6))
                withAnimation(.smooth(duration: 0.55)) { state.camera = glide.kept(over: reach(grid)) }
            }
    }
    private var pinching: some Gesture {
        MagnifyGesture(minimumScaleDelta: 0.01)
            .onChanged { v in
                let following = state.framing == .follow
                if !following { state.framing = .free }
                state.camera = state.camera.zoomed(by: v.magnification / pinch, around: following ? state.view.centre : v.startLocation, in: state.view)
                pinch = v.magnification
            }
            .onEnded { _ in pinch = 1 }
    }
    private func zoom(by factor: Double, around point: CGPoint) {
        if state.framing == .whole { state.framing = .free }
        withAnimation(.smooth(duration: 0.35)) {
            state.camera = state.camera.zoomed(by: factor, around: state.framing == .follow ? state.view.centre : point, in: state.view)
        }
    }
    /// The mapped floor and the named places. What the camera saw through a door may lie outside.
    private func whole(_ duck: Duck, _ grid: FloorGrid?) -> MapArea? {
        let places = (duck.live.map?.places ?? []).map(\.spot)
        // Without a map, what is remembered still has an order of its own.
        let known = grid == nil ? places + (duck.live.map?.sightings ?? []).map(\.spot) : places
        guard let start = grid?.area ?? known.first.map({ MapArea(around: $0, radius: 0.5) }) else { return nil }
        return known.reduce(start) { $0.including($1, margin: 0.2) }
    }
    /// How far the map may be dragged: over everything on it.
    private func reach(_ grid: FloorGrid?) -> MapArea {
        var area = grid?.area ?? MapArea(around: pose?.spot ?? MapSpot(0, 0), radius: 2)
        for thing in flock.duck(id)?.live.map?.sightings ?? [] { area = area.including(thing.spot) }
        if let pose { area = area.including(pose.spot) }
        return area
    }

    // MARK: Choosing

    private func pick(_ point: CGPoint, _ scene: MapScene) {
        let hit = MapHit.find(near: point, camera: state.camera, view: state.view, places: scene.places, groups: scene.groups, duck: scene.ghost == nil ? pose?.spot : nil)
        withAnimation(.snappy) {
            switch hit {
            case .place(let p): state.picked = .place(p)
            case .sighting(let g): state.picked = .sighting(g)
            case .duck: state.picked = .duck
            // A tap beside a chosen spot puts it away; the next one chooses again.
            case nil: state.picked = state.picked == nil && scene.picture != nil ? .spot(state.camera.spot(at: point, in: state.view)) : nil
            }
        }
    }
    @ViewBuilder private func spoken(_ duck: Duck, _ scene: MapScene) -> some View {
        VStack {
            if let pose, scene.ghost == nil {
                Button("\(duck.name) at \(MapLength.coordinates(pose.spot)) metres") { state.picked = .duck }
            }
            ForEach(scene.places) { place in Button("Place: \(place.name)\(away(place.spot))") { state.picked = .place(place) } }
            ForEach(scene.groups) { g in Button("Seen: \(g.title)\(away(g.newest.spot))") { state.picked = .sighting(g) } }
        }
    }
    private func away(_ spot: MapSpot) -> String { pose.map { ", \(MapLength.words($0.spot.distance(to: spot))) away" } ?? "" }
}
