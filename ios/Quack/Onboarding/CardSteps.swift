import QuackKit
import SwiftUI

/// A title and a sentence, the same on every card.
struct CardText: View {
    var title: String
    var text: String
    var body: some View {
        VStack(spacing: 10) {
            Text(title).font(.title.bold()).fontDesign(.rounded).foregroundStyle(Theme.ink).accessibilityAddTraits(.isHeader)
            Text(text).font(.body).foregroundStyle(Theme.sub)
        }
        .multilineTextAlignment(.center)
        .fixedSize(horizontal: false, vertical: true)
        .frame(maxWidth: .infinity)
    }
}
/// The one thing to do next, as wide as the card.
struct NextButton: View {
    var title: LocalizedStringKey
    var icon: String?
    var action: () -> Void
    var body: some View {
        Button(action: action) {
            Group { if let icon { Label(title, systemImage: icon) } else { Text(title) } }
                .font(.headline).foregroundStyle(Theme.onGreen).frame(maxWidth: .infinity).padding(.vertical, 6)
        }
        .buttonStyle(.glassProminent).controlSize(.large).tint(Theme.green)
    }
}
struct OtherButton: View {
    var title: LocalizedStringKey
    var action: () -> Void
    var body: some View {
        Button(action: action) { Text(title).font(.body.weight(.medium)).frame(maxWidth: .infinity, minHeight: 32) }
            .buttonStyle(.borderless).tint(Theme.green)
    }
}

struct WelcomeStep: View {
    var scan: () -> Void
    var type: () -> Void
    var demo: () -> Void
    @State private var reading = false
    private func small(_ text: LocalizedStringKey) -> some View {
        Text(text).font(.footnote.weight(.medium)).multilineTextAlignment(.center).frame(minHeight: 44).contentShape(.rect)
    }
    var body: some View {
        StepCard {
            CardText(title: "Your flock, in your pocket", text: "See what your robot duck sees, drive it, talk to it and stop it, through your own dashboard. The demo needs no robot and no dashboard.")
        } buttons: {
            NextButton(title: "Scan the dashboard's code", icon: "qrcode.viewfinder", action: scan)
            OtherButton(title: "Use a pairing link", action: type)
            OtherButton(title: "Try the demo flock", action: demo)
            HStack(spacing: 28) {
                Link(destination: Links.start) { small("What is a dashboard?") }
                Button { reading = true } label: { small("Privacy") }.buttonStyle(.plain)
            }
            .foregroundStyle(Theme.sub)
        }
        .sheet(isPresented: $reading) {
            NavigationStack {
                PrivacyPage().toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { reading = false } } }
            }
        }
    }
}

struct AskStep: View {
    var link: PairingLink
    /// The dashboard this phone would leave, by name and address.
    var old: Dashboard?
    var pair: () -> Void
    var cancel: () -> Void
    var body: some View {
        StepCard { CardText(title: "Pair with \(link.place)?", text: words) } buttons: {
            NextButton(title: old == nil || again ? "Pair" : "Replace and pair", icon: nil, action: pair)
            OtherButton(title: "Not now", action: cancel)
        }
    }
    private var again: Bool { old?.url.host == link.url.host }
    private var words: String {
        guard let old else { return "Only pair with a dashboard you know. This phone can then see and move its ducks." }
        if again { return "This phone is already paired with it. Pairing again gives it a new key; you can remove the old one on the dashboard." }
        return "This phone is paired with \(old.dashboard) at \(old.url.host ?? ""). It keeps one dashboard, so pairing here lets go of that one."
    }
}

struct WorkingStep: View {
    var link: PairingLink
    var waitsForNetwork: Bool
    var cancel: () -> Void
    var body: some View {
        StepCard {
            CardText(title: "Pairing…", text: waitsForNetwork ? "\(link.place) is on your own network. Allow Quack to find devices there." : "Trading the code for this phone's own key at \(link.place).")
            ProgressView().controlSize(.large).padding(.vertical, 8)
        } buttons: { OtherButton(title: "Cancel", action: cancel) }
        .onAppear { AccessibilityNotification.Announcement("Pairing with \(link.place)").post() }
    }
}

struct FailedStep: View {
    var problem: PairingProblem
    var scan: () -> Void
    var retry: () -> Void
    var cancel: () -> Void
    @Environment(\.openURL) private var open
    var body: some View {
        StepCard {
            Image(systemName: icon).font(.system(size: 34, weight: .semibold)).foregroundStyle(Theme.amberText)
                .frame(width: 68, height: 68).background(Theme.cream, in: .circle).accessibilityHidden(true)
            CardText(title: problem.title, text: problem.advice)
        } buttons: {
            if case .localNetwork = problem {
                NextButton(title: "Open Settings", icon: "gear") { URL(string: UIApplication.openSettingsURLString).map { open($0) } }
                OtherButton(title: "Try again", action: retry)
            } else if problem.canRetry {
                NextButton(title: "Try again", icon: "arrow.clockwise", action: retry)
                OtherButton(title: "Scan a new code", action: scan)
            } else {
                NextButton(title: "Scan a new code", icon: "qrcode.viewfinder", action: scan)
            }
            OtherButton(title: "Cancel", action: cancel)
        }
        .onAppear { AccessibilityNotification.Announcement(problem.title).post() }
    }
    private var icon: String {
        switch problem {
        case .used: "clock.badge.xmark"
        case .tooMany: "hourglass"
        case .notQuack: "questionmark"
        case .down: "powerplug"
        case .unreachable, .offline: "wifi.exclamationmark"
        case .localNetwork: "hand.raised.fill"
        }
    }
}

/// The flock arrives.
struct PairedStep: View {
    var flock: Flock
    var dashboard: Dashboard
    var next: () -> Void
    @State private var slow = false
    /// The key is only in memory when the keychain refused it.
    @State private var kept = true

    var body: some View {
        StepCard {
            CardText(title: "Paired with \(dashboard.dashboard)", text: words)
            if !flock.about.isEmpty {
                VStack(spacing: 0) {
                    ForEach(flock.about.prefix(4)) { duck in
                        if duck.id != flock.about.first?.id { Divider() }
                        BirdLine(about: duck, online: flock.calm.duck(duck.id)?.online)
                    }
                }
                .background(Theme.base, in: .rect(cornerRadius: Theme.radius))
                .transition(.scale(scale: 0.94).combined(with: .opacity))
            } else if flock.connection != .open, !slow { ProgressView().controlSize(.large) }
            if !kept {
                Label("The key could not be saved on this phone. You will have to pair again the next time.", systemImage: "exclamationmark.triangle.fill")
                    .font(.footnote).foregroundStyle(Theme.amberText)
            }
            Text("Another dashboard later? Open **Settings → Scan a dashboard's code**.")
                .font(.footnote).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
        } buttons: { NextButton(title: "Continue", icon: nil, action: next) }
        .animation(.snappy, value: flock.about.count)
        .task {
            kept = Vault.load() == dashboard
            AccessibilityNotification.Announcement("Paired with \(dashboard.dashboard)").post()
            try? await Task.sleep(for: .seconds(8))
            slow = true
        }
    }
    private var words: String {
        if flock.about.count > 4 { return "\(flock.about.count) ducks are here, and \(flock.about.count - 4) more than fit below." }
        if !flock.about.isEmpty { return flock.about.count == 1 ? "Your duck is here." : "All \(flock.about.count) ducks are here." }
        if flock.connection == .open { return "There are no ducks yet. Add one under Flock." }
        return slow ? "The key works, but the live link does not open yet. Quack keeps trying." : "Looking for your ducks…"
    }
}
private struct BirdLine: View {
    var about: About
    var online: Bool?
    @Environment(\.dynamicTypeSize) private var type
    var body: some View {
        let layout = type.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 6)) : AnyLayout(HStackLayout(spacing: 14))
        layout {
            PixelDuck(shell: about.color).frame(width: 42)
            VStack(alignment: .leading, spacing: 2) {
                Text(about.name).font(.headline).foregroundStyle(Theme.ink)
                Text(about.mode == .robot ? "Real duck" : "Simulated duck").font(.subheadline).foregroundStyle(Theme.sub)
            }
            if !type.isAccessibilitySize { Spacer() }
            if let online {
                HStack(spacing: 6) { StatusDot(online: online); Text(online ? "Online" : "Offline").font(.subheadline).foregroundStyle(Theme.sub) }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16).padding(.vertical, 12)
        .accessibilityElement(children: .combine)
    }
}
