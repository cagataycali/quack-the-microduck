import GameController
import QuackKit
import SwiftUI

/// Drives the duck: its camera or its 3D twin fills the screen, two sticks float over it, and Stop is always there.
struct DriveScreen: View {
    var body: some View {
        TabStack(tab: .drive) {
            #if DEBUG
            // `-asPad YES` lays it out as wide as on an iPad and shows that smaller.
            if UserDefaults.standard.bool(forKey: "asPad") {
                GeometryReader { geo in
                    let scale = geo.size.width / 1032
                    DriveRoom().frame(width: 1032, height: geo.size.height / scale).scaleEffect(scale, anchor: .topLeading)
                }
            } else { DriveRoom() }
            #else
            DriveRoom()
            #endif
        }
    }
}

private struct DriveRoom: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(Drive.self) private var drive
    @Environment(\.verticalSizeClass) private var height
    @State private var deck = DriveDeck()
    @State private var hands: DriveHands?

    var body: some View {
        // On a phone held sideways the bars would take a third of the screen. The controls then carry Stop themselves.
        let low = StopBar.isInside(.drive, height)
        GeometryReader { geo in
            let wide = low || geo.size.width > 620
            ZStack {
                DriveStage(deck: deck, insets: insets(wide: wide, low: low, geo)).ignoresSafeArea()
                DriveControls(deck: deck, wide: wide, low: low, size: geo.size)
            }
            // Folded, unfolded or turned: the person looks elsewhere for a moment and the sticks move away from the thumbs.
            .onChange(of: whole(geo)) { drive.release(); deck.look(.zero) }
        }
        .environment(\.colorScheme, onCamera ? .dark : scheme)
        .toolbar {
            ToolbarItem(placement: .topBarLeading) { DuckPicker() }
            ToolbarItem(placement: .topBarTrailing) { DriveMotion(ducks: flock.calm.targets) }
            if let duck = flock.calm.focus {
                ToolbarItem(placement: .topBarTrailing) { DriveSceneButton(deck: deck, duck: duck) }
            }
        }
        .toolbarBackgroundVisibility(.hidden, for: .navigationBar)
        .toolbarColorScheme(onCamera ? .dark : nil, for: .navigationBar, .tabBar)
        .toolbarVisibility(low ? .hidden : .automatic, for: .navigationBar, .tabBar)
        .statusBarHidden(low)
        .persistentSystemOverlays(low ? .hidden : .automatic)
        .defersSystemGestures(on: low ? .all : [])
        .handlesGameControllerEvents(matching: .gamepad)
        .onAppear {
            let hands = hands ?? DriveHands(deck)
            self.hands = hands
            hands.start()
            UIApplication.shared.isIdleTimerDisabled = true
        }
        .onDisappear {
            hands?.stop()
            drive.camera = false; drive.feeds = []
            UIApplication.shared.isIdleTimerDisabled = false
        }
        .onChange(of: eyes, initial: true) { _, ids in
            // Whoever drives by the picture stops with it.
            drive.camera = !ids.isEmpty
            drive.feeds = ids.map { VideoFeed.shared($0, on: flock.api) }
        }
        .onChange(of: deck.speed(deck.pace), initial: true) { _, speed in drive.speed = speed }
        .onChange(of: drive.trouble) { _, why in if let why { model.say(why, bad: true) } }
        .alert(deck.question?.title ?? "", isPresented: Binding { deck.question != nil } set: { if !$0 { deck.question = nil } }, presenting: deck.question) { question in
            Button(question.yes, action: question.job)
            Button("Cancel", role: .cancel) {}
        } message: { Text($0.message) }
        #if DEBUG
        .task { DriveDebug.start(deck) }
        #endif
    }
    @Environment(\.colorScheme) private var scheme
    private var onCamera: Bool { flock.calm.focus.map { deck.main(for: $0) == .camera } ?? false }
    /// The ducks driven by their camera picture.
    private var eyes: [String] { flock.calm.focus.flatMap { deck.main(for: $0) == .camera ? [$0.id] : nil } ?? [] }

    /// The window's size. Bars that come and go do not change it.
    private func whole(_ geo: GeometryProxy) -> CGSize {
        let safe = geo.safeAreaInsets
        return CGSize(width: geo.size.width + safe.leading + safe.trailing, height: geo.size.height + safe.top + safe.bottom)
    }
    private func insets(wide: Bool, low: Bool, _ geo: GeometryProxy) -> EdgeInsets {
        let safe = geo.safeAreaInsets
        guard !wide else { return EdgeInsets(top: low ? 0 : safe.top, leading: 0, bottom: low ? 0 : safe.bottom, trailing: 0) }
        return EdgeInsets(top: safe.top, leading: 0, bottom: safe.bottom + geo.size.height * 0.5, trailing: 0)
    }
}

/// Everything that floats over the picture. An upright phone swaps the sticks for the open drawer; wider screens have room for both.
private struct DriveControls: View {
    var deck: DriveDeck
    var wide, low: Bool
    var size: CGSize
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(Drive.self) private var drive

    var body: some View {
        VStack(spacing: low ? 8 : 12) {
            if low { sideways } else {
                HStack(alignment: .top, spacing: 12) {
                    if isWall { DriveWall(ducks: targets) } else { Spacer(minLength: 0) }
                    if wide, let tray = deck.tray { DriveTrayPanel(deck: deck, tray: tray).frame(width: 370, height: min(520, size.height * 0.5)) } else { corner(wide ? 200 : 118) }
                }
                if !isWall { Spacer(minLength: 0) }
                notices.frame(maxWidth: 460)
                if wide {
                    // The drawers' names need more room than an upright iPad mini or an open iPhone Duo has between the sticks.
                    let between = size.width > 760
                    row { chips }
                    HStack(alignment: .bottom, spacing: 16) {
                        walk(180)
                        VStack(spacing: 12) { HStack(spacing: 10) { DrivePace(deck: deck, across: true); eye }; if between { DriveTrayBar(deck: deck) } }.frame(maxWidth: .infinity)
                        turn(180)
                    }
                    if !between { DriveTrayBar(deck: deck) }
                } else {
                    if let tray = deck.tray {
                        DriveTrayPanel(deck: deck, tray: tray).frame(height: min(340, size.height * 0.46)).transition(.move(edge: .bottom).combined(with: .opacity))
                    } else {
                        row { chips.padding(.horizontal, -20) }
                        let pad = min(166, (size.width - 40 - 64) / 2)
                        HStack(alignment: .bottom, spacing: 0) {
                            walk(pad)
                            Spacer(minLength: 4)
                            VStack(spacing: 8) { eye; DrivePace(deck: deck, across: false) }
                            Spacer(minLength: 4)
                            turn(pad)
                        }
                        .transition(.opacity)
                    }
                    DriveTrayBar(deck: deck)
                }
            }
        }
        .padding(.horizontal, low ? 6 : 20).padding(.top, 8).padding(.bottom, low ? 8 : 10)
        .animation(.snappy, value: drive.active)
        .dynamicTypeSize(...DynamicTypeSize.accessibility1)
    }

    /// A phone held sideways: thumbs at both ends, the rest between them.
    @ViewBuilder private var sideways: some View {
        HStack(spacing: 10) {
            DuckPicker().buttonStyle(.glass)
            Spacer(minLength: 0)
            StatusBar().frame(maxWidth: 400).frame(height: 48).glassEffect(.regular.tint(Theme.pane), in: .capsule)
            Spacer(minLength: 0)
            DriveMotion(ducks: targets).buttonStyle(.glass)
            if let duck = flock.calm.focus { DriveSceneButton(deck: deck, duck: duck).buttonStyle(.glass) }
        }
        HStack(alignment: .bottom, spacing: 8) {
            // Over the left thumb, so the middle stays free for the picture.
            VStack(alignment: .leading, spacing: 8) {
                if deck.tray == nil { HStack(spacing: 8) { eye; DrivePace(deck: deck, across: true) } }
                walk(138)
            }
            VStack(spacing: 8) {
                if isWall { DriveWall(ducks: targets) }
                notices
                row { chips.mask { HStack(spacing: 0) { fade(.leading); Color.black; fade(.trailing) } } }
                DriveTrayBar(deck: deck, small: true)
            }
            .frame(maxWidth: .infinity)
            if let tray = deck.tray { DriveTrayPanel(deck: deck, tray: tray).frame(width: 300).transition(.move(edge: .trailing).combined(with: .opacity)) } else {
                VStack(alignment: .trailing, spacing: 0) { corner(118); Spacer(minLength: 8); turn(138) }
            }
        }
        .frame(maxHeight: .infinity, alignment: .bottom)
    }

    private func fade(_ side: UnitPoint) -> some View {
        LinearGradient(colors: [.clear, .black], startPoint: side, endPoint: side == .leading ? .trailing : .leading).frame(width: 18)
    }
    private var targets: [Duck] { flock.calm.targets }
    /// Several ducks are driven at once.
    private var isWall: Bool { flock.calm.focus == nil && !targets.isEmpty }
    private func walk(_ size: CGFloat) -> some View {
        DriveStickView(kind: .walk, size: size, enabled: !isBlind && targets.contains(where: \.canWalk), ended: drive.ended(for: "walk"), real: { $0.walks(drive.speed) }, moved: deck.left, step: deck.step)
    }
    private func turn(_ size: CGFloat) -> some View {
        DriveStickView(kind: deck.looking ? .look : .turn, size: size, enabled: targets.contains { deck.looking ? $0.free : $0.canWalk && !isBlind }, ended: !deck.looking && drive.ended(for: "turn"), real: { [looking = deck.looking] in looking ? nil : $0.turns },
                       moved: deck.right, step: deck.step).id(deck.looking)
    }
    @ViewBuilder private func corner(_ width: CGFloat) -> some View { if let duck = flock.calm.focus { DriveCorner(deck: deck, duck: duck, width: width) } }
    /// The picked tags take the place of the favourites: anywhere on the picture they would lie over the next tag to pick.
    @ViewBuilder private func row(_ usual: () -> some View) -> some View {
        ZStack { if let duck = flock.calm.focus, deck.main(for: duck) == .camera, !model.chat.picked.isEmpty { TagBar(name: duck.name) } else { usual() } }
            .onGeometryChange(for: CGFloat.self) { $0.frame(in: .global).minY } action: { deck.floor = $0 }
            .onDisappear { deck.floor = nil }
    }
    /// The favourites. While it walks, how fast it really goes is what matters.
    @ViewBuilder private var chips: some View {
        if let duck = flock.calm.focus, drive.active || duck.control.driving {
            Moving(id: duck.id) { DriveReadout(duck: $0, speed: drive.speed) }.fixedSize().frame(height: 44).transition(.opacity)
        } else { DriveFavourites(deck: deck).frame(height: 44).transition(.opacity) }
    }
    /// What the right stick does.
    private var eye: some View {
        Button { withAnimation(.snappy) { deck.looking.toggle() } } label: {
            Image(systemName: deck.looking ? "eye.fill" : "eye").font(.system(size: 17, weight: .semibold))
                .foregroundStyle(deck.looking ? AnyShapeStyle(Theme.onGreen) : AnyShapeStyle(.primary)).frame(width: 48, height: 48)
                .background { if deck.looking { Circle().fill(Theme.green).padding(3) } }
                .glassEffect(.regular, in: .circle).contentShape(.circle)
        }
        .buttonStyle(.plain).haptic(.selection, trigger: deck.looking)
        .accessibilityLabel("Look around with the right stick").accessibilityAddTraits(deck.looking ? .isSelected : [])
    }
    @ViewBuilder private var notices: some View {
        ControlsNotice()
        if !targets.isEmpty, targets.allSatisfy({ $0.ready && $0.live.seat == true }) {
            DriveSeated()
        } else if isBlind, targets.contains(where: \.canWalk) { DriveBlind(deck: deck) }
    }
    /// The person would drive by a picture that is not there.
    private var isBlind: Bool { drive.camera && flock.calm.focus.map { VideoFeed.shared($0.id, on: flock.api).state != .fresh } ?? false }
}

/// It sits, so it cannot walk.
private struct DriveSeated: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        DriveHint(text: "It sits. It must stand up before it can walk.", symbol: "chair.fill") {
            Button("Stand up") { model.send("seat", ["name": "stand"], to: { $0.free && $0.live.seat == true }) }.buttonStyle(.glassProminent)
        }
    }
}
/// Without a fresh picture nobody should drive by it.
private struct DriveBlind: View {
    var deck: DriveDeck
    var body: some View {
        DriveHint(text: "Driving waits for the picture", symbol: "video.slash.fill") {
            Button("Use 3D") { withAnimation(.snappy) { deck.show(.twin) } }.buttonStyle(.glass)
                .accessibilityHint("Only with the duck in sight")
        }
    }
}
struct DriveHint<Action: View>: View {
    var text: LocalizedStringKey
    var symbol: String
    @ViewBuilder var action: Action
    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: symbol).foregroundStyle(Theme.amberText).frame(width: 24).accessibilityHidden(true)
            Text(text).font(.subheadline.weight(.medium)).frame(maxWidth: .infinity, alignment: .leading).fixedSize(horizontal: false, vertical: true)
            action.font(.subheadline.weight(.semibold))
        }
        .padding(.leading, 14).padding(.trailing, 10).padding(.vertical, 9).frame(minHeight: 54)
        .glassEffect(.regular.tint(Theme.pane), in: .rect(cornerRadius: Theme.radius))
    }
}

/// How fast a full stick is.
private struct DrivePace: View {
    var deck: DriveDeck
    var across: Bool
    var body: some View {
        let shape = across ? AnyLayout(HStackLayout(spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
        shape {
            ForEach(across ? DriveDeck.Pace.allCases : DriveDeck.Pace.allCases.reversed()) { pace in
                let on = deck.pace == pace
                Button { withAnimation(.snappy(duration: 0.2)) { deck.pace = pace } } label: {
                    Image(systemName: pace.symbol).font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(on ? AnyShapeStyle(Theme.onGreen) : AnyShapeStyle(.primary))
                        .frame(width: 44, height: 44)
                        .background { if on { Circle().fill(Theme.green).padding(3) } }
                        .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Text("\(Text(pace.name)), \(deck.speed(pace), format: .number.precision(.fractionLength(2))) metres a second"))
                .accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .padding(2).glassEffect(.regular, in: .capsule)
        .haptic(.selection, trigger: deck.pace)
        .accessibilityElement(children: .contain).accessibilityLabel("Speed")
    }
}
