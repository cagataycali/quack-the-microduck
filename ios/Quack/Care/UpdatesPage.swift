import QuackKit
import SwiftUI

/// The robot's own programs: look for a new version, install it, or go back.
struct UpdatesPage: View {
    let care: Care
    @State private var sure: Sure?
    @State private var attempt: CareAttempt?
    var body: some View {
        CarePage(topic: .updates) {
            UpdateTrouble(care: care)
            JobNote(care: care, topic: .updates)
            Reading(care: care, call: "update.status", every: 8) { json in
                let programs = CareProgram.list(json)
                if programs.isEmpty { Section { Text("It lists no programs that can be updated.").foregroundStyle(Theme.sub) } }
                ForEach(programs) { ProgramSection(care: care, program: $0, sure: $sure) }
            }
            Reading(care: care, call: "update.log", every: 30) { json in
                let past = CareAttempt.list(json)
                Section("Earlier updates") {
                    if past.isEmpty { Text("Nothing yet.").foregroundStyle(Theme.sub) }
                    ForEach(past) { a in
                        if a.run == nil { AttemptRow(attempt: a) } else { Button { attempt = a } label: { AttemptRow(attempt: a) }.buttonStyle(.plain) }
                    }
                }
            }
        }
        .sure($sure)
        .navigationDestination(item: $attempt) { AttemptPage(care: care, attempt: $0) }
        .onAppear { care.desk.flock.watch("care updates", .updates) }
        .onDisappear { care.desk.flock.watch("care updates", nil) }
    }
}

private struct AttemptRow: View {
    let attempt: CareAttempt
    var body: some View {
        let a = attempt
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Image(systemName: a.worked ? "checkmark.circle.fill" : "exclamationmark.triangle.fill").foregroundStyle(a.worked ? Theme.green : Theme.amber)
            VStack(alignment: .leading, spacing: 2) {
                Text("\(a.from.isEmpty ? "new" : a.from) → \(a.to.isEmpty ? "unknown" : a.to)").foregroundStyle(Theme.ink)
                Text([a.result, a.date.formatted(date: .abbreviated, time: .shortened), a.reason].filter { !$0.isEmpty }.joined(separator: " · ")).font(.footnote).foregroundStyle(Theme.sub)
            }
            Spacer(minLength: 0)
            if a.run != nil { Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).accessibilityHidden(true) }
        }
        .contentShape(.rect).accessibilityElement(children: .combine)
    }
}

private struct UpdateTrouble: View {
    let care: Care
    var body: some View {
        if let error = care.duck.live.updates?["error"].string, !error.isEmpty {
            Section { Label { Text(error) } icon: { Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Theme.amber) } }
        }
    }
}

/// How far a change is. Also stands on the first page while it goes on.
struct UpdateBar: View {
    let care: Care
    let program: String
    var body: some View {
        if let p = CareProgress.of(program, in: care.duck.live.updates) {
            VStack(alignment: .leading, spacing: 6) {
                HStack { Text(CareWords.spoken(p.phase)); Spacer(minLength: 8); if let percent = p.percent { Text("\(Int(near: percent))%").monospacedDigit().foregroundStyle(Theme.sub).contentTransition(.numericText()) } }.font(.subheadline.weight(.medium))
                if let percent = p.percent { ProgressView(value: min(max(percent, 0), 100), total: 100).tint(Theme.green) } else { ProgressView().progressViewStyle(.linear).tint(Theme.green) }
                if !p.detail.isEmpty { Text(p.detail).font(.caption).foregroundStyle(Theme.sub) }
            }
            .animation(.smooth, value: p.percent)
            .accessibilityElement(children: .combine)
        }
    }
}

private struct ProgramSection: View {
    let care: Care
    let program: CareProgram
    @Binding var sure: Sure?
    @State private var versions = false
    private var part: JSON { ["component": .string(program.id)] }
    var body: some View {
        let offer = care.desk.last(care.id, "update.check", part).map { CareOffer($0.json) }
        let releases = care.desk.last(care.id, "update.listInstalled", part).map { CareRelease.list($0.json) } ?? []
        let busy = care.isBusy(.updates) || program.isBusy
        Section {
            FactRow("Installed", program.installed ?? "Not installed")
            if let pinned = program.pinned { FactRow("Held at", pinned) }
            if busy { UpdateBar(care: care, program: program.id) }
            if program.healthy == false { Label { Text(program.reason.isEmpty ? "It is not healthy." : program.reason) } icon: { Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Theme.amber) } }
            if let offer { shown(offer, busy: busy) }
            Button("Check for updates") { care.run("Checking", on: .updates) { let o = CareOffer(try await care.ask("update.check", part)); return o.state == .newest ? "\(program.name) is the newest" : "" } }.disabled(busy)
            DisclosureGroup("Versions on the robot", isExpanded: $versions) {
                if releases.isEmpty { Text(care.isBusy(.updates) ? "Asking…" : "None are listed.").foregroundStyle(Theme.sub) }
                ForEach(releases) { release in
                    HStack {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(release.id)
                            let said = [release.active ? "In use" : nil, release.fallback ? "Fallback" : nil].compactMap { $0 }.joined(separator: " · ")
                            if !said.isEmpty { Text(said).font(.footnote).foregroundStyle(Theme.sub) }
                        }
                        Spacer(minLength: 8)
                        if !release.active { Button("Use") { ask("Use \(release.id)?", "Use it", "Changing to \(release.id)", "update.select", release.id) }.buttonStyle(.bordered).tint(Theme.green).disabled(busy || !care.isNear) }
                    }
                }
                if releases.count > 1 { Button("Go back one version") { ask("Go back one version?", "Go back", "Going back", "update.rollback", nil) }.disabled(busy || !care.isNear) }
            }
            .onChange(of: versions) { _, on in if on { Task { _ = try? await care.ask("update.listInstalled", part) } } }
        } header: { Text(program.name) } footer: {
            VStack(alignment: .leading, spacing: 4) {
                if let checked = program.checked { Text("Looked for updates \(checked, format: .relative(presentation: .named)).") }
                if offer?.state == .ready || !releases.isEmpty { NearNote(care: care) }
            }
        }
    }

    @ViewBuilder private func shown(_ offer: CareOffer, busy: Bool) -> some View {
        switch offer.state {
        case .newest: Label { Text("This is the newest version") } icon: { Image(systemName: "checkmark.circle.fill").foregroundStyle(Theme.green) }
        case .unfit: Label { Text("\(offer.version) does not fit this robot. \(offer.reason)") } icon: { Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Theme.amber) }
        case .ready:
            VStack(alignment: .leading, spacing: 10) {
                Text("\(offer.version) is ready\(offer.needed ? " and needed" : "")").font(.headline)
                if !offer.notes.isEmpty { Text(offer.notes).font(.subheadline).foregroundStyle(Theme.sub) }
                Button { ask("Update to \(offer.version)?", "Update", "Updating to \(offer.version)", "update.apply", offer.version) } label: { Text("Update").font(.headline).frame(maxWidth: .infinity, minHeight: 30) }
                    .buttonStyle(.glassProminent).tint(Theme.green).foregroundStyle(Theme.onGreen)
                Button("Only check that it fits") {
                    care.run("Checking \(offer.version)", on: .updates) { try await care.desk.change(care.id, program.id, "update.apply", version: offer.version, onlyCheck: true) }
                }
                .buttonStyle(.borderless).frame(maxWidth: .infinity)
            }
            .disabled(busy || !care.isNear).padding(.vertical, 6)
        }
    }

    private func ask(_ title: String, _ button: String, _ doing: String, _ call: String, _ version: String?) {
        sure = Sure(symbol: "arrow.down.circle.fill", title: title,
                    text: "\(care.name) may go limp, and it is away for a while when its programs restart. Leave it switched on until this ends. You can leave this page.",
                    first: "It rests, or I hold it", button: button, danger: false) {
            care.run(doing, on: .updates) {
                let said = try await care.desk.change(care.id, program.id, call, version: version)
                // What it offered is what it runs now, so ask anew.
                _ = try? await care.ask("update.check", part)
                return said
            }
        }
    }
}

/// Everything that happened in one update, line by line.
private struct AttemptPage: View {
    let care: Care
    let attempt: CareAttempt
    var body: some View {
        List {
            Section {
                FactRow("From", attempt.from.isEmpty ? "New" : attempt.from); FactRow("To", attempt.to.isEmpty ? "Unknown" : attempt.to)
                FactRow("Ended", attempt.result); FactRow("When", attempt.date.formatted(date: .long, time: .shortened))
                if !attempt.reason.isEmpty { Text(attempt.reason).foregroundStyle(Theme.sub) }
            }
            .listRowBackground(Theme.paper)
            if let run = attempt.run {
                Group {
                    Reading(care: care, call: "update.show", params: ["run": .number(Double(run))]) { json in
                        Section("Step by step") { ForEach(Array(CareAttempt.transcript(json).enumerated()), id: \.offset) { Text($0.element).font(.caption.monospaced()).textSelection(.enabled) } }
                    }
                }
                .listRowBackground(Theme.paper)
            }
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .navigationTitle("Update").navigationBarTitleDisplayMode(.inline)
    }
}
