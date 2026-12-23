import Foundation
import simd

/// Where ducks stand when a view shows several on one floor. Every simulated duck walks in a room of its own and starts in its
/// middle, and a real one does not say where it is, so each gets a spot here and moves around that.
public enum DuckRoom {
    /// Spots for so many ducks: a ring for a few, an even field for more.
    public static func spots(_ count: Int, apart: Float = 0.34) -> [SIMD2<Float>] {
        guard count > 1 else { return [.zero] }
        if count <= 6 {
            let r = apart / 2 / sinf(.pi / Float(count))
            return (0..<count).map { let a = 2 * .pi * (Float($0) + 0.25) / Float(count); return [r * cosf(a), r * sinf(a)] }
        }
        return (0..<count).map { let r = apart * 0.62 * (Float($0) + 0.5).squareRoot(), a = Float($0) * 2.399963; return [r * cosf(a), r * sinf(a)] }
    }
    /// Moves ducks that would stand in each other a little aside.
    public static func parted(_ wanted: [SIMD2<Float>], apart: Float = 0.24) -> [SIMD2<Float>] {
        var all = wanted
        for _ in 0..<24 {
            var moved = false
            for i in all.indices {
                for j in all.indices where j > i {
                    var way = all[j] - all[i]
                    var gap = simd_length(way)
                    if gap >= apart - 0.0005 { continue }
                    // Two on the very same spot go apart in a way of their own.
                    if gap < 1e-4 { let a = Float(i + j * 7); way = [cosf(a), sinf(a)]; gap = 0 } else { way /= gap }
                    let push = way * (apart - gap) / 2
                    all[i] -= push; all[j] += push
                    moved = true
                }
            }
            if !moved { break }
        }
        return all
    }
    /// The middle of a group and how far its outermost duck stands from it.
    public static func circle(_ all: [SIMD2<Float>]) -> (middle: SIMD2<Float>, radius: Float) {
        guard var lo = all.first else { return (.zero, 0) }
        var hi = lo
        for p in all { lo = simd_min(lo, p); hi = simd_max(hi, p) }
        let middle = (lo + hi) / 2
        return (middle, all.map { simd_distance($0, middle) }.max() ?? 0)
    }
}
