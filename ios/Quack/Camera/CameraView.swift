import QuackKit
import SwiftUI

/// What the duck sees, live. Says so when the picture is missing or old. Any number of views share one connection.
struct CameraView: View {
    var duck: Duck
    /// Frames around what the duck recognised.
    var boxes = true
    /// Tap a point to look there.
    var aims = false
    /// True while a picture younger than a second is shown. Driving by camera depends on it.
    var fresh: Binding<Bool> = .constant(false)
    /// Room to keep free of the picture, for controls that float over it.
    var insets = EdgeInsets()
    /// The one big picture of a screen: it shows AprilTags and distances, lets a tap pick a tag, and can float in iOS's own window.
    var main = false
    /// Offers "Look for" on the picture, for a screen without a menu for it. True opens `lookFor`.
    var looksFor: Binding<Bool>?
    /// Where something lies over the picture from below, and what else does, in this view's own points.
    var floor: CGFloat?
    var covers: [CGRect] = []
    @AppStorage(CameraTags.key) private var tags = true
    @AppStorage(DepthLayer.key) private var depth = false
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.scenePhase) private var phase

    /// A simulated duck has no camera of its own.
    static func exists(on duck: Duck) -> Bool { duck.isReal || duck.camera }

    var body: some View {
        let feed = VideoFeed.shared(duck.id, on: flock.api), exists = Self.exists(on: duck)
        // Only a real duck has the sensor. What it measures is part of the map, which a guest may not see.
        let canMeasure = main && exists && duck.isReal && model.settings?.can("map") == true, measures = canMeasure && depth && phase != .background
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                Color(hex: 0x101312)
                if exists {
                    CameraFrames(feed: feed, duck: duck, boxes: boxes, aims: aims, main: main, tags: main && tags, canMeasure: canMeasure, measures: measures, looksFor: main ? looksFor : nil, floor: floor, covers: covers, insets: insets, size: geo.size)
                } else { CameraMessage(kind: .none, duck: duck, insets: insets, size: geo.size) }
            }
            // A picture cropped to fill is wider than this view and has its own offset, so it must not be centred as well.
            .frame(width: geo.size.width, height: geo.size.height, alignment: .topLeading)
            .clipped()
        }
        .environment(\.colorScheme, .dark)
        .task(id: "\(duck.id) \(exists) \(phase == .background)") {
            guard exists, phase != .background else { return }
            await feed.hold()
        }
        .task(id: "\(duck.id) \(exists && main && tags && phase != .background)") {
            guard exists, main, tags, phase != .background else { return }
            await feed.readTags()
        }
        .task(id: measures) {
            guard measures else { return }
            // Each view for itself: another one may still be on its way out.
            let place = "camera " + UUID().uuidString
            flock.watch(place, .depth)
            while !Task.isCancelled { try? await Task.sleep(for: .seconds(3600)) }
            flock.watch(place, nil)
        }
        .onChange(of: exists && feed.state == .fresh, initial: true) { _, now in fresh.wrappedValue = now }
        .onDisappear { fresh.wrappedValue = false }
        .onChange(of: phase) { _, now in if main { CameraFloat.shared.phase(now) } }
    }
}

private struct CameraFrames: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.verticalSizeClass) private var height
    var feed: VideoFeed
    var duck: Duck
    var boxes, aims, main, tags, canMeasure, measures: Bool
    var looksFor: Binding<Bool>?
    var floor: CGFloat?
    var covers: [CGRect]
    var insets: EdgeInsets
    var size: CGSize
    /// The switch for what it recognises. For every picture on this phone, the small ones too.
    @AppStorage(CameraSights.key) private var things = true
    @State private var ring: Ring?
    @State private var aimed = Date.distantPast
    @State private var picks = 0
    @State private var depths = DepthTrail()
    /// How large the switches over the picture are.
    @State private var row = CGSize.zero
    private struct Ring: Equatable { let id = UUID(); var at: CGPoint }

    var body: some View {
        ZStack(alignment: .topLeading) {
            if let frame = feed.frame {
                let place = CameraPlace.rect(aspect: frame.aspect, in: size, insets: insets), old = feed.state != .fresh
                let room = CGRect(origin: .zero, size: place.size).intersection(CGRect(x: -place.minX, y: -place.minY, width: size.width, height: size.height))
                let corner = corner(place), free = free(of: room, place)
                let taken = (covers + [CGRect(origin: corner, size: row)]).map { $0.offsetBy(dx: -place.minX, dy: -place.minY) }
                let far = measures && !old ? depths.measured(duck.live.depth?.seen, of: duck.id, aspect: frame.aspect) : nil
                CameraPicture(image: frame.glow, soft: true).overlay(.black.opacity(0.45))
                ZStack {
                    if main, CameraFloat.isSupported, !CameraFloat.isTest { CameraFloatLayer(duck: duck, feed: feed) }
                    CameraPicture(image: frame.image)
                    if main, CameraFloat.isTest { CameraFloatLayer(duck: duck, feed: feed) }
                    if let far {
                        DepthLayer(field: far.field, wash: far.wash, tags: tags ? frame.tags : nil, looks: aims && duck.free, room: room, free: free,
                                   taken: taken)
                            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
                    }
                    if boxes, !old { CameraSights(duck: duck, things: things, depth: far?.field, room: room, taken: taken, tags: tags ? frame.tags : nil) }
                }
                .frame(width: place.width, height: place.height)
                .overlay { if let ring { AimRing().position(ring.at).id(ring.id) } }
                .contentShape(.rect)
                .gesture(SpatialTapGesture().onEnded { tapped(at: $0.location, in: place.size) }, isEnabled: aims || tags)
                .saturation(old ? 0.15 : 1).overlay(.black.opacity(old ? 0.45 : 0))
                .offset(x: place.minX, y: place.minY)
                .accessibilityElement()
                .accessibilityLabel(label(far?.field))
                .accessibilityActions {
                    if aims {
                        Button("Look left") { aim(-0.6, 0, frame.aspect) }
                        Button("Look right") { aim(0.6, 0, frame.aspect) }
                        Button("Look up") { aim(0, -0.6, frame.aspect) }
                        Button("Look down") { aim(0, 0.6, frame.aspect) }
                    }
                }
                if tags, !old, let reading = frame.tags {
                    CameraTags(reading: reading, size: place.size, room: room, far: measures, pick: pick)
                        .frame(width: place.width, height: place.height).offset(x: place.minX, y: place.minY)
                    // Only while a tap beside the tag would turn the head too.
                    if aims, duck.free {
                        ZStack { TagLooks(reading: reading, size: place.size, room: room, free: free, far: measures) { look(at: $0, of: reading, in: place.size) } }
                            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
                            .frame(width: place.width, height: place.height).offset(x: place.minX, y: place.minY)
                    }
                }
                if main {
                    tools.frame(maxWidth: wide(from: corner), alignment: .topLeading).offset(x: corner.x, y: corner.y)
                }
                if old { CameraMessage(kind: .old(frame.date), duck: duck, insets: insets, size: size) }
            } else {
                CameraMessage(kind: flock.connection != .connecting && (feed.state == .gone || !duck.online) ? .gone : .waiting, duck: duck, insets: insets, size: size)
            }
        }
        .animation(.easeOut(duration: 0.25), value: feed.state)
        .haptic(.selection, trigger: picks)
        #if DEBUG
        // -pick 198,42 picks these tags as a finger would.
        .task(id: main) {
            guard main, model.chat.draft.isEmpty, let wanted = UserDefaults.standard.string(forKey: "pick") else { return }
            for id in wanted.split(separator: ",").compactMap({ Int($0) }) {
                for _ in 0..<80 where feed.frame?.tags == nil { try? await Task.sleep(for: .milliseconds(100)) }
                if let tag = feed.frame?.tags?.tags.first(where: { $0.id == id }) { pick(tag) }
            }
        }
        #endif
    }
    /// Where the switches begin. While driving with the phone held sideways, the bar with Stop lies over the top of the picture.
    private var top: CGFloat { aims && looksFor == nil && height == .compact ? 54 : 0 }
    private func corner(_ place: CGRect) -> CGPoint { CGPoint(x: max(place.minX, insets.leading) + 10, y: max(place.minY, insets.top) + top + 10) }
    /// As far as the small picture, when that lies beside them.
    private func wide(from corner: CGPoint) -> CGFloat {
        max(44, (covers.filter { $0.minX > corner.x && $0.minY < corner.y + 44 && $0.maxY > corner.y }.map(\.minX).min() ?? size.width) - corner.x - 8)
    }
    /// What nothing lies over from above or below.
    private func free(of room: CGRect, _ place: CGRect) -> CGRect {
        let up = max(room.minY, max(insets.top, top) - place.minY)
        return CGRect(x: room.minX, y: up, width: room.width, height: max(0, min(room.maxY, (floor ?? size.height) - place.minY) - up))
    }
    private var tools: some View {
        VStack(alignment: .leading, spacing: 4) {
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) { CameraRow(id: duck.id, measures: canMeasure); round }
                VStack(alignment: .leading, spacing: 4) { CameraRow(id: duck.id, measures: canMeasure); HStack(spacing: 8) { round } }
                // Large words beside a small picture: the row scrolls instead of going under it.
                VStack(alignment: .leading, spacing: 4) {
                    ScrollView(.horizontal) { CameraRow(id: duck.id, measures: canMeasure) }.scrollIndicators(.hidden).fixedSize(horizontal: false, vertical: true).clipShape(.capsule)
                    HStack(spacing: 8) { round }
                }
            }
            if measures, let note = duck.live.depthNote {
                Text(note).font(.caption.weight(.medium)).foregroundStyle(.white).padding(.horizontal, 10).padding(.vertical, 5).glassEffect(.regular.tint(Theme.pane), in: .rect(cornerRadius: 13))
            }
        }
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        .onGeometryChange(for: CGSize.self) { $0.size } action: { row = $0 }
    }
    @ViewBuilder private var round: some View {
        CameraFloatButton()
        if let looksFor { LookForButton(duck: duck, looksFor: looksFor, onPicture: true) }
    }
    private func label(_ depth: DepthField?) -> String {
        let sees = duck.live.shownBoxes.map(\.label)
        return "Live view from \(duck.name). " + (sees.isEmpty ? "Nothing recognised." : "It sees \(sees.joined(separator: ", ")).")
            + (depth.map { " The nearest thing in the picture is \(MapLength.words($0.nearest / 1000)) away." } ?? "")
    }
    /// On a tag, or as near to it as a finger goes, a tap picks the tag. Everywhere else the head looks there.
    private func tapped(at point: CGPoint, in size: CGSize) {
        if tags, feed.state == .fresh, let reading = feed.frame?.tags {
            let scale = size.width / reading.size.width
            if let tag = reading.tag(at: CGPoint(x: point.x / scale - 0.5, y: point.y / scale - 0.5), reach: 22 / scale) { return pick(tag) }
        }
        if aims { aim(at: point, in: size) }
    }
    private func pick(_ tag: AprilTag) { picks += 1; withAnimation(.snappy) { model.chat.pick(tag) } }
    private func look(at tag: AprilTag, of reading: TagReading, in size: CGSize) {
        let to = reading.aim(at: tag)
        if aim(to.x, to.y, to.aspect) { ring = Ring(at: CGPoint(x: (to.x + 1) / 2 * size.width, y: (to.y + 1) / 2 * size.height)) }
    }
    private func aim(at point: CGPoint, in size: CGSize) {
        let x = point.x / size.width * 2 - 1, y = point.y / size.height * 2 - 1
        guard abs(x) <= 1, abs(y) <= 1, aim(x, y, size.width / size.height) else { return }
        ring = Ring(at: point)
    }
    @discardableResult private func aim(_ x: Double, _ y: Double, _ aspect: Double) -> Bool {
        guard duck.free else { model.say(flock.whyNot ?? "End the game first.", bad: true); return false }
        // The dashboard takes one look in 0.15 s.
        guard Date().timeIntervalSince(aimed) > 0.17 else { return false }
        aimed = Date()
        let id = duck.id
        model.attempt(quiet: true) { try await flock.send("aim", ["x": .number(x), "y": .number(y), "aspect": .number(aspect)], to: \.free, ids: [id]) }
        return true
    }
}

/// Where the person tapped.
private struct AimRing: View {
    @State private var shown = false
    @Environment(\.accessibilityReduceMotion) private var still
    var body: some View {
        Circle().stroke(.white, lineWidth: 2).frame(width: 46, height: 46)
            .overlay { Circle().fill(.white).frame(width: 5, height: 5) }
            .shadow(radius: 3)
            .scaleEffect(shown || still ? 1 : 1.7).opacity(shown ? 0 : 1)
            .onAppear { withAnimation(.easeOut(duration: 0.7)) { shown = true } }
            .haptic(.selection, trigger: shown)
            .allowsHitTesting(false).accessibilityHidden(true)
    }
}

/// What to say when there is no picture, or only an old one.
private struct CameraMessage: View {
    enum Kind: Equatable { case none, waiting, gone, old(Date) }
    var kind: Kind
    var duck: Duck
    var insets: EdgeInsets
    var size: CGSize
    private var small: Bool { size.width < 210 || size.height < 150 }

    var body: some View {
        Group {
            if case .old(let date) = kind {
                TimelineView(.periodic(from: date, by: 1)) { now in
                    let age = max(1, Int(now.date.timeIntervalSince(date)))
                    Label(small ? "\(age) s old" : "Picture is \(age) s old", systemImage: "clock.badge.exclamationmark")
                        .font((small ? Font.caption2 : .subheadline).weight(.semibold)).monospacedDigit().foregroundStyle(.white)
                        .padding(.horizontal, small ? 8 : 14).padding(.vertical, small ? 4 : 9)
                        .background(.black.opacity(0.6), in: .capsule)
                }
            } else {
                VStack(spacing: small ? 4 : 10) {
                    picture
                    if !small || kind == .none { Text(title).font(small ? .caption2 : .headline).fontDesign(.rounded) }
                    if !small { Text(detail).font(.subheadline).foregroundStyle(.white.opacity(0.72)).frame(maxWidth: 300) }
                }
                .foregroundStyle(.white).multilineTextAlignment(.center).padding(small ? 6 : 24)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .padding(insets)
        .frame(width: size.width, height: size.height)
        .accessibilityElement(children: .combine)
    }
    @ViewBuilder private var picture: some View {
        switch kind {
        case .none: PixelDuck().frame(width: small ? 28 : 72, height: small ? 28 : 72)
        case .waiting: ProgressView().tint(.white).controlSize(small ? .small : .large)
        default: Image(systemName: "video.slash.fill").font(small ? .body : .largeTitle).foregroundStyle(.white.opacity(0.8))
        }
    }
    private var title: LocalizedStringKey {
        switch kind {
        case .none: small ? "No camera" : "A simulated duck has no camera"
        case .waiting: "Waiting for the camera"
        default: duck.online ? "No picture" : "\(duck.name) is offline"
        }
    }
    private var detail: LocalizedStringKey {
        switch kind {
        case .none: "Its 3D twin shows everything it does."
        case .waiting: "The picture starts in a moment."
        default: duck.online ? "The duck sends no pictures now. Quack keeps trying." : "The picture comes back when the duck does."
        }
    }
}
