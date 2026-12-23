import QuackKit
import SwiftUI

enum WatchScreen: String, Hashable, CaseIterable { case drive, actions, camera, talk, ducks }

struct WatchRoot: View {
    @Environment(WristModel.self) private var model
    @State var path: [WatchScreen] = []
    var body: some View {
        if model.route == .unpaired {
            WatchUnpaired()
        } else {
            NavigationStack(path: $path) {
                WatchHome()
                    .navigationDestination(for: WatchScreen.self) { screen in
                        switch screen {
                        case .drive: WatchDrive()
                        case .actions: WatchActions()
                        case .camera: WatchCamera()
                        case .talk: WatchTalk()
                        case .ducks: WatchDucks()
                        }
                    }
            }
            .onOpenURL { url in
                // quack://watch/drive, from the watch face and Siri.
                if url.host == "watch" { path = WatchScreen(rawValue: url.lastPathComponent).map { [$0] } ?? [] }
            }
        }
    }
}

/// Before the phone has sent its dashboard.
struct WatchUnpaired: View {
    var body: some View {
        VStack(spacing: 8) {
            PixelDuck(animated: true).frame(width: 78)
            Text("Open Quack on your iPhone").font(WatchFont.name).foregroundStyle(Theme.ink)
            Text("Pair it with your dashboard there. This watch follows by itself.").font(WatchFont.label).foregroundStyle(Theme.sub)
        }
        .multilineTextAlignment(.center).minimumScaleFactor(0.8)
        .padding(.horizontal, 8)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .accessibilityElement(children: .combine)
    }
}

struct WatchHome: View {
    @Environment(WristModel.self) private var model
    var body: some View {
        WatchPage {
            VStack(spacing: 6) {
                if let duck = model.duck { WatchHero(duck: duck) }
                else if model.route == .phone || model.route == .alone { WatchObstacle() }
                else if model.route == .connecting { ProgressView("Connecting…").font(WatchFont.label).padding(.vertical, 22) }
                if model.duck == nil, model.route == .signedOut || model.route == .offline { WatchObstacle() }
                else if model.duck != nil, model.obstacle != nil { WatchObstacle() }
                Grid(horizontalSpacing: 7, verticalSpacing: 7) {
                    GridRow {
                        NavigationLink(value: WatchScreen.drive) { WatchTile(title: "Drive", symbol: "gamecontroller.fill", strong: model.canWalk) }
                        NavigationLink(value: WatchScreen.actions) { WatchTile(title: "Actions", symbol: "sparkles") }
                    }
                    GridRow {
                        NavigationLink(value: WatchScreen.camera) { WatchTile(title: "Camera", symbol: "camera.fill") }
                        NavigationLink(value: WatchScreen.talk) { WatchTile(title: "Talk", symbol: "bubble.left.fill") }
                    }
                }
                .buttonStyle(WatchPress())
                WatchThinker()
                if model.ducks.count > 1 {
                    NavigationLink(value: WatchScreen.ducks) {
                        WatchRow(title: "All ducks", detail: "\(model.ducks.count) on \(model.dashboardName)", symbol: "square.grid.2x2.fill") {
                            Image(systemName: "chevron.forward").font(.system(size: 12, weight: .bold)).foregroundStyle(Theme.sub)
                        }
                    }
                    .buttonStyle(WatchPress())
                }
                WatchControls()
            }
        }
        .navigationTitle(model.duck?.name ?? "Quack")
        .toolbar {
            // Beside the clock, so that the first tiles are in sight without scrolling.
            if let duck = model.duck {
                ToolbarItem(placement: .topBarLeading) {
                    NavigationLink(value: WatchScreen.ducks) { WatchBattery(bird: duck.bird, size: 38) }
                        .buttonStyle(WatchPress()).disabled(model.ducks.count < 2)
                        .accessibilityElement(children: .ignore).accessibilityLabel(model.ducks.count < 2 ? duck.bird.spoken : "\(duck.bird.spoken). All ducks").accessibilityAddTraits(.isButton)
                }
            }
        }
    }
}

/// How the duck is, under its name.
struct WatchHero: View {
    var duck: WristDuck
    var body: some View {
        // On two lines when big text needs the room.
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 5) { mood; level; Spacer(minLength: 4); kind }
            VStack(alignment: .leading, spacing: 0) { mood.minimumScaleFactor(0.7); HStack(spacing: 5) { level; kind } }
        }
        .font(WatchFont.label).lineLimit(1)
        .padding(.horizontal, 6)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(duck.bird.spoken)
    }
    private var mood: some View {
        HStack(spacing: 5) {
            StatusDot(online: duck.bird.online, warn: duck.bird.warn)
            Text(duck.bird.doing.isEmpty ? duck.bird.mood : duck.bird.doing).foregroundStyle(Theme.sub)
        }
    }
    @ViewBuilder private var kind: some View { if !duck.bird.isReal { Text("Simulated").foregroundStyle(Theme.sub) } }
    @ViewBuilder private var level: some View {
        if let percent = duck.bird.battery, duck.bird.online {
            Text("\(percent)%").monospacedDigit().foregroundStyle(WatchBattery.color(percent)).contentTransition(.numericText())
        }
    }
}
extension Glance.Bird {
    /// "Quackers, ready, battery 86 percent".
    var spoken: String {
        [name, doing.isEmpty ? mood : doing, online ? battery.map { "battery \($0) percent" } : nil, isReal ? nil : "simulated"].compactMap { $0 }.joined(separator: ", ")
    }
}

/// Lets the duck think for itself. Works without the phone.
struct WatchThinker: View {
    @Environment(WristModel.self) private var model
    var body: some View {
        // A dashboard without agents has nothing to switch.
        if let thinker = model.thinker, model.agents?.locked == false {
            let blocked = model.thinkerObstacle
            Toggle(isOn: Binding { thinker.on } set: { on in Task { await model.setThinker(on) } }) {
                VStack(alignment: .leading, spacing: 1) {
                    Text("Thinker").font(WatchFont.title).foregroundStyle(Theme.ink)
                    Text(blocked ?? detail(thinker)).font(WatchFont.small).foregroundStyle(thinker.error.isEmpty ? Theme.sub : Theme.amberText).lineLimit(3).fixedSize(horizontal: false, vertical: true)
                }
            }
            .tint(Theme.green)
            .disabled(blocked != nil || model.busy.contains("thinker"))
            .padding(.horizontal, 11).padding(.vertical, 8)
            .background(Theme.base, in: .rect(cornerRadius: 16))
        }
    }
    private func detail(_ t: ThinkerInfo) -> String {
        if !t.error.isEmpty { return "Check setup on your iPhone" }
        let pace = t.minutes == 0 ? "All the time" : t.minutes < 60 ? "Every \(t.minutes) min" : "Every \(t.minutes / 60) h"
        if !t.on { return "Off. \(pace) when on, billed by your provider" }
        return t.thinking ? "Thinking" : t.listening ? "Listening" : pace
    }
}

/// Whose controls are on, and letting go of them. Only a real duck has an owner.
struct WatchControls: View {
    @Environment(WristModel.self) private var model
    @State private var asking = false
    var body: some View {
        if let duck = model.duck, duck.bird.isReal, duck.holding || duck.keep {
            Button { asking = true } label: {
                WatchRow(title: "Controls on", detail: duck.keep ? "Until you release them" : "While your iPhone is connected", symbol: "hand.raised.fill") {
                    if model.busy.contains("release") { ProgressView().controlSize(.small) }
                }
            }
            .buttonStyle(WatchPress())
            .confirmationDialog("Release the controls of \(duck.name)? It also stops.", isPresented: $asking, titleVisibility: .visible) {
                Button("Release") { Task { await model.release() } }
            }
        }
    }
}

struct WatchDucks: View {
    @Environment(WristModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        WatchPage {
            VStack(spacing: 7) {
                ForEach(model.ducks) { duck in
                    let chosen = duck.id == model.duck?.id
                    Button {
                        Task { await model.choose(duck.id) }
                        dismiss()
                    } label: {
                        HStack(spacing: 9) {
                            WatchBattery(bird: duck.bird, size: 40)
                            VStack(alignment: .leading, spacing: 0) {
                                Text(duck.name).font(WatchFont.title).foregroundStyle(Theme.ink).lineLimit(1).minimumScaleFactor(0.7)
                                Text(duck.bird.doing.isEmpty ? duck.bird.mood : duck.bird.doing).font(WatchFont.small).foregroundStyle(duck.bird.warn ? Theme.amberText : Theme.sub).lineLimit(1)
                            }
                            .frame(maxWidth: .infinity, alignment: .leading)
                            if chosen { Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.green) }
                        }
                        .padding(.horizontal, 9).padding(.vertical, 6)
                        .background(chosen ? Theme.mint : Theme.base, in: .rect(cornerRadius: 17))
                    }
                    .buttonStyle(WatchPress())
                    .accessibilityElement(children: .ignore)
                    .accessibilityLabel(duck.bird.spoken)
                    .accessibilityAddTraits(chosen ? [.isButton, .isSelected] : .isButton)
                }
            }
        }
        .navigationTitle("Ducks")
    }
}
