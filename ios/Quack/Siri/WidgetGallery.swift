#if DEBUG
import ActivityKit
import QuackKit
import SwiftUI
import WidgetKit

/// The real faces of the widgets at their real sizes, because the simulator cannot place widgets by script:
/// `-screen siri -gallery small|medium|large|duck|launch|camera|lock|tinted|activity|cards`, `-several YES`, `-scroll <points>`.
struct WidgetGallery: View {
    var page: String
    private let now = Date.now
    private static func bird(_ name: String, _ color: Shell, _ battery: Int?, _ mood: String, warn: Bool = false, online: Bool = true, doing: String = "", thinker: Bool = false) -> Glance.Bird {
        var b = Glance.Bird(Duck(about: About(id: name.lowercased(), name: name, color: color)))
        b.battery = battery; b.mood = mood; b.warn = warn; b.online = online; b.doing = doing; b.thinker = thinker; return b
    }
    private static let flock = [bird("Pip", .sky, 86, "Ready", thinker: true), bird("Marmalade", .cream, 24, "Motion off", warn: true), bird("Dot", .lavender, 61, "Ready", doing: "Curious"),
                                bird("Graphite", .graphite, nil, "Offline", warn: true, online: false), bird("Waddles", .cream, 9, "Fallen", warn: true), bird("Echo", .sky, 100, "Ready"), bird("Moss", .cream, 55, "Ready")]
    private func glance(_ count: Int, minutes: Double = 3, from first: Int = 0) -> Glance { Glance(dashboard: "Quack", date: now.addingTimeInterval(-minutes * 60), birds: Array(Self.flock.dropFirst(first).prefix(count))) }
    private var actions: [ActionEntity] { [ActionEntity.usual(0) ?? ActionEntity(.step, "look left"), ActionEntity.usual(1) ?? ActionEntity(.step, "turn left 180 degrees")] }

    static let small = CGSize(width: 158, height: 158), medium = CGSize(width: 338, height: 158), large = CGSize(width: 338, height: 354)
    static let tiny = CGSize(width: 148, height: 148), circle = CGSize(width: 72, height: 72), rectangle = CGSize(width: 160, height: 72)

    var body: some View {
        ScrollView {
            VStack(spacing: 16) { pages }.padding(.vertical, 14).frame(maxWidth: .infinity)
                .offset(y: -UserDefaults.standard.double(forKey: "scroll"))
        }
        .background(LinearGradient(colors: ["lock", "activity", "tinted"].contains(page) ? [Color(hex: 0x24415E), Color(hex: 0x5B3E63)] : [Color(hex: 0x9CC7D8), Color(hex: 0xE9D3B0)], startPoint: .top, endPoint: .bottom))
        .toolbarVisibility(.hidden, for: .navigationBar)
    }
    @ViewBuilder private var pages: some View {
        switch page {
        case "small":
            HStack(spacing: 20) { home(FlockFace(glance: glance(1), now: now, family: .systemSmall), .sky); home(FlockFace(glance: glance(1, from: 1), now: now, family: .systemSmall), .cream) }
            HStack(spacing: 20) { home(FlockFace(glance: glance(2), now: now, family: .systemSmall)); home(FlockFace(glance: glance(4), now: now, family: .systemSmall)) }
            HStack(spacing: 20) { home(FlockFace(glance: glance(7), now: now, family: .systemSmall)); home(FlockFace(glance: nil, now: now, family: .systemSmall)) }
            HStack(spacing: 20) { home(FlockFace(glance: glance(1, minutes: 190, from: 2), now: now, family: .systemSmall), .lavender); home(FlockFace(glance: glance(1, from: 3), now: now, family: .systemSmall), .graphite) }
        case "medium":
            home(FlockFace(glance: glance(1), now: now, family: .systemMedium), .sky, Self.medium)
            home(FlockFace(glance: glance(2), now: now, family: .systemMedium), nil, Self.medium)
            home(FlockFace(glance: glance(4), now: now, family: .systemMedium), nil, Self.medium)
            home(FlockFace(glance: nil, now: now, family: .systemMedium), nil, Self.medium)
        case "large":
            home(FlockFace(glance: glance(1), now: now, family: .systemLarge), .sky, Self.large)
            home(FlockFace(glance: glance(4), now: now, family: .systemLarge), nil, Self.large)
        case "large2":
            home(FlockFace(glance: glance(7), now: now, family: .systemLarge), nil, Self.large)
            home(FlockFace(glance: glance(2), now: now, family: .systemLarge), nil, Self.large)
        case "duck":
            HStack(spacing: 20) { duck(0, .systemSmall); duck(1, .systemSmall) }
            HStack(spacing: 20) { duck(3, .systemSmall, minutes: 300); home(DuckFace(bird: Self.flock[2], actions: actions, date: now, now: now, family: .systemSmall), .lavender, Self.tiny) }
            duck(0, .systemMedium); duck(1, .systemMedium)
        case "launch":
            HStack(spacing: 20) { launch(false, .systemSmall); launch(true, .systemSmall) }
            launch(false, .systemMedium)
            HStack(spacing: 20) { home(LaunchFace(talk: false, bird: Self.flock[1], family: .systemSmall), .cream); home(LaunchFace(talk: true, bird: nil, family: .systemSmall)) }
        case "camera":
            HStack(spacing: 20) { home(picture(.systemSmall)); home(PictureFace(name: "Pip", picture: nil, on: false, date: nil, now: now, family: .systemSmall)) }
            home(picture(.systemMedium), nil, Self.medium)
            home(PictureFace(name: "Pip", picture: nil, on: false, date: nil, now: now, family: .systemMedium), nil, Self.medium)
            home(PictureFace(name: "Pip", picture: nil, on: true, date: nil, now: now, family: .systemMedium), nil, Self.medium)
        case "lock":
            ForEach([1, 4, 0], id: \.self) { count in
                VStack(spacing: 10) {
                    LockFace(birds: glance(count).birds, date: now, now: now, family: .accessoryInline).font(.system(size: 17, weight: .semibold)).frame(height: 26)
                    HStack(spacing: 14) {
                        LockFace(birds: glance(count).birds, date: now, now: now, family: .accessoryRectangular).frame(width: 160, height: 72)
                        LockFace(birds: glance(count).birds, date: now, now: now, family: .accessoryCircular).frame(width: 72, height: 72).clipShape(.circle)
                    }
                }
                .foregroundStyle(.white).environment(\.widgetRenderingMode, .vibrant).environment(\.colorScheme, .dark)
            }
            HStack(spacing: 14) { ForEach([false, true], id: \.self) { LaunchFace(talk: $0, bird: Self.flock[0], family: .accessoryCircular).frame(width: 72, height: 72).clipShape(.circle) } }
                .foregroundStyle(.white).environment(\.widgetRenderingMode, .vibrant).environment(\.colorScheme, .dark)
            // StandBy: the small widget, larger and without its background.
            HStack(spacing: 0) {
                standby(DuckFace(bird: Self.flock[0], actions: actions, date: now, now: now, family: .systemSmall)); standby(FlockFace(glance: glance(1, from: 1), now: now, family: .systemSmall))
            }
            .background(.black)
        case "tinted":
            tinted(DuckFace(bird: Self.flock[0], actions: actions, date: now, now: now, family: .systemMedium), Self.medium)
            HStack(spacing: 20) { tinted(FlockFace(glance: glance(4), now: now, family: .systemSmall)); tinted(DuckFace(bird: Self.flock[0], actions: actions, date: now, now: now, family: .systemSmall)) }
            HStack(spacing: 20) { tinted(LaunchFace(talk: false, bird: nil, family: .systemSmall)); tinted(LaunchFace(talk: true, bird: nil, family: .systemSmall)) }
            tinted(FlockFace(glance: glance(4), now: now, family: .systemMedium), Self.medium)
        case "activity": activities
        case "small2": ActivitySmall(about: DuckActivity(duck: "pip", name: "Pip", kind: .game, started: now), state: .init(line: "Laser chase · Watching the floor", battery: 40)).frame(width: 184, height: 74).background(Color(hex: 0x14201A), in: .rect(cornerRadius: 20))
            card(CameraCard(duck: "pip", name: "Pip", said: "I see a person and an open door.", picture: scene, date: now))
        case "cards":
            card(NextCard(moment: Moment(said: "Pip walked forward.", duck: "Pip", again: nil), bird: Self.flock[0]))
            card(StatusCard(birds: Array(Self.flock.prefix(3)), date: now))
            card(CameraCard(duck: "pip", name: "Pip", said: "I see a person and an open door.", picture: scene, date: now))
        default: Text("No such page")
        }
    }
    @ViewBuilder private var activities: some View {
        let call = DuckActivity(duck: "pip", name: "Pip", kind: .call, started: now.addingTimeInterval(-151))
        let saying = DuckActivity.ContentState(line: "I can see the door. It is open, and somebody left their shoes in front of it.", battery: 86, speaking: true)
        let game = DuckActivity(duck: "m", name: "Marmalade", kind: .game, started: now.addingTimeInterval(-3725))
        let kicks = DuckActivity.ContentState(line: "Ball game · Approaching · 0.62 m away · 3 kicks", battery: 12)
        ActivityCard(about: call, state: saying).background(Color(hex: 0x14201A), in: .rect(cornerRadius: 26)).padding(.horizontal, 14)
        ActivityCard(about: game, state: kicks).background(Color(hex: 0x14201A), in: .rect(cornerRadius: 26)).padding(.horizontal, 14)
        ActivityCard(about: DuckActivity(duck: "pip", name: "Pip", kind: .drive, started: now), state: .init(line: "Driving", battery: 86), stale: true).background(Color(hex: 0x14201A), in: .rect(cornerRadius: 26)).padding(.horizontal, 14)
        // The island's own frame is the system's; this shows how the pieces sit together.
        VStack(spacing: 6) {
            HStack(spacing: 9) {
                DuckHead(about: call).frame(width: 38, height: 38)
                VStack(alignment: .leading, spacing: 0) { Text("Pip").font(.system(size: 16, weight: .bold, design: .rounded)); ActivityKind(about: call, state: saying) }
                Spacer(); ActivityClock(since: call.started).font(.system(size: 16, weight: .semibold, design: .rounded))
            }
            HStack(spacing: 12) { Text(saying.line).font(.system(size: 15, weight: .medium)).lineLimit(2).frame(maxWidth: .infinity, alignment: .leading); ActivityButton(kind: .call) }
        }
        .foregroundStyle(.white).padding(20).background(.black, in: .rect(cornerRadius: 44)).padding(.horizontal, 10)
        HStack(spacing: 14) {
            HStack { PixelDuck(shell: .sky).frame(width: 27); Spacer(); Image(systemName: "waveform").foregroundStyle(Color(hex: 0x48D98C)) }.padding(.horizontal, 9).frame(width: 220, height: 37).background(.black, in: .capsule)
            PixelDuck(shell: .sky).padding(6).frame(width: 37, height: 37).background(.black, in: .circle)
        }
        ActivitySmall(about: call, state: saying).frame(width: 184, height: 74).background(Color(hex: 0x14201A), in: .rect(cornerRadius: 20))
    }

    private func duck(_ i: Int, _ family: WidgetFamily, minutes: Double = 3) -> some View {
        home(DuckFace(bird: Self.flock[i], actions: actions, date: now.addingTimeInterval(-minutes * 60), now: now, family: family), Self.flock[i].color, family == .systemSmall ? Self.small : Self.medium)
    }
    private func launch(_ talk: Bool, _ family: WidgetFamily) -> some View { home(LaunchFace(talk: talk, bird: Self.flock[0], family: family), .sky, family == .systemSmall ? Self.small : Self.medium) }
    private func home(_ face: some View, _ shell: Shell? = nil, _ size: CGSize = small) -> some View {
        face.frame(width: size.width, height: size.height).background(NestBackground(shell: shell)).clipShape(.rect(cornerRadius: 24, style: .continuous))
    }
    private func tinted(_ face: some View, _ size: CGSize = small) -> some View {
        // The system keeps only how opaque each part is, and paints it in one colour.
        Color.white.mask { face.frame(width: size.width, height: size.height) }.frame(width: size.width, height: size.height)
            .background(.white.opacity(0.14)).clipShape(.rect(cornerRadius: 24, style: .continuous))
            .environment(\.widgetRenderingMode, .accented).environment(\.colorScheme, .dark)
    }
    private func standby(_ face: some View) -> some View {
        face.frame(width: 158, height: 158).scaleEffect(1.2).frame(width: 196, height: 196).environment(\.colorScheme, .dark)
    }
    private func card(_ view: some View) -> some View { view.background(Theme.paper, in: .rect(cornerRadius: 28)).padding(.horizontal, 16) }
    private func picture(_ family: WidgetFamily) -> some View { PictureFace(name: "Pip", picture: scene, on: true, date: now.addingTimeInterval(-240), now: now, family: family) }
    /// A drawn stand-in for a camera picture.
    private var scene: Image {
        let renderer = ImageRenderer(content: ZStack(alignment: .bottom) {
            LinearGradient(colors: [Color(hex: 0xE8DCC8), Color(hex: 0xC9B79A)], startPoint: .top, endPoint: .bottom)
            Rectangle().fill(Color(hex: 0x8A6B4A)).frame(height: 110)
            HStack(alignment: .bottom, spacing: 70) { RoundedRectangle(cornerRadius: 6).fill(Color(hex: 0x5E7F93)).frame(width: 90, height: 210); Circle().fill(Color(hex: 0xD2553F)).frame(width: 54) }.padding(.bottom, 60)
        }.frame(width: 480, height: 360))
        return renderer.uiImage.map(Image.init(uiImage:)) ?? Image(systemName: "photo")
    }
}
#endif
