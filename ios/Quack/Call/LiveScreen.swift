import QuackKit
import SwiftUI

/// Pushed inside the Talk tab's NavigationStack. The session goes on while other screens of the app are open.
struct LiveScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var info: AgentsInfo?
    @State private var trouble = ""
    private var duck: Duck? {
        if model.session.isOn { return flock.duck(model.session.duck) }
        return flock.focus ?? (flock.about.count == 1 ? flock.duck(flock.about[0].id) : nil)
    }
    var body: some View {
        let live = model.session
        Group {
            if live.isOn, let duck { LiveStage(duck: duck) }
            else if let duck { LiveStart(duck: duck, info: $info, trouble: trouble) }
            else { choose }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Theme.stage.ignoresSafeArea())
        .navigationTitle(live.isOn ? duck?.name ?? "" : "Live session")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar { if !live.isOn, flock.about.count > 1 { ToolbarItem(placement: .topBarTrailing) { DuckPicker() } } }
        .animation(.snappy, value: live.isOn)
        .haptic(trigger: live.state) { _, new in
            switch new {
            case .on: .success
            case .ended: .warning
            default: nil
            }
        }
        .haptic(.impact, trigger: live.reactions.last)
        .onAppear { live.isShown = true }
        .onDisappear { live.isShown = false }
        // What a session needs can change on the dashboard while this screen is open.
        .task(id: live.isOn) {
            while !live.isOn, !Task.isCancelled {
                do {
                    info = try await flock.api.agents(); trouble = ""
                    if let new = try? await flock.api.settings(), model.settings != new { model.settings = new }
                } catch is CancellationError { return } catch { trouble = error.localizedDescription }
                try? await Task.sleep(for: .seconds(4))
            }
        }
    }
    private var choose: some View {
        ContentUnavailableView {
            Label("Choose one duck", systemImage: "eye.fill")
        } description: { Text("A live session is with one duck at a time.") } actions: {
            ForEach(flock.about) { duck in Button(duck.name) { model.show(duck: duck.id) }.buttonStyle(.glass) }
        }
    }
}

// MARK: - Before the session

private struct LiveStart: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.openURL) private var openURL
    @AppStorage("livePace") private var pace = 6
    var duck: Duck
    @Binding var info: AgentsInfo?
    var trouble: String
    @State private var allowing = false

    private var needs: [LiveSessionNeed] {
        guard flock.connection == .open else { return [.init(id: "offline", text: "Waiting for the dashboard.", way: .none)] }
        if info == nil, !trouble.isEmpty { return [.init(id: "loading", text: trouble, way: .none)] }
        return LiveSessionNeed.missing(info, duck: duck, settings: model.settings, whyNot: flock.whyNot, microphone: Self.microphone, camera: PhoneCamera.permission)
    }
    private static var microphone: LiveSessionNeed.Permission {
        switch PhoneAudio.permission {
        case .granted: .granted
        case .denied: .denied
        default: .askable
        }
    }
    private var hearsItself: Bool { duck.isReal && info?.voice.devices.first { $0.slug == duck.id }?.connected == true }

    var body: some View {
        @Bindable var live = model.session
        let needs = needs
        ScrollView {
            VStack(spacing: 24) {
                TwinPorthole(duck: duck, size: needs.isEmpty ? 170 : 120).padding(.top, 8)
                VStack(spacing: 8) {
                    Text("Let \(duck.name) look around").font(.largeTitle.weight(.bold)).fontDesign(.rounded).multilineTextAlignment(.center)
                    Text(senses).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
                }
                if case .ended(let reason) = live.state, live.duck == duck.id { ending(reason) }
                if !needs.isEmpty { missing(needs) }
                // On a preview no choice helps, so none is offered.
                if !needs.contains(where: { $0.id == "locked" }) { VStack(spacing: 0) {
                    paces
                    if !duck.isReal {
                        Divider().padding(.leading, 16)
                        row("Camera") { Picker("Camera", selection: $live.front) { Text("Front").tag(true); Text("Back").tag(false) } }
                    }
                }
                .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
                cost }
            }
            .frame(maxWidth: 520).frame(maxWidth: .infinity)
            .padding(.horizontal, 20).padding(.bottom, 20)
        }
        .scrollBounceBehavior(.basedOnSize)
        // While something is missing, the way to it matters, and a dead button would only cover it.
        .safeAreaInset(edge: .bottom, spacing: 0) {
            if needs.isEmpty {
                Button { live.start(duck: duck.id, seconds: pace) } label: {
                    Label("Start", systemImage: "eye.fill").font(.headline).foregroundStyle(Theme.onGreen).frame(maxWidth: 320, minHeight: 34)
                }
                .buttonStyle(.glassProminent)
                .modifier(BottomAction())
            }
        }
        #if DEBUG
        .task(id: needs.isEmpty) { if needs.isEmpty, live.state == .off, UserDefaults.standard.bool(forKey: "live") { live.start(duck: duck.id, seconds: pace) } }
        #endif
    }

    private var senses: String {
        if !duck.isReal { return "It sees and hears through this \(UIDevice.current.model). It answers with an expression and a line, and never walks." }
        return "It sees through its own camera and hears through \(hearsItself ? "its own microphone" : "this \(UIDevice.current.model)"). It answers with an expression and a line, and never walks."
    }
    private func ending(_ reason: String) -> some View {
        Label(reason, systemImage: "eye.slash.fill").font(.subheadline.weight(.medium)).foregroundStyle(Theme.amberText)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16).background(Theme.cream, in: .rect(cornerRadius: Theme.radius))
    }

    private func missing(_ needs: [LiveSessionNeed]) -> some View {
        // The notice about the controls is a card of its own, with its own button.
        let notice = flock.whyNot != nil && needs.contains { $0.way == .controls }
        let rest = needs.filter { !notice || $0.way != .controls }
        return VStack(alignment: .leading, spacing: 8) {
            Text("Before you start").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).padding(.leading, 4).accessibilityAddTraits(.isHeader)
            if !rest.isEmpty {
                VStack(spacing: 0) {
                    ForEach(rest) { need in
                        if need.id != rest.first?.id { Divider().padding(.leading, 16) }
                        VStack(alignment: .leading, spacing: 10) { Text(need.text).foregroundStyle(Theme.ink); help(need.way) }
                            .frame(maxWidth: .infinity, alignment: .leading).padding(16)
                    }
                }
                .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
            }
            if notice { ControlsNotice() }
        }
    }
    @ViewBuilder private func help(_ way: LiveSessionNeed.Way) -> some View {
        switch way {
        case .none, .controls: EmptyView()
        case .allowGestures: Button("Allow gestures", action: allow).buttonStyle(.glass).disabled(allowing)
        case .settings: NavigationLink("Open Settings", value: Screen.settings).buttonStyle(.glass)
        case .agents: NavigationLink("Open Agents", value: Screen.agents).buttonStyle(.glass)
        case .microphone, .camera: Button("Open the iPhone's Settings") { if let url = URL(string: UIApplication.openSettingsURLString) { openURL(url) } }.buttonStyle(.glass)
        }
    }
    private func allow() {
        guard var wanted = info?.thinkers[duck.id]?.settings else { return }
        wanted.gestures = true; allowing = true
        model.attempt(quiet: true) {
            defer { allowing = false }
            info = try await flock.api.set(thinker: wanted, for: duck.id)
            return ""
        }
    }

    private var paces: some View {
        row("Looks") {
            Picker("Looks", selection: $pace) {
                ForEach(LiveSessionStart.paces, id: \.self) { Text($0 == 60 ? "Every minute" : "Every \($0) seconds").tag($0) }
            }
        }
    }
    private var cost: some View {
        let turns = LiveSessionStart.turns(every: pace)
        return Text(flock.api.dashboard.isDemo ? "The demo only pretends to look and listen. Pictures and sound stay on this device, and nothing is billed."
                    : "Every look costs money. At this pace that is up to \(turns) a minute. Each sends a 4-second clip to OpenAI and can take several requests billed to your account. It runs until you end it.")
            .font(.footnote).foregroundStyle(Theme.sub).multilineTextAlignment(.center).padding(.horizontal, 12)
    }
    private func row(_ title: String, @ViewBuilder _ picker: () -> some View) -> some View {
        HStack { Text(title).foregroundStyle(Theme.ink).accessibilityHidden(true); Spacer(minLength: 8); picker().labelsHidden().tint(Theme.green) }
            .padding(.leading, 16).padding(.trailing, 4).padding(.vertical, 8)
    }
}

// MARK: - During the session

private struct LiveStage: View {
    @Environment(AppModel.self) private var model
    @Environment(\.verticalSizeClass) private var height
    @Environment(\.dynamicTypeSize) private var type
    var duck: Duck
    var body: some View {
        GeometryReader { space in
            if height == .compact || space.size.width > 760 {
                HStack(spacing: 20) { eyes; VStack(spacing: 14) { LiveWords(duck: duck); controls }.frame(width: space.size.width * 0.42) }
                    .padding(.horizontal, 20).padding(.bottom, 10)
            } else {
                VStack(spacing: 14) { eyes.frame(height: space.size.height * (type.isAccessibilitySize ? 0.36 : 0.52)); LiveWords(duck: duck); controls }
                    .padding(.horizontal, 16).padding(.bottom, 10)
            }
        }
    }
    /// What the duck sees, with the duck itself in the corner.
    private var eyes: some View {
        let live = model.session
        return Group {
            if let camera = live.camera { PhoneCameraView(camera: camera) } else { CameraView(duck: duck, boxes: false) }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .clipShape(.rect(cornerRadius: 28))
        .accessibilityElement().accessibilityLabel(duck.isReal ? "What \(duck.name) sees" : "What your camera shows \(duck.name)")
        .overlay(alignment: .topLeading) { LiveStatus().padding(12) }
        .overlay(alignment: .bottomTrailing) { TwinPorthole(duck: duck, size: 104).overlay { Circle().stroke(Theme.amber, lineWidth: 3) }.padding(12) }
    }
    private var controls: some View {
        let live = model.session
        return HStack(alignment: .top, spacing: 22) {
            if live.camera != nil { CallButton("Flip", symbol: "arrow.triangle.2.circlepath.camera.fill") { live.front.toggle() }.accessibilityLabel("Use the \(live.front ? "back" : "front") camera") }
            CallButton("End", symbol: "eye.slash.fill", strong: true) { live.stop() }
        }
        .frame(maxWidth: .infinity)
    }
}

/// What it does now, and how loud the microphone is.
private struct LiveStatus: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        let live = model.session
        HStack(spacing: 8) {
            if live.state == .connecting || live.doing == .thinking { ProgressView().controlSize(.small) }
            else { Image(systemName: live.duckListens ? "ear.fill" : "mic.fill").foregroundStyle(Theme.green).opacity(live.duckListens ? 1 : 0.45 + 0.55 * live.level) }
            Group {
                switch live.doing {
                case _ where live.state == .connecting: Text("Connecting")
                case .watching: Text("Watching and listening")
                case .thinking: Text("Thinking")
                case .waiting(let until): Text("Trying again in \(Text(timerInterval: Date.now...max(.now, until), showsHours: false))")
                case .late: Text("Skipped a late answer")
                }
            }
        }
        .font(.footnote.weight(.semibold)).padding(.horizontal, 12).padding(.vertical, 8)
        .glassEffect(.regular, in: .capsule)
        .accessibilityElement(children: .combine).accessibilityAddTraits(.updatesFrequently)
    }
}

private struct LiveWords: View {
    @Environment(AppModel.self) private var model
    var duck: Duck
    var body: some View {
        let reactions = model.session.reactions
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 14) {
                ForEach(reactions) { reaction in
                    let isLast = reaction.id == reactions.last?.id
                    VStack(alignment: .leading, spacing: 3) {
                        Text(reaction.expression.titled).font(.footnote.weight(.semibold)).foregroundStyle(Theme.amberText)
                        if !reaction.message.isEmpty { Text(reaction.message).font(isLast ? .title2.weight(.semibold) : .body).fontDesign(.rounded).foregroundStyle(isLast ? Theme.ink : Theme.sub) }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .accessibilityElement(children: .combine)
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .padding(.vertical, 8).padding(.horizontal, 4)
            .animation(.snappy, value: reactions.count)
        }
        .defaultScrollAnchor(.bottom)
        .defaultScrollAnchor(.bottom, for: .sizeChanges)
        .scrollIndicators(.hidden)
        .overlay {
            if reactions.isEmpty { Text(duck.isReal ? "\(duck.name) answers here when it noticed something." : "Show \(duck.name) something, or say hello.").font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.center) }
        }
    }
}
