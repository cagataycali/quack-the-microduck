import QuackKit
import SwiftUI

/// The first screen, and the way back in: pair this phone with a dashboard, or try the demo flock.
/// The app shows it while no dashboard is paired and while `model.pairing` holds a link.
struct OnboardingScreen: View {
    /// Opened from inside the app to pair another dashboard: straight to the camera.
    var inside = false
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var flow = PairingFlow()
    @State private var typing = false
    @State private var quacks = 0

    var body: some View {
        ZStack {
            if flow.step == .scan || inside {
                ScanStep(close: cancel, typeInstead: { typing = true }, found: found, paused: typing).transition(.opacity)
            } else {
                Stage(shells: shells, quacks: quacks, tap: { quacks += 1 }, named: flow.step == .welcome) { card.transition(.blurReplace) }.transition(.opacity)
            }
        }
        .sheet(isPresented: $typing) { LinkSheet(found: found) }
        .onChange(of: model.pairing, initial: true) { _, link in
            // A link from the camera app, a message or another screen; not the one this screen is working on.
            guard !inside, let link, !isMine(link) else { return }
            typing = false
            flow.show(.ask(link))
        }
        .toolbarVisibility(inside ? .hidden : .automatic, for: .navigationBar)
        .haptic(.impact(weight: .light), trigger: quacks)
        .haptic(.success, trigger: flow.pairedCount)
        .haptic(.error, trigger: flow.failedCount)
        .onAppear(perform: debugStart)
        #if DEBUG
        // -then siri | controls: which page to show after pairing, for screenshots.
        .onChange(of: flow.pairedCount) {
            switch UserDefaults.standard.string(forKey: "then") { case "siri": flow.show(.siri); case "controls": flow.show(.controls); default: break }
        }
        #endif
    }

    @ViewBuilder private var card: some View {
        switch flow.step {
        case .welcome, .scan:
            WelcomeStep(scan: { flow.show(.scan) }, type: { typing = true }, demo: { model.pairing = nil; model.connect(.demo) })
        case .ask(let link): AskStep(link: link, old: old, pair: { start(link) }, cancel: cancel)
        case .working(let link): WorkingStep(link: link, waitsForNetwork: flow.waitsForNetwork, cancel: cancel)
        case .failed(let link, let problem): FailedStep(problem: problem, scan: { flow.show(.scan) }, retry: { start(link) }, cancel: cancel)
        case .paired: if let flock = model.flock, let dashboard = model.dashboard { PairedStep(flock: flock, dashboard: dashboard, next: { flow.show(.siri) }) } else { lost }
        case .siri: SiriStep(next: { if hasRealDuck { flow.show(.controls) } else { finish() } })
        case .controls: if let flock = model.flock { ControlsStep(flock: flock, next: finish) } else { lost }
        }
    }
    /// These pages are about a dashboard. Without one the only way is back to the start, never an empty card.
    private var lost: some View { Color.clear.frame(height: 1).onAppear { flow.show(.welcome) } }
    /// The ducks on the stage: the logo first, and the real flock's colours once it is here.
    private var shells: [Shell] {
        switch flow.step {
        case .paired: model.flock?.about.map(\.color) ?? []
        case .siri, .controls: model.flock.map { $0.about.map(\.color) }.flatMap { $0.isEmpty ? nil : $0 } ?? [.cream]
        default: [.cream, .sky, .lavender]
        }
    }

    private var hasRealDuck: Bool { model.flock?.about.contains { $0.mode == .robot } ?? false }

    // MARK: What happens

    /// The dashboard that pairing would replace. The demo, or a key that no longer works, is no loss.
    private var old: Dashboard? {
        guard let now = model.dashboard, !now.isDemo, model.flock?.connection != .signedOut else { return nil }
        return now
    }
    private func isMine(_ link: PairingLink) -> Bool {
        switch flow.step {
        case .ask(let one), .working(let one), .failed(let one, _): one == link
        case .paired, .siri, .controls: true
        case .welcome, .scan: false
        }
    }
    /// The person scanned or typed this just now, so it needs no question unless it replaces a dashboard.
    private func found(_ link: PairingLink) {
        if inside { model.pairing = link } else if old != nil { flow.show(.ask(link)); model.pairing = link } else { start(link) }
    }
    private func start(_ link: PairingLink) { flow.pair(link, in: model) }
    private func cancel() {
        if inside { dismiss(); model.leaveScanner(); return }
        flow.show(.welcome)
        // With a dashboard this leads back to the app.
        model.pairing = nil
    }
    private func finish() { model.tab = .duck; model.pairing = nil }

    private func debugStart() {
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "landscape") {
            Task {
                try? await Task.sleep(for: .seconds(1))
                (UIApplication.shared.connectedScenes.first as? UIWindowScene)?.requestGeometryUpdate(.iOS(interfaceOrientations: .landscapeRight))
            }
        }
        // -onboarding scan | link | siri | controls | <a pairing link>, for screenshots. The last two also over the demo flock.
        guard let start = UserDefaults.standard.string(forKey: "onboarding"), !inside else { return }
        switch start {
        case "scan": flow.show(.scan)
        case "link": typing = true
        case "siri": flow.show(.siri)
        case "controls": flow.show(.controls)
        default: if flow.step == .welcome { model.pairing = PairingLink(start) }
        }
        #endif
    }
}
