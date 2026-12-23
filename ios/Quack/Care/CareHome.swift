import QuackKit
import SwiftUI

/// The first page: is it well, the one thing to do now, and the way to everything else.
struct CareHome: View {
    let about: About
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var links: API.Links?
    @State private var trouble: String?
    @State private var topic: CareTopic?
    @State private var sure: Sure?
    @State private var round = 0

    private var care: Care { Care(about: about, links: links, desk: CareDesk.of(flock), refresh: { round += 1 }) }

    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                CareHero(care: care, trouble: trouble)
                CareNow(care: care, open: { topic = $0 }, sure: $sure)
                CareTopics(care: care) { topic = $0 }
            }
            .padding(.horizontal, 16).padding(.bottom, 24)
        }
        .background(Theme.stage).pictured()
        .refreshable { await look() }
        .task(id: round) { await look() }
        .navigationDestination(item: $topic) { CareTopicPage(care: care, topic: $0) }
        .sure($sure)
        .onAppear {
            // A long job may end while another tab is open.
            care.desk.onEnd = { [weak model, weak desk = care.desk] job, note in if desk?.open != job.topic { model?.say(note.text, bad: note.bad) } }
            #if DEBUG
            if topic == nil, let name = UserDefaults.standard.string(forKey: "care") { topic = CareTopic(rawValue: name) }
            #endif
        }
    }

    /// Asks for what the first page judges. Each is only a reading; what does not answer is left out.
    private func look() async {
        do { links = try await flock.api.links(about.id); trouble = nil }
        catch is CancellationError { return } catch { trouble = error.localizedDescription; return }
        let care = care
        for _ in 0..<20 where !care.duck.live.online && flock.connection != .open { try? await Task.sleep(for: .milliseconds(200)) }
        guard care.duck.live.online else { return }
        _ = try? await care.ask("robot.health")
        guard care.isReal else { return }
        await withTaskGroup(of: Void.self) { group in
            for call in ["update.status", "os.status", "system.services", "robot.policies", "net.status"] {
                group.addTask { _ = try? await care.desk.ask(care.id, call) }
            }
        }
    }
}

extension Care {
    /// What is known about it now, for advice.
    var reading: CareAdvice.Reading {
        func last(_ call: String) -> JSON? { desk.last(id, call)?.json }
        var r = CareAdvice.Reading()
        r.links = links
        r.health = last("robot.health").map(CareHealth.init)
        r.programs = last("update.status").map(CareProgram.list) ?? []
        r.system = last("os.status").map(CareSystem.init)
        r.units = last("system.services").map(CareUnit.list) ?? []
        r.policies = last("robot.policies").map(CarePolicies.init)
        return r
    }
}

/// The duck, and one sentence about how it is.
private struct CareHero: View {
    let care: Care
    let trouble: String?
    var body: some View {
        let duck = care.duck, health = care.desk.last(care.id, "robot.health").map { CareHealth($0.json) }
        // During a game the picture makes room for the ball. Here it is about the body.
        let alone = { var d = duck; d.live.games = []; return d }()
        let advice = CareAdvice.list(duck, care.reading), worst = advice.first
        VStack(spacing: 0) {
            TwinView(duck: alone, interactive: false).frame(height: 220).clipped()
                // The floor fades out instead of ending at the card.
                .mask(LinearGradient(stops: [.init(color: .black, location: 0.82), .init(color: .clear, location: 1)], startPoint: .top, endPoint: .bottom))
                .padding(.horizontal, -16).accessibilityHidden(true)
            VStack(spacing: 14) {
                VStack(spacing: 4) {
                    Text(worst.map { $0.level == .idea ? "\(care.name) is well" : $0.title } ?? "\(care.name) is well")
                        .font(.title2.bold()).fontDesign(.rounded).multilineTextAlignment(.center).contentTransition(.opacity)
                        .accessibilityAddTraits(.isHeader)
                    Text(trouble ?? (worst.map { $0.level != .idea } == true ? "Here is what helps." : duck.isReal ? "Nothing needs you now." : "A simulated duck. It never wears out."))
                        .font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
                }
                if duck.live.online {
                    let battery = health?.percent ?? duck.live.health.battery?.percent
                    let motor = health?.hottestC ?? duck.live.health.motors?.maxC, board = health?.boardC ?? duck.live.health.cpuTempC
                    ViewThatFits(in: .horizontal) {
                        HStack(spacing: 10) { vitals(battery, motor, board) }
                        VStack(spacing: 8) { vitals(battery, motor, board) }
                    }
                }
            }
            .padding(18).frame(maxWidth: .infinity)
            .background(Theme.paper, in: .rect(cornerRadius: 28))
        }
        .animation(.snappy, value: worst)
    }
    @ViewBuilder private func vitals(_ battery: Double?, _ motor: Double?, _ board: Double?) -> some View {
        let level = battery.map { "\(Int(min(max(($0 / 25).rounded() * 25, 0), 100)))" } ?? "0"
        Vital(symbol: "battery.\(level)percent", name: "Battery", value: battery.map { "\(Int(near: $0))%" }, tint: (battery ?? 100) < 15 ? Theme.stop : (battery ?? 100) < 30 ? Theme.amber : Theme.green)
        Vital(symbol: "gearshape.fill", name: "Warmest motor", value: motor.map { CareWords.number($0.rounded(), "°C") })
        Vital(symbol: "cpu.fill", name: "Board", value: board.map { CareWords.number($0.rounded(), "°C") })
    }
}

/// One number of the duck's body.
struct Vital: View {
    let symbol, name: String
    let value: String?
    var tint = Theme.green
    var body: some View {
        VStack(spacing: 4) {
            Image(systemName: symbol).font(.footnote).foregroundStyle(tint).frame(height: 16)
            Text(value ?? "—").font(.headline).monospacedDigit().contentTransition(.numericText())
            Text(name).font(.caption).foregroundStyle(Theme.sub).lineLimit(1).fixedSize()
        }
        .padding(.vertical, 10).padding(.horizontal, 8).frame(maxWidth: .infinity)
        .background(Theme.base, in: .rect(cornerRadius: 14))
        .accessibilityElement(children: .combine)
    }
}

/// What goes on now, the one thing to do, and what else to know.
private struct CareNow: View {
    let care: Care
    let open: (CareTopic) -> Void
    @Binding var sure: Sure?
    var body: some View {
        let duck = care.duck, advice = CareAdvice.list(duck, care.reading), jobs = care.desk.jobs(of: care.id)
        VStack(spacing: 12) {
            ForEach(jobs) { job in
                Button { open(job.topic) } label: {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack(spacing: 12) {
                            ProgressView()
                            VStack(alignment: .leading, spacing: 2) {
                                Text(job.doing + "…").font(.headline).foregroundStyle(Theme.ink)
                                Text(job.topic.title).font(.subheadline).foregroundStyle(Theme.sub)
                            }
                            Spacer(minLength: 0)
                            Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).accessibilityHidden(true)
                        }
                        if job.topic == .updates { UpdateBar(care: care, program: "daemon") }
                    }
                    .padding(16).background(Theme.mint, in: .rect(cornerRadius: Theme.radius))
                }
                .buttonStyle(.plain)
            }
            if let first = advice.first { card(first, big: first.level != .idea) }
            ForEach(advice.dropFirst()) { card($0, big: false) }
        }
        .animation(.snappy, value: advice)
    }

    private func card(_ a: CareAdvice, big: Bool) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .top, spacing: 12) {
                Image(systemName: a.level == .idea ? "lightbulb.fill" : "exclamationmark.triangle.fill")
                    .foregroundStyle(a.level == .urgent ? Theme.stop : a.level == .soon ? Theme.amber : Theme.green).padding(.top, 2).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 3) {
                    // The headline above already says the first one's name.
                    if !big { Text(a.title).font(.headline) }
                    Text(a.detail).font(big ? .body : .subheadline).foregroundStyle(big ? Theme.ink : Theme.sub)
                    if !big, !a.button.isEmpty { Button { act(a) } label: { Text(a.button).font(.subheadline.weight(.semibold)).frame(minHeight: 28) }.buttonStyle(.bordered).tint(Theme.green).padding(.top, 8) }
                }
                Spacer(minLength: 0)
            }
            if big, !a.button.isEmpty {
                Button { act(a) } label: { Text(a.button).font(.headline).frame(maxWidth: .infinity, minHeight: 30) }.buttonStyle(.glassProminent).tint(Theme.green).foregroundStyle(Theme.onGreen)
            }
        }
        .padding(16).frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        .accessibilityElement(children: .contain)
    }

    private func act(_ a: CareAdvice) {
        switch a.deed {
        case .open(let topic): open(topic)
        case .reconnect: care.refresh()
        case .nothing: break
        case .getUp:
            let up = { care.run("Getting up", on: .power) { try await care.desk.flock.api.getUp(care.id, peer: care.desk.flock.peer) } }
            guard care.isReal else { return up() }
            sure = Sure(symbol: "figure.stand", title: "Help \(care.name) up?", text: "It moves every joint to stand up by itself. Clear the floor around it and keep your hands away.", button: "Get up", danger: false, act: up)
        }
    }
}

/// The way to every page, in groups.
private struct CareTopics: View {
    let care: Care
    let open: (CareTopic) -> Void
    private let groups: [(String, [CareTopic])] = [
        ("Body", [.health, .power, .lifetime, .diagnostics]), ("What it can do", [.policies, .recognition, .gamepad, .tags, .photos]),
        ("Who and where", [.looks, .wifi, .account]), ("Software", [.updates, .system, .services, .report]),
    ]
    var body: some View {
        VStack(spacing: 22) {
            ForEach(groups, id: \.0) { title, topics in
                let ready = topics.filter { care.isReal || !$0.needsRobot }
                if !ready.isEmpty { group(title) { ForEach(ready) { topic in row(topic, last: topic == ready.last) } } }
            }
            if !care.isReal {
                group("A real duck also has") {
                    ForEach(CareTopic.allCases.filter(\.needsRobot)) { topic in
                        line(topic, topic.about).opacity(0.65)
                    }
                }
            }
        }
    }
    private func group(_ title: String, @ViewBuilder rows: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.headline).fontDesign(.rounded).padding(.horizontal, 6).accessibilityAddTraits(.isHeader)
            VStack(spacing: 0) { rows() }.background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        }
    }
    private func row(_ topic: CareTopic, last: Bool) -> some View {
        Button { open(topic) } label: {
            HStack { line(topic, said(topic) ?? topic.about); Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).padding(.trailing, 16).accessibilityHidden(true) }
                .contentShape(.rect)
        }
        .buttonStyle(.plain)
        .overlay(alignment: .bottom) { if !last { Theme.line.frame(height: 0.5).padding(.leading, 60) } }
    }
    private func line(_ topic: CareTopic, _ text: String) -> some View {
        HStack(spacing: 14) {
            Image(systemName: topic.symbol).font(.system(size: 16, weight: .semibold)).foregroundStyle(Theme.green).frame(width: 32, height: 32)
                .background(Theme.mint, in: .rect(cornerRadius: 9)).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 1) {
                Text(topic.title).foregroundStyle(Theme.ink)
                Text(text).font(.footnote).foregroundStyle(Theme.sub).multilineTextAlignment(.leading)
            }
            Spacer(minLength: 8)
        }
        .padding(.leading, 14).padding(.vertical, 11).frame(minHeight: 44)
        .accessibilityElement(children: .combine)
    }
    /// What a page would say, when it is known already.
    private func said(_ topic: CareTopic) -> String? {
        func last(_ call: String) -> JSON? { care.desk.last(care.id, call)?.json }
        switch topic {
        case .health: return last("robot.health").map(CareHealth.init).flatMap { $0.degraded ? "Works with a fault" : $0.healthy.map { $0 ? "Well" : "Look at it" } }
        case .wifi: return last("net.status").map(CareNet.init).flatMap { $0.ssid.isEmpty ? nil : $0.ssid + ($0.signal.map { " · \(Int(near: $0))%" } ?? "") }
        case .updates: return last("update.status").map(CareProgram.list)?.first.flatMap { $0.isBusy ? CareWords.spoken($0.phase) + "…" : $0.installed.map { "Version \($0)" } }
        case .system: return last("os.status").map(CareSystem.init).flatMap { $0.isBusy ? CareWords.spoken($0.phase) + "…" : $0.ready.map { "Version \($0.version) is ready" } }
        case .services: return last("system.services").map(CareUnit.list).flatMap { u in let bad = u.filter(\.isBad).count; return bad > 0 ? "\(bad) not running" : u.isEmpty ? nil : "All running" }
        default: return nil
        }
    }
}

/// Opens the page of a topic. While it is open its results are shown there, not as a message over it.
struct CareTopicPage: View {
    let care: Care
    let topic: CareTopic
    var body: some View {
        page.onAppear { care.desk.open = topic }.onDisappear { if care.desk.open == topic { care.desk.open = nil } }
    }
    @ViewBuilder private var page: some View {
        switch topic {
        case .health: HealthPage(care: care)
        case .power: PowerPage(care: care)
        case .lifetime: LifetimePage(care: care)
        case .diagnostics: DiagnosticsPage(care: care)
        case .policies: PoliciesPage(care: care)
        case .gamepad: GamepadPage(care: care)
        case .photos: PhotosPage(care: care)
        case .tags: TagsPage(care: care)
        case .recognition: RecognitionPage(care: care)
        case .looks: LooksPage(care: care)
        case .wifi: WifiPage(care: care)
        case .account: AccountPage(care: care)
        case .updates: UpdatesPage(care: care)
        case .system: SystemPage(care: care)
        case .services: ServicesPage(care: care)
        case .report: ReportPage(care: care)
        }
    }
}
