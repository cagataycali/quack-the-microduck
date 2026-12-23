import CoreGraphics
import Foundation
import Testing
@testable import QuackKit

private func near(_ a: Double, _ b: Double, _ slack: Double = 1e-6) -> Bool { abs(a - b) <= slack }
private func sighting(_ label: String, _ x: Double, _ y: Double, last: Double = 0) -> Sighting {
    try! JSONDecoder().decode(Sighting.self, from: Data(#"{"label":"\#(label)","x":\#(x),"y":\#(y),"last":\#(last)}"#.utf8))
}
/// A map from drawn rows, the top row first as a person reads it.
private func grid(_ rows: String..., res: Double = 0.1, origin: [Double] = [0, 0]) -> Grid {
    Grid(res: res, origin: origin, width: rows[0].count, height: rows.count, cells: rows.reversed().joined())
}
private func duck(_ json: String) throws -> Duck {
    Duck(about: About(id: "d", name: "Sky", mode: .robot), live: try JSONDecoder().decode(Live.self, from: Data(json.utf8)))
}
/// The signed area of an outline: positive when it runs around its inside with the left hand on it.
private func area(_ loop: [CGPoint]) -> Double {
    zip(loop, loop.dropFirst() + [loop[0]]).reduce(0) { $0 + ($1.0.x * $1.1.y - $1.1.x * $1.0.y) / 2 }
}

@Suite struct MapCameraTests {
    let view = MapViewport(size: CGSize(width: 400, height: 800), top: 100, bottom: 300)

    @Test func screenAndMetresAgree() {
        let camera = MapCamera(x: 1, y: -2, scale: 50)
        #expect(camera.point(MapSpot(1, -2), in: view) == CGPoint(x: 200, y: 300))
        // Up on the map is up on the screen, where y grows downward.
        #expect(camera.point(MapSpot(1, -1), in: view).y == 250)
        for p in [CGPoint(x: 0, y: 0), CGPoint(x: 399, y: 20), CGPoint(x: 123, y: 640)] {
            let back = camera.point(camera.spot(at: p, in: view), in: view)
            #expect(near(back.x, p.x) && near(back.y, p.y))
        }
    }
    @Test func zoomKeepsTheSpotUnderTheFinger() {
        let camera = MapCamera(x: 0.3, y: 0.7, scale: 60), finger = CGPoint(x: 90, y: 480)
        let before = camera.spot(at: finger, in: view)
        for factor in [0.01, 0.5, 1.7, 400] {
            let after = camera.zoomed(by: factor, around: finger, in: view)
            #expect(MapCamera.scales.contains(after.scale))
            let spot = after.spot(at: finger, in: view)
            #expect(near(spot.x, before.x, 1e-9) && near(spot.y, before.y, 1e-9))
        }
    }
    @Test func fitsBesideTheBars() {
        let area = MapArea(minX: -3, minY: -1, maxX: 5, maxY: 2)
        let rect = MapCamera.fitting(area, in: view).rect(area, in: view)
        #expect(rect.minX >= -1e-6 && rect.maxX <= 400 + 1e-6 && rect.minY >= 100 - 1e-6 && rect.maxY <= 500 + 1e-6)
        let beside = MapViewport(size: CGSize(width: 400, height: 800), leading: 10, trailing: 90)
        #expect(MapCamera.fitting(area, in: beside).rect(area, in: beside).maxX <= 310 + 1e-6)
        #expect(MapCamera.fitting(MapArea(around: MapSpot(0, 0), radius: 0.1), in: view, closest: 160).scale == 160)
    }
    @Test func draggingAndKeeping() {
        let moved = MapCamera(x: 0, y: 0, scale: 100).moved(by: CGSize(width: 50, height: 50))
        #expect(moved.x == -0.5 && moved.y == 0.5)
        let kept = MapCamera(x: 90, y: -90, scale: 10).kept(over: MapArea(minX: 0, minY: 0, maxX: 4, maxY: 4))
        #expect(kept.x == 4 && kept.y == 0)
    }
    @Test func rulerIsRound() {
        for scale in [6.0, 31, 80, 200, 900] {
            let r = MapCamera(scale: scale).ruler(within: 120)
            #expect(r.points <= 120 && r.points > 40 && near(r.points, r.metres * scale))
        }
        #expect(MapLength.ruler(0.5) == "50 cm" && MapLength.ruler(2) == "2 m")
    }
    @Test func seenAreaInMetres() {
        let g = grid("???????", "???????", "???.???", "???????", "???????", origin: [-1, 2])
        let a = g.area
        // Three cells of room (0.3 m) around the one seen cell at column 3, row 2.
        #expect(near(a.minX, -1) && near(a.maxX, -0.3) && near(a.minY, 1.9) && near(a.maxY, 2.6))
        #expect(g.hasSeen && !grid("??", "??").hasSeen)
        #expect(g.kind(at: MapSpot(-0.65, 2.25)) == .floor && g.kind(at: MapSpot(40, 40)) == .unseen)
    }
}

@Suite struct MapTraceTests {
    @Test func aRoomHasTwoOutlines() {
        let g = grid("#######", "#.....#", "#.....#", "#.....#", "#######")
        let walls = MapTrace.walls(g, cols: 0..<7, rows: 0..<5)
        #expect(walls.count == 2)
        // The outer one runs around the wall and the inner one around the hole, so they turn opposite ways.
        let areas = walls.map(area).sorted()
        #expect(areas[0] < 0 && areas[1] > 0)
        #expect(areas[1] > 30 && areas[1] < 40 && -areas[0] > 11 && -areas[0] < 18)
        #expect(MapTrace.floor(g, cols: 0..<7, rows: 0..<5).count == 1)
    }
    @Test func oneCellStaysAndAStairIsOneWall() {
        #expect(MapTrace.walls(grid("???", "?#?", "???"), cols: 0..<3, rows: 0..<3).count == 1)
        #expect(MapTrace.walls(grid("#????", "?#???", "??#??", "???#?", "????#"), cols: 0..<5, rows: 0..<5).count == 1)
        #expect(MapTrace.walls(grid("???", "???"), cols: 0..<3, rows: 0..<2).isEmpty)
    }
    @Test func outlinesStayWhereTheCellIs() {
        let loop = MapTrace.walls(grid("?????", "?????", "???#?", "?????", "?????"), cols: 0..<5, rows: 0..<5)[0]
        let x = loop.map(\.x).reduce(0, +) / Double(loop.count), y = loop.map(\.y).reduce(0, +) / Double(loop.count)
        #expect(near(x, 3.5, 0.01) && near(y, 2.5, 0.01))
    }
    @Test func drawsTheRealGrid() throws {
        guard case .grid(_, let g)? = Packet.parse(try fixture("grid.json")) else { Issue.record("no grid"); return }
        let green = CGColor(red: 0, green: 1, blue: 0, alpha: 1), black = CGColor(gray: 0, alpha: 1)
        let picture = try #require(MapPicture.draw(g, floor: green, wall: black))
        #expect(picture.area == g.area && picture.image.width > 300)
        #expect(near(Double(picture.image.width) / Double(picture.image.height), g.area.width / g.area.height, 0.01))
        #expect(MapPicture.draw(grid("??", "??"), floor: green, wall: black) == nil)
        var other = g; other.pose = Pose(x: 9, y: 9, yaw: 0)
        #expect(MapPicture.Key(g, dark: true) == MapPicture.Key(other, dark: true) && MapPicture.Key(g, dark: true) != MapPicture.Key(g, dark: false))
    }
}

@Suite struct MapLabelTests {
    @Test func aCrowdedHomeKeepsRoomBetweenSymbols() {
        func seen(_ label: String, _ x: Double, _ last: Double) -> SightingGroup { .init(newest: Sighting(label: label, x: x, y: 0, last: last), count: 1) }
        let all = [seen("chair", 0, 30), seen("tv", 0.5, 20), seen("cat", 0.8, 10), seen("oven", 3, 5)]
        #expect(SightingGroup.clear(all, scale: 300).count == 4)
        // From afar the cat stays although the furniture was seen later.
        #expect(SightingGroup.clear(all, scale: 40) == [all[2].id, all[3].id])
        #expect(all[1].title == "TV")
    }
    @Test func namesNeverOverlap() {
        // A crowd like a living room full of chairs.
        var items: [MapLabels.Item] = []
        for i in 0..<60 {
            let a = Double(i) * 2.4, r = 6 * Double(i).squareRoot() * 3
            items.append(.init(id: "\(i)", at: CGPoint(x: 200 + r * cos(a), y: 300 + r * sin(a)), size: CGSize(width: 62, height: 15), rank: i < 4 ? 0 : 1))
        }
        let duck = CGRect(x: 185, y: 285, width: 30, height: 30)
        let placed = MapLabels.place(items, avoiding: [duck])
        let rects = Array(placed.values)
        #expect(placed.count > 12)
        for (i, a) in rects.enumerated() {
            #expect(!a.intersects(duck))
            for b in rects[(i + 1)...] { #expect(!a.intersects(b)) }
        }
    }
    @Test func aLonelyNameStandsToTheRight() {
        let r = MapLabels.place([.init(id: "a", at: CGPoint(x: 50, y: 50), size: CGSize(width: 40, height: 12))])["a"]!
        #expect(r.minX > 55 && near(r.midY, 50))
    }
    @Test func placesComeFirst() {
        let at = CGPoint(x: 0, y: 0), size = CGSize(width: 300, height: 200)
        let placed = MapLabels.place([.init(id: "chair", at: at, size: size, rank: 1), .init(id: "kitchen", at: CGPoint(x: 4, y: 0), size: size, rank: 0)])
        #expect(placed["kitchen"] != nil)
    }
    @Test func theSameThingsJoin() {
        let all = [sighting("chair", 0, 0, last: 5), sighting("chair", 0.2, 0, last: 9), sighting("chair", 3, 0), sighting("cup", 0.1, 0)]
        let groups = SightingGroup.groups(all, within: 0.4)
        #expect(groups.count == 3 && groups[0].count == 2 && groups[0].newest.last == 9 && groups[0].title == "Chair ×2")
        #expect(SightingGroup.groups(all, within: 0).count == 4)
    }
    @Test func aFingerFindsTheNearest() {
        let view = MapViewport(size: CGSize(width: 400, height: 400)), camera = MapCamera(scale: 100)
        let kitchen = Place(name: "kitchen", x: 0, y: 0), groups = SightingGroup.groups([sighting("cup", 0.05, 0)], within: 0)
        func hit(_ x: Double, _ y: Double) -> MapHit? { MapHit.find(near: CGPoint(x: x, y: y), camera: camera, view: view, places: [kitchen], groups: groups, duck: MapSpot(1, 1)) }
        #expect(hit(201, 200) == .place(kitchen))
        #expect(hit(209, 200) == .sighting(groups[0]))
        #expect(hit(300, 104) == .duck && hit(20, 20) == nil)
    }
}

@Suite struct MapWordTests {
    @Test func statusSaysWhy() throws {
        let g = grid("...", "...", "...")
        func status(_ map: String, _ grid: Grid?) throws -> MapStatus { MapStatus(try duck(#"{"online":true,"map":\#(map)}"#), grid: grid) }
        #expect(try status(#"{"seen":{"lost":"carried","keyframes":4}}"#, g) == MapStatus(kind: .lost, title: "Lost", detail: "Someone carried it."))
        #expect(try status(#"{"seen":{"lost":"new reason"}}"#, g).detail == "Let it look around.")
        #expect(try status(#"{"seen":{"collecting":true,"keyframes":1}}"#, g) == MapStatus(kind: .looking, title: "Looking around", detail: "1 stop"))
        #expect(try status(#"{"seen":{"keyframes":3}}"#, g).title == "3 stops")
        #expect(try status(#"{"seen":{"keyframes":0}}"#, grid("??")).kind == .empty)
        #expect(try status(#"{"seen":null}"#, nil).kind == .waiting)
        let stale = try status(#"{"seen":null,"age":12.4,"trouble":"No recent samples"}"#, g)
        #expect(stale.title == "Stale" && stale.detail.contains("12 s old"))
        #expect(try status(#"{"trouble":"mapping is off"}"#, nil) == MapStatus(kind: .trouble, title: "No map", detail: "Mapping is off"))
        #expect(MapStatus(try duck(#"{"online":false,"error":"Asleep"}"#), grid: nil).detail == "Asleep")
    }
    @Test func aLostDuckIsNowhere() throws {
        let g = Grid(res: 1, origin: [0, 0], width: 1, height: 1, cells: ".", pose: Pose(x: 7, y: 7, yaw: 0))
        #expect(MapStatus.pose(try duck(#"{"online":true,"map":{"seen":{"lost":"boot"}}}"#), grid: g) == nil)
        #expect(MapStatus.pose(try duck(#"{"online":true,"map":{"seen":{"keyframes":2}}}"#), grid: g)?.x == 7)
        #expect(MapStatus.pose(try duck(#"{"online":true,"map":{"seen":{"pose":{"x":1,"y":2,"yaw":0}}}}"#), grid: g)?.x == 1)
        #expect(MapStatus.pose(try duck(#"{"online":true,"map":{"trouble":"x","seen":{"pose":{"x":1,"y":2,"yaw":0}}}}"#), grid: g) == nil)
    }
    @Test func agesAndLengths() {
        #expect(MapAge.words(-3) == "just now" && MapAge.words(44) == "44 s ago" && MapAge.words(300) == "5 min ago" && MapAge.words(7200) == "2 h ago")
        #expect(MapLength.words(0.353) == "35 cm" && MapLength.words(1.84) == "1.8 m" && MapLength.words(0.999) == "1.0 m" && MapLength.words(12.3) == "12 m")
        #expect(MapLength.coordinates(MapSpot(1.2, -0.4)) == "1.20, −0.40" && MapLength.coordinates(MapSpot(-0.001, 0)) == "0.00, 0.00")
        #expect(near(MapTrip.length([[0, 0], [3, 4], [3, 5]]), 6) && MapTrip.length([]) == 0)
    }
    @Test func stepsTheDashboardUnderstands() {
        #expect(MapTrip.step(to: MapSpot(1.234, -0.001)) == "go to 1.23 0.00")
        #expect(MapTrip.step(to: Place(name: "Kitchen door", x: 1, y: 2)) == "go to kitchen door")
        for odd in ["left", "3rd room", "the bed", "Zoé's desk", "kitchen,door", "a  b", "Küche", "x-1.2 y"] {
            #expect(MapTrip.step(to: Place(name: odd, x: 1, y: 2)) == "go to 1.00 2.00", "\(odd)")
        }
        let cat = sighting("cat", 1, 1, last: 9), old = sighting("cat", 2, 2, last: 3), carrot = sighting("carrot", 3, 3, last: 12)
        #expect(MapTrip.step(to: cat, among: [old, cat], places: []) == "go to cat")
        #expect(MapTrip.step(to: old, among: [old, cat], places: []) == "go to 2.00 2.00")
        #expect(MapTrip.step(to: cat, among: [cat], places: [Place(name: "Cat bed", x: 0, y: 0)]) == "go to 1.00 1.00")
        let car = sighting("car", 1, 1, last: 9)
        #expect(MapTrip.step(to: car, among: [car, carrot], places: []) == "go to 1.00 1.00")
    }
    @Test func sentencesForTheAgent() {
        #expect(MapTrip.name(MapSpot(1.2, -0.4), "  my \n “new” desk ", duck: "Sky") == "Name the spot at x 1.20, y -0.40 on Sky's map “my new desk”. Do not walk there.")
        #expect(MapTrip.clean(String(repeating: "a", count: 60)).count == 40)
    }
    @Test func theNearestThing() throws {
        func depth(_ mm: [Double?]) -> Depth { try! JSONDecoder().decode(Depth.self, from: JSONEncoder().encode(Depth(rows: 2, cols: 4, mm: mm))) }
        #expect(depth([nil, nil, nil, nil, 900, nil, 350, 2000]).nearest == .init(metres: 0.35, index: 6, side: "ahead, low down"))
        #expect(depth([200, nil, nil, nil, 900, nil, 350, 2000]).nearest?.side == "to the left, high up")
        #expect(depth([900, 900, 900, 900, 590, 600, 605, 595]).nearest == .init(metres: 0.59, index: 5, side: "ahead, low down"))
        #expect(depth([Double?](repeating: nil, count: 8)).nearest == nil)
        #expect(Depth.nearness(80) == 1 && Depth.nearness(4000) == 0 && Depth.nearness(300) > Depth.nearness(900))
    }
    @Test func neighbours() {
        let heard = try! JSONDecoder().decode([Heard].self, from: Data(#"[{"id":43981,"rssi":-65,"singing":false},{"id":7,"rssi":null,"singing":true}]"#.utf8))
        let flock = [About(id: "a", name: "Sky", beacon: 7), About(id: "b", name: "Sun", beacon: 43981)]
        #expect(heard[0].nearness == "nearby" && heard[1].nearness == "in range")
        #expect(heard[0].name(among: flock, besides: "a") == "Sun" && heard[1].name(among: flock, besides: "a") == "Duck 0007")
    }
}

@Suite struct ReadingTests {
    @Test func keepsAMinute() throws {
        var live = try duck(#"{"online":true,"loop":{"hz":50,"missed":0},"move":{"applied":[0.3,0.4,0],"requested":[0,0,0],"limited_by":[]},"health":{"battery":{"percent":80},"cpu_temp_c":41}}"#).live
        var r = Readings()
        let start = Date(timeIntervalSince1970: 1000)
        for i in 0..<200 { r.add(live, at: start.addingTimeInterval(Double(i))) }
        #expect(r[.loop].count == 62 && r[.speed].last?.value == 0.5 && r[.battery].allSatisfy { $0.run == 0 })
        // While offline nothing is added, and the line does not pretend to go on.
        live.online = false
        for i in 200..<210 { r.add(live, at: start.addingTimeInterval(Double(i))) }
        #expect(r[.loop].last?.time == start.addingTimeInterval(199))
        live.online = true
        r.add(live, at: start.addingTimeInterval(210))
        #expect(r[.loop].last?.run == 1)
        r.add(live, at: start.addingTimeInterval(999))
        #expect(r[.loop].count <= 2 && r.scale(.battery) == 0...100 && r.scale(.speed).upperBound >= 0.5)
    }
    @Test func checkup() throws {
        #expect(Checkup(try duck(#"{"online":true,"policy":"stand","health":{"battery":{"percent":80}}}"#)) .detail == "Stand · 80% battery")
        #expect(!Checkup(try duck(#"{"online":true,"safety":{"fallen":true}}"#)).well)
        #expect(Checkup(try duck(#"{"online":true,"health":{"healthy":false,"reason":"Motor 23 is silent"}}"#)).detail == "Motor 23 is silent")
        #expect(Checkup(try duck(#"{"online":false}"#)).title == "Sky is offline")
    }
    @Test func leanAndJoints() throws {
        #expect(try duck(#"{"safety":{"gravity":[0,0,-1]}}"#).live.safety?.lean?.side == 0)
        let lean = try #require(try duck(#"{"safety":{"gravity":[0.5,-0.5,-0.707]}}"#).live.safety?.lean)
        #expect(near(lean.front, 35.27, 0.1) && near(lean.side, 35.27, 0.1))
        guard case .state(let s)? = Packet.parse(try fixture("state.json")) else { Issue.record("no state"); return }
        let limbs = s.ducks["duck"]!.limbs
        #expect(limbs.map(\.joints.count) == [5, 5, 5] && limbs[1].joints[2].id == 7 && near(limbs[1].joints[2].measured!, 20, 0.1) && limbs[0].joints[0].velocity == nil)
    }
}

@Suite struct ReplayTests {
    let replay: Replay = {
        struct File: Decodable { var frames: [Take.Frame] }
        let lines = (0..<30).map { i in
            #"{"t":\#(Double(i) / 10),"joints":[1],"pose":[\#(Double(max(0, i - 10)) * 0.05),0,0],"body":[null,1,0,0,0],"policy":"\#(i < 10 ? "stand" : "walk")","effect":\#(i >= 25 ? "\"yes\"" : "null"),"map_pose":null}"#
        }
        let file = try! JSONDecoder().decode(File.self, from: Data(#"{"frames":[\#(lines.joined(separator: ","))]}"#.utf8))
        return Replay(take: Take(id: "1-3", ts: 1, seconds: 3), frames: file.frames)
    }()
    @Test func findsTheFrame() {
        #expect(replay.frame(at: 0)?.t == 0 && replay.frame(at: 1.05)?.t == 1 && replay.frame(at: 99)?.t == 2.9 && replay.frame(at: -1)?.t == 0)
        let then = replay.duck(About(id: "d", name: "Sky"), at: 2)
        #expect(then.live.policy == "walk" && then.live.simPose?[0] == 0.5 && then.live.simBody?.count == 5)
    }
    @Test func tellsWhatHappened() {
        #expect(near(replay.walked, 0.95, 0.01))
        let chapters = replay.chapters()
        #expect(chapters.map(\.name) == ["Stand", "Walk", "Yes"] && chapters[1].start == 1)
        #expect(Replay.clock(75) == "1:15")
    }
}
