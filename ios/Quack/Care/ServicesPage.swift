import QuackKit
import SwiftUI

struct ServicesPage: View {
    let care: Care
    @State private var open: CareUnit?
    var body: some View {
        CarePage(topic: .services) {
            Reading(care: care, call: "system.services") { json in
                let units = CareUnit.list(json).sorted { ($0.isBad ? 0 : $0.isThere ? 1 : 2, $0.role) < ($1.isBad ? 0 : $1.isThere ? 1 : 2, $1.role) }
                Section {
                    ForEach(units) { unit in
                        Button { open = unit } label: {
                            HStack(spacing: 12) {
                                Image(systemName: unit.isBad ? "exclamationmark.triangle.fill" : unit.state == "active" ? "checkmark.circle.fill" : "circle.dashed")
                                    .foregroundStyle(unit.isBad ? Theme.amber : unit.state == "active" ? Theme.green : Theme.sub)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(unit.role).foregroundStyle(Theme.ink)
                                    Text([CareWords.spoken(unit.state), unit.version].filter { !$0.isEmpty }.joined(separator: " · ")).font(.footnote).foregroundStyle(Theme.sub)
                                }
                                Spacer(minLength: 8)
                                if unit.isThere { Text("Log").font(.subheadline).foregroundStyle(Theme.green) }
                            }
                            .contentShape(.rect)
                        }
                        .buttonStyle(.plain).disabled(!unit.isThere)
                        .accessibilityElement(children: .combine).accessibilityHint(unit.isThere ? "Opens its log" : "")
                    }
                } footer: { Text("These programs run on the robot itself.") }
            }
        }
        .navigationDestination(item: $open) { LogPage(care: care, unit: $0) }
    }
}

/// The last lines of one program.
private struct LogPage: View {
    let care: Care
    let unit: CareUnit
    @State private var before = false
    @State private var wanted = ""
    private var params: JSON { ["unit": .string(unit.id), "lines": 200, "boot": before ? -1 : 0] }
    var body: some View {
        let lines = care.desk.last(care.id, "system.logs", params)?.json["lines"].array?.compactMap(\.string) ?? []
        List {
            Section {
                Picker("From", selection: $before) { Text("Since it started").tag(false); Text("Before that").tag(true) }.pickerStyle(.segmented).listRowBackground(Color.clear).listRowInsets(EdgeInsets())
            }
            Group {
                Reading(care: care, call: "system.logs", params: params) { json in
                    let shown = lines.enumerated().reversed().filter { wanted.isEmpty || $0.element.localizedCaseInsensitiveContains(wanted) }
                    Section {
                        if shown.isEmpty { Text(wanted.isEmpty ? "Nothing was logged." : "No line has that.").foregroundStyle(Theme.sub) }
                        ForEach(shown, id: \.offset) { Text($0.element).font(.caption.monospaced()).textSelection(.enabled) }
                    } header: { Text("Newest first") } footer: { if json["truncated"].bool == true { Text("Older lines are left out.") } }
                }
            }
            .listRowBackground(Theme.paper)
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .searchable(text: $wanted, prompt: "Find in the log")
        .navigationTitle(unit.role).navigationBarTitleDisplayMode(.inline)
        .toolbar { ToolbarItem(placement: .topBarTrailing) { ShareLink(item: lines.joined(separator: "\n")).disabled(lines.isEmpty) } }
    }
}
