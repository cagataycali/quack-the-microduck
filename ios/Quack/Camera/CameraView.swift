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
    /// Offers iOS's floating window with a button on the picture. Only for the one big picture of a screen.
    var floats = false
    @Environment(Flock.self) private var flock
    @Environment(\.scenePhase) private var phase

    /// A simulated duck has no camera of its own.
    static func exists(on duck: Duck) -> Bool { duck.isReal || duck.camera }

    var body: some View {
        let feed = VideoFeed.shared(duck.id, on: flock.api), exists = Self.exists(on: duck)
        GeometryReader { geo in
            ZStack(alignment: .topLeading) {
                Color(hex: 0x101312)
                if exists {
                    CameraFrames(feed: feed, duck: duck, boxes: boxes, aims: aims, floats: floats, insets: insets, size: geo.size)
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
        .onChange(of: exists && feed.state == .fresh, initial: true) { _, now in fresh.wrappedValue = now }
        .onDisappear { fresh.wrappedValue = false }
        .onChange(of: phase) { _, now in if floats { CameraFloat.shared.phase(now) } }
    }
}

private struct CameraFrames: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var feed: VideoFeed
    var duck: Duck
    var boxes, aims, floats: Bool
    var insets: EdgeInsets
    var size: CGSize
    @State private var ring: Ring?
    @State private var aimed = Date.distantPast
    private struct Ring: Equatable { let id = UUID(); var at: CGPoint }

    var body: some View {
        ZStack(alignment: .topLeading) {
            if let frame = feed.frame {
                let place = CameraPlace.rect(aspect: frame.aspect, in: size, insets: insets), old = feed.state != .fresh
                CameraPicture(image: frame.glow, soft: true).overlay(.black.opacity(0.45))
                ZStack {
                    if floats, CameraFloat.isSupported, !CameraFloat.isTest { CameraFloatLayer(duck: duck, feed: feed) }
                    CameraPicture(image: frame.image)
                    if floats, CameraFloat.isTest { CameraFloatLayer(duck: duck, feed: feed) }
                    if boxes, !old { CameraSights(duck: duck) }
                }
                .frame(width: place.width, height: place.height)
                .overlay { if let ring { AimRing().position(ring.at).id(ring.id) } }
                .contentShape(.rect)
                .gesture(SpatialTapGesture().onEnded { aim(at: $0.location, in: place.size) }, isEnabled: aims)
                .saturation(old ? 0.15 : 1).overlay(.black.opacity(old ? 0.45 : 0))
                .offset(x: place.minX, y: place.minY)
                .accessibilityElement()
                .accessibilityLabel(label)
                .accessibilityActions {
                    if aims {
                        Button("Look left") { aim(-0.6, 0, frame.aspect) }
                        Button("Look right") { aim(0.6, 0, frame.aspect) }
                        Button("Look up") { aim(0, -0.6, frame.aspect) }
                        Button("Look down") { aim(0, 0.6, frame.aspect) }
                    }
                }
                if floats { CameraFloatButton().offset(x: max(place.minX, insets.leading) + 10, y: max(place.minY, insets.top) + 10) }
                if old { CameraMessage(kind: .old(frame.date), duck: duck, insets: insets, size: size) }
            } else {
                CameraMessage(kind: feed.state == .gone || !duck.online ? .gone : .waiting, duck: duck, insets: insets, size: size)
            }
        }
        .animation(.easeOut(duration: 0.25), value: feed.state)
    }
    private var label: String {
        "Live view from \(duck.name). " + (duck.sees.isEmpty ? "Nothing recognised." : "It sees \(duck.sees.map(\.label).joined(separator: ", ")).")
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
