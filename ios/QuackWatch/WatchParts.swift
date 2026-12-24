import QuackKit
import SwiftUI

// The watch's own small parts.

/// Text styles of the watch. They grow with the person's text size.
@MainActor enum WatchFont {
    static var name: Font { font(.title3, .bold, .rounded) }
    static var title: Font { font(.headline, .semibold, .rounded) }
    static var body: Font { font(.body, .regular) }
    static var label: Font { font(.footnote, .medium) }
    static var small: Font { font(.footnote, .regular) }
    static var stop: Font { font(.headline, .heavy, .rounded) }
    private static func font(_ style: Font.TextStyle, _ weight: Font.Weight, _ design: Font.Design = .default) -> Font { .system(style, design: design, weight: weight) }
}

/// Stop, at the bottom of every screen. Two fingers tapped together press it too.
struct WatchStop: View {
    @Environment(WristModel.self) private var model
    @State private var pressed = 0
    var body: some View {
        Button {
            pressed += 1
            Task { await model.stop() }
        } label: {
            HStack(spacing: 7) {
                if model.busy.contains("stop") { ProgressView().controlSize(.small).tint(.white).frame(width: 14, height: 14) }
                else { RoundedRectangle(cornerRadius: 3).fill(.white).frame(width: 12, height: 12) }
                Text("STOP").font(WatchFont.stop)
            }
            .foregroundStyle(.white)
            .frame(maxWidth: .infinity, minHeight: 40)
            .background(Theme.stop, in: .capsule)
            .contentShape(.capsule)
        }
        .buttonStyle(WatchPress())
        .doubleTapPresses()
        .sensoryFeedback(.stop, trigger: pressed)
        .accessibilityLabel("Stop all ducks")
    }
}
struct WatchPress: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.opacity(configuration.isPressed ? 0.7 : 1).scaleEffect(configuration.isPressed ? 0.97 : 1).animation(.snappy(duration: 0.15), value: configuration.isPressed)
    }
}

/// The frame of every screen: its content, what was just answered, and Stop.
struct WatchPage<Content: View>: View {
    @Environment(WristModel.self) private var model
    var scrolls = true
    @ViewBuilder var content: Content
    var body: some View {
        Group {
            if scrolls {
                ScrollView { content.padding(.horizontal, 4).padding(.bottom, 6) }
            } else {
                content.frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        // Over the content and not beside it: the pad must not change under a finger.
        .overlay(alignment: .bottom) { if let notice = model.notice { WatchToast(notice: notice).padding(.bottom, 4).allowsHitTesting(false) } }
        // Down in the round corners, which stay empty otherwise. The sides keep it clear of their curve.
        .safeAreaInset(edge: .bottom, spacing: 0) {
            WatchStop().padding(.horizontal, 15).padding(.top, scrolls ? 7 : 4).padding(.bottom, 11)
            .background { if scrolls { LinearGradient(colors: [.black.opacity(0), .black.opacity(0.92), .black], startPoint: .top, endPoint: .bottom) } }
        }
        .ignoresSafeArea(.container, edges: .bottom)
        .animation(.snappy, value: model.notice)
        .sensoryFeedback(trigger: model.notice) { _, new in new.map { $0.bad ? .error : .success } }
    }
}
struct WatchToast: View {
    var notice: WristModel.Notice
    var body: some View {
        Text(notice.text).font(WatchFont.label).lineLimit(3).multilineTextAlignment(.center)
            .foregroundStyle(notice.bad ? Theme.amberText : Theme.ink)
            .padding(.horizontal, 12).padding(.vertical, 6)
            .background(Theme.paper, in: .rect(cornerRadius: 14))
            .overlay { RoundedRectangle(cornerRadius: 14).strokeBorder(Theme.line, lineWidth: 1) }
            .transition(.move(edge: .bottom).combined(with: .opacity))
    }
}

/// Why something does not work now, and the way out of it.
struct WatchObstacle: View {
    @Environment(WristModel.self) private var model
    var centered = false
    @State private var enabling = false
    @State private var rising = false
    var body: some View {
        if let why = model.obstacle {
            VStack(alignment: centered ? .center : .leading, spacing: 5) {
                Label { Text(why).fixedSize(horizontal: false, vertical: true) } icon: {
                    Image(systemName: model.route == .phone ? "exclamationmark.circle.fill" : model.route == .alone ? "iphone.slash" : "wifi.exclamationmark")
                        .foregroundStyle(Theme.amber)
                }
                .font(WatchFont.label).foregroundStyle(Theme.ink)
                .multilineTextAlignment(centered ? .center : .leading)
                .padding(.horizontal, 3)
                if let way = model.way {
                    if way == .care {
                        Text("Open Care on your iPhone.").font(WatchFont.small).foregroundStyle(Theme.sub)
                    } else {
                        Button { go(way) } label: { Text(title(way)) }.buttonStyle(WatchGo(busy: !model.busy.isEmpty))
                    }
                }
            }
            .padding(7)
            .frame(maxWidth: .infinity, alignment: centered ? .center : .leading)
            .background(Theme.cream, in: .rect(cornerRadius: 16))
            .sheet(isPresented: $enabling) { WatchEnable() }
            .confirmationDialog("Is there room around \(model.duck?.name ?? "the duck")? It stands up by itself.", isPresented: $rising, titleVisibility: .visible) {
                Button(title(model.way ?? .getUp)) { Task { await model.getUp() } }
            }
        }
    }
    private func title(_ way: WristDuck.Way) -> LocalizedStringKey {
        switch way {
        case .enable, .resume: "Switch motion on"
        case .takeBack: "Take back"
        case .takeOver: "Take over"
        case .getUp: "Get up"
        case .start: "Start"
        case .endGame: "End game"
        case .care: "Open Care"
        }
    }
    private func go(_ way: WristDuck.Way) {
        switch way {
        case .resume: Task { await model.enable(keep: false) }
        // A person looks at a real duck before it may move.
        case .enable, .takeBack: if model.duck?.bird.isReal == true { enabling = true } else { Task { await model.enable(keep: false) } }
        case .takeOver: if model.duck?.bird.isReal == true { enabling = true } else { Task { await model.enable(keep: nil) } }
        case .getUp, .start: rising = true
        case .endGame: Task { await model.endGame() }
        case .care: break
        }
    }
}
struct WatchGo: ButtonStyle {
    var busy = false
    func makeBody(configuration: Configuration) -> some View {
        ZStack {
            configuration.label.opacity(busy ? 0 : 1)
            if busy { ProgressView().controlSize(.small).tint(Theme.onGreen) }
        }
        .font(WatchFont.title).lineLimit(1).minimumScaleFactor(0.7)
        .foregroundStyle(Theme.onGreen)
        .padding(.horizontal, 12)
        .frame(maxWidth: .infinity, minHeight: 34)
        .background(Theme.green, in: .capsule)
        .opacity(configuration.isPressed ? 0.7 : 1)
    }
}

/// Before a real duck may move from the wrist.
struct WatchEnable: View {
    @Environment(WristModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var keep = true
    var body: some View {
        WatchPage {
            VStack(alignment: .leading, spacing: 8) {
                Text("Check that \(model.duck?.name ?? "the duck") is on a clear, level floor and in sight. Keep people and pets away.")
                    .font(WatchFont.label).foregroundStyle(Theme.ink).fixedSize(horizontal: false, vertical: true)
                // With an older dashboard motion ends with the phone's connection, unless the person wants it to stay.
                if model.duck?.shared == false {
                    Toggle(isOn: $keep) { Text("Keep motion on").font(WatchFont.label).foregroundStyle(Theme.ink) }
                        .tint(Theme.green).padding(.horizontal, 10).padding(.vertical, 6)
                        .background(Theme.paper, in: .rect(cornerRadius: 14))
                }
                Button("Switch motion on") {
                    let keep = keep
                    dismiss()
                    Task { await model.enable(keep: keep) }
                }
                .buttonStyle(WatchGo())
                Text(keep ? "For everybody and for agents, until somebody switches it off." : "Stop, a fall or a lost link switches it off again.")
                    .font(WatchFont.small).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

/// The duck with its battery around it.
struct WatchBattery: View {
    var bird: Glance.Bird
    var size: CGFloat = 58
    var body: some View {
        let level = Double(bird.battery ?? 0) / 100, width = size * 0.1
        ZStack {
            Circle().stroke(Theme.line, lineWidth: width)
            // The last level of a duck that is away says nothing.
            if bird.battery != nil, bird.online {
                Circle().trim(from: 0, to: max(0.02, level))
                    .stroke(Self.color(bird.battery), style: StrokeStyle(lineWidth: width, lineCap: .round))
                    .rotationEffect(.degrees(-90))
                    .animation(.snappy, value: level)
            }
            PixelDuck(shell: bird.color).frame(width: size * 0.62).opacity(bird.online ? 1 : 0.4)
        }
        .padding(width / 2)
        .frame(width: size, height: size)
        .accessibilityHidden(true)
    }
    static func color(_ percent: Int?) -> Color {
        guard let percent else { return Theme.sub }
        return percent < 15 ? Theme.stop : percent < 30 ? Theme.amber : Theme.green
    }
}

/// A card that opens a screen or does one thing.
struct WatchTile: View {
    var title: LocalizedStringKey
    var symbol: String
    var strong = false
    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Image(systemName: symbol).font(.system(size: 19, weight: .semibold)).foregroundStyle(strong ? Theme.onGreen : Theme.green).frame(height: 22)
            Text(title).font(WatchFont.label.weight(.semibold)).foregroundStyle(strong ? Theme.onGreen : Theme.ink).lineLimit(1).minimumScaleFactor(0.55)
        }
        .padding(.horizontal, 10).padding(.vertical, 8)
        .frame(maxWidth: .infinity, minHeight: 56, alignment: .leading)
        .background(strong ? Theme.green : Theme.base, in: .rect(cornerRadius: 17))
        .contentShape(.rect(cornerRadius: 17))
    }
}
struct WatchRow<Trailing: View>: View {
    var title: String
    var detail: String?
    var symbol: String?
    @ViewBuilder var trailing: Trailing
    var body: some View {
        HStack(spacing: 9) {
            if let symbol { Image(systemName: symbol).font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.green).frame(width: 22) }
            VStack(alignment: .leading, spacing: 1) {
                Text(title).font(WatchFont.title).foregroundStyle(Theme.ink).lineLimit(2).minimumScaleFactor(0.8)
                if let detail, !detail.isEmpty { Text(detail).font(WatchFont.small).foregroundStyle(Theme.sub).lineLimit(2) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            trailing
        }
        .padding(.horizontal, 11).padding(.vertical, 8)
        .frame(maxWidth: .infinity, minHeight: 46, alignment: .leading)
        .background(Theme.base, in: .rect(cornerRadius: 16))
        .contentShape(.rect(cornerRadius: 16))
    }
}
extension WatchRow where Trailing == EmptyView {
    init(title: String, detail: String? = nil, symbol: String? = nil) { self.init(title: title, detail: detail, symbol: symbol) { EmptyView() } }
}

extension View {
    func doubleTapPresses() -> some View {
        handGestureShortcut(.primaryAction)
    }
    /// The crown without a scroll bar. `moved` gets turns of the crown, up positive.
    func crown(_ moved: @escaping (Double) -> Void) -> some View {
        modifier(WatchCrown(moved: moved))
    }
}
private struct WatchCrown: ViewModifier {
    var moved: (Double) -> Void
    @State private var place = 0.0
    @FocusState private var focused: Bool
    /// About how far the value goes in one turn of the crown at medium sensitivity.
    private let perTurn = 8.0
    func body(content: Content) -> some View {
        content.focusable().focused($focused)
            .digitalCrownRotation($place, from: -100_000, through: 100_000, sensitivity: .medium, isContinuous: true, isHapticFeedbackEnabled: false)
            .digitalCrownAccessory(.hidden)
            .onChange(of: place) { old, new in if abs(new - old) < 1000 { moved((new - old) / perTurn) } }
            .onAppear { focused = true }
    }
}
