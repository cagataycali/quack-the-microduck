import QuackKit
import SwiftUI

/// The first row of Settings: which dashboard this is. One today; a list of them would repeat this row.
struct DashboardRow: View {
    let dashboard: Dashboard
    let connection: Flock.Connection
    var body: some View {
        HStack(spacing: 14) {
            PixelDuck().frame(width: 38, height: 38).padding(9).background(Theme.cream, in: .rect(cornerRadius: 16))
            VStack(alignment: .leading, spacing: 2) {
                Text(dashboard.dashboard).font(.title3.weight(.semibold)).fontDesign(.rounded)
                Text(dashboard.isDemo ? "Pretend ducks inside the app" : dashboard.url.host() ?? "").font(.subheadline).foregroundStyle(Theme.sub).lineLimit(1).truncationMode(.middle)
                HStack(spacing: 6) {
                    StatusDot(online: connection == .open, warn: false)
                    Text(connection.words).font(.caption).foregroundStyle(Theme.sub)
                }
            }
        }
        .padding(.vertical, 4)
        .accessibilityElement(children: .combine)
    }
}

/// The way back to the QR scanner. The code is on the dashboard, under Settings → Phones.
struct ScanCodeButton: View {
    @Environment(AppModel.self) private var model
    var body: some View { Button("Scan a dashboard's code", systemImage: "qrcode.viewfinder") { model.go(.pair) } }
}

extension Flock.Connection {
    var words: String {
        switch self {
        case .open: "Connected"
        case .connecting, .off: "Connecting"
        case .lost: "Out of reach"
        case .signedOut: "No longer paired"
        }
    }
}

/// The paired dashboard: where it is, how good the link is, and how to forget it.
struct DashboardPage: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var forgetting = false
    @State private var pings: [Double] = []

    var body: some View {
        let dashboard = flock.api.dashboard
        List {
            Section {
                LabeledContent("Name", value: dashboard.dashboard)
                LabeledContent("Address") { Text(address).textSelection(.enabled).lineLimit(1).truncationMode(.middle) }
                if !dashboard.name.isEmpty, !dashboard.isDemo { LabeledContent("This phone", value: dashboard.name) }
            }
            Section {
                LabeledContent("Status") {
                    HStack(spacing: 6) {
                        Image(systemName: flock.connection == .open ? "checkmark.circle.fill" : "exclamationmark.circle").accessibilityHidden(true)
                        Text(flock.connection.words)
                    }
                    .foregroundStyle(flock.connection == .open ? Theme.green : Theme.amberText)
                }
                LabeledContent("Quality") {
                    if let quality { HStack(spacing: 6) { Image(systemName: "cellularbars", variableValue: quality.bars); Text(quality.words).monospacedDigit() } } else { ProgressView() }
                }
                if dashboard.url.scheme == "http", !dashboard.isDemo { LabeledContent("Encryption", value: "None, own network only") }
            } header: { Text("Connection") } footer: { Text("The time one small request takes there and back. Driving feels direct below 150 ms.") }
            if !dashboard.isDemo {
                Section { ScanCodeButton() } footer: { Text("This phone keeps one dashboard at a time. Another one takes its place.") }
                Section { Link(destination: dashboard.url) { Label("Open the dashboard in Safari", systemImage: "safari") } }
                Section {
                    Button("Forget this dashboard", role: .destructive) { forgetting = true }.foregroundStyle(Theme.stop)
                        .confirmationDialog("Forget \(dashboard.dashboard)?", isPresented: $forgetting, titleVisibility: .visible) {
                            Button("Forget", role: .destructive) { model.disconnect() }
                        } message: { Text("This phone's key is deleted here. To use the dashboard again, scan a new code.") }
                } footer: {
                    Text("To end this phone's access everywhere, remove it on the dashboard under Settings → Phones. Phones and passkeys can only be managed there.")
                }
            }
        }
        .scrollContentBackground(.hidden)
        .background(Theme.stage)
        .navigationTitle("Dashboard")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: flock.connection == .open) {
            pings = []
            while !Task.isCancelled, flock.connection == .open {
                if let took = try? await flock.api.ping() { pings = (pings + [took]).suffix(5) }
                try? await Task.sleep(for: .seconds(2))
            }
        }
    }
    private var address: String { model.settings?.origin.nonEmpty ?? flock.api.dashboard.url.absoluteString }
    /// The middle of the last few, so one slow answer does not count.
    private var quality: (bars: Double, words: String)? {
        guard flock.connection == .open else { return (0, "No link") }
        guard !pings.isEmpty else { return nil }
        let ms = pings.sorted()[pings.count / 2] * 1000
        let (bars, word) = ms < 80 ? (1.0, "Excellent") : ms < 150 ? (0.75, "Good") : ms < 400 ? (0.5, "Slow") : (0.25, "Poor")
        return (bars, "\(word) · \(Int(near: ms)) ms")
    }
}

extension String { var nonEmpty: String? { isEmpty ? nil : self } }
