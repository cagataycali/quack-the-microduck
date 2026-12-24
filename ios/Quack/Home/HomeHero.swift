import QuackKit
import SwiftUI

/// The duck in 3D and what it sees: one large, the other small in a corner. A tap on the small one swaps them.
/// What the duck does now floats over both.
struct HomeHero: View {
    enum Side: String { case twin, camera }
    var id: String
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @AppStorage("homeSide") private var side = Side.twin
    @AppStorage("homeCorner") private var corner = HomeCorner.bottomTrailing
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.dynamicTypeSize) private var type
    @State private var seen = true
    @State private var looksFor = false
    /// How high the chips on the picture are, or the bar for picked tags in their place.
    @State private var foot: CGFloat = 0
    /// How high the row at the very bottom is. The small picture stands above it.
    @State private var row: CGFloat = 32
    /// How much the favourites and the agents take.
    private static let below: CGFloat = 246

    var body: some View {
        let _ = meter("hero")
        let duck = flock.calm.duck(id), feed = VideoFeed.shared(id, on: flock.api)
        // Without a picture the 3D duck is the large one, whatever was chosen: a black page helps nobody.
        let sees = duck.map(CameraView.exists) ?? false
        let shows = sees && feed.state != .gone && (feed.frame != nil || duck?.live.online == true)
        let large = side == .camera && shows ? Side.camera : .twin
        GeometryReader { geo in
            let small = HomeCorner.size(in: geo.size, camera: large == .twin, seen: sees), corners = CGSize(width: geo.size.width, height: geo.size.height - row)
            ZStack(alignment: .topLeading) {
                if let duck {
                    HomePane(big: large == .twin, small: small, corner: $corner, room: geo.size, corners: corners, label: "Show \(duck.name) in 3D large", tap: swap) {
                        Moving(id: id) { TwinView(duck: $0, interactive: large == .twin, headroom: large == .twin ? HomeCorner.top : 0) }
                            .overlay(alignment: .bottom) { if large == .twin { HomeFade() } }
                    }
                    HomePane(big: large == .camera, small: small, corner: $corner, room: geo.size, corners: corners, label: sees ? "Show the camera large" : "Camera", tap: { shows ? swap() : explain(duck) }) {
                        // Off the screen nobody needs the pictures, so the duck does not send them. A floating window goes on by itself.
                        if seen {
                            Moving(id: id) { CameraView(duck: $0, boxes: large == .camera, aims: large == .camera, insets: large == .camera ? corner.insets(small, in: geo.size) : .init(), main: large == .camera, looksFor: $looksFor, floor: geo.size.height - foot - 20, covers: large == .camera ? [corner.place(small, in: corners)] : []) }
                                .overlay(alignment: .top) { if large == .camera { HomeRoof() } }
                        } else { Color.black }
                    }
                }
            }
            .overlay(alignment: corner == .bottomLeading ? .bottomTrailing : .bottomLeading) {
                let side: Alignment = corner == .bottomLeading ? .trailing : .leading, low = corner == .bottomLeading || corner == .bottomTrailing
                // Beside the small picture, never under it, and below that a row for the whole width.
                HomeFoot(id: id, name: large == .camera ? duck?.name : nil, side: side, beside: max(120, geo.size.width - 40 - (low ? small.width + 12 : 0)), row: $row)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { foot = $0 }
                    .padding(.horizontal, 20).padding(.bottom, 12)
            }
        }
        // Also when the camera goes away by itself.
        .animation(still ? nil : Self.swapping, value: large)
        // As large as leaves room for the favourites and the agents below, so that nothing has to be scrolled for.
        .containerRelativeFrame(.vertical) { height, _ in
            type.isAccessibilitySize ? min(660, max(320, height * 0.48)) : min(760, max(280, height * 0.5, height - Self.below))
        }
        .clipped()
        .overlay(alignment: .top) { HomeLink().padding(.top, 108) }
        .onScrollVisibilityChange(threshold: 0.05) { seen = $0 }
        .haptic(.selection, trigger: side)
        .lookFor(id, isPresented: $looksFor)
        #if DEBUG
        // -swaps YES swaps slowly and again and again, so that a still picture shows the way between.
        .task {
            guard UserDefaults.standard.bool(forKey: "swaps") else { return }
            while (try? await Task.sleep(for: .seconds(5))) != nil { swap() }
        }
        #endif
    }
    private static var swapping: Animation {
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "swaps") { return .linear(duration: 5) }
        #endif
        return .snappy(duration: 0.42)
    }
    private func swap() { side = side == .twin ? .camera : .twin }
    private func explain(_ duck: Duck) {
        model.say(!duck.isReal ? "A simulated duck has no camera." : duck.live.online ? "\(duck.name) sends no pictures now." : "\(duck.name) is offline.")
    }
}

/// What the duck does now and how it is, or the picked tags in their place: further up they would lie over the next tag
/// to pick. A view of its own, because it looks at every letter of the draft.
private struct HomeFoot: View {
    var id: String
    /// The duck's, while its camera is the large picture.
    var name: String?
    var side: Alignment
    var beside: CGFloat
    @Binding var row: CGFloat
    @Environment(AppModel.self) private var model
    var body: some View {
        if let name, !model.chat.picked.isEmpty { TagBar(name: name).dynamicTypeSize(...DynamicTypeSize.xxLarge).frame(maxWidth: beside, alignment: side) }
        else {
            VStack(alignment: side.horizontal, spacing: 12) {
                HomeNow(id: id).frame(maxWidth: beside, alignment: side)
                HomeFacts(id: id).onGeometryChange(for: CGFloat.self) { $0.size.height } action: { row = $0 }
            }
        }
    }
}

/// Where the small picture lies. It is remembered.
enum HomeCorner: String, CaseIterable {
    case topLeading, topTrailing, bottomLeading, bottomTrailing
    /// Below the toolbar.
    static let top: CGFloat = 88
    static func size(in room: CGSize, camera: Bool, seen: Bool) -> CGSize {
        let width = min(220, max(112, room.width * 0.29))
        // A duck without a camera needs only a word about it.
        if camera, !seen { return CGSize(width: 92, height: 69) }
        return camera ? CGSize(width: width, height: width * 0.75) : CGSize(width: width * 0.86, height: width)
    }
    func middle(_ size: CGSize, in room: CGSize) -> CGPoint {
        let left = self == .topLeading || self == .bottomLeading, up = self == .topLeading || self == .topTrailing
        return CGPoint(x: left ? 20 + size.width / 2 : room.width - 20 - size.width / 2, y: up ? Self.top + 22 + size.height / 2 : room.height - 20 - size.height / 2)
    }
    func place(_ size: CGSize, in room: CGSize) -> CGRect {
        let middle = middle(size, in: room)
        return CGRect(x: middle.x - size.width / 2, y: middle.y - size.height / 2, width: size.width, height: size.height)
    }
    /// Keeps the camera's own button clear of the toolbar and of the small picture.
    /// A picture that is too low for the room stands on its floor, with what is left over above it, under the bar.
    func insets(_ small: CGSize, in size: CGSize) -> EdgeInsets {
        let bar = Self.top + 12, left = size.height - size.width * 0.75, stands = size.width / size.height < 0.97 && left > bar
        return EdgeInsets(top: stands ? left : bar, leading: self == .topLeading ? small.width + 20 : 0, bottom: 0, trailing: 0)
    }
    static func nearest(_ point: CGPoint, _ size: CGSize, in room: CGSize) -> HomeCorner {
        allCases.min { a, b in
            let p = a.middle(size, in: room), q = b.middle(size, in: room)
            return hypot(p.x - point.x, p.y - point.y) < hypot(q.x - point.x, q.y - point.y)
        }!
    }
}

/// One of the two pictures. It keeps living while it grows or shrinks, so nothing reconnects or loads again.
private struct HomePane<Content: View>: View {
    var big: Bool
    var small: CGSize
    @Binding var corner: HomeCorner
    var room: CGSize
    /// The part of it whose corners the small picture has.
    var corners: CGSize
    var label: String
    var tap: () -> Void
    @ViewBuilder var content: Content
    @State private var moved = CGSize.zero
    @State private var held = false
    @Environment(\.accessibilityReduceMotion) private var still

    var body: some View {
        let size = big ? room : small, middle = big ? CGPoint(x: room.width / 2, y: room.height / 2) : corner.middle(small, in: corners)
        let shape = RoundedRectangle(cornerRadius: big ? 0 : 20, style: .continuous)
        content
            // The small picture cannot grow with the text; VoiceOver has its own words for it.
            .dynamicTypeSize(...(big ? DynamicTypeSize.accessibility5 : .large))
            .frame(width: size.width, height: size.height)
            .clipShape(shape)
            .overlay { shape.strokeBorder(.white.opacity(big ? 0 : 0.35), lineWidth: 1) }
            .overlay {
                if !big {
                    // Lies over the picture, so that a finger moves the small picture and not what is in it.
                    Color.clear.contentShape(shape)
                        .onTapGesture(perform: tap)
                        .highPriorityGesture(drag)
                        .accessibilityElement()
                        .accessibilityLabel(label)
                        .accessibilityAddTraits(.isButton)
                        .accessibilityAction(.default, tap)
                        .accessibilityAction(named: "Move to the next corner") { corner = HomeCorner.allCases[(HomeCorner.allCases.firstIndex(of: corner)! + 1) % 4] }
                }
            }
            .shadow(color: .black.opacity(big ? 0 : 0.22), radius: held ? 18 : 10, y: held ? 8 : 4)
            .scaleEffect(held && !still ? 1.05 : 1)
            .position(x: middle.x + (big ? 0 : moved.width), y: middle.y + (big ? 0 : moved.height))
            .zIndex(big ? 0 : 2)
    }
    private var drag: some Gesture {
        // Measured on the screen: in its own space the picture would move away under the finger and follow only half the way.
        DragGesture(minimumDistance: 8, coordinateSpace: .global)
            .onChanged { moved = $0.translation; if !held { withAnimation(.snappy) { held = true } } }
            .onEnded { end in
                let from = corner.middle(small, in: corners), to = CGPoint(x: from.x + end.predictedEndTranslation.width, y: from.y + end.predictedEndTranslation.height)
                withAnimation(.snappy) { corner = .nearest(to, small, in: corners); moved = .zero; held = false }
            }
    }
}

/// Keeps the clock and the buttons readable over any picture.
private struct HomeRoof: View {
    var body: some View {
        LinearGradient(colors: [Theme.stage.opacity(0.85), Theme.stage.opacity(0)], startPoint: .top, endPoint: .bottom).frame(height: 120).allowsHitTesting(false)
    }
}

/// Lets the studio's floor run out into the page.
struct HomeFade: View {
    var body: some View {
        LinearGradient(colors: [Theme.stage.opacity(0), Theme.stage], startPoint: .top, endPoint: .bottom).frame(height: 34).allowsHitTesting(false)
    }
}

/// Says that the link broke, once that has lasted long enough to matter.
private struct HomeLink: View {
    @Environment(Flock.self) private var flock
    @State private var late = false
    var body: some View {
        let lost = flock.connection != .open
        ZStack {
            if lost, late {
                Label("Reconnecting. This is not live.", systemImage: "wifi.exclamationmark")
                    .font(.footnote.weight(.medium)).foregroundStyle(Theme.ink)
                    .padding(.horizontal, 14).padding(.vertical, 9)
                    .glassEffect(.regular, in: .capsule)
                    .transition(.opacity)
            }
        }
        .task(id: lost) {
            guard lost else { late = false; return }
            try? await Task.sleep(for: .seconds(1.5))
            if !Task.isCancelled { withAnimation { late = true } }
        }
    }
}

// MARK: Now

/// What it does and notices, as small pills. Each leads to where one can do something about it.
private struct HomeNow: View {
    var id: String
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let _ = meter("now")
        let duck = flock.duck(id)
        HomePills(doings: pills(duck), canEnd: duck.map { $0.live.online && !$0.live.games.isEmpty } ?? false).equatable()
    }
    private func pills(_ duck: Duck?) -> [Doing] {
        var all = duck?.doings(calls: flock.calls, working: flock.working) ?? []
        if model.voice.isOn { all.removeAll { $0.kind == .call }; all.insert(Doing(.call, "On a call with you"), at: 0) }
        // What it sees stands on the camera picture, and would cover the duck here.
        return Array(all.filter { $0.kind != .sees }.prefix(2))
    }
}
private struct HomePills: View, Equatable {
    var doings: [Doing]
    var canEnd: Bool
    static func == (a: Self, b: Self) -> Bool { a.doings == b.doings && a.canEnd == b.canEnd }
    @Environment(AppModel.self) private var model
    var body: some View {
        GlassEffectContainer(spacing: 8) {
            VStack(alignment: .leading, spacing: 8) { ForEach(doings) { pill($0) } }
        }
        .animation(.snappy, value: doings.map(\.id))
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }
    private func pill(_ doing: Doing) -> some View {
        HStack(spacing: 10) {
            Button { goal(doing).map(model.go) } label: {
                HStack(spacing: 9) {
                    if let progress = doing.progress {
                        Gauge(value: progress) {}.gaugeStyle(.accessoryCircularCapacity).tint(Theme.green).scaleEffect(0.38).frame(width: 20, height: 20)
                            .accessibilityHidden(true)
                    } else {
                        Image(systemName: symbol(doing.kind)).font(.footnote.weight(.semibold)).foregroundStyle(Theme.green).frame(minWidth: 20)
                    }
                    VStack(alignment: .leading, spacing: 0) {
                        Text(doing.title).font(.footnote.weight(.semibold)).foregroundStyle(Theme.ink)
                        if !doing.detail.isEmpty { Text(doing.detail).font(.caption2).foregroundStyle(Theme.sub).monospacedDigit().contentTransition(.numericText()) }
                    }
                    .lineLimit(1)
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain)
            .disabled(goal(doing) == nil)
            .accessibilityElement(children: .combine)
            if doing.kind == .game, canEnd {
                Button("End") { model.send("play", ["on": false], to: { $0.live.online && !$0.live.games.isEmpty }) }
                    .font(.footnote.weight(.bold)).foregroundStyle(Theme.amberText).buttonStyle(.plain)
                    .frame(minWidth: 40, minHeight: 32).contentShape(.rect)
                    .accessibilityLabel("End the game")
            }
        }
        .padding(.leading, 12).padding(.trailing, 14).padding(.vertical, 7)
        .frame(minHeight: 40)
        .glassEffect(.regular, in: .capsule)
        .transition(.blurReplace)
    }
    private func goal(_ doing: Doing) -> Screen? {
        switch doing.kind {
        case .call: .call
        case .work: .talk
        case .combo, .effect, .game, .walk: .drive
        case .recording: .telemetry
        case .sees: .map
        case .hears: .flock
        }
    }
    private func symbol(_ kind: Doing.Kind) -> String {
        switch kind {
        case .combo: "list.number"
        case .effect: "theatermasks.fill"
        case .game: "gamecontroller.fill"
        case .walk: "shoeprints.fill"
        case .call: "phone.fill"
        case .work: "sparkles"
        case .recording: "record.circle"
        case .sees: "eye.fill"
        case .hears: "dot.radiowaves.left.and.right"
        }
    }
}

// MARK: How it is

/// How the duck is, what kind of duck it is and its colour, as chips on its picture. The first one switches motion.
private struct HomeFacts: View {
    var id: String
    @Environment(Flock.self) private var flock
    var body: some View {
        let _ = meter("facts")
        if let duck = flock.calm.duck(id) {
            let connecting = flock.connection == .off || flock.connection == .connecting
            Chips(id: id, name: duck.name, mood: connecting ? "Connecting…" : duck.mood.text, warn: !connecting && duck.mood.warn, real: duck.isReal, color: duck.about.color,
                  motion: duck.canEnable ? .off : duck.live.control.holding ? .on : nil).equatable()
        }
    }
    private enum Motion { case on, off }
    private struct Chips: View, Equatable {
        var id, name, mood: String
        var warn, real: Bool
        var color: Shell
        /// Nil where there is nothing to switch.
        var motion: Motion?
        @Environment(AppModel.self) private var model
        @State private var asks = false
        static func == (a: Self, b: Self) -> Bool {
            a.id == b.id && a.name == b.name && a.mood == b.mood && a.warn == b.warn && a.real == b.real && a.color == b.color && a.motion == b.motion
        }
        var body: some View {
            HomeFlow(spacing: 5) {
                switch motion {
                case .off:
                    // A real duck may walk off a table, so a sheet asks first.
                    Button { if real { model.drive?.release(); asks = true } else { model.enable([id]) } } label: {
                        Label("Switch motion on", systemImage: "power").font(.footnote.weight(.semibold)).foregroundStyle(Theme.onGreen)
                            .padding(.horizontal, 13).frame(minHeight: 36).background(Theme.green, in: .capsule).contentShape(.capsule.inset(by: -5))
                    }
                    .buttonStyle(.plain)
                case .on:
                    Menu {
                        Button("Switch motion off", systemImage: "power") {
                            let id = id
                            model.attempt { await model.flock?.halt([id], release: true) ?? "" }
                        }
                    } label: { chip { HStack(spacing: 5) { state; Image(systemName: "chevron.down").font(.caption2.weight(.bold)).foregroundStyle(Theme.sub) } }.contentShape(.capsule.inset(by: -6)) }
                        .buttonStyle(.plain).accessibilityLabel("\(name): \(mood)").accessibilityHint("Switches motion off")
                case nil: chip { state }
                }
                chip { Label(real ? "Real duck" : "Simulated", systemImage: real ? "bird.fill" : "cube.transparent") }.accessibilityLabel(real ? "A real duck" : "A simulated duck")
                chip {
                    HStack(spacing: 6) {
                        Circle().fill(color.color).stroke(Theme.ink.opacity(0.25), lineWidth: 0.5).frame(width: 12, height: 12)
                        Text(color.name)
                    }
                }
            }
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
            .animation(.snappy, value: motion)
            .sheet(isPresented: $asks) { EnableSheet(ids: [id]) }
        }
        private var state: some View {
            Text(mood).fontWeight(.semibold).foregroundStyle(warn ? Theme.amberText : Theme.ink).contentTransition(.opacity).animation(.snappy, value: mood)
        }
        private func chip(@ViewBuilder _ text: () -> some View) -> some View {
            text().font(.footnote.weight(.medium)).foregroundStyle(Theme.ink).lineLimit(1).padding(.horizontal, 10).frame(minHeight: 32)
                // The picture behind can be as bright or as dark as it likes.
                .glassEffect(.regular.tint(Theme.pane), in: .capsule)
        }
    }
}

/// Counts how often a part is worked out again, in debug builds with `-fps YES`.
@MainActor func meter(_ name: String) {
    #if DEBUG
    StageMeter.count(name)
    #endif
}
