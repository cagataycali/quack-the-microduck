import QuackKit
import SwiftUI

/// The dashboard's log: what people, agents and the ducks did, newest first.
struct ActivityPage: View {
    @Environment(Flock.self) private var flock
    @State private var rows: [Row]?
    @State private var only: Channel?
    @State private var error = ""
    var body: some View {
        let shown = (rows ?? []).filter { only == nil || $0.channel == only?.rawValue }
        List {
            if !error.isEmpty { Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) }
            ForEach(shown) { row in
                HStack(alignment: .top, spacing: 12) {
                    Image(systemName: symbol(row)).font(.footnote.weight(.semibold)).foregroundStyle(row.kind == "warning" ? Theme.amberText : Theme.green)
                        .frame(width: 30, height: 30).background(row.kind == "warning" ? Theme.cream : Theme.mint, in: .circle).accessibilityHidden(true)
                    VStack(alignment: .leading, spacing: 2) {
                        HStack(alignment: .firstTextBaseline) {
                            Text([row.actor, row.kind, flock.about.count > 1 ? row.duck : ""].filter { !$0.isEmpty }.joined(separator: " · ")).lineLimit(1)
                            Spacer()
                            Text(row.date, format: .dateTime.hour().minute().second()).monospacedDigit()
                        }
                        .font(.caption).foregroundStyle(Theme.sub)
                        Text(row.text).font(.subheadline).textSelection(.enabled)
                    }
                }
                .accessibilityElement(children: .combine)
            }
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .overlay {
            if rows == nil, error.isEmpty { ProgressView() } else if shown.isEmpty, error.isEmpty {
                ContentUnavailableView("Nothing here recently", systemImage: "clock", description: Text("Control actions, agent replies and tool calls appear here."))
            }
        }
        .navigationTitle("Activity log").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu("Show", systemImage: only == nil ? "line.3.horizontal.decrease.circle" : "line.3.horizontal.decrease.circle.fill") {
                    Picker("Show", selection: $only) {
                        Text("Everything").tag(Channel?.none)
                        ForEach(Channel.allCases, id: \.self) { Text($0 == .chat ? "Dashboard" : $0.rawValue.titled).tag(Channel?.some($0)) }
                    }
                }
            }
        }
        .task(id: flock.connection == .open) {
            while !Task.isCancelled {
                do { let found = try await flock.api.log().reversed() as [Row]; if found != rows { rows = found }; error = "" } catch is CancellationError {} catch { self.error = error.localizedDescription }
                try? await Task.sleep(for: .seconds(3.5))
            }
        }
    }
    private func symbol(_ row: Row) -> String {
        if row.kind == "thought" { return "lightbulb.fill" }
        if row.actor == "agent" { return "sparkles" }
        if row.kind == "warning" { return "exclamationmark" }
        if row.isPerson { return "bubble.left.fill" }
        return row.kind == "settings" ? "gearshape.fill" : row.actor == "system" ? "antenna.radiowaves.left.and.right" : "gamecontroller.fill"
    }
}

/// Whose work Quack builds on. The same credits as the dashboard's `licenses/README.md`.
struct LicencesPage: View {
    var body: some View {
        List {
            Section { Text("Quack is open source under the MIT licence. Copyright 2026 Cagatay Cali. It is an independent project, not made or endorsed by Pollen Robotics.") }
            Section {
                credit("MicroDuck", "Pollen Robotics · Apache 2.0. The robot, its expressions and its voice.", "https://github.com/pollen-robotics/microduck")
                credit("The duck's shape", "Pollen Robotics · CC BY-NC-SA 4.0. Adapted from their MicroDuck design files: the 3D duck, and the pixel duck drawn from it. Not for commercial use.", "https://github.com/pollen-robotics/microduck_rl")
            } header: { Text("In this app") }
            Section {
                credit("Moves", "Policies you find on Hugging Face belong to their publishers. Each one links to its page.", "https://huggingface.co/pollen-robotics/microduck-policies")
            } header: { Text("Downloaded by your dashboard") } footer: { Text("The dashboard lists its own credits with its source code.") }
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .navigationTitle("Credits and licences").navigationBarTitleDisplayMode(.inline)
    }
    private func credit(_ title: String, _ text: String, _ url: String) -> some View {
        Link(destination: URL(string: url)!) {
            VStack(alignment: .leading, spacing: 3) {
                HStack { Text(title).font(.headline).foregroundStyle(Theme.ink); Spacer(); Image(systemName: "arrow.up.right").font(.footnote.weight(.semibold)).foregroundStyle(.tertiary) }
                Text(text).font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.leading)
            }
        }
    }
}
