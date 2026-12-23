import CoreGraphics

/// Lays several camera pictures out as big as the room allows, all of them in sight.
public struct DriveGrid: Equatable, Sendable {
    public var columns: Int
    public var tile: CGSize
    /// Even the best layout makes them too small, so the person scrolls instead.
    public var scrolls: Bool

    public static func fit(_ count: Int, in room: CGSize, gap: CGFloat = 8, least: CGFloat = 96, aspect: CGFloat = 4 / 3) -> DriveGrid {
        var all: [DriveGrid] = []
        for columns in 1...max(1, count) {
            let rows = CGFloat((count + columns - 1) / columns)
            let wide = (room.width - gap * CGFloat(columns - 1)) / CGFloat(columns), high = (room.height - gap * (rows - 1)) / rows
            let width = min(wide, high * aspect)
            all.append(DriveGrid(columns: columns, tile: CGSize(width: width, height: width / aspect), scrolls: false))
        }
        // Fewer rows look calmer, so they win while they cost little of the size.
        let most = all.map(\.tile.width).max() ?? 0
        if most >= least, let best = all.last(where: { $0.tile.width >= max(least, most * 0.8) }) { return best }
        let columns = max(1, Int((room.width + gap) / (least + gap)))
        let width = max(1, (room.width - gap * CGFloat(columns - 1)) / CGFloat(columns))
        return DriveGrid(columns: columns, tile: CGSize(width: width, height: width / aspect), scrolls: true)
    }
}
