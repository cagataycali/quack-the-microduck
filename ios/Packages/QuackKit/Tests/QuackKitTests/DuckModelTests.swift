import Foundation
import simd
import Testing
@testable import QuackKit

@Suite struct DuckModelTests {
    /// The app's own copy, so the test fails when the file and the reader no longer fit.
    static let file = URL(filePath: #filePath).appending(path: "../../../../../Quack/duck.bin").standardized
    static let duck = try! DuckModel(Data(contentsOf: file))
    var duck: DuckModel { Self.duck }

    @Test func reads() {
        #expect(duck.bones.count == 16 && duck.rest.count == 15)
        #expect(Set(duck.bones.compactMap(\.joint)) == Set(0..<15))
        #expect(duck.pieces.reduce(0) { $0 + $1.triangles.count / 3 } == 109_202)
        // Few draw calls, and a far duck costs about half.
        #expect(duck.pieces.count < 50)
        #expect(duck.pieces.filter { !$0.fine }.reduce(0) { $0 + $1.triangles.count / 3 } < 75_000)
        for piece in duck.pieces {
            #expect(piece.positions.count == piece.normals.count && piece.positions.count == piece.colors.count)
            #expect(piece.triangles.allSatisfy { Int($0) < piece.positions.count })
            #expect(piece.normals.allSatisfy { abs(simd_length($0) - 1) < 0.01 })
            #expect(piece.colors.allSatisfy { $0.min() >= 0 && $0.max() <= 1 })
        }
        #expect(duck.pieces.contains { $0.finish == .shell } && duck.pieces.contains { $0.finish == .glass })
    }
    @Test func refusesOtherFiles() throws {
        let data = try Data(contentsOf: Self.file)
        #expect(throws: DuckModel.Trouble.notADuck) { try DuckModel(Data("hello world".utf8)) }
        #expect(throws: DuckModel.Trouble.notADuck) { try DuckModel(Data()) }
        #expect(throws: DuckModel.Trouble.cutShort) { try DuckModel(data.prefix(1000)) }
        #expect(throws: DuckModel.Trouble.cutShort) { try DuckModel(data.prefix(data.count - 10)) }
        // A slice keeps its own indices.
        #expect(try DuckModel((Data([0, 0]) + data).dropFirst(2)).pieces.count == duck.pieces.count)
    }
    /// The lowest and highest point of the duck in the room.
    func extent(_ pose: DuckPose) -> (low: Float, high: Float) {
        let root = duck.root(pose), frames = duck.frames(pose.joints)
        let z = duck.pieces.flatMap { piece in piece.positions.map { root(frames[piece.bone]($0)).z } }
        return (z.min()!, z.max()!)
    }
    @Test func standsOnTheFloor() {
        let (low, high) = extent(DuckPose(joints: duck.rest))
        #expect(abs(low) < 0.002 && high > 0.2 && high < 0.3)
        // Bent knees lift nothing off the floor.
        var bent = DuckPose(joints: duck.rest)
        bent.joints[2] -= 0.4; bent.joints[3] += 0.8; bent.joints[4] += 0.4
        bent.joints[12] += 0.4; bent.joints[13] -= 0.8; bent.joints[14] -= 0.4
        #expect(abs(extent(bent).low) < 0.006)
    }
    @Test func heightAndLean() {
        var pose = DuckPose(joints: duck.rest)
        pose.height = 0
        #expect(abs(duck.root(pose).position.z - duck.standing) < 1e-5)
        pose.height = 0.05
        #expect(abs(extent(pose).low - 0.05) < 0.003)
    }
    @Test func fallsOverWithGravity() throws {
        var live = Live()
        live.online = true
        live.joints = duck.rest.map(Double.init)
        live.safety = try JSONDecoder().decode(Safety.self, from: Data(#"{"fallen": true, "gravity": [0, -1, 0]}"#.utf8))
        let pose = DuckPose(live, rest: duck.rest)
        let up = pose.lean.act([0, 0, 1])
        #expect(abs(up.z) < 1e-4)
        #expect(simd_distance(pose.lean.act([0, -1, 0]), [0, 0, -1]) < 1e-4)
        let (low, high) = extent(pose)
        #expect(low > -0.001 && low < 0.02 && high < 0.2)
        #expect(simd_distance(DuckPose.lean(gravity: [0, 0, 1]).act([0, 0, 1]), [0, 0, -1]) < 1e-3)
        #expect(DuckPose.lean(gravity: .zero) == .still)
    }
    @Test func beakOpensDown() {
        let beak = duck.bones.count - 1
        var open = DuckPose(joints: duck.rest)
        open.joints[DuckModel.beak] = 0.5
        let shut = duck.frames(duck.rest)[beak], wide = duck.frames(open.joints)[beak]
        let tip = duck.pieces.first { $0.bone == beak }!.positions.max { shut($0).x < shut($1).x }!
        #expect(wide(tip).z < shut(tip).z - 0.01)
    }
    @Test func posesFromTheDashboard() throws {
        guard case .state(let s)? = Packet.parse(try fixture("state.json")), let live = s.ducks["duck"] else { Issue.record("no state"); return }
        let pose = DuckPose(live, rest: duck.rest)
        #expect(pose.joints.count == 15 && abs(pose.heading - 0.3683) < 1e-4 && abs(pose.place.x - 0.2401) < 1e-4 && pose.height == nil)
        #expect(DuckPose(Live(), rest: duck.rest).joints == duck.rest)
    }
    @Test func glidesEvenly() {
        var a = DuckPose(joints: duck.rest), glide = DuckGlide(a), last = a.place.x, steps: [Float] = []
        for tick in 0..<60 {
            let time = Double(tick) / 60
            // Fifteen poses a second of a steady walk.
            if tick % 4 == 0 { a.place.x = Float(time) * 0.3; glide.aim(a, at: time) }
            _ = glide.step(to: time)
            if tick > 20 { steps.append(glide.now.place.x - last) }
            last = glide.now.place.x
        }
        #expect(steps.min()! > 0.0035 && steps.max()! < 0.0065)
    }
    @Test func restsAndJumps() {
        let start = DuckPose(joints: duck.rest)
        var glide = DuckGlide(start), noise = start
        noise.joints[3] += 0.0004
        glide.aim(noise, at: 1)
        #expect(!glide.moving && !glide.step(to: 1.1))
        var turned = start
        turned.heading = 3; glide.aim(turned, at: 2); _ = glide.step(to: 3)
        turned.heading = -3; glide.aim(turned, at: 4); _ = glide.step(to: 4.03)
        // The short way around, not back through zero.
        #expect(abs(glide.now.heading) > 3)
        var far = start
        far.place.x = 3; glide.aim(far, at: 5)
        #expect(glide.now.place.x == 3 && glide.step(to: 5) && !glide.moving)
    }
    @Test func knowsWhenItIsCalm() {
        var pose = DuckPose(joints: duck.rest), glide = DuckGlide(pose), time = 0.0
        func go(_ updates: Int, _ change: (inout DuckPose) -> Void) { for _ in 0..<updates { time += 1 / 15.0; change(&pose); glide.aim(pose, at: time); _ = glide.step(to: time + 0.05) } }
        go(12) { $0.joints[3] += 0.004 }
        #expect(glide.isCalm)
        go(1) { $0.joints[3] += 0.1 }
        #expect(!glide.isCalm)
        go(3) { _ in }
        #expect(!glide.isCalm)
        go(8) { _ in }
        #expect(glide.isCalm)
        go(2) { $0.place.x += 0.02 }
        #expect(!glide.isCalm)
    }
}
