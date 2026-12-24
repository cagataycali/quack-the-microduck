import QuackKit
import SwiftUI

/// AprilTags over the camera picture they were read in: an outline, the arrows X, Y and Z, and the number with its name.
/// Drawn in one go, so that a new picture costs no layout.
struct CameraTags: View {
    /// The switch, remembered on this phone. On until somebody switches it off.
    static let key = "cameraTags"
    var reading: TagReading
    /// The picture's size in points, and what can be seen of it.
    var size: CGSize
    var room: CGRect
    /// Each says how far away it is.
    var far = false
    var pick: (AprilTag) -> Void
    @Environment(AppModel.self) private var model

    /// The usual colours of a tag's axes, bright enough for any picture, and those of the duck's face.
    private static let axes = [("X", Color(hex: 0xFF5A4E)), ("Y", Color(hex: 0x45E08A)), ("Z", Color(hex: 0x5CB0FF))]
    private static let shell = Color(hex: 0xFFF5D8), ink = Color(hex: 0x222322)

    var body: some View {
        let picked = TagMention.picked(model.chat.draft, among: reading.tags)
        // The clock only runs while a missed tag fades.
        TimelineView(.animation(paused: !reading.tags.contains(where: \.late))) { _ in
            Canvas { canvas, _ in draw(canvas, picked: Set(picked.map(\.id))) }
        }
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        // In a stack of their own, or each would push the next one down.
        .accessibilityChildren { ZStack { ForEach(reading.marks) { mark in voice(mark, on: picked.contains { $0.id == mark.tag.id }) } } }
        // Also what was typed by hand: the bar has to know its name when the tag is out of sight.
        .onChange(of: picked.map(\.id), initial: true) { model.chat.meet(picked) }
        .allowsHitTesting(false)
    }

    private func voice(_ mark: TagReading.Mark, on: Bool) -> some View {
        Color.clear.frame(width: 44, height: 44).position(at(mark.tag.center))
            .accessibilityElement()
            .accessibilityLabel([mark.tag.name, "tag \(mark.tag.id)", mark.tag.distance.map { String(format: "%.2f metres away", $0) }].compactMap { $0 }.joined(separator: ", "))
            .accessibilityHint(on ? "Takes it out of your message" : "Adds it to your message")
            .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
            .accessibilityAction { pick(mark.tag) }
    }

    private func at(_ p: CGPoint) -> CGPoint { reading.place(p, in: size) }

    private func draw(_ canvas: GraphicsContext, picked: Set<Int>) {
        let now = ProcessInfo.processInfo.systemUptime
        func shape(_ points: [CGPoint]) -> Path { Path { $0.addLines(points.map(at)); $0.closeSubpath() } }
        // Too small a picture for words: the outlines alone still help.
        let words = room.width > 220
        if let lane = reading.lane {
            canvas.fill(shape(lane.bar), with: .color(Theme.amber.opacity(0.2)))
            canvas.stroke(shape(lane.bar), with: .color(Theme.amber), style: .init(lineWidth: 2, dash: [6, 3]))
            canvas.fill(Path(ellipseIn: CGRect(origin: at(lane.center), size: .zero).insetBy(dx: -3, dy: -3)), with: .color(Theme.amber))
        }
        func label(_ tag: AprilTag) -> GraphicsContext.ResolvedText {
            canvas.resolve(Text(tag.label(far: far)).font(.caption2.weight(.bold)).monospacedDigit()
                .foregroundStyle(picked.contains(tag.id) ? Theme.onGreen : Self.shell))
        }
        let texts = words ? reading.tags.map(label) : []
        let places = TagLabels.places(reading.outlines(in: size),
                                      sizes: texts.map { let size = $0.measure(in: room.size); return CGSize(width: size.width + 10, height: size.height + 4) }, in: room)
        for (i, tag) in reading.tags.enumerated() {
            var c = canvas
            if tag.late { let gone = min(1, (now - tag.at) / TagReading.hold); c.opacity = 1 - gone * gone }
            let on = picked.contains(tag.id), outline = shape(tag.corners)
            if on { c.fill(outline, with: .color(Theme.green.opacity(0.3))) }
            c.stroke(outline, with: .color(Self.ink.opacity(0.55)), style: .init(lineWidth: on ? 6 : 5, lineJoin: .round))
            c.stroke(outline, with: .color(on ? Theme.green : Self.shell), style: .init(lineWidth: on ? 3.5 : 2.5, lineJoin: .round))
            for (tip, axis) in zip(tag.axes ?? [], Self.axes) { arrow(c, from: at(tag.center), to: at(tip), axis.0, axis.1, words: words) }
            guard words else { continue }
            c.fill(Path(roundedRect: places[i], cornerRadius: 6), with: .color(on ? Theme.green : Self.ink.opacity(0.72)))
            c.draw(texts[i], at: CGPoint(x: places[i].midX, y: places[i].midY))
        }
    }
    private func arrow(_ c: GraphicsContext, from: CGPoint, to: CGPoint, _ name: String, _ color: Color, words: Bool) {
        let long = hypot(to.x - from.x, to.y - from.y)
        guard long >= 1 else { return }
        let x = (to.x - from.x) / long, y = (to.y - from.y) / long, head = min(long / 2, 6)
        func wing(_ side: Double) -> CGPoint { CGPoint(x: to.x - head * (x + side * y * 0.6), y: to.y - head * (y - side * x * 0.6)) }
        let line = Path { $0.addLines([from, to]); $0.addLines([wing(1), to, wing(-1)]) }
        c.stroke(line, with: .color(Self.ink.opacity(0.55)), style: .init(lineWidth: 4.5, lineCap: .round, lineJoin: .round))
        c.stroke(line, with: .color(color), style: .init(lineWidth: 2.2, lineCap: .round, lineJoin: .round))
        guard words else { return }
        var letter = c
        letter.addFilter(.shadow(color: Self.ink, radius: 1))
        letter.draw(Text(name).font(.system(size: 11, weight: .heavy)).foregroundStyle(color), at: CGPoint(x: to.x + x * 8, y: to.y + y * 8))
    }
}

private extension TagReading {
    /// Two tags can have the same number.
    struct Mark: Identifiable { var id: String; var tag: AprilTag }
    var marks: [Mark] {
        tags.enumerated().map { i, tag in Mark(id: "\(tag.id)-\(tags[..<i].count { $0.id == tag.id })", tag: tag) }
    }
    /// A pixel's coordinates are those of its middle.
    func place(_ p: CGPoint, in picture: CGSize) -> CGPoint {
        let scale = picture.width / size.width
        return CGPoint(x: (p.x + 0.5) * scale, y: (p.y + 0.5) * scale)
    }
    func outlines(in picture: CGSize) -> [[CGPoint]] {
        tags.map { ($0.corners.isEmpty ? [$0.center] : $0.corners).map { place($0, in: picture) } }
    }
    /// As tall and about as wide as the labels that are drawn. `line`: how tall their letters are.
    func names(in picture: CGSize, room: CGRect, line: Double, far: Bool) -> [CGRect] {
        TagLabels.places(outlines(in: picture), sizes: tags.map { CGSize(width: Double($0.label(far: far).count) * line * 0.55 + 10, height: line + 4) }, in: room)
    }
    /// The buttons at the picked tags. `high`: how tall they look.
    func looks(_ picked: Set<Int>, names: [CGRect], high: Double, in picture: CGSize, free: CGRect) -> [(mark: Mark, place: CGRect)] {
        let on = tags.indices.filter { picked.contains(tags[$0].id) }, shapes = outlines(in: picture), marks = marks
        let places = TagLabels.buttons(on.map { shapes[$0] }, labels: on.map { names[$0] }, size: CGSize(width: high * 2.2, height: max(44, high)), in: free)
        return zip(on, places).map { (marks[$0], $1) }
    }
}
extension TagReading {
    /// What the tags with their arrows, names and buttons cover. `high`: how tall a button looks, or nil without them.
    func covered(in picture: CGSize, room: CGRect, free: CGRect, line: Double, high: Double?, picked: Set<Int>) -> [CGRect] {
        let names = names(in: picture, room: room, line: line, far: true)
        let marks = zip(tags, names).map { tag, name in
            (tag.corners + (tag.axes ?? []) + [tag.center]).map { place($0, in: picture) }.reduce(name) { $0.union(CGRect(origin: $1, size: .zero)) }
        }
        return marks + (high.map { looks(picked, names: names, high: $0, in: picture, free: free).map(\.place) } ?? [])
    }
}

extension TagReading {
    /// The tags themselves and their names, without the arrows, which are thin enough to stay in sight behind a word.
    func solid(in picture: CGSize, room: CGRect, line: Double, far: Bool) -> [CGRect] {
        outlines(in: picture).map { $0.dropFirst().reduce(CGRect(origin: $0[0], size: .zero)) { $0.union(CGRect(origin: $1, size: .zero)) } }
            + names(in: picture, room: room, line: line, far: far)
    }
}

/// "Look" at each picked tag turns the head there. A press on the tag itself only writes it into the message.
struct TagLooks: View {
    var reading: TagReading
    var size: CGSize
    var room: CGRect
    /// The part of it with nothing over it, where a finger comes through.
    var free: CGRect
    var far = false
    var look: (AprilTag) -> Void
    @Environment(AppModel.self) private var model
    @ScaledMetric(relativeTo: .caption2) private var line = 13.4
    @ScaledMetric(relativeTo: .footnote) private var high = 28.0
    var body: some View {
        let picked = Set(TagMention.picked(model.chat.draft, among: reading.tags).map(\.id))
        let names = reading.names(in: size, room: room, line: line, far: far)
        ForEach(reading.looks(picked, names: names, high: high, in: size, free: free), id: \.mark.id) { mark, place in
            Button { look(mark.tag) } label: {
                Text("Look").font(.footnote.weight(.bold)).foregroundStyle(Theme.onGreen).fixedSize()
                    .frame(width: place.width, height: high).background(Theme.green, in: .capsule)
                    .frame(width: place.width, height: place.height).contentShape(.rect)
            }
            .buttonStyle(.plain)
            .accessibilityLabel("Look at " + mark.tag.label).accessibilityHint("Turns the head there")
            .position(x: place.midX, y: place.midY)
        }
    }
}

/// The tags in the draft, and the way to the agent. Empty while none is picked.
struct TagBar: View {
    /// The duck's name.
    var name: String
    @Environment(AppModel.self) private var model
    var body: some View {
        let picked = model.chat.picked
        ZStack {
            if !picked.isEmpty {
                let names = picked.map(\.title).joined(separator: ", ")
                // With large text, or beside something else, the names have a line of their own.
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 10) { title(names, least: 84); buttons }.padding(.leading, 16).padding(.vertical, 2)
                    VStack(alignment: .leading, spacing: 0) { title(names, least: 0).padding(.top, 8).padding(.trailing, 12); buttons }.padding(.leading, 12).padding(.bottom, 4)
                }
                .padding(.trailing, 4)
                .glassEffect(.regular.tint(Theme.pane), in: .rect(cornerRadius: 24))
                .transition(.opacity.combined(with: .scale(scale: 0.96)))
            }
        }
        .animation(.snappy, value: picked.isEmpty)
        .frame(maxWidth: 460)
    }
    private func title(_ names: String, least: CGFloat) -> some View {
        Text(names).font(.subheadline.weight(.medium)).lineLimit(1)
            .frame(minWidth: 0, idealWidth: least, maxWidth: .infinity, alignment: .leading).accessibilityLabel("Picked: " + names)
    }
    private var buttons: some View {
        HStack(spacing: 2) {
            Button { model.write() } label: { Text("Ask \(name)").font(.subheadline.weight(.semibold)).lineLimit(1) }
                .buttonStyle(.glassProminent).frame(minHeight: 44)
            Button { withAnimation(.snappy) { model.chat.unpick() } } label: {
                Image(systemName: "xmark").font(.footnote.weight(.bold)).foregroundStyle(.secondary).frame(width: 44, height: 44).contentShape(.rect)
            }
            .buttonStyle(.plain).accessibilityLabel("Take all tags out of your message")
        }
        .layoutPriority(1)
    }
}
