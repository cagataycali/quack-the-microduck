import QuackKit
import SwiftUI

/// The operating system. It comes in two copies, so a bad update never leaves the robot without one that starts.
struct SystemPage: View {
    let care: Care
    @State private var sure: Sure?
    private let rings = ["none": "With everyone else", "beta-tester": "Early, as a beta tester", "alpha-tester": "First, with Pollen's own robots"]
    var body: some View {
        CarePage(topic: .system) {
            JobNote(care: care, topic: .system)
            Reading(care: care, call: "os.status", every: 6) { json in
                let os = CareSystem(json), busy = care.isBusy(.system) || os.isBusy
                Section {
                    FactRow("In use", (os.installed ?? "As it came") + (os.copy.isEmpty ? "" : " · copy \(os.copy)"))
                    FactRow("Newest", os.newest.map { "\($0.version) · \($0.id)" } ?? "Not checked yet")
                    if os.isBusy {
                        VStack(alignment: .leading, spacing: 6) {
                            HStack { Text(CareWords.spoken(os.phase)); Spacer(); if os.progress > 0 { Text("\(Int(near: os.progress))%").monospacedDigit().foregroundStyle(Theme.sub) } }.font(.subheadline.weight(.medium))
                            if os.progress > 0 { ProgressView(value: min(os.progress, 100), total: 100).tint(Theme.green) } else { ProgressView().progressViewStyle(.linear).tint(Theme.green) }
                        }
                        .accessibilityElement(children: .combine)
                    }
                    if !os.message.isEmpty { Text(os.message).foregroundStyle(Theme.sub) }
                    if let new = os.ready, !os.isBusy {
                        Button { install(new) } label: { Text("Update to \(new.version)" + (new.bytes > 0 ? " · \(CareWords.size(new.bytes))" : "")).font(.headline).frame(maxWidth: .infinity, minHeight: 30) }
                            .buttonStyle(.glassProminent).tint(Theme.green).foregroundStyle(Theme.onGreen).disabled(busy)
                    }
                    Button("Check for updates") {
                        care.run("Checking", on: .system) { merge(try await care.ask("os.check"), json); return CareSystem(care.desk.last(care.id, "os.status")?.json ?? json).ready == nil ? "The operating system is the newest" : "" }
                    }
                    .disabled(busy)
                } header: { Text("Version") } footer: { if !os.last.isEmpty { Text("Last update: \(os.last)") } }
                if let other = os.other {
                    Section {
                        FactRow("Other copy", (other.build ?? "As it came") + (other.good ? "" : " · did not start last time"))
                        Button("Use the other copy") {
                            sure = Sure(symbol: "arrow.left.arrow.right", title: "Use the other copy?", text: restarts + (other.good ? "" : " That copy did not start last time."), first: held, button: "Switch and restart") {
                                care.run("Switching", on: .system) { _ = try await care.ask("os.switch"); return CareWords.away }
                            }
                        }
                        .disabled(busy)
                    } footer: { Text("The system comes in two copies. An update goes into the one that is not in use.") }
                }
                if os.auto != nil || os.ring != nil {
                    Section("New versions") {
                        if let auto = os.auto { Toggle("Install by itself", isOn: Binding { auto } set: { set(["auto_updates": .bool($0)], json) }).tint(Theme.green) }
                        if let ring = os.ring {
                            Picker("When it gets them", selection: Binding { ring } set: { set(["ring": .string($0)], json) }) {
                                ForEach(["none", "beta-tester", "alpha-tester"] + (rings[ring] == nil ? [ring] : []), id: \.self) { Text(rings[$0] ?? CareWords.spoken($0)).tag($0) }
                            }
                            .pickerStyle(.navigationLink)
                        }
                    }
                    .disabled(busy)
                }
                if !os.others.isEmpty {
                    Section { DisclosureGroup("Other published builds") {
                        ForEach(os.others) { b in
                            HStack {
                                VStack(alignment: .leading, spacing: 2) { Text(b.version); Text("\(b.id) · \(b.channel)").font(.footnote).foregroundStyle(Theme.sub) }
                                Spacer(minLength: 8)
                                Button("Install") { install(b) }.buttonStyle(.bordered).tint(Theme.green).disabled(busy)
                            }
                        }
                    } }
                }
            }
        }
        .sure($sure)
    }
    private var restarts: String { "\(care.name) restarts for this, is away for a few minutes and may go limp." }
    private let held = "It rests, or I hold it"
    private func merge(_ new: JSON, _ old: JSON) { care.desk.keep(.object((old.object ?? [:]).merging(new.object ?? [:]) { $1 }), for: "os.status", of: care.id) }
    private func set(_ change: JSON, _ old: JSON) { care.run("Saving", on: .system) { merge(try await care.ask("os.set", change), old); return "" } }
    private func install(_ b: CareSystem.Build) {
        sure = Sure(symbol: "cpu.fill", title: "Install \(b.version)?", text: "It downloads \(b.bytes > 0 ? CareWords.size(b.bytes) : "the build") and then restarts by itself. " + restarts + " Leave it switched on.", first: held, button: "Install", danger: false) {
            care.run("Starting the update", on: .system) {
                let answer = try await care.ask("os.apply", ["build": .string(b.id)])
                _ = try? await care.ask("os.status")
                return answer["started"].bool == true ? CareWords.away : "The update goes on by itself. You can leave this page."
            }
        }
    }
}
