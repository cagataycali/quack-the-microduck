import CoreGraphics
import Foundation

/// A point on the duck's floor map, in metres. x to the right, y up.
public struct MapSpot: Hashable, Sendable {
    public var x, y: Double
    public init(_ x: Double, _ y: Double) { self.x = x; self.y = y }
    public func distance(to other: MapSpot) -> Double { hypot(x - other.x, y - other.y) }
}
extension Pose { public var spot: MapSpot { MapSpot(x, y) } }
extension Place { public var spot: MapSpot { MapSpot(x, y) } }
extension Sighting { public var spot: MapSpot { MapSpot(x, y) } }

/// A rectangle on the floor, in metres.
public struct MapArea: Hashable, Sendable {
    public var minX, minY, maxX, maxY: Double
    public init(minX: Double, minY: Double, maxX: Double, maxY: Double) {
        self.minX = minX; self.minY = minY; self.maxX = maxX; self.maxY = maxY
    }
    public init(around spot: MapSpot, radius: Double) {
        self.init(minX: spot.x - radius, minY: spot.y - radius, maxX: spot.x + radius, maxY: spot.y + radius)
    }
    public var width: Double { maxX - minX }
    public var height: Double { maxY - minY }
    public var centre: MapSpot { MapSpot((minX + maxX) / 2, (minY + maxY) / 2) }
    public func including(_ spot: MapSpot, margin: Double = 0) -> MapArea {
        MapArea(minX: min(minX, spot.x - margin), minY: min(minY, spot.y - margin),
                maxX: max(maxX, spot.x + margin), maxY: max(maxY, spot.y + margin))
    }
    public func contains(_ spot: MapSpot) -> Bool { (minX...maxX).contains(spot.x) && (minY...maxY).contains(spot.y) }
}
extension Grid {
    /// The seen part of the map in metres.
    public var area: MapArea {
        let (cols, rows) = seenArea
        return MapArea(minX: origin[0] + Double(cols.lowerBound) * res, minY: origin[1] + Double(rows.lowerBound) * res,
                       maxX: origin[0] + Double(cols.upperBound) * res, maxY: origin[1] + Double(rows.upperBound) * res)
    }
    public func kind(at spot: MapSpot) -> Cell { let c = cell(x: spot.x, y: spot.y); return cell(col: c.col, row: c.row) }
}

/// The part of the screen the map is drawn on, and how much of its edges is covered by bars, buttons and cards.
public struct MapViewport: Hashable, Sendable {
    public var size: CGSize
    public var top, bottom, leading, trailing: CGFloat
    public init(size: CGSize, top: CGFloat = 0, bottom: CGFloat = 0, leading: CGFloat = 0, trailing: CGFloat = 0) {
        self.size = size; self.top = top; self.bottom = bottom; self.leading = leading; self.trailing = trailing
    }
    /// The middle of what is not covered.
    public var centre: CGPoint { CGPoint(x: leading + clear.width / 2, y: top + clear.height / 2) }
    public var clear: CGSize { CGSize(width: max(1, size.width - leading - trailing), height: max(1, size.height - top - bottom)) }
}

/// Where the map is looked at from: the spot in the middle and how many points a metre takes.
public struct MapCamera: Hashable, Sendable {
    public var x, y, scale: Double
    /// A whole house on a phone, and a single tile filling it.
    public static let scales = 6.0...900.0
    public init(x: Double = 0, y: Double = 0, scale: Double = 80) {
        self.x = x; self.y = y; self.scale = min(max(scale, Self.scales.lowerBound), Self.scales.upperBound)
    }

    public func point(_ spot: MapSpot, in view: MapViewport) -> CGPoint {
        CGPoint(x: view.centre.x + (spot.x - x) * scale, y: view.centre.y - (spot.y - y) * scale)
    }
    public func spot(at point: CGPoint, in view: MapViewport) -> MapSpot {
        MapSpot(x + (point.x - view.centre.x) / scale, y - (point.y - view.centre.y) / scale)
    }
    public func rect(_ area: MapArea, in view: MapViewport) -> CGRect {
        let corner = point(MapSpot(area.minX, area.maxY), in: view)
        return CGRect(x: corner.x, y: corner.y, width: area.width * scale, height: area.height * scale)
    }

    /// Shows all of an area, but no closer than `closest` points a metre.
    public static func fitting(_ area: MapArea, in view: MapViewport, closest: Double = 160) -> MapCamera {
        let scale = min(view.clear.width / max(area.width, 0.1), view.clear.height / max(area.height, 0.1))
        return MapCamera(x: area.centre.x, y: area.centre.y, scale: min(scale, closest))
    }
    public func moved(by drag: CGSize) -> MapCamera { MapCamera(x: x - drag.width / scale, y: y + drag.height / scale, scale: scale) }
    /// Zooms so that the spot under `anchor` stays under it.
    public func zoomed(by factor: Double, around anchor: CGPoint, in view: MapViewport) -> MapCamera {
        let held = spot(at: anchor, in: view)
        var next = MapCamera(x: x, y: y, scale: scale * factor)
        next.x = held.x - (anchor.x - view.centre.x) / next.scale
        next.y = held.y + (anchor.y - view.centre.y) / next.scale
        return next
    }
    public func centred(on spot: MapSpot) -> MapCamera { MapCamera(x: spot.x, y: spot.y, scale: scale) }
    /// Keeps the middle of the screen over the map, so it cannot get lost.
    public func kept(over area: MapArea) -> MapCamera {
        MapCamera(x: min(max(x, area.minX), area.maxX), y: min(max(y, area.minY), area.maxY), scale: scale)
    }

    /// A round length that fits in `width` points, for the scale bar.
    public func ruler(within width: Double) -> (metres: Double, points: Double) {
        let steps = [20, 10, 5, 2, 1, 0.5, 0.2, 0.1, 0.05, 0.02]
        let metres = steps.first { $0 * scale <= width } ?? 0.02
        return (metres, metres * scale)
    }
    /// The spacing of the lines behind the map: about a finger's width or more apart.
    public var lines: Double { [0.1, 0.25, 0.5, 1, 2, 5, 10].first { $0 * scale >= 38 } ?? 20 }
}
