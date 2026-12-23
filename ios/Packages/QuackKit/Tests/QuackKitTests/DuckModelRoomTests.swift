import simd
import Testing
@testable import QuackKit

@Suite struct DuckModelRoomTests {
    func closest(_ all: [SIMD2<Float>]) -> Float {
        all.indices.flatMap { i in all.indices.filter { $0 > i }.map { simd_distance(all[i], all[$0]) } }.min() ?? .infinity
    }
    @Test func spotsKeepApart() {
        #expect(DuckRoom.spots(0).count == 1 && DuckRoom.spots(1) == [.zero])
        for n in 2...16 {
            let spots = DuckRoom.spots(n)
            #expect(spots.count == n && closest(spots) > 0.25)
            #expect(DuckRoom.circle(spots).radius < 1.1)
        }
    }
    @Test func partsThoseWhoMeet() {
        #expect(closest(DuckRoom.parted([.zero, .zero, [0.05, 0], [1, 1]])) > 0.23)
        // Nobody moves without a reason.
        let calm: [SIMD2<Float>] = [[0, 0], [0.5, 0]]
        #expect(DuckRoom.parted(calm) == calm)
    }
}
