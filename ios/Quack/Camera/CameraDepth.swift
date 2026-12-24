import QuackKit
import SwiftUI

/// How far away things are, on the camera picture: a number for each part, the nearest one marked, and a soft blue that
/// grows stronger the nearer it is. Below the boxes and the tags, and never in the way of a finger.
struct DepthLayer: View {
    /// The switch, remembered on this phone. Off until somebody wants it, because the duck measures only while it is watched.
    static let key = "cameraDepth"
    var field: DepthField
    var wash: CGImage?
    /// They say their distance themselves, so there is no other number on them.
    var tags: TagReading?
    /// "Look" is there at the picked ones.
    var looks: Bool
    /// What can be seen of the picture, the part of that with nothing over it, and what else lies there.
    var room, free: CGRect
    var taken: [CGRect]
    @Environment(AppModel.self) private var model
    @ScaledMetric(relativeTo: .caption) private var least = 12.0
    @ScaledMetric(relativeTo: .caption2) private var line = 13.4
    @ScaledMetric(relativeTo: .footnote) private var high = 28.0
    private static let blue = Color(hex: 0x1C4DFF), ink = Color(hex: 0x101312)

    var body: some View {
        let draft = model.chat.draft
        Canvas { canvas, size in
            if let wash { canvas.draw(Image(decorative: wash, scale: 1).interpolation(.medium), in: CGRect(origin: .zero, size: size)) }
            let font = max(size.width / 44, least)
            let covered = tags.map { $0.covered(in: size, room: room, free: free, line: line, high: looks ? high : nil, picked: Set(TagMention.picked(draft, among: $0.tags).map(\.id))) } ?? []
            for mark in field.marks(in: size, font: font, room: free, taken: taken + covered) {
                let words = canvas.resolve(Text(MapLength.words(mark.mm / 1000)).font(.system(size: font, weight: .semibold)).monospacedDigit().foregroundStyle(.white))
                let wide = words.measure(in: size).width + font * 0.9, tall = font * 1.64
                let pill = CGRect(x: mark.at.x - wide / 2, y: mark.at.y - tall / 2, width: wide, height: tall)
                canvas.fill(Path(roundedRect: pill, cornerRadius: tall / 2), with: .color(mark.isNearest ? Self.blue : Self.ink.opacity(0.62)))
                canvas.draw(words, at: mark.at)
            }
        }
        .allowsHitTesting(false).accessibilityHidden(true)
    }
}

/// What is drawn on the picture, in one slim row over it.
struct CameraRow: View {
    var id: String
    /// This duck has a distance sensor, and the person may see what it measures.
    var measures: Bool
    @AppStorage(CameraTags.key) private var tags = true
    @AppStorage(CameraSights.key) private var things = true
    @AppStorage(DepthLayer.key) private var depth = false
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let feed = VideoFeed.shared(id, on: flock.api)
        let blind = feed.refusesTags ? "This dashboard is too old to show AprilTags." : feed.isBlindToTags ? "The dashboard cannot read AprilTags now." : nil
        HStack(spacing: 3) {
            choice("AprilTags", on: tags && blind == nil) { if let blind { model.say(blind) } else { tags.toggle() } }
                .accessibilityHint(blind ?? "")
            choice("Objects", on: things) { things.toggle() }.accessibilityHint("Frames what it recognises")
            if measures { choice("Depth", on: depth) { depth.toggle() }.accessibilityHint("Shows how far away things are") }
        }
        .padding(.horizontal, 3)
        // Slim to look at, and still as tall as a finger needs.
        .background { Color.clear.glassEffect(.regular.tint(Theme.pane), in: .capsule).padding(.vertical, 5) }
    }
    private func choice(_ name: String, on: Bool, act: @escaping () -> Void) -> some View {
        Button(action: act) {
            Text(name).font(.footnote.weight(.semibold)).lineLimit(1).fixedSize()
                .foregroundStyle(on ? AnyShapeStyle(Theme.onGreen) : AnyShapeStyle(.white))
                .padding(.horizontal, 10).frame(maxHeight: .infinity)
                .background { if on { Capsule().fill(Theme.green) } }
                .padding(.vertical, 8).frame(minHeight: 44).fixedSize(horizontal: false, vertical: true)
                .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
    }
}
