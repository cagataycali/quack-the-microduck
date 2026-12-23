import QuackKit
import SwiftUI

struct RootView: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        @Bindable var model = model
        Group {
            if let flock = model.flock, let drive = model.drive, model.pairing == nil {
                TabView(selection: $model.tab) {
                    Tab("Duck", systemImage: "bird.fill", value: Screen.duck) { HomeScreen() }
                    Tab("Drive", systemImage: "gamecontroller.fill", value: Screen.drive) { DriveScreen() }
                    Tab("Map", systemImage: "map.fill", value: Screen.map) { MapScreen() }
                    Tab("Talk", systemImage: "bubble.left.and.bubble.right.fill", value: Screen.talk) { TalkScreen() }
                    Tab("Flock", systemImage: "square.grid.2x2.fill", value: Screen.flock) { FlockScreen() }
                }
                .tabBarMinimizeBehavior(.onScrollDown)
                .modifier(StopBar())
                .background { DriveSpeakerView() }
                .environment(flock)
                .environment(drive)
            } else {
                // A link from outside opens this over everything, perhaps while a duck walks. Stop stays.
                OnboardingScreen().safeAreaInset(edge: .bottom, spacing: 0) {
                    if let flock = model.flock, flock.connection != .signedOut, flock.about.contains(where: { $0.mode == .robot }) {
                        StopButton().frame(maxWidth: .infinity).padding(.vertical, 6).background(Theme.paper, ignoresSafeAreaEdges: .bottom)
                    }
                }
            }
        }
        .overlay(alignment: .top) { if let toast = model.toast { ToastView(toast: toast) } }
    }
}

/// The bar above the tabs. Only driving with the phone held sideways does without it: there the Drive screen shows the same bar itself.
struct StopBar: ViewModifier {
    @Environment(AppModel.self) private var model
    @Environment(\.verticalSizeClass) private var height
    /// The Drive screen has the whole display to itself. iOS 26.0 cannot hide the bar, so there everything stays.
    static func isInside(_ tab: Screen, _ height: UserInterfaceSizeClass?) -> Bool {
        if #available(iOS 26.1, *) { tab == .drive && height == .compact } else { false }
    }
    func body(content: Content) -> some View {
        if #available(iOS 26.1, *) {
            content.tabViewBottomAccessory(isEnabled: !Self.isInside(model.tab, height)) { StatusBar() }
        } else { content.tabViewBottomAccessory { StatusBar() } }
    }
}

/// Always in reach above the tabs: how the duck is, and Stop.
struct StatusBar: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dynamicTypeSize) private var size
    var body: some View {
        HStack(spacing: 10) {
            if flock.connection == .open {
                let duck = flock.calm.focus
                StatusDot(online: duck?.live.online ?? true, warn: duck?.mood.warn ?? false)
                VStack(alignment: .leading, spacing: 0) {
                    Text(duck?.name ?? "\(flock.calm.targets.count) ducks").font(.subheadline.weight(.semibold)).lineLimit(1)
                    if let duck { Text(duck.performing.isEmpty ? duck.mood.text : duck.performing).font(.caption).foregroundStyle(Theme.sub).lineLimit(1) }
                }
                Spacer(minLength: 4)
                if !size.isAccessibilitySize { BatteryLabel(percent: duck?.battery).font(.caption).labelStyle(.titleAndIcon) }
            } else {
                // A phone without a working link needs the way back to the scanner more than anything else.
                if flock.connection == .signedOut || flock.connection == .lost {
                    Button { model.go(.pair) } label: {
                        HStack(spacing: 10) {
                            Image(systemName: "qrcode.viewfinder").font(.title3).foregroundStyle(Theme.green)
                            VStack(alignment: .leading, spacing: 0) {
                                Text(flock.connection == .signedOut ? "No longer paired" : "Out of reach").font(.subheadline.weight(.semibold))
                                Text("Scan a dashboard's code").font(.caption).foregroundStyle(Theme.sub)
                            }
                            .lineLimit(1)
                            Spacer(minLength: 4)
                        }
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .accessibilityElement(children: .combine)
                } else {
                    ProgressView().controlSize(.small)
                    Text("Connecting…").font(.subheadline)
                    Spacer()
                }
            }
            StopButton()
        }
        .padding(.leading, 16).padding(.trailing, 7)
        // The bar has one height. Bigger words would be cut off, and Stop must stay whole.
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
    }
}

struct StopButton: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        Button { model.stopAll() } label: {
            Text("STOP").font(.subheadline.weight(.heavy)).foregroundStyle(.white).padding(.horizontal, 16).frame(minHeight: 34)
                .background(Theme.stop, in: .capsule)
        }
        .buttonStyle(.plain)
        .accessibilityLabel("Stop all ducks")
    }
}

struct ToastView: View {
    var toast: AppModel.Toast
    var body: some View {
        Label(toast.text, systemImage: toast.bad ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
            .font(.subheadline.weight(.medium))
            .foregroundStyle(toast.bad ? Theme.amberText : Theme.ink)
            .padding(.horizontal, 16).padding(.vertical, 11)
            .glassEffect(.regular, in: .capsule)
            .padding(.horizontal, 20).padding(.top, 6)
            .transition(.move(edge: .top).combined(with: .opacity))
            .accessibilityAddTraits(.isStaticText)
    }
}
