import CoreGraphics
import Foundation
import Testing
@testable import QuackKit

/// The numbers come from `distance.ts` in the dashboard, so that both say the same.
@Suite struct DepthTests {
    /// Zones a tenth of the height apart, from the middle of a square picture.
    private func grid(_ rows: Int, _ cols: Int, _ mm: [Double?], step: Double = 0.1, from: CGPoint = CGPoint(x: 0.2, y: 0.2)) -> Depth {
        Depth(rows: rows, cols: cols, mm: mm, at: mm.indices.map { CGPoint(x: from.x + Double($0 % cols) * step, y: from.y + Double($0 / cols) * step) })
    }
    private func live(_ depth: String) throws -> Live { try JSONDecoder().decode(Live.self, from: Data("{\"online\": true, \"depth\": \(depth)}".utf8)) }

    @Test func placesAreReadWithTheDistances() throws {
        let one = try live(#"{"seen": {"rows": 1, "cols": 3, "mm": [590, 600, null], "at": [[0.25, 0.5], null, null]}, "trouble": null}"#)
        #expect(one.depth?.seen?.at == [CGPoint(x: 0.25, y: 0.5), nil, nil] && one.depthNote == nil)
        // A simulated duck, an older dashboard, and something this app does not understand: the distances are still there.
        for at in ["", #", "at": null"#, #", "at": "?""#] {
            let bare = try live(#"{"seen": {"rows": 1, "cols": 1, "mm": [590]\#(at)}, "trouble": null}"#)
            #expect(bare.depth?.seen?.mm == [590] && bare.depth?.seen?.at == nil && bare.depthNote == "Measuring…")
        }
        #expect(try live(#"{"seen": {"rows": 1, "cols": 1, "mm": [null], "at": [null]}}"#).depthNote == "Nothing in reach")
        #expect(try live(#"{"seen": null, "trouble": "The sensor is silent"}"#).depthNote == "The sensor is silent")
        #expect(Live().depthNote == "Measuring…")
    }
    @Test func smallChangesComeInSlowlyAndLargeOnesAtOnce() {
        let old = grid(1, 5, [1000, 1000, nil, 1000, 100]), new = grid(1, 5, [1100, 1130, 500, nil, 112])
        #expect(new.settled(after: old).mm == [1020, 1130, 500, nil, 102.4])
        #expect(new.settled(after: nil) == new && new.settled(after: grid(1, 2, [1, 2])) == new)
        #expect(new.settled(after: old).at == new.at)
    }
    @Test func aFieldNeedsNeighboursInThePicture() throws {
        #expect(DepthField(Depth(rows: 1, cols: 2, mm: [500, 600]), aspect: 1) == nil)
        #expect(DepthField(Depth(rows: 1, cols: 2, mm: [500, 600], at: [CGPoint(x: 0.5, y: 0.5), nil]), aspect: 1) == nil)
        #expect(DepthField(Depth(rows: 0, cols: 0, mm: [], at: []), aspect: 1) == nil)
        // The last of a row and the first of the next are no neighbours. A wide picture has wider steps to the side.
        let field = try #require(DepthField(grid(2, 2, [500, 600, nil, 700]), aspect: 2))
        #expect(field.hits.map(\.mm) == [500, 600, 700] && abs(field.gap - 0.2) < 1e-9 && abs(field.hits[1].x - 0.6) < 1e-9)
        #expect(field.nearest == 500)
    }
    @Test func betweenANearAndAFarThingTheNearOneCountsMore() throws {
        let field = try #require(DepthField(grid(1, 2, [300, 900]), aspect: 1))
        let between = try #require(field.measure(0.25, 0.2))
        #expect(abs(between.mm - 450) < 1e-6)
        #expect(abs(between.sure - (2 * exp(-0.25) - 0.8) / 1.4) < 1e-9)
        #expect(field.measure(0.9, 0.9) == nil)
        // At a lonely zone it is not sure, and in the middle of many it is.
        #expect(try #require(field.measure(0.0, 0.2)).sure == 0)
        let many = try #require(DepthField(grid(5, 5, Array(repeating: 700, count: 25)), aspect: 1)).measure(0.4, 0.4)
        #expect(many?.sure == 1 && abs((many?.mm ?? 0) - 700) < 1e-6)
    }
    @Test func aThingIsAsFarAsTheNearerZonesInItsBox() throws {
        let field = try #require(DepthField(grid(1, 5, [400, 410, 420, 1500, 1600]), aspect: 1))
        #expect(field.inBox([0.15, 0.1, 0.65, 0.3]) == 410)
        // Too small for a zone of its own: what is around it, unless the sensor does not look there.
        let many = try #require(DepthField(grid(5, 5, Array(repeating: 700, count: 25)), aspect: 1))
        #expect(abs((many.inBox([0.43, 0.43, 0.47, 0.47]) ?? 0) - 700) < 1e-6)
        #expect(many.inBox([0.9, 0.9, 1, 1]) == nil && many.inBox([0.1]) == nil)
    }
    @Test func eachNinthHasItsNearest() throws {
        var mm = [Double?](repeating: 1000, count: 64)
        mm[0] = 300; mm[63] = 250; mm[27] = nil; mm[28] = 640
        let ninths = try #require(DepthField(grid(8, 8, mm, step: 0.05), aspect: 1)).ninths()
        #expect(ninths.map(\.key) == Array(0..<9) && ninths.map(\.mm) == [300, 1000, 1000, 1000, 640, 1000, 1000, 1000, 250])
        // Three zones, three zones and two: the middle of the first is its second.
        #expect(abs(ninths[0].x - 0.25) < 1e-9 && abs(ninths[2].x - 0.525) < 1e-9)
    }
    @Test func numbersStayOffTagsAndTheNearestMovesAside() throws {
        let size = CGSize(width: 400, height: 400), room = CGRect(origin: .zero, size: size)
        let field = try #require(DepthField(grid(3, 3, [900, 800, 700, 600, 500, 400, 850, 750, 650], step: 0.3), aspect: 1))
        func marks(_ taken: [CGRect], _ room: CGRect) -> [DepthMark] { field.marks(in: size, font: 12, room: room, taken: taken) }
        let free = marks([], room)
        #expect(free.count == 9 && free.filter(\.isNearest).map(\.mm) == [400] && free.last?.isNearest == true)
        #expect(free.last.map { abs($0.at.x - 320) < 1e-6 && abs($0.at.y - 200) < 1e-6 } == true)
        // One tag on the number in the middle, one on the nearest.
        let tags = [CGRect(x: 190, y: 190, width: 20, height: 20), CGRect(x: 310, y: 195, width: 20, height: 10)], moved = marks(tags, room)
        #expect(moved.count == 8 && !moved.contains { $0.mm == 500 })
        let nearest = try #require(moved.last)
        #expect(nearest.isNearest && nearest.mm == 400 && nearest.at != free.last?.at && nearest.at.distance(to: CGPoint(x: 320, y: 200)) < 45)
        // A long name on a low picture: it goes past its end instead of under it.
        let low = CGRect(x: 0, y: 160, width: 400, height: 60), name = CGRect(x: 265, y: 160, width: 130, height: 60)
        #expect(try #require(marks([name], low).last).at.x <= 265 - 12 * 1.9)
        // Where there is no way out it stays, because it matters most.
        #expect(marks([room], room).map(\.mm) == [400])
        // What cannot be seen gets no number, and the nearest comes to the edge.
        let left = marks([], CGRect(x: 0, y: 0, width: 250, height: 400))
        #expect(left.count == 7 && left.last?.mm == 400 && left.last.map { $0.at.x <= 226 } == true)
    }
    @Test func theWashIsStrongerWhenNearAndNothingOutside() throws {
        func opacity(_ mm: Double, _ x: Int, _ y: Int) throws -> Double {
            let field = try #require(DepthField(grid(5, 5, Array(repeating: mm, count: 25)), aspect: 1)), image = try #require(field.wash(width: 20))
            #expect(image.width == 20 && image.height == 20)
            let data = try #require(image.dataProvider?.data as Data?)
            return Double(data[(y * 20 + x) * 4 + 3]) / 255
        }
        #expect(abs(try opacity(80, 8, 8) - 72 / 255.0) < 0.005)
        #expect(try opacity(80, 8, 8) > opacity(600, 8, 8) && opacity(600, 8, 8) > opacity(1500, 8, 8) && opacity(2600, 8, 8) == 0)
        #expect(try opacity(80, 19, 19) == 0)
    }
    @MainActor @Test func theTrailWorksOnlyForNewMeasurements() throws {
        let trail = DepthTrail(), one = grid(1, 2, [1000, 1000]), two = grid(1, 2, [1100, 1000])
        #expect(trail.measured(one, of: "a", aspect: 1)?.field.hits.first?.mm == 1000)
        #expect(trail.measured(two, of: "a", aspect: 1)?.field.hits.first?.mm == 1020)
        #expect(trail.measured(two, of: "a", aspect: 1)?.field.hits.first?.mm == 1020, "The same measurement counts once")
        #expect(trail.measured(two, of: "b", aspect: 1)?.field.hits.first?.mm == 1100, "Another duck begins anew")
        #expect(trail.measured(nil, of: "b", aspect: 1) == nil)
    }
    @Test func aGuestNeedsTheMapToSeeDistances() throws {
        func may(_ guest: String) throws -> Bool { try JSONDecoder().decode(Settings.self, from: Data(#"{"guest": \#(guest)}"#.utf8)).can("map") }
        #expect(try may("null") && may(#"{"name": "Ada", "features": ["map", "chat"]}"#))
        #expect(try !may(#"{"name": "Ada", "features": ["chat"]}"#) && !may(#"{"name": "Ada"}"#))
    }
    /// The practice duck that counts as real has places that fit its picture, so that this can be seen without a duck.
    @MainActor @Test func thePracticeDuckMeasures() async throws {
        let flock = Flock(API(.demo, transport: DemoTransport(scenes: []))); flock.start(); defer { flock.stop() }
        flock.watch("test", .depth)
        try await until { flock.about.contains { $0.mode == .robot } }
        let real = try #require(flock.about.first { $0.mode == .robot }), other = try #require(flock.about.first { $0.mode == .sim })
        flock.show(real.id)
        try await until { flock.live[real.id]?.depth?.seen != nil }
        let seen = try #require(flock.live[real.id]?.depth?.seen), field = try #require(DepthField(seen, aspect: 4 / 3.0))
        #expect(seen.at?.count == 64 && field.hits.count > 20 && field.hits.allSatisfy { (0...1).contains($0.y) && (0...4 / 3.0).contains($0.x) })
        // The rows go down, as in the picture.
        let rows = (0..<8).compactMap { row in (0..<8).compactMap { seen.at?[row * 8 + $0]?.y }.max() }
        #expect(rows == rows.sorted())
        flock.show(other.id)
        try await until { flock.live[other.id]?.depth?.seen != nil }
        #expect(flock.live[other.id]?.depth?.seen?.at == nil)
    }
}
