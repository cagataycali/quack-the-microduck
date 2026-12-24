import QuackKit
import SwiftUI

/// Draws a decoded picture straight into a layer, so a new one costs no layout and no redraw of what is around it.
struct CameraPicture: UIViewRepresentable {
    var image: CGImage?
    /// Fills its frame and is stretched softly: for the tiny picture around the real one.
    var soft = false
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isUserInteractionEnabled = false
        view.clipsToBounds = true
        view.layer.contentsGravity = soft ? .resizeAspectFill : .resize
        view.layer.magnificationFilter = .linear
        return view
    }
    func updateUIView(_ view: UIView, context: Context) { view.layer.contents = image }
}

/// Where a picture goes in a view. It fills the view when that hides little of it; otherwise all of it stays visible.
enum CameraPlace {
    static func rect(aspect: Double, in size: CGSize, insets: EdgeInsets) -> CGRect {
        let full = CGRect(origin: .zero, size: size)
        let room = CGRect(x: insets.leading, y: insets.top, width: max(1, size.width - insets.leading - insets.trailing),
                          height: max(1, size.height - insets.top - insets.bottom))
        guard aspect > 0, size.width > 0, size.height > 0 else { return full }
        let shape = size.width / size.height
        if 1 - min(shape / aspect, aspect / shape) < 0.27 {
            let scale = max(size.width / aspect, size.height)
            return CGRect(x: (size.width - scale * aspect) / 2, y: (size.height - scale) / 2, width: scale * aspect, height: scale)
        }
        let height = min(room.width / aspect, room.height)
        return CGRect(x: room.midX - height * aspect / 2, y: room.minY + (room.height - height) / 2, width: height * aspect, height: height)
    }
}

/// Frames around what the duck recognises, or what the finder found, and marks on the ball or the dot it plays with.
struct CameraSights: View {
    /// The switch, remembered on this phone. It hides the frames here; the duck and its agents go on recognising things.
    static let key = "cameraObjects"
    var duck: Duck
    /// Off leaves only the marks of a game.
    var things = true
    /// With this, each thing says how far away it is.
    var depth: DepthField?
    /// The part of the picture in sight, and what lies over it.
    var room: CGRect?
    var taken: [CGRect] = []
    /// The tags in the same picture. Their names stay readable.
    var tags: TagReading?
    @State private var trail = BoxTrail()
    @Environment(\.dynamicTypeSize) private var type
    @ScaledMetric(relativeTo: .caption2) private var line = 13.4
    var body: some View {
        GeometryReader { geo in
            let shown = things ? trail.boxes : [], names = names(shown, in: geo.size)
            ForEach(shown) { one in
                let box = box(one.seen, in: geo.size)
                RoundedRectangle(cornerRadius: 8).stroke(Theme.amber, lineWidth: 2)
                    .shadow(color: .black.opacity(0.5), radius: 1)
                    .frame(width: box.width, height: box.height)
                    .position(x: box.midX, y: box.midY)
                    .opacity(one.late ? 0 : 1).animation(one.late ? .easeIn(duration: BoxTrail.keep) : nil, value: one.late)
            }
            ForEach(shown) { one in
                if let name = names[one.id] {
                    Text(words(one.seen)).font(.caption2.weight(.semibold)).monospacedDigit().foregroundStyle(.black).lineLimit(1).fixedSize()
                        .frame(width: name.width, height: name.height).background(Theme.amber, in: .rect(cornerRadius: 6))
                        .position(x: name.midX, y: name.midY)
                        .opacity(one.late ? 0 : 1).animation(one.late ? .easeIn(duration: BoxTrail.keep) : nil, value: one.late)
                }
            }
            mark(duck.play["ball"], radius: duck.play["ball"]["r"].double ?? 0.03, color: Color(hex: 0xD79BFF), in: geo.size)
            mark(duck.play["laser"], radius: 0.015, color: Color(hex: 0xFF5A4E), in: geo.size)
        }
        .animation(.linear(duration: 0.25), value: trail.boxes.map(\.seen))
        // Larger words would hide the picture, and the tags in it.
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .onChange(of: duck.live.shownBoxes, initial: true) { old, new in
            // Until now the old ones were there: the state only changes when something does.
            let now = ProcessInfo.processInfo.systemUptime
            trail.follow(old, now: now); trail.follow(new, now: now)
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
    private func box(_ seen: Seen, in size: CGSize) -> CGRect {
        CGRect(x: seen.box[0] * size.width, y: seen.box[1] * size.height, width: max(0, seen.box[2] - seen.box[0]) * size.width, height: max(0, seen.box[3] - seen.box[1]) * size.height)
    }
    private func words(_ seen: Seen) -> String {
        seen.label.titled + (depth?.inBox(seen.box).map { " · " + MapLength.words($0 / 1000) } ?? seen.score.map { " \(Int(near: $0 * 100))%" } ?? "")
    }
    /// Where the names go. In too small a picture for words the frames alone still help.
    private func names(_ shown: [BoxTrail.Box], in size: CGSize) -> [Int: CGRect] {
        guard size.width > 220, !shown.isEmpty else { return [:] }
        let traits = UITraitCollection(preferredContentSizeCategory: UIContentSizeCategory(min(type, .accessibility1)))
        let font = UIFont.monospacedDigitSystemFont(ofSize: UIFont.preferredFont(forTextStyle: .caption2, compatibleWith: traits).pointSize, weight: .semibold)
        let items = shown.map { one in
            let text = (words(one.seen) as NSString).size(withAttributes: [.font: font])
            return BoxNames.Item(id: one.id, box: box(one.seen, in: size), size: CGSize(width: text.width.rounded(.up) + 13, height: text.height.rounded(.up) + 4))
        }
        let room = room ?? CGRect(origin: .zero, size: size)
        return BoxNames.place(items, in: room, avoiding: taken + (tags?.solid(in: size, room: room, line: line, far: depth != nil) ?? []))
    }
    @ViewBuilder private func mark(_ thing: JSON, radius: Double, color: Color, in size: CGSize) -> some View {
        if let x = thing["at"][0].double, let y = thing["at"][1].double {
            Circle().stroke(color, lineWidth: 2.5).frame(width: radius * 2 * size.width, height: radius * 2 * size.width)
                .position(x: x * size.width, y: y * size.height)
        }
    }
}
