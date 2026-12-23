import AVFoundation
import QuackKit
import SwiftUI

/// Finds the dashboard's code with the camera, and says where to look for it.
struct ScanStep: View {
    var close: () -> Void
    var typeInstead: () -> Void
    var found: (PairingLink) -> Void
    /// The camera rests while something lies over it.
    var paused = false

    @State private var scanner = CodeScanner()
    @State private var advice: String?
    @State private var done = false
    @State private var wrong = 0
    @Environment(\.scenePhase) private var phase
    @Environment(\.verticalSizeClass) private var height
    @Environment(\.dynamicTypeSize) private var type

    var body: some View {
        ZStack {
            switch scanner.access {
            case .ready, .asking: CameraPreview(scanner: scanner).ignoresSafeArea()
            case .denied, .missing: Theme.stage.ignoresSafeArea()
            }
            let across = height == .compact
            let layout = across ? AnyLayout(HStackLayout(spacing: 20)) : AnyLayout(VStackLayout(spacing: 16))
            layout {
                VStack(spacing: 18) {
                    if scanner.access == .denied || scanner.access == .missing { ViewThatFits(in: .vertical) { noCamera; ScrollView { noCamera }.scrollBounceBehavior(.basedOnSize) } }
                    else { finder }
                    if let advice, !type.isAccessibilitySize { AdviceCard(text: advice) }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                // The picture gets smaller before the steps have to scroll.
                steps.frame(maxWidth: across ? 380 : 560).layoutPriority(across ? 0 : 1)
            }
            .padding(.horizontal, 16).padding(.top, across ? 8 : 64).padding(.bottom, 8)
            bar
        }
        .environment(\.colorScheme, scanner.access == .ready || scanner.access == .asking ? .dark : systemScheme)
        .task(id: paused) { if paused { scanner.stop() } else { await scanner.start() } }
        .onChange(of: phase) { _, now in
            // Coming back from Settings may have changed the permission.
            if now == .active, !paused, !done { Task { await scanner.start() } } else if now == .background { scanner.stop() }
        }
        .onAppear { scanner.onCode = read; debugRead() }
        .onDisappear { scanner.stop() }
        .haptic(.success, trigger: done) { _, now in now }
        .haptic(.warning, trigger: wrong)
        .statusBarHidden(scanner.access == .ready)
    }
    @Environment(\.colorScheme) private var systemScheme

    private func read(_ text: String) {
        guard !done, !paused else { return }
        let code = ScannedCode(text)
        if case .link(let link) = code {
            advice = nil
            withAnimation(.snappy) { done = true }
            Task {
                // A moment to see that it worked.
                try? await Task.sleep(for: .seconds(0.45))
                scanner.stop()
                found(link)
            }
        } else if let words = code.advice {
            wrong += 1
            withAnimation(.snappy) { advice = words }
            AccessibilityNotification.Announcement(words).post()
        }
    }

    private var bar: some View {
        HStack {
            Button("Close", systemImage: "xmark", action: close)
            Spacer()
            if scanner.hasTorch, scanner.access == .ready {
                Button(scanner.torch ? "Light off" : "Light on", systemImage: scanner.torch ? "flashlight.on.fill" : "flashlight.off.fill") { scanner.torch.toggle() }
                    .contentTransition(.symbolEffect(.replace))
            }
        }
        .labelStyle(.iconOnly).font(.body.weight(.semibold))
        .buttonStyle(.glass).buttonBorderShape(.circle).controlSize(.large)
        .frame(maxHeight: .infinity, alignment: .top)
        .padding(.horizontal, 16).padding(.top, 4)
    }

    private var noCamera: some View { NoCamera(denied: scanner.access == .denied).frame(maxWidth: .infinity) }
    private var finder: some View {
        FinderFrame(done: done)
            .frame(maxWidth: 260, maxHeight: 260).aspectRatio(1, contentMode: .fit)
            .accessibilityElement().accessibilityLabel(done ? "Code found" : "Camera, looking for the pairing code")
    }

    private var steps: some View {
        Group {
            VStack(spacing: 0) {
                ViewThatFits(in: .vertical) { inside; ScrollView { inside }.scrollBounceBehavior(.basedOnSize) }
                    .frame(maxHeight: type.isAccessibilitySize && height != .compact ? 330 : nil)
                // Stays in sight while the steps above it scroll.
                Button { typeInstead() } label: { Label("Use the link instead", systemImage: "link").frame(maxWidth: .infinity) }
                    .buttonStyle(.glass).controlSize(.large).padding(.horizontal, 20).padding(.bottom, 20)
                    .dynamicTypeSize(...DynamicTypeSize.accessibility1)
            }
        }
        .glassEffect(.regular, in: .rect(cornerRadius: 28))
        .clipShape(.rect(cornerRadius: 28))
    }
    private var inside: some View {
        VStack(alignment: .leading, spacing: 14) {
            // Big text leaves no room above the panel, so the advice comes first in it.
            if let advice, type.isAccessibilitySize { Text(advice).font(.subheadline.weight(.medium)).foregroundStyle(Theme.amberText) }
            Text("Scan the code on your dashboard").font(.title3.bold()).fontDesign(.rounded).fixedSize(horizontal: false, vertical: true)
            list
        }
        .padding(20)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
    private var list: some View {
        VStack(alignment: .leading, spacing: 10) {
            StepLine(number: 1, text: "Open your dashboard on a computer or tablet.")
            StepLine(number: 2, text: "Go to **Settings → Phones**, give this phone a name and choose **Pair a phone**.")
            StepLine(number: 3, text: "Hold this phone in front of the code. It works once, within five minutes.")
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func debugRead() {
        #if DEBUG
        // The simulator has no camera: -scan <text> pretends it saw a code.
        guard let text = UserDefaults.standard.string(forKey: "scan") else { return }
        Task { try? await Task.sleep(for: .seconds(1)); read(text) }
        #endif
    }
}

/// What the camera saw instead of a pairing code, and what to do.
private struct AdviceCard: View {
    var text: String
    var body: some View {
        Label(text, systemImage: "exclamationmark.triangle.fill")
            .font(.subheadline.weight(.medium)).foregroundStyle(Theme.amberText)
            .padding(.horizontal, 16).padding(.vertical, 12)
            .glassEffect(.regular, in: .rect(cornerRadius: Theme.radius))
            .transition(.scale(scale: 0.9).combined(with: .opacity))
    }
}

struct StepLine: View {
    var number: Int
    var text: LocalizedStringKey
    @ScaledMetric private var dot = 24.0
    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text("\(number)").font(.footnote.bold().monospacedDigit()).foregroundStyle(Theme.onGreen)
                .frame(width: dot, height: dot).background(Theme.green, in: .circle)
            Text(text).font(.subheadline).fixedSize(horizontal: false, vertical: true)
        }
        .accessibilityElement(children: .combine)
    }
}

/// Four corners that close in when a code was read.
private struct FinderFrame: View {
    var done: Bool
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var breathe = false
    var body: some View {
        Corners().stroke(done ? Theme.green : .white, style: StrokeStyle(lineWidth: 6, lineCap: .round, lineJoin: .round))
            .shadow(color: .black.opacity(0.35), radius: 6)
            .overlay { if done { Image(systemName: "checkmark.circle.fill").font(.system(size: 76)).foregroundStyle(Theme.onGreen, Theme.green).transition(.scale.combined(with: .opacity)) } }
            .scaleEffect(done ? 0.82 : breathe ? 1.03 : 1)
            .animation(still || done ? .snappy : .easeInOut(duration: 1.4).repeatForever(autoreverses: true), value: breathe)
            .onAppear { if !still { breathe = true } }
    }
    private struct Corners: Shape {
        func path(in r: CGRect) -> Path {
            let arm = r.width * 0.2, bend = r.width * 0.12
            var p = Path()
            for (x, y) in [(0.0, 0.0), (1, 0), (1, 1), (0, 1)] {
                let c = CGPoint(x: r.minX + r.width * x, y: r.minY + r.height * y), dx = x == 0 ? 1.0 : -1, dy = y == 0 ? 1.0 : -1
                p.move(to: CGPoint(x: c.x, y: c.y + dy * (arm + bend)))
                p.addLine(to: CGPoint(x: c.x, y: c.y + dy * bend))
                p.addQuadCurve(to: CGPoint(x: c.x + dx * bend, y: c.y), control: c)
                p.addLine(to: CGPoint(x: c.x + dx * (arm + bend), y: c.y))
            }
            return p
        }
    }
}

private struct NoCamera: View {
    var denied: Bool
    @Environment(\.openURL) private var open
    @Environment(\.dynamicTypeSize) private var type
    var body: some View {
        VStack(spacing: 14) {
            if !type.isAccessibilitySize { PixelDuck(shell: .graphite, animated: true).frame(width: 130) }
            Text(denied ? "Quack may not use the camera" : "No camera here").font(.title2.bold()).fontDesign(.rounded).fixedSize(horizontal: false, vertical: true)
            Text(denied ? "Allow the camera for Quack in Settings, or use the link instead." : "Copy the link on the dashboard and use it here instead.")
                .font(.subheadline).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
            if denied {
                Button("Open Settings") { URL(string: UIApplication.openSettingsURLString).map { open($0) } }.buttonStyle(.glassProminent).controlSize(.large)
            }
        }
        .multilineTextAlignment(.center).padding(.horizontal, 24)
    }
}
