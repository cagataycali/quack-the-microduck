import QuackKit
import SwiftUI

/// Nothing to show yet: still looking, no way to the dashboard, or no duck there.
struct HomeWaiting: View {
    var connection: Flock.Connection
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var late = false
    @State private var leaves = false
    var body: some View {
        ScrollView {
            VStack(spacing: 18) {
                if connection == .open, late { empty } else if late { unreachable } else { looking }
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: 420)
            .padding(28)
            .containerRelativeFrame(.vertical) { height, _ in height * 0.92 }
            .frame(maxWidth: .infinity)
        }
        .scrollBounceBehavior(.basedOnSize)
        .task(id: connection == .open) {
            late = false
            try? await Task.sleep(for: .seconds(connection == .open ? 1.5 : 5))
            if !Task.isCancelled { withAnimation { late = true } }
        }
        .confirmationDialog("Forget this dashboard?", isPresented: $leaves, titleVisibility: .visible) {
            Button("Forget it", role: .destructive) { model.disconnect() }
        } message: { Text("This phone forgets its key. You need a new code from the dashboard to come back.") }
    }
    private var host: String { model.dashboard?.url.host() ?? "your dashboard" }

    @ViewBuilder private var looking: some View {
        PixelDuck(animated: true).frame(width: 150)
        Text("Looking for your ducks").font(.title2.weight(.bold)).fontDesign(.rounded)
        ProgressView()
    }
    @ViewBuilder private var unreachable: some View {
        PixelDuck().frame(width: 150).saturation(0.15).opacity(0.7)
        Text("Your dashboard does not answer").font(.title2.weight(.bold)).fontDesign(.rounded)
        Text("Quack keeps trying to reach \(host). Check that this phone is online and that the dashboard runs.").foregroundStyle(Theme.sub)
        Button("Try now") { late = false; flock.stop(); flock.start() }.buttonStyle(.glassProminent).tint(Theme.green).controlSize(.large)
        Button("Scan the dashboard's code again") { model.go(.pair) }.font(.subheadline)
        Button("Forget this dashboard") { leaves = true }.font(.subheadline).tint(Theme.sub)
    }
    @ViewBuilder private var empty: some View {
        PixelDuck(animated: true).frame(width: 150)
        Text("No duck yet").font(.title2.weight(.bold)).fontDesign(.rounded)
        Text("Add a simulated duck to try everything, or set up a real one.").foregroundStyle(Theme.sub)
        Button("Add a duck") { model.go(.flock) }.buttonStyle(.glassProminent).tint(Theme.green).controlSize(.large)
    }
}

/// The owner removed this phone, or the dashboard was set up again.
struct HomeUnpaired: View {
    @Environment(AppModel.self) private var model
    var body: some View {
        ScrollView {
            VStack(spacing: 18) {
                PixelDuck().frame(width: 150)
                Text("No longer paired").font(.title2.weight(.bold)).fontDesign(.rounded)
                Text("The dashboard does not know this phone any more. Someone removed it, or the dashboard was set up again. You find its code on the dashboard under Settings, Phones.")
                    .foregroundStyle(Theme.sub)
                Button { model.go(.pair) } label: {
                    Label("Scan the dashboard's code", systemImage: "qrcode.viewfinder").font(.headline).frame(maxWidth: .infinity, minHeight: 34)
                }
                .buttonStyle(.glassProminent).tint(Theme.green).controlSize(.large)
                Button("Forget this dashboard", role: .destructive) { model.disconnect() }.font(.subheadline)
            }
            .multilineTextAlignment(.center)
            .frame(maxWidth: 420)
            .padding(28)
            .frame(maxWidth: .infinity)
        }
        // In the middle when it fits. A fixed height would cut big text off.
        .defaultScrollAnchor(.center, for: .alignment)
        .scrollBounceBehavior(.basedOnSize)
    }
}
