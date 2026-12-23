import QuackKit
import SwiftUI

/// Pushed inside the Talk tab's NavigationStack. The call goes on when this screen closes.
struct CallScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var info: AgentsInfo?
    @State private var trouble = ""
    var body: some View {
        let voice = model.voice
        Group {
            if voice.isOn { CallStage() } else { CallStart(info: info, trouble: trouble) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.stage.ignoresSafeArea())
        .navigationTitle(voice.isOn ? "" : "Voice call")
        .navigationBarTitleDisplayMode(.inline)
        .animation(.snappy, value: voice.isOn)
        .haptic(trigger: voice.state) { old, new in
            switch new {
            case .on: .success
            case .ended: .warning
            case .off: old == .on ? .impact : nil
            case .connecting: nil
            }
        }
        .onAppear { voice.isShown = true }
        .onDisappear { voice.isShown = false }
        // What a call needs can change on the dashboard while this screen is open.
        .task(id: voice.isOn) {
            while !voice.isOn, !Task.isCancelled {
                do { info = try await flock.api.agents(); trouble = "" } catch is CancellationError { return } catch { trouble = error.localizedDescription }
                try? await Task.sleep(for: .seconds(4))
            }
        }
        #if DEBUG
        // `-call YES` calls through this phone, `-call duck` through the duck's own microphone.
        .task {
            let way = UserDefaults.standard.string(forKey: "call")
            guard way == "YES" || way == "duck" else { return }
            try? await Task.sleep(for: .seconds(1))
            voice.start(through: way == "duck" ? flock.about.first.map { .duck($0.id) } ?? .phone : .phone)
        }
        #endif
    }
}

// MARK: - Before the call

private struct CallStart: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.openURL) private var openURL
    var info: AgentsInfo?
    var trouble: String

    private var devices: [DuckAudio] { info?.voice.devices ?? [] }
    private var name: String { if case .duck(let id) = way { flock.duck(id)?.name ?? "your duck" } else { flock.focus?.name ?? "your ducks" } }
    /// The chosen way, or this phone when that duck cannot be called any more.
    private var way: VoiceSession.Through {
        if case .duck(let id) = model.voice.through, info != nil, !devices.contains(where: { $0.slug == id }) { return .phone }
        return model.voice.through
    }
    /// Why no call can start now, and the screen that helps.
    private var blocked: (text: String, way: Screen?)? {
        guard flock.connection == .open else { return ("Waiting for the dashboard.", nil) }
        guard let info else { return trouble.isEmpty ? ("Checking the voice.", nil) : (trouble, nil) }
        if info.locked { return ("This is a local preview. It has no voice.", nil) }
        if !info.voice.ready { return ("Choose a voice and add its key first.", .agents) }
        switch way {
        case .phone: if info.voice.active { return ("Voice is in use on another screen. End that call first.", nil) }
        case .duck(let id):
            guard let device = devices.first(where: { $0.slug == id }) else { return nil }
            if device.active { return ("\(device.name) is in a call already.", nil) }
            if !device.connected { return (device.paired ? "\(device.name)'s microphone is not connected. Start its audio bridge." : "Pair \(device.name)'s microphone on the dashboard, under Agents, Voice.", nil) }
        }
        return nil
    }

    var body: some View {
        let voice = model.voice
        ScrollView {
            VStack(spacing: 24) {
                TwinPorthole(duck: flock.focus ?? flock.targets.first, size: devices.isEmpty ? 210 : 110).padding(.top, 8)
                VStack(spacing: 8) {
                    Text("Talk with \(name)").font(.largeTitle.weight(.bold)).fontDesign(.rounded).multilineTextAlignment(.center)
                    Text("Speak as you would to a person. Interrupt whenever you like.").foregroundStyle(Theme.sub).multilineTextAlignment(.center)
                }
                if case .ended(let reason) = voice.state { ending(reason) }
                if !devices.isEmpty { ways }
                if let info, info.voice.ready {
                    // Talking works without the controls; moving does not.
                    if flock.whyNot != nil { ControlsNotice() }
                    note(info)
                }
            }
            .frame(maxWidth: 520).frame(maxWidth: .infinity)
            .padding(.horizontal, 20).padding(.bottom, 20)
        }
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaInset(edge: .bottom, spacing: 0) { action }
    }

    private func ending(_ reason: String) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            Label(reason, systemImage: "phone.down.fill").frame(maxWidth: .infinity, alignment: .leading)
            if model.voice.denied {
                Button("Open Settings") { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }.buttonStyle(.glass)
            }
        }
        .foregroundStyle(Theme.amberText).font(.subheadline.weight(.medium))
        .padding(16).background(Theme.cream, in: .rect(cornerRadius: Theme.radius))
    }
    private var ways: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Microphone and speaker").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).padding(.leading, 4).accessibilityAddTraits(.isHeader)
            VStack(spacing: 0) {
                option(.phone, title: "This \(UIDevice.current.model)", detail: "You can lock it and keep talking", symbol: UIDevice.current.userInterfaceIdiom == .pad ? "ipad" : "iphone.gen3")
                ForEach(devices) { device in
                    Divider().padding(.leading, 56)
                    option(.duck(device.slug), title: device.name, detail: device.connected ? "Its own microphone and speaker" : device.paired ? "Its microphone is not connected" : "Its microphone is not paired", symbol: "bird.fill")
                }
            }
            .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        }
    }
    private func option(_ to: VoiceSession.Through, title: String, detail: String, symbol: String) -> some View {
        Button { withAnimation(.snappy) { model.voice.through = to } } label: {
            HStack(spacing: 14) {
                Image(systemName: symbol).font(.title3).foregroundStyle(Theme.green).frame(width: 28)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).foregroundStyle(Theme.ink)
                    Text(detail).font(.footnote).foregroundStyle(Theme.sub)
                }
                .multilineTextAlignment(.leading)
                Spacer(minLength: 8)
                if way == to { Image(systemName: "checkmark").fontWeight(.semibold).foregroundStyle(Theme.green) }
            }
            .padding(.horizontal, 14).padding(.vertical, 12).contentShape(.rect)
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(way == to ? .isSelected : [])
    }
    private func note(_ info: AgentsInfo) -> some View {
        let provider = info.voice.options.first { $0.id == info.voice.provider }?.label ?? "the voice provider"
        let there = way != .phone
        return VStack(spacing: 6) {
            Text(flock.api.dashboard.isDemo ? "The demo plays an example call. Your voice stays on this device, and nothing is billed."
                 : "Sound goes to \(provider) while the call runs, and is billed to your account.")
            if there { Text("Keep Quack open during the call. Anyone near \(name) can talk to it.") }
        }
        .font(.footnote).foregroundStyle(Theme.sub).multilineTextAlignment(.center).padding(.horizontal, 12)
    }
    private var action: some View {
        VStack(spacing: 10) {
            if let blocked {
                HStack(spacing: 10) {
                    if info == nil, trouble.isEmpty { ProgressView().controlSize(.small) }
                    Text(blocked.text)
                }
                .font(.subheadline).foregroundStyle(Theme.amberText).multilineTextAlignment(.center)
                if let screen = blocked.way {
                    NavigationLink(value: screen) { Text("Open Agents").frame(maxWidth: 320, minHeight: 34) }.buttonStyle(.glassProminent)
                }
            }
            if blocked?.way == nil {
                Button { model.voice.start(through: way) } label: {
                    Label(isAgain ? "Call again" : "Call", systemImage: "phone.fill").font(.headline).foregroundStyle(blocked == nil ? Theme.onGreen : Theme.sub).frame(maxWidth: 320, minHeight: 34)
                }
                .buttonStyle(.glassProminent).disabled(blocked != nil)
            }
        }
        .modifier(BottomAction())
    }
    private var isAgain: Bool { if case .ended = model.voice.state { return true }; return false }
}

/// The one button at the bottom of a start screen. What scrolls below it fades out instead of showing through.
struct BottomAction: ViewModifier {
    func body(content: Content) -> some View {
        content.padding(.horizontal, 20).padding(.top, 24).padding(.bottom, 12).frame(maxWidth: .infinity)
            .background {
                LinearGradient(stops: [.init(color: Theme.stage.opacity(0), location: 0), .init(color: Theme.stage, location: 0.2)], startPoint: .top, endPoint: .bottom)
                    .ignoresSafeArea()
            }
    }
}

// MARK: - During the call

private struct CallStage: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.verticalSizeClass) private var height
    @Environment(\.dynamicTypeSize) private var type
    @State private var camera = false

    private var duck: Duck? {
        if case .duck(let id) = model.voice.through { return flock.duck(id) }
        return flock.focus ?? flock.targets.first
    }
    private var title: String {
        if case .duck = model.voice.through { return duck?.name ?? "Duck" }
        return flock.focus?.name ?? (flock.targets.count == 1 ? flock.targets[0].name : "Your ducks")
    }

    var body: some View {
        GeometryReader { space in
            if height == .compact || space.size.width > 760 {
                HStack(spacing: 24) {
                    VStack(spacing: 14) {
                        CallHeader(title: title)
                        picture(min(space.size.width * 0.4, space.size.height * 0.5))
                        Spacer(minLength: 0)
                        CallControls()
                    }
                    .frame(width: space.size.width * 0.46)
                    CallCaptions(name: title)
                }
                .padding(.horizontal, 20).padding(.bottom, 10)
            } else {
                VStack(spacing: 14) {
                    CallHeader(title: title)
                    picture(min(space.size.width * 0.62, space.size.height * (type.isAccessibilitySize ? 0.22 : 0.36)))
                    CallCaptions(name: title)
                    CallControls()
                }
                .padding(.horizontal, 16).padding(.bottom, 10)
            }
        }
    }

    private func picture(_ size: CGFloat) -> some View {
        SpeakerRing(size: size) {
            if camera, let duck { CameraView(duck: duck, boxes: false) } else { TwinPorthole(duck: duck, size: size) }
        }
        .overlay(alignment: .bottomTrailing) {
            if duck?.live.camera == true {
                Button { withAnimation(.snappy) { camera.toggle() } } label: {
                    Image(systemName: camera ? "bird.fill" : "video.fill").frame(width: 44, height: 44)
                }
                .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .circle)
                .accessibilityLabel(camera ? "Show the duck" : "Show what the duck sees")
            }
        }
        .padding(.vertical, 12)
    }
}

/// The duck in a round window.
struct TwinPorthole: View {
    var duck: Duck?
    var size: CGFloat
    var body: some View {
        Group {
            if let duck { TwinView(duck: duck, interactive: false) } else { PixelDuck().padding(size * 0.22) }
        }
        .frame(width: size, height: size)
        .background(Theme.paper, in: .circle).clipShape(.circle)
        .accessibilityHidden(true)
    }
}

private struct CallHeader: View {
    @Environment(AppModel.self) private var model
    var title: String
    var body: some View {
        let voice = model.voice
        VStack(spacing: 2) {
            Text(title).font(.title2.weight(.bold)).fontDesign(.rounded).lineLimit(1)
            Group {
                if !voice.waiting.isEmpty { Text(voice.waiting).foregroundStyle(voice.waiting == "Calling" ? Theme.sub : Theme.amberText) }
                else if let started = voice.started { Text(started, style: .timer).monospacedDigit().foregroundStyle(Theme.sub) }
            }
            .font(.subheadline).multilineTextAlignment(.center)
        }
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.updatesFrequently)
    }
}

/// Grows with the voice of whoever speaks: amber for the duck, green for the person.
private struct SpeakerRing<Content: View>: View {
    @Environment(AppModel.self) private var model
    @Environment(\.accessibilityReduceMotion) private var still
    var size: CGFloat
    @ViewBuilder var content: Content
    var body: some View {
        let voice = model.voice, level = voice.level
        let color = voice.speaker == .duck ? Theme.amber : Theme.green
        ZStack {
            ForEach(0..<3) { i in
                Circle().stroke(color.opacity(level > 0 ? 0.5 - Double(i) * 0.15 : 0), lineWidth: 3)
                    .scaleEffect(still ? 1 + 0.03 * Double(i) : 1 + level * (0.07 + 0.075 * Double(i)))
            }
            content.frame(width: size, height: size).clipShape(.circle)
            Circle().stroke(voice.speaker == .nobody ? Theme.line : color, lineWidth: 3)
        }
        .frame(width: size, height: size)
        .animation(.smooth(duration: 0.12), value: level)
        .animation(.smooth, value: voice.speaker)
        .contentShape(.circle)
        .onTapGesture { voice.interrupt() }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(voice.speaker == .duck ? "The duck is speaking" : voice.speaker == .person ? "You are speaking" : "Nobody is speaking")
        .accessibilityAction(named: "Interrupt") { voice.interrupt() }
    }
}

private struct CallCaptions: View {
    @Environment(AppModel.self) private var model
    var name: String
    var body: some View {
        let lines = model.voice.captions.lines
        ScrollView {
            LazyVStack(spacing: 12) {
                ForEach(lines) { line in
                    CaptionLine(line: line, name: name).id(line.id)
                        .opacity(line.id == lines.last?.id || lines.count < 3 ? 1 : 0.75)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .padding(.vertical, 8)
            .animation(.snappy, value: lines.count)
        }
        .defaultScrollAnchor(.bottom)
        .defaultScrollAnchor(.bottom, for: .sizeChanges)
        .scrollIndicators(.hidden)
        .mask { VStack(spacing: 0) { LinearGradient(colors: [.clear, .black], startPoint: .top, endPoint: .bottom).frame(height: 20); Color.black } }
        .overlay {
            if lines.isEmpty, model.voice.waiting.isEmpty { Text("Say something. The words appear here.").font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.center) }
        }
    }
}

private struct CaptionLine: View {
    var line: VoiceCaptions.Line
    var name: String
    var body: some View {
        switch line.content {
        case .said(true, let text, let final):
            HStack {
                Spacer(minLength: 48)
                // A sound without words was still heard, so it is shown.
                Text(text.isEmpty ? (final ? "Heard you, without words" : "…") : text)
                    .foregroundStyle(text.isEmpty ? Theme.sub : Theme.ink)
                    .padding(.horizontal, 14).padding(.vertical, 9)
                    .background(Theme.mint, in: .rect(cornerRadius: 18))
            }
            .accessibilityElement(children: .combine).accessibilityLabel("You: \(text.isEmpty ? "no words" : text)")
        case .said(false, let text, _):
            Text(text.isEmpty ? "…" : text).font(.title3.weight(.medium)).fontDesign(.rounded).foregroundStyle(Theme.ink)
                .frame(maxWidth: .infinity, alignment: .leading).padding(.trailing, 32)
                .accessibilityLabel("\(name): \(text)")
        case .tool(let tool):
            let title = tool.name.replacingOccurrences(of: "duck_", with: "").titled
            // The dashboard's answer often begins with the tool's name, which is there already.
            let detail = tool.text.lowercased().hasPrefix(title.lowercased() + " · ") ? String(tool.text.dropFirst(title.count + 3)) : tool.text
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Image(systemName: tool.ok == false ? "exclamationmark.triangle.fill" : tool.ok == nil ? "ellipsis" : "checkmark.circle.fill")
                    .foregroundStyle(tool.ok == false ? Theme.amberText : Theme.green)
                (Text(title).fontWeight(.semibold) + Text(detail.isEmpty ? "" : "  \(detail)").foregroundStyle(Theme.sub)).lineLimit(3)
                Spacer(minLength: 0)
            }
            .font(.footnote).padding(.horizontal, 12).padding(.vertical, 9)
            .background(Theme.paper, in: .rect(cornerRadius: 14))
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(title), \(tool.ok == false ? "failed" : tool.ok == nil ? "running" : "done"). \(detail)")
        }
    }
}

// MARK: - Controls

private struct CallControls: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        @Bindable var voice = model.voice
        let here = voice.through == .phone
        GlassEffectContainer(spacing: 20) {
            HStack(alignment: .top, spacing: 22) {
                if here {
                    CallButton(voice.muted ? "Unmute" : "Mute", symbol: voice.muted ? "mic.slash.fill" : "mic.fill", on: voice.muted) { voice.muted.toggle() }
                    RouteButton()
                }
                CallButton("End", symbol: "phone.down.fill", strong: true) { voice.stop() }
            }
        }
        .frame(maxWidth: .infinity)
        .haptic(.selection, trigger: voice.muted)
    }
}
/// A round button with its word below.
struct CallButton: View {
    var title: String
    var symbol: String
    var on = false, strong = false
    var action: () -> Void
    init(_ title: String, symbol: String, on: Bool = false, strong: Bool = false, action: @escaping () -> Void) {
        self.title = title; self.symbol = symbol; self.on = on; self.strong = strong; self.action = action
    }
    var body: some View {
        Button(action: action) { CallButtonLook(title: title, symbol: symbol, on: on, strong: strong) }
            .buttonStyle(.plain)
            .accessibilityLabel(title)
    }
}
private struct CallButtonLook: View {
    var title: String
    var symbol: String
    var on = false, strong = false
    var body: some View {
        VStack(spacing: 6) {
            // Red belongs to Stop, which halts ducks. Hanging up is ink, so nobody mistakes one for the other.
            Image(systemName: symbol).font(.title2).contentTransition(.symbolEffect(.replace))
                .foregroundStyle(strong ? Theme.paper : on ? Theme.onGreen : Theme.ink)
                .frame(width: 64, height: 64)
                .glassEffect(strong ? .regular.tint(Theme.ink).interactive() : on ? .regular.tint(Theme.green).interactive() : .regular.interactive(), in: .circle)
            Text(title).font(.caption).foregroundStyle(Theme.sub).lineLimit(1).minimumScaleFactor(0.7).frame(maxWidth: 92)
        }
        .contentShape(.rect)
    }
}
/// Loudspeaker or earpiece; with headphones or a car around, the system's own choice of all of them.
private struct RouteButton: View {
    var body: some View {
        let audio = PhoneAudio.shared, route = audio.route
        if route.choices {
            CallButtonLook(title: route.name, symbol: route.symbol)
                .overlay { RoutePicker().accessibilityLabel("Sound output, \(route.name)") }
        } else {
            CallButton("Speaker", symbol: route.loud ? "speaker.wave.2.fill" : "speaker.fill", on: route.loud) { audio.toggleSpeaker() }
                .accessibilityAddTraits(route.loud ? .isSelected : [])
        }
    }
}
