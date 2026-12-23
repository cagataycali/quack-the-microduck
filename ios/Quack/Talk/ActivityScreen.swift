import QuackKit
import SwiftUI

/// Everything that happened lately: what people did by hand, what agents did, and what went wrong.
struct ActivityScreen: View {
    @Environment(Flock.self) private var flock
    @State private var rows: [Row] = []
    @State private var loaded = false
    @State private var problem = ""
    @State private var only: Channel?

    private var shown: [Row] { rows.filter { only == nil || $0.channel == only?.rawValue } }
    var body: some View {
        List {
            if !problem.isEmpty { Label(problem, systemImage: "wifi.exclamationmark").foregroundStyle(Theme.amberText).listRowBackground(Theme.cream) }
            ForEach(shown) { line($0) }.listRowBackground(Theme.paper)
        }
        .listStyle(.plain).scrollContentBackground(.hidden).background(Theme.paper)
        .overlay {
            if !loaded, problem.isEmpty { ProgressView() }
            else if loaded, shown.isEmpty {
                ContentUnavailableView("Nothing here lately", systemImage: "clock", description: Text("What people and agents do with the ducks appears here."))
            }
        }
        .navigationTitle("Activity").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            Menu("Show", systemImage: only == nil ? "line.3.horizontal.decrease" : "line.3.horizontal.decrease.circle.fill") {
                Picker("Show", selection: $only) {
                    Text("Everything").tag(Channel?.none)
                    ForEach(Channel.allCases, id: \.self) { Text($0 == .chat ? "Dashboard" : $0.name).tag(Channel?.some($0)) }
                }
            }
        }
        .refreshable { await load() }
        .task { while !Task.isCancelled { await load(); try? await Task.sleep(for: .seconds(3.5)) } }
    }
    private func line(_ row: Row) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Image(systemName: symbol(row)).font(.subheadline).foregroundStyle(tint(row)).frame(width: 24).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                Text(row.text).font(.subheadline).lineLimit(6)
                Text(about(row)).font(.caption).foregroundStyle(Theme.sub)
            }
            Spacer(minLength: 0)
            Text(row.date, format: .dateTime.hour().minute()).font(.caption).monospacedDigit().foregroundStyle(Theme.sub)
        }
        .padding(.vertical, 2)
        .accessibilityElement(children: .combine)
        .contextMenu { Button("Copy", systemImage: "doc.on.doc") { UIPasteboard.general.string = row.text } }
    }
    private func about(_ row: Row) -> String {
        var parts = [row.actor.titled, row.kind.titled]
        if row.channel != "chat", row.channel != row.actor { parts.append(row.channel.titled) }
        if flock.about.count > 1, !row.duck.isEmpty { parts.append(row.duck) }
        return parts.joined(separator: " · ")
    }
    private func symbol(_ row: Row) -> String {
        switch row.kind {
        case "warning": "exclamationmark.triangle.fill"
        case "stop": "stop.circle.fill"
        case "thought": "lightbulb.fill"
        case "user": "bubble.right.fill"
        case "access", "settings": "gearshape.fill"
        default: row.actor == "agent" || row.actor == "thinker" ? "sparkles" : "gamecontroller.fill"
        }
    }
    private func tint(_ row: Row) -> Color { row.kind == "warning" ? Theme.amberText : row.kind == "stop" ? Theme.stop : row.kind == "thought" ? Theme.amber : Theme.green }
    private func load() async {
        do {
            // The whole recent page each time: it is small, and lines the dashboard dropped go too.
            let new = Array(try await flock.api.log().reversed())
            if new != rows { rows = new }
            loaded = true; problem = ""
        } catch { if !Task.isCancelled { problem = error.localizedDescription } }
    }
}
