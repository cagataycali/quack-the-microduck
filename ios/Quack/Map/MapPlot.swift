import QuackKit
import SwiftUI

/// What is drawn on the map besides the camera and the duck. Changes rarely compared with those.
struct MapScene: Equatable {
    var picture: MapPicture?
    var stops: [MapSpot] = []
    var route: [MapSpot] = []
    var places: [Place] = []
    var groups: [SightingGroup] = []
    /// Marks the chosen spot.
    var pin: MapSpot?
    /// Where a lost duck was last.
    var ghost: Pose?
    var faded = false
    /// The small version leaves out names, stops and lines.
    var small = false

    static func == (a: MapScene, b: MapScene) -> Bool {
        a.picture?.image === b.picture?.image && a.stops == b.stops && a.route == b.route && a.places == b.places && a.groups == b.groups
            && a.pin == b.pin && a.ghost == b.ghost && a.faded == b.faded && a.small == b.small
    }
}

/// Draws the map. The camera and the duck animate; everything else is where it is.
struct MapPlot: View, @MainActor Animatable {
    var camera: MapCamera
    var pose: Pose?
    /// Which way the head looks, from the body's heading.
    var gaze: Double?
    var view: MapViewport
    var scene: MapScene
    @State private var names = NamePlaces()

    typealias Pair = AnimatablePair
    var animatableData: Pair<Pair<Double, Pair<Double, Double>>, Pair<Pair<Double, Double>, Pair<Double, Double>>> {
        get {
            // The logarithm makes a zoom feel even from start to end.
            Pair(Pair(camera.x, Pair(camera.y, log(camera.scale))), Pair(Pair(pose?.x ?? 0, pose?.y ?? 0), Pair(pose?.yaw ?? 0, gaze ?? 0)))
        }
        set {
            camera = MapCamera(x: newValue.first.first, y: newValue.first.second.first, scale: exp(newValue.first.second.second))
            if pose != nil { pose = Pose(x: newValue.second.first.first, y: newValue.second.first.second, yaw: newValue.second.second.first) }
            if gaze != nil { gaze = newValue.second.second.second }
        }
    }

    var body: some View {
        Canvas(rendersAsynchronously: false) { c, _ in
            func at(_ s: MapSpot) -> CGPoint { camera.point(s, in: view) }
            if scene.faded { c.opacity = 0.5 }
            if let picture = scene.picture {
                c.draw(Image(decorative: picture.image, scale: 1).interpolation(.high), in: camera.rect(picture.area, in: view))
            }
            c.opacity = 1
            if !scene.small { lines(c) }
            for stop in scene.stops {
                let r = min(4, max(2, camera.scale * 0.03))
                c.fill(Path(ellipseIn: CGRect(around: at(stop), radius: r)), with: .color(Theme.green.opacity(0.4)))
            }
            route(c, at)
            marks(c, at)
            if let ghost = scene.ghost { arrow(c, ghost, ghost: true) }
            if let pose {
                look(c, pose)
                arrow(c, pose, ghost: false)
            }
            if let pin = scene.pin { flag(c, at(pin)) }
        }
    }

    private func lines(_ c: GraphicsContext) {
        // Farther out than this a step is lost in rounding, and counting the lines would never end.
        guard abs(camera.x) < 1e5, abs(camera.y) < 1e5 else { return }
        let step = camera.lines
        let low = camera.spot(at: CGPoint(x: 0, y: view.size.height), in: view), high = camera.spot(at: CGPoint(x: view.size.width, y: 0), in: view)
        var path = Path()
        var x = (low.x / step).rounded(.up) * step
        while x < high.x { let p = camera.point(MapSpot(x, 0), in: view).x; path.move(to: CGPoint(x: p, y: 0)); path.addLine(to: CGPoint(x: p, y: view.size.height)); x += step }
        var y = (low.y / step).rounded(.up) * step
        while y < high.y { let p = camera.point(MapSpot(0, y), in: view).y; path.move(to: CGPoint(x: 0, y: p)); path.addLine(to: CGPoint(x: view.size.width, y: p)); y += step }
        c.stroke(path, with: .color(Theme.ink.opacity(0.055)), lineWidth: 1)
    }

    private func route(_ c: GraphicsContext, _ at: (MapSpot) -> CGPoint) {
        guard scene.route.count > 1, let goal = scene.route.last else { return }
        var path = Path()
        // The line starts at the duck itself, not at where it was when the route was last sent.
        let points = [pose?.spot ?? scene.route[0]] + scene.route.dropFirst()
        path.addLines(points.map(at))
        c.stroke(path, with: .color(Theme.paper.opacity(0.8)), style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
        c.stroke(path, with: .color(Theme.amber), style: StrokeStyle(lineWidth: 3, lineCap: .round, lineJoin: .round, dash: [1, 7]))
        c.fill(Path(ellipseIn: CGRect(around: at(goal), radius: 8)), with: .color(Theme.paper))
        c.stroke(Path(ellipseIn: CGRect(around: at(goal), radius: 6)), with: .color(Theme.amber), lineWidth: 3)
        c.fill(Path(ellipseIn: CGRect(around: at(goal), radius: 2)), with: .color(Theme.amber))
    }

    private func marks(_ c: GraphicsContext, _ at: (MapSpot) -> CGPoint) {
        let now = Date.now.timeIntervalSince1970, step = MapPlot.step(camera.scale), clear = names.clear(step: step, groups: scene.groups)
        for group in scene.groups where !clear.contains(group.id) {
            c.fill(Path(ellipseIn: CGRect(around: at(group.newest.spot), radius: 3.5)), with: .color(Theme.amber.opacity(0.75 * MapAge.strength(now - group.newest.last))))
        }
        for group in scene.groups where clear.contains(group.id) {
            let p = at(group.newest.spot), box = CGRect(around: p, radius: 10.5)
            guard view.bounds.intersects(box) else { continue }
            var c = c
            c.opacity = MapAge.strength(now - group.newest.last)
            c.fill(Path(ellipseIn: box), with: .color(Theme.cream))
            c.stroke(Path(ellipseIn: box.insetBy(dx: 0.5, dy: 0.5)), with: .color(Theme.amber.opacity(0.7)), lineWidth: 1)
            c.draw(Text(Image(systemName: SightingIcon.symbol(group.newest.label))).font(.system(size: 10, weight: .semibold)).foregroundStyle(Theme.amberText), at: p)
        }
        for place in scene.places {
            let p = at(place.spot)
            c.fill(Path(ellipseIn: CGRect(around: p, radius: scene.small ? 4.5 : 7.5)), with: .color(Theme.paper))
            c.fill(Path(ellipseIn: CGRect(around: p, radius: scene.small ? 3 : 5)), with: .color(Theme.ink))
        }
        guard !scene.small else { return }
        let placed = names.at(step: step, scene: scene) { name, isPlace in
            let size = c.resolve(MapPlot.name(name, isPlace)).measure(in: CGSize(width: 220, height: 60))
            return isPlace ? CGSize(width: size.width + 16, height: size.height + 6) : size
        }
        c.drawLayer { layer in
            // A halo in the colour of the ground keeps small names readable over walls.
            for _ in 0..<2 { layer.addFilter(.shadow(color: Theme.stage, radius: 1.5)) }
            for group in scene.groups {
                guard let offset = placed["seen " + group.id] else { continue }
                let p = at(group.newest.spot)
                layer.draw(MapPlot.name(group.title, false), at: CGPoint(x: p.x + offset.minX, y: p.y + offset.minY), anchor: .topLeading)
            }
        }
        for place in scene.places {
            guard let offset = placed["place " + place.id] else { continue }
            let p = at(place.spot), box = offset.offsetBy(dx: p.x, dy: p.y), capsule = Path(roundedRect: box, cornerRadius: box.height / 2)
            c.fill(capsule, with: .color(Theme.paper))
            c.stroke(capsule, with: .color(Theme.line), lineWidth: 1)
            c.draw(MapPlot.name(place.name, true), at: CGPoint(x: box.midX, y: box.midY))
        }
    }
    static func name(_ text: String, _ isPlace: Bool) -> Text {
        isPlace ? Text(text).font(.system(size: 13, weight: .semibold, design: .rounded)).foregroundStyle(Theme.ink)
            : Text(text).font(.system(size: 11, weight: .medium)).foregroundStyle(Theme.amberText)
    }

    /// Stands on the chosen spot.
    private func flag(_ c: GraphicsContext, _ p: CGPoint) {
        c.drawLayer { layer in
            layer.addFilter(.shadow(color: .black.opacity(0.25), radius: 3, y: 2))
            layer.fill(Path(roundedRect: CGRect(x: p.x - 1.5, y: p.y - 14, width: 3, height: 14), cornerRadius: 1.5), with: .color(Theme.green))
            layer.fill(Path(ellipseIn: CGRect(x: p.x - 12, y: p.y - 36, width: 24, height: 24)), with: .color(Theme.green))
            layer.fill(Path(ellipseIn: CGRect(x: p.x - 4, y: p.y - 28, width: 8, height: 8)), with: .color(Theme.onGreen))
        }
    }

    /// A soft beam where the head points.
    private func look(_ c: GraphicsContext, _ pose: Pose) {
        guard !scene.small else { return }
        let p = camera.point(pose.spot, in: view), far = min(130, max(46, camera.scale * 0.8)), way = -(pose.yaw + (gaze ?? 0)), half = 0.4
        var beam = Path()
        beam.move(to: p)
        beam.addArc(center: p, radius: far, startAngle: .radians(way - half), endAngle: .radians(way + half), clockwise: false)
        beam.closeSubpath()
        c.fill(beam, with: .radialGradient(Gradient(colors: [Theme.amber.opacity(0.42), Theme.amber.opacity(0)]), center: p, startRadius: 4, endRadius: far))
    }

    /// As large as the duck is, but never too small to find.
    private func arrow(_ c: GraphicsContext, _ pose: Pose, ghost: Bool) {
        let scale = max(camera.scale, scene.small ? 78 : 112), p = camera.point(pose.spot, in: view)
        let turn = CGAffineTransform(translationX: p.x, y: p.y).rotated(by: -pose.yaw).scaledBy(x: scale, y: scale)
        var shape = Path()
        shape.move(to: CGPoint(x: 0.15, y: 0)); shape.addLine(to: CGPoint(x: -0.1, y: 0.105))
        shape.addLine(to: CGPoint(x: -0.05, y: 0)); shape.addLine(to: CGPoint(x: -0.1, y: -0.105)); shape.closeSubpath()
        let body = shape.applying(turn)
        if ghost {
            c.fill(body, with: .color(Theme.amber.opacity(0.25)))
            c.stroke(body, with: .color(Theme.amber.opacity(0.7)), style: StrokeStyle(lineWidth: 1.5, lineJoin: .round, dash: [3, 3]))
            return
        }
        c.drawLayer { layer in
            layer.addFilter(.shadow(color: .black.opacity(0.28), radius: 4, y: 2))
            layer.stroke(body, with: .color(.white), style: StrokeStyle(lineWidth: scene.small ? 4 : 6, lineJoin: .round))
        }
        c.stroke(body, with: .color(Theme.amber), style: StrokeStyle(lineWidth: 2, lineJoin: .round))
        c.fill(body, with: .color(Theme.amber))
    }

    /// Zoom in steps, so that names and groups change now and then and not with every frame.
    static func step(_ scale: Double) -> Double { exp2((log2(scale) * 3).rounded() / 3) }
}

/// Remembers where names go at one zoom, as boxes from their mark.
@MainActor
final class NamePlaces {
    private struct Key: Equatable { var step: Double; var places: [Place]; var groups: [SightingGroup] }
    private var key: Key?
    private var placed: [String: CGRect] = [:]
    private var crowd: (step: Double, groups: [SightingGroup], clear: Set<String>)?
    /// The sightings that have room for a symbol and a name.
    func clear(step: Double, groups: [SightingGroup]) -> Set<String> {
        if let crowd, crowd.step == step, crowd.groups == groups { return crowd.clear }
        let clear = SightingGroup.clear(groups, scale: step)
        crowd = (step, groups, clear)
        return clear
    }
    func at(step: Double, scene: MapScene, size: (String, Bool) -> CGSize) -> [String: CGRect] {
        let key = Key(step: step, places: scene.places, groups: scene.groups)
        if key == self.key { return placed }
        func item(_ id: String, _ s: MapSpot, _ size: CGSize, _ radius: CGFloat, _ rank: Int) -> MapLabels.Item {
            MapLabels.Item(id: id, at: CGPoint(x: s.x * step, y: -s.y * step), size: size, radius: radius, rank: rank)
        }
        let items = scene.places.map { item("place " + $0.id, $0.spot, size($0.name, true), 7, 0) }
            + scene.groups.filter { clear(step: step, groups: scene.groups).contains($0.id) }.map { item("seen " + $0.id, $0.newest.spot, size($0.title, false), 10, 1) }
        let marks = Dictionary(items.map { ($0.id, $0.at) }) { a, _ in a }
        placed = MapLabels.place(items).reduce(into: [:]) { all, one in
            if let mark = marks[one.key] { all[one.key] = one.value.offsetBy(dx: -mark.x, dy: -mark.y) }
        }
        self.key = key
        return placed
    }
}

extension MapViewport { var bounds: CGRect { CGRect(origin: .zero, size: size) } }
extension CGRect {
    init(around p: CGPoint, radius: CGFloat) { self.init(x: p.x - radius, y: p.y - radius, width: radius * 2, height: radius * 2) }
}
