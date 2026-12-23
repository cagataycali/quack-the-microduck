import QuackKit
import SwiftUI

struct MapScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    enum Sight: String, CaseIterable { case map = "Map", depth = "Distances" }
    enum Corner: String, CaseIterable { case none, camera, twin }
    @State private var state = MapState()
    @State private var sight = Sight.map
    @AppStorage("mapCorner") private var corner = Corner.camera
    @State private var legend = false
    @State private var listing = false

    var body: some View {
        // Only who the duck is: how it is changes many times a second and is read further down.
        let id = flock.focusID
        TabStack(tab: .map) {
            Group {
                if let id {
                    ZStack {
                        switch sight {
                        case .map: map(id)
                        case .depth: DepthBoard(id: id)
                        }
                    }
                    .background(Theme.stage)
                } else {
                    DuckChooser(title: "One map at a time", text: "Every duck draws its own map. Choose whose to see.")
                }
            }
            .navigationTitle("Map").navigationBarTitleDisplayMode(.inline)
            .toolbar { tools(id) }
            .toolbarBackgroundVisibility(.hidden, for: .navigationBar)
        }
        .onAppear { state.opened = .now; watch() }
        .onDisappear { flock.watch("map screen", nil) }
        .onChange(of: sight) { watch() }
        .onChange(of: id) { state.picked = nil; state.framing = .whole; state.fitted = false }
        .alert(state.question?.title ?? "", isPresented: Binding { state.question != nil } set: { if !$0 { state.question = nil } }, presenting: state.question) { q in
            Button(q.yes, role: q.destructive ? .destructive : nil) { q.act() }
            Button("Cancel", role: .cancel) {}
        } message: { Text($0.text) }
        .sheet(item: $state.naming) { job in if let id { NamingSheet(id: id, job: job, state: state) } }
        .sheet(isPresented: $listing) { if let id { MapList(id: id, state: state) } }
        #if DEBUG
        .task(id: id) { await rehearse(id) }
        #endif
    }
    private func watch() { flock.watch("map screen", sight == .map ? .map : .depth) }

    // MARK: The map

    private func map(_ id: String) -> some View {
        GeometryReader { box in
            let safe = box.safeAreaInsets
            ZStack {
                MapBoard(id: id, state: state)
                    .ignoresSafeArea()
                    .onChange(of: MapViewport(size: CGSize(width: box.size.width + safe.leading + safe.trailing, height: box.size.height + safe.top + safe.bottom),
                                              top: safe.top + 56, bottom: safe.bottom + 96, leading: 18, trailing: 70), initial: true) { _, view in state.view = view }
                VStack(alignment: .leading, spacing: 10) {
                    HStack(alignment: .top) {
                        VStack(alignment: .leading, spacing: 10) {
                            MapStatusPill(id: id, since: state.opened)
                            if corner != .none { CornerPicture(id: id, corner: corner) { corner = .none } }
                        }
                        Spacer(minLength: 8)
                        sideButtons
                    }
                    Spacer(minLength: 0)
                    if legend { MapLegend(id: id, close: { withAnimation(.snappy) { legend = false } }).transition(.opacity.combined(with: .move(edge: .bottom))) }
                    else { MapRuler(camera: state.camera).transition(.opacity) }
                    if let picked = state.picked {
                        MapCard(id: id, state: state, picked: picked)
                            .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height in
                                if case .spot(let s) = picked { state.reveal(s, cardHeight: height + safe.bottom) }
                            }
                            .transition(.move(edge: .bottom).combined(with: .opacity))
                    } else {
                        MapActions(id: id, state: state).transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                }
                .padding(.horizontal, 14).padding(.top, 6).padding(.bottom, 10)
            }
        }
    }

    private var sideButtons: some View {
        GlassEffectContainer(spacing: 10) {
            VStack(spacing: 10) {
                side("Follow the duck", state.framing == .follow ? "location.fill" : "location", on: state.framing == .follow) {
                    state.framing = state.framing == .follow ? .free : .follow
                }
                side("Show the whole map", "arrow.up.left.and.arrow.down.right", on: state.framing == .whole) { state.framing = .whole }
                side("What is on the map", "list.bullet") { listing = true }
                side("What the marks mean", "questionmark", on: legend) { withAnimation(.snappy) { legend.toggle() } }
            }
        }
    }
    private func side(_ label: LocalizedStringKey, _ symbol: String, on: Bool = false, _ act: @escaping () -> Void) -> some View {
        Button(action: act) {
            Image(systemName: symbol).font(.system(size: 17, weight: .medium)).foregroundStyle(on ? Theme.green : Theme.ink)
                .contentTransition(.symbolEffect(.replace)).frame(width: 46, height: 46).contentShape(.circle)
        }
        .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle)
        .accessibilityLabel(label).accessibilityAddTraits(on ? .isSelected : [])
    }

    @ToolbarContentBuilder private func tools(_ id: String?) -> some ToolbarContent {
        ToolbarItem(placement: .topBarLeading) { DuckPicker() }
        if let id {
            ToolbarItem(placement: .principal) {
                Picker("View", selection: $sight.animation(.snappy)) { ForEach(Sight.allCases, id: \.self) { Text($0.rawValue) } }
                    .pickerStyle(.segmented).frame(width: 190)
            }
            ToolbarItem(placement: .topBarTrailing) {
                Menu("More", systemImage: "ellipsis") {
                    Picker("Small picture", selection: $corner.animation(.snappy)) {
                        Label("Camera", systemImage: "video").tag(Corner.camera)
                        Label("The duck in 3D", systemImage: "cube").tag(Corner.twin)
                        Label("None", systemImage: "rectangle.slash").tag(Corner.none)
                    }
                    Section { Button("Forget the map…", systemImage: "trash", role: .destructive) { forget(id) } }
                }
            }
        }
    }
    private func forget(_ id: String) {
        guard let duck = flock.duck(id) else { return }
        state.question = MapQuestion(
            title: "Forget the map?", text: "\(duck.name) starts a new one where it stands. Named places and what it saw are forgotten too.", yes: "Forget the map", destructive: true
        ) {
            state.picked = nil
            model.attempt {
                _ = try await flock.api.firmware(id, "map.wipe")
                state.framing = .whole
                return "The map starts again"
            }
        }
    }

    #if DEBUG
    /// Opens a state for a picture: -map spot|place|sighting|duck|legend|list|name|ask|depth|follow
    private func rehearse(_ id: String?) async {
        guard let wish = UserDefaults.standard.string(forKey: "map"), let id else { return }
        if wish == "depth" { sight = .depth; return }
        for _ in 0..<40 where flock.duck(id)?.live.map?.seen == nil || !state.fitted { try? await Task.sleep(for: .milliseconds(250)) }
        try? await Task.sleep(for: .seconds(0.6))
        guard let duck = flock.duck(id), let map = duck.live.map else { return }
        let spot = MapSpot(UserDefaults.standard.double(forKey: "x"), UserDefaults.standard.double(forKey: "y"))
        switch wish {
        case "spot": state.picked = .spot(spot)
        case "place": state.picked = map.places.first.map(Picked.place)
        case "sighting": state.picked = SightingGroup.groups(map.sightings, within: 0.3).first.map(Picked.sighting)
        case "duck": state.picked = .duck
        case "legend": legend = true
        case "list": listing = true
        case "name": state.naming = .name(spot)
        case "follow": state.framing = .follow
        case "go": state.picked = .spot(spot); model.mapStep(MapTrip.step(to: spot), for: duck)
        case "ask":
            var real = duck; real.about.mode = .robot
            model.walk(real, state, title: "Send \(duck.name) to \(MapLength.coordinates(spot)) m?", does: "walks there", yes: "Send it") {}
        default: break
        }
    }
    #endif
}

/// How the map is doing, in words, and the trip under way.
struct MapStatusPill: View {
    @Environment(Flock.self) private var flock
    var id: String
    /// Since when the map is watched. The first readings after that are old, and that says nothing yet.
    var since: Date
    var body: some View {
        if let duck = flock.duck(id) {
            let status = status(duck), left = MapTrip.length(duck.live.map?.route ?? [])
            HStack(spacing: 8) {
                icon(status.kind)
                VStack(alignment: .leading, spacing: 1) {
                    Text(left > 0 ? "\(duck.performing.isEmpty ? "On its way" : trip(duck))" : status.title).font(.subheadline.weight(.semibold)).lineLimit(1)
                    if left > 0 { Text("\(MapLength.words(left)) to walk").font(.caption).foregroundStyle(Theme.sub).monospacedDigit().contentTransition(.numericText()) }
                    else if !status.detail.isEmpty { Text(status.detail).font(.caption).foregroundStyle(Theme.sub).lineLimit(3).fixedSize(horizontal: false, vertical: true) }
                }
            }
            .padding(.leading, 12).padding(.trailing, 16).padding(.vertical, 9)
            .glassEffect(.regular, in: .rect(cornerRadius: 22))
            .frame(maxWidth: 270, alignment: .leading)
            .animation(.snappy, value: status)
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.updatesFrequently)
        }
    }
    private func status(_ duck: Duck) -> MapStatus {
        let status = MapStatus(duck, grid: flock.grids[id])
        return status.kind == .trouble && Date.now.timeIntervalSince(since) < 2.5 ? MapStatus(kind: .waiting, title: "Waiting for the map") : status
    }
    /// The step's own words, such as "Go to kitchen", without its number when it is the only one.
    private func trip(_ duck: Duck) -> String {
        guard let combo = duck.live.control.combo, combo.steps.indices.contains(combo.at) else { return duck.performing }
        return combo.steps[combo.at].titled
    }
    @ViewBuilder private func icon(_ kind: MapStatus.Kind) -> some View {
        switch kind {
        case .waiting: ProgressView().controlSize(.small)
        case .looking: Image(systemName: "eye.fill").foregroundStyle(Theme.green).symbolEffect(.pulse)
        case .known: Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.green)
        case .empty: Image(systemName: "map").foregroundStyle(Theme.sub)
        case .lost: Image(systemName: "questionmark.circle.fill").foregroundStyle(Theme.amber)
        case .trouble: Image(systemName: "exclamationmark.circle.fill").foregroundStyle(Theme.amber)
        }
    }
}

/// What the duck can do to know its home better.
struct MapActions: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var id: String
    var state: MapState
    var body: some View {
        if let duck = flock.duck(id) {
            let wandering = duck.live.games.contains(.solo), able = duck.canWalk && duck.live.games.isEmpty
            VStack(alignment: .leading, spacing: 10) {
                if wandering || duck.live.control.combo != nil { EmptyView() } else if !duck.ready { ControlsNotice() }
                GlassEffectContainer(spacing: 8) {
                    HStack(spacing: 8) {
                        action("Look around", "arrow.trianglehead.2.clockwise.rotate.90", able) {
                            model.walk(duck, state, title: "Look all around?", does: "turns on the spot", yes: "Look around") { model.mapStep(MapTrip.lookAround, for: duck) }
                        }
                        action("Explore", "map", able) {
                            model.walk(duck, state, title: "Explore?", does: "walks to the edge of its map and looks around there", yes: "Explore") { model.mapStep(MapTrip.explore, for: duck) }
                        }
                        if wandering {
                            action("Stop wandering", "stop.fill", true, on: true) { model.wander(false, duck) }
                        } else {
                            action("Wander", "figure.walk.motion", able && duck.live.locomotion != "roller") {
                                state.question = MapQuestion(
                                    title: "Let \(duck.name) wander?",
                                    text: "\(duck.name) will roam and map the room without you until you stop it. Is the floor clear, with no stairs or edges?", yes: "Wander"
                                ) { model.wander(true, duck) }
                            }
                        }
                    }
                }
            }
            .animation(.snappy, value: wandering)
        }
    }
    private func action(_ title: LocalizedStringKey, _ symbol: String, _ able: Bool, on: Bool = false, _ act: @escaping () -> Void) -> some View {
        Button(action: act) {
            VStack(spacing: 4) {
                Image(systemName: symbol).font(.system(size: 18, weight: .medium)).frame(height: 22)
                Text(title).font(.caption.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
            }
            .foregroundStyle(on ? Theme.onGreen : able ? Theme.ink : Theme.sub.opacity(0.7))
            .frame(maxWidth: .infinity, minHeight: 54).contentShape(.rect)
        }
        .buttonStyle(.plain)
        .glassEffect(on ? .regular.tint(Theme.green).interactive() : .regular.interactive(able), in: .rect(cornerRadius: 20))
        .disabled(!able)
    }
}

/// How long a metre is now.
struct MapRuler: View {
    var camera: MapCamera
    var body: some View {
        let ruler = camera.ruler(within: 96)
        VStack(alignment: .leading, spacing: 3) {
            Text(MapLength.ruler(ruler.metres)).font(.caption2.weight(.semibold)).monospacedDigit()
            UnevenTicks().stroke(Theme.ink, style: StrokeStyle(lineWidth: 1.5, lineCap: .round, lineJoin: .round)).frame(width: ruler.points, height: 5)
        }
        .foregroundStyle(Theme.ink).padding(.leading, 4)
        .accessibilityElement(children: .ignore).accessibilityHidden(true)
    }
    private struct UnevenTicks: Shape {
        func path(in r: CGRect) -> Path {
            var p = Path()
            p.move(to: CGPoint(x: r.minX, y: r.minY)); p.addLine(to: CGPoint(x: r.minX, y: r.maxY))
            p.addLine(to: CGPoint(x: r.maxX, y: r.maxY)); p.addLine(to: CGPoint(x: r.maxX, y: r.minY))
            return p
        }
    }
}

struct MapLegend: View {
    @Environment(Flock.self) private var flock
    var id: String
    var close: () -> Void
    var body: some View {
        let name = flock.about.first { $0.id == id }?.name ?? "The duck"
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("On this map").font(.system(.headline, design: .rounded))
                Spacer()
                Button("Close", systemImage: "xmark", action: close).labelStyle(.iconOnly).font(.footnote.weight(.bold)).foregroundStyle(Theme.sub).frame(width: 44, height: 30)
            }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 142), alignment: .leading)], alignment: .leading, spacing: 9) {
                row("\(name), and where it looks") { Image(systemName: "location.north.fill").foregroundStyle(Theme.amber) }
                row("Pale: where it last was") { Image(systemName: "location.north").foregroundStyle(Theme.amber) }
                row("Floor it has seen") { RoundedRectangle(cornerRadius: 5).fill(MapColor.floor).frame(width: 18, height: 18) }
                row("Walls and furniture") { RoundedRectangle(cornerRadius: 2).fill(MapColor.wall).frame(width: 18, height: 6) }
                row("Stops, where it looked around") { Circle().fill(Theme.green.opacity(0.5)).frame(width: 7, height: 7) }
                row("A place with a name") { Circle().fill(Theme.ink).frame(width: 10, height: 10) }
                row("Seen by its camera; pale is older") { Image(systemName: "eye.fill").font(.caption2).foregroundStyle(Theme.amberText).frame(width: 20, height: 20).background(Theme.cream, in: .circle) }
                row("The way it is taking") { HStack(spacing: 3) { ForEach(0..<3, id: \.self) { _ in Circle().fill(Theme.amber).frame(width: 4, height: 4) } } }
            }
        }
        .padding(16)
        .glassEffect(.regular, in: .rect(cornerRadius: 24))
        .accessibilityElement(children: .contain)
    }
    private func row(_ text: String, @ViewBuilder _ mark: () -> some View) -> some View {
        HStack(spacing: 8) { mark().frame(width: 22); Text(text).font(.caption).fixedSize(horizontal: false, vertical: true) }
            .accessibilityElement(children: .combine)
    }
}

/// The camera or the 3D duck beside the map. A tap makes it larger.
struct CornerPicture: View {
    @Environment(Flock.self) private var flock
    var id: String
    var corner: MapScreen.Corner
    var close: () -> Void
    @State private var large = false
    var body: some View {
        if let duck = flock.duck(id), corner == .twin || duck.live.camera {
            Group {
                if corner == .twin { TwinView(duck: duck, interactive: false) } else { CameraView(duck: duck) }
            }
            .frame(width: large ? 236 : 128, height: large ? 177 : 96)
            .clipShape(.rect(cornerRadius: 18))
            .overlay { RoundedRectangle(cornerRadius: 18).strokeBorder(.white.opacity(0.35), lineWidth: 1) }
            .shadow(color: .black.opacity(0.18), radius: 8, y: 3)
            .onTapGesture { withAnimation(.snappy) { large.toggle() } }
            .overlay(alignment: .topTrailing) {
                Button("Close the small picture", systemImage: "xmark", action: close).labelStyle(.iconOnly).font(.caption2.weight(.bold)).foregroundStyle(.white)
                    .frame(width: 24, height: 24).background(.black.opacity(0.45), in: .circle).frame(width: 40, height: 40)
            }
            .accessibilityElement(children: .contain)
            .accessibilityAction(named: large ? "Make it smaller" : "Make it larger") { large.toggle() }
        }
    }
}

/// Asks which duck is meant where only one can be shown.
struct DuckChooser: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var title: LocalizedStringKey
    var text: LocalizedStringKey
    /// Adds the main readings of each duck.
    var readings = false
    var body: some View {
        ScrollView {
            VStack(spacing: 22) {
                VStack(spacing: 8) {
                    PixelDuck().frame(width: 56, height: 56).padding(.bottom, 6)
                    Text(flock.about.isEmpty ? "Looking for your ducks" : title).font(.system(.title2, design: .rounded, weight: .bold))
                    Text(flock.about.isEmpty ? "Quack is connecting to the dashboard." : text).font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
                }
                VStack(spacing: 10) {
                    ForEach(flock.about) { duck in
                        Button { model.show(duck: duck.id) } label: { ChooserRow(id: duck.id, readings: readings) }.buttonStyle(.plain)
                    }
                    if flock.about.isEmpty { ProgressView().padding(.top, 12) }
                }
            }
            .padding(24).frame(maxWidth: 520).frame(maxWidth: .infinity)
        }
        .background(Theme.stage)
    }
    private struct ChooserRow: View {
        @Environment(Flock.self) private var flock
        var id: String
        var readings: Bool
        var body: some View {
            if let duck = flock.duck(id) {
                HStack(spacing: 14) {
                    Circle().fill(duck.color.color).frame(width: 40, height: 40).overlay { Circle().strokeBorder(Theme.line, lineWidth: 1) }
                    VStack(alignment: .leading, spacing: 2) {
                        Text(duck.name).font(.system(.headline, design: .rounded))
                        HStack(spacing: 6) {
                            StatusDot(online: duck.live.online, warn: duck.mood.warn)
                            Text(duck.mood.text).font(.subheadline).foregroundStyle(Theme.sub)
                        }
                        if readings, duck.live.online {
                            Text([Readings.Value.loop, .temperature, .speed].compactMap { v in Readings.value(v, of: duck.live).map(v.words) }.joined(separator: " · "))
                                .font(.caption).monospacedDigit().foregroundStyle(Theme.sub).lineLimit(1).minimumScaleFactor(0.7)
                        }
                    }
                    Spacer()
                    BatteryLabel(percent: duck.live.online ? duck.battery : nil).font(.subheadline)
                    Image(systemName: "chevron.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub)
                }
                .padding(16).background(Theme.paper, in: .rect(cornerRadius: Theme.radius)).contentShape(.rect)
                .accessibilityElement(children: .combine)
            }
        }
    }
}
