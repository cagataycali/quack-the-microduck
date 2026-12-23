import QuackKit
import SwiftUI

/// Hold and lean the pad to walk, turn the Digital Crown to turn. It ends with the finger, the wrist or the link.
struct WatchDrive: View {
    @Environment(WristModel.self) private var model
    @Environment(\.isLuminanceReduced) private var wristDown
    @Environment(\.scenePhase) private var phase
    /// Resets by itself, also when the system takes the touch away.
    @GestureState private var finger: CGSize?
    var body: some View {
        WatchPage(scrolls: false) {
            if model.canWalk {
                GeometryReader { space in
                    let size = min(space.size.width, space.size.height), finger = touch(size)
                    WatchPad(input: model.hold.input, finger: finger, size: size, shell: model.duck?.bird.color ?? .cream)
                        .contentShape(.circle)
                        .gesture(DragGesture(minimumDistance: 0, coordinateSpace: .local).updating(self.$finger) { drag, finger, _ in
                            finger = CGSize(width: drag.location.x - size / 2, height: drag.location.y - size / 2)
                        })
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .onChange(of: finger, initial: true) { _, now in
                            model.hold.pad(now.map { WristPad.input(dx: $0.width, dy: $0.height, radius: size / 2 - 14) })
                        }
                }
                .padding(.top, 2)
                .overlay(alignment: .topTrailing) {
                    // The crown sits right beside this corner.
                    Image(systemName: "digitalcrown.arrow.clockwise.fill").font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(model.hold.input.turn == 0 ? Theme.sub : Theme.amber).padding(.top, 4).padding(.trailing, 2)
                }
                .crown { model.hold.crown(by: $0) }
                .modifier(WatchPadSpoken())
            } else if model.obstacle == nil, model.duck?.seat == true {
                WatchSeated()
            } else {
                WatchObstacle(centered: true).padding(.horizontal, 4)
            }
        }
        .navigationTitle(model.hold.active ? "Walking" : "Drive")
        .onChange(of: wristDown) { _, down in if down { model.hold.letGo() } }
        .onChange(of: phase) { _, now in if now != .active { model.hold.letGo() } }
        .onChange(of: model.hold.trouble) { _, why in if let why { model.say(why, bad: true) } }
        .onDisappear { model.hold.letGo() }
        .sensoryFeedback(trigger: model.hold.active) { _, now in now ? .start : .impact(weight: .light) }
    }
    private func touch(_ size: CGFloat) -> CGSize? {
        #if DEBUG
        if let push = WatchStage.push { return CGSize(width: push.width * size / 2, height: push.height * size / 2) }
        #endif
        return finger
    }
}

/// A sitting duck stands up before it walks.
struct WatchSeated: View {
    @Environment(WristModel.self) private var model
    var body: some View {
        VStack(spacing: 10) {
            Text("\(model.duck?.name ?? "The duck") is sitting").font(WatchFont.title).foregroundStyle(Theme.ink).multilineTextAlignment(.center)
            if let up = model.actions.first(where: { $0.group == .body }) {
                Button(up.label) { Task { await model.run(up) } }.buttonStyle(WatchGo(busy: !model.busy.isEmpty)).disabled(!model.can(up))
            } else { ProgressView() }
        }
        .padding(.horizontal, 8)
        .task { await model.loadActions() }
    }
}

/// The round pad, drawn from plain values.
struct WatchPad: View {
    var input: Drive.Input
    var finger: CGSize?
    var size: CGFloat
    var shell = Shell.cream
    var body: some View {
        let knob = size * 0.36, room = (size - knob) / 2 - 5
        ZStack {
            Circle().fill(RadialGradient(colors: [Theme.mint, Theme.paper], center: .center, startRadius: 0, endRadius: size / 2))
            Circle().strokeBorder(Theme.line, lineWidth: 1.5)
            Circle().strokeBorder(Theme.green.opacity(0.18), lineWidth: 1).padding(size * 0.22)
            ForEach(0..<4) { side in
                Image(systemName: "chevron.compact.up").font(.system(size: size * 0.13, weight: .bold))
                    .foregroundStyle(lit(side) ? Theme.green : Theme.sub.opacity(0.7))
                    .offset(y: -size * 0.39).rotationEffect(.degrees(Double(side) * 90))
            }
            if input.turn != 0 { arc(input.turn) }
            ZStack {
                Circle().fill(finger == nil ? Theme.base : Theme.green)
                Circle().strokeBorder(.white.opacity(0.14), lineWidth: 1)
                PixelDuck(shell: shell).frame(width: knob * 0.68)
            }
            .frame(width: knob, height: knob)
            .shadow(color: .black.opacity(0.4), radius: 5, y: 2)
            .offset(place(room))
            .animation(finger == nil ? .snappy(duration: 0.2) : nil, value: finger)
        }
        .frame(width: size, height: size)
    }
    private func lit(_ side: Int) -> Bool {
        switch side {
        case 0: input.x > 0.1
        case 1: input.y < -0.1
        case 2: input.x < -0.1
        default: input.y > 0.1
        }
    }
    private func place(_ room: CGFloat) -> CGSize {
        guard let finger else { return .zero }
        let far = hypot(finger.width, finger.height)
        guard far > room else { return finger }
        return CGSize(width: finger.width / far * room, height: finger.height / far * room)
    }
    /// Which way it turns, along the edge. Left is positive.
    private func arc(_ turn: Double) -> some View {
        let length = 0.05 + 0.13 * abs(turn)
        return Circle().trim(from: 0, to: length).stroke(Theme.amber, style: StrokeStyle(lineWidth: 5, lineCap: .round))
            .rotationEffect(.degrees(-90)).scaleEffect(x: turn > 0 ? -1 : 1)
            .padding(3)
    }
}

/// VoiceOver cannot hold a pad, so it gets short walks in the dashboard's own words.
private struct WatchPadSpoken: ViewModifier {
    @Environment(WristModel.self) private var model
    private let steps: [(LocalizedStringKey, String)] = [("Walk forward", "walk forward"), ("Walk backward", "walk backward"), ("Turn left", "turn left"), ("Turn right", "turn right")]
    func body(content: Content) -> some View {
        content.accessibilityElement(children: .ignore)
            .accessibilityLabel("Walking pad").accessibilityHint("Swipe up or down for short walks")
            .accessibilityActions {
                ForEach(steps, id: \.1) { title, step in
                    Button(title) { Task { await model.run(WristAction(.body, step.titled, "combo", ["steps": [.string(step)]])) } }
                }
            }
    }
}
