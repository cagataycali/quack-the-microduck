import QuackKit
import SwiftUI

/// The trained networks in each slot, the skills built from them, and what stands on its feet.
struct PoliciesPage: View {
    let care: Care
    @State private var slot: CarePolicies.Slot?
    @State private var skill: CareSkill?
    @State private var catalogue = false
    @State private var sure: Sure?
    var body: some View {
        CarePage(topic: .policies) {
            Section { Text("These trained networks are how \(care.name) walks, stands and kicks. Moves that run once are under Moves.").foregroundStyle(Theme.sub) }
            JobNote(care: care, topic: .policies)
            Reading(care: care, call: "robot.policies") { json in
                let policies = CarePolicies(json)
                Section {
                    ForEach(policies.slots) { s in
                        Button { slot = s } label: {
                            HStack(spacing: 12) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(s.name).foregroundStyle(Theme.ink)
                                    Text(s.isOn ? s.file + (s.overridden ? " · changed" : "") : "Switched off").font(.footnote).foregroundStyle(Theme.sub).lineLimit(2)
                                    if !s.error.isEmpty { SmallWarning(s.error) }
                                }
                                Spacer(minLength: 8)
                                Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).accessibilityHidden(true)
                            }
                            .contentShape(.rect)
                        }
                        .buttonStyle(.plain).accessibilityElement(children: .combine)
                    }
                } header: { Text("In use") }
                Section {
                    FactRow("Now", policies.roller ? "Roller skates" : "Feet")
                    Button(policies.roller ? "Switch to feet" : "Switch to roller skates") { feet(policies.roller) }.disabled(!care.isNear || care.isBusy(.policies))
                } header: { Text("Feet or skates") } footer: { NearNote(care: care) }
            }
            EditionSection(care: care, topic: .policies, title: "Pollen's official set", check: "policy.check", install: "policy.install",
                           warning: "\(care.name) moves to its home pose and then stands up again.", first: "There is room around it")
            Reading(care: care, call: "robot.skills") { json in
                let skills = CareSkill.list(json), own = (json["built_in"].array ?? []).compactMap(\.string)
                Section {
                    ForEach(skills) { s in
                        Button { skill = s } label: {
                            HStack { VStack(alignment: .leading, spacing: 2) {
                                Text(CareWords.spoken(s.id)).foregroundStyle(Theme.ink)
                                Text(s.error.isEmpty ? s.file + (s.overridden ? " · changed" : "") : s.error).font(.footnote).foregroundStyle(s.error.isEmpty ? Theme.sub : Theme.amberText)
                            }; Spacer(minLength: 8); Image(systemName: "chevron.forward").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub).accessibilityHidden(true) }
                            .contentShape(.rect)
                        }
                        .buttonStyle(.plain).accessibilityElement(children: .combine)
                    }
                    if skills.isEmpty { Text("None are set up.").foregroundStyle(Theme.sub) }
                } header: { Text("Skills") } footer: { if !own.isEmpty { Text("Built in: \(own.map(CareWords.spoken).joined(separator: ", "))") } }
            }
            Section {
                Button("Search the robot's own catalogue") { catalogue = true }
                Button("Read all policies again") { change("Reading them again", "Read every policy again?", "robot.reloadPolicies", [:], "Every policy was read again") }.disabled(care.isBusy(.policies))
                Button("Restore all slots", role: .destructive) { change("Restoring", "Restore every slot?", "robot.loadPolicy", ["reset_all": true], "Every slot is as it came", danger: true) }.disabled(care.isBusy(.policies))
            } header: { Text("More") }
        }
        .sure($sure)
        .navigationDestination(item: $slot) { SlotPage(care: care, slot: $0) }
        .navigationDestination(item: $skill) { SkillPage(care: care, skill: $0) }
        .navigationDestination(isPresented: $catalogue) { CataloguePage(care: care) }
    }

    private func change(_ doing: String, _ title: String, _ call: String, _ params: JSON, _ done: String, danger: Bool = false) {
        sure = Sure(symbol: "brain", title: title, text: (danger ? "Every slot gets the network it came with. " : "") + "\(care.name) moves to its home pose and then stands up again.", first: "There is room around it", button: danger ? "Restore" : "Go on", danger: danger) {
            care.run(doing, on: .policies) { _ = try await care.ask(call, params); _ = try? await care.ask("robot.policies"); return done }
        }
    }
    private func feet(_ roller: Bool) {
        sure = Sure(symbol: roller ? "shoeprints.fill" : "figure.skating", title: roller ? "Back to its feet?" : "On roller skates?",
                    text: "\(care.name) moves to its home pose and then stands up again, with the networks for \(roller ? "feet" : "skates").", first: roller ? "The skates are off" : "The skates are on", button: "Switch", danger: false) {
            care.run("Changing", on: .policies) { _ = try await care.ask("robot.setMode", ["mode": roller ? "walk" : "roller"]); _ = try? await care.ask("robot.policies"); return roller ? "It walks on its feet" : "It skates" }
        }
    }
}

/// One slot: what is in it, and another network for it from Hugging Face.
private struct SlotPage: View {
    let care: Care
    let slot: CarePolicies.Slot
    @State private var text = ""
    @State private var found: [Policy]?
    @State private var more = false
    @State private var trouble: String?
    @State private var searching = false
    @State private var sure: Sure?
    var body: some View {
        let now = care.desk.last(care.id, "robot.policies").flatMap { CarePolicies($0.json).slots.first { $0.id == slot.id } } ?? slot
        List {
            Group {
                Section {
                    FactRow("In use", now.isOn ? now.file : "Switched off")
                    if now.isOn, !now.origin.isEmpty { FactRow("From", CareWords.spoken(now.origin)) }
                    if !now.error.isEmpty { Label(now.error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) }
                    if now.overridden { Button("Put back the original") { ask("Put back the original?", "Put it back", "Putting it back", ["slot": .string(slot.id)], "\(slot.name) is the original again") } }
                    if slot.id != "walk", now.isOn { Button("Switch off", role: .destructive) { ask("Switch off \(slot.name.lowercased())?", "Switch off", "Switching off", ["slot": .string(slot.id), "disable": true], "\(slot.name) is off", danger: true) } }
                }
                .disabled(care.isBusy(.policies))
                JobNote(care: care, topic: .policies)
                Section {
                    if let trouble { Text(trouble).foregroundStyle(Theme.amberText); Button("Try again") { Task { await search(from: 0) } } }
                    if found == nil, trouble == nil { HStack(spacing: 12) { ProgressView(); Text("Searching Hugging Face…").foregroundStyle(Theme.sub) } }
                    if found?.isEmpty == true { Text("No published network fits this slot" + (text.isEmpty ? "." : " and that search.")).foregroundStyle(Theme.sub) }
                    ForEach(found ?? []) { policy in row(policy) }
                    if more { Button(searching ? "Searching…" : "Show more") { Task { await search(from: found?.count ?? 0) } }.disabled(searching) }
                } header: { Text("Replace with") }
            }
            .listRowBackground(Theme.paper)
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .searchable(text: $text, prompt: "Search Hugging Face").onSubmit(of: .search) { Task { await search(from: 0) } }
        .onChange(of: text) { if text.isEmpty { Task { await search(from: 0) } } }
        .navigationTitle(slot.name).navigationBarTitleDisplayMode(.inline)
        .task { if found == nil { await search(from: 0) } }
        .sure($sure)
    }

    private func row(_ policy: Policy) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .firstTextBaseline) {
                Text(policy.label).font(.headline)
                Spacer(minLength: 8)
                if policy.official { Text("Official").font(.caption.weight(.semibold)).foregroundStyle(Theme.green) }
            }
            if !policy.about.isEmpty { Text(policy.about).font(.subheadline).foregroundStyle(Theme.sub).lineLimit(4) }
            if !policy.problem.isEmpty { SmallWarning(policy.problem) }
            HStack {
                if let url = URL(string: policy.url), url.scheme == "https" { Link(policy.author, destination: url).font(.subheadline) } else { Text(policy.author).font(.subheadline) }
                Spacer(minLength: 8)
                Button("Use it") { use(policy) }.buttonStyle(.bordered).tint(Theme.green).disabled(care.isBusy(.policies))
            }
        }
        .padding(.vertical, 4)
    }

    private func search(from skip: Int) async {
        searching = true; trouble = nil; defer { searching = false }
        do {
            let page = try await care.desk.flock.api.searchMoves(text.trimmingCharacters(in: .whitespaces), slot: slot.id, mode: care.duck.live.locomotion ?? "walk", skip: skip)
            found = (skip > 0 ? found ?? [] : []) + page.moves; more = page.more
        } catch is CancellationError {} catch { trouble = error.localizedDescription }
    }
    private func use(_ policy: Policy) {
        sure = Sure(symbol: "brain", title: "Use \(policy.label)?",
                    text: "\(care.name) uses it by \(policy.author) for \(slot.name.lowercased()), also after a restart. It was not rehearsed here. The duck moves to its home pose now.",
                    first: "I hold it, or the floor is clear", button: "Use it") {
            care.run("Installing \(policy.label)", on: .policies) { let said = try await care.desk.flock.api.use(policy, slot: slot.id, duck: care.id); _ = try? await care.ask("robot.policies"); return said }
        }
    }
    private func ask(_ title: String, _ button: String, _ doing: String, _ params: JSON, _ done: String, danger: Bool = false) {
        sure = Sure(symbol: "brain", title: title, text: "\(care.name) moves to its home pose and then stands up again.", first: "There is room around it", button: button, danger: danger) {
            care.run(doing, on: .policies) { _ = try await care.ask("robot.loadPolicy", params); _ = try? await care.ask("robot.policies"); return done }
        }
    }
}

/// How one skill runs. Empty fields stay as they are on the robot.
private struct SkillPage: View {
    let care: Care
    let skill: CareSkill
    @Environment(AppModel.self) private var model
    @State private var numbers: [String: String] = [:]
    @State private var seated = false
    @State private var chain: Bool?
    @State private var command = ""
    @State private var trouble: String?
    @State private var sure: Sure?
    private let fields = [("duration", "Duration, seconds"), ("gain_ratio", "Servo gain ratio"), ("action_scale", "Action scale"), ("unwind_s", "Unwind time, seconds"), ("command", "Default command"), ("unwind", "Unwind command")]
    var body: some View {
        List {
            Group {
                Section { FactRow("File", skill.file.isEmpty ? nil : skill.file); if !skill.error.isEmpty { Label(skill.error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) } }
                JobNote(care: care, topic: .policies)
                Section {
                    ForEach(fields, id: \.0) { key, title in
                        LabeledContent(title) { TextField("As it is", text: Binding { numbers[key] ?? "" } set: { numbers[key] = $0 }).keyboardType(.numbersAndPunctuation).multilineTextAlignment(.trailing).accessibilityLabel(title) }
                    }
                    Picker("It begins", selection: $seated) { Text("Standing").tag(false); Text("Seated").tag(true) }
                    Picker("Asked again while it runs", selection: $chain) { Text("As it is").tag(Bool?.none); Text("Runs on").tag(Bool?.some(true)); Text("Ignores it").tag(Bool?.some(false)) }
                    if let trouble { Text(trouble).foregroundStyle(Theme.amberText) }
                    Button("Save settings") { save() }
                } header: { Text("How it runs") } footer: { Text("Commands are three numbers with spaces between them. After a change only a person can start this skill, not an agent.") }
                if skill.error.isEmpty {
                    Section {
                        TextField("Three numbers", text: $command).keyboardType(.numbersAndPunctuation)
                        Button("Run once") { once() }.disabled(command.isEmpty)
                    } header: { Text("Run with a command") } footer: { Text("The robot checks the numbers. Start its joints first.") }
                }
                if skill.overridden {
                    Section { Button("Clear these changes", role: .destructive) {
                        ask("Clear the changes?", "Clear", "Restoring", "A skill of your own without a built-in version disappears.", danger: true) { _ = try await care.ask("robot.removeSkill", ["name": .string(skill.id)]); return "\(CareWords.spoken(skill.id)) is as it came" }
                    } }
                }
            }
            .listRowBackground(Theme.paper).disabled(care.isBusy(.policies))
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .navigationTitle(CareWords.spoken(skill.id)).navigationBarTitleDisplayMode(.inline)
        .sure($sure)
        .onAppear {
            guard numbers.isEmpty else { return }
            seated = skill.seated; chain = skill.chain
            for (key, value) in [("duration", skill.duration), ("gain_ratio", skill.gain), ("action_scale", skill.scale), ("unwind_s", skill.unwindSeconds)] { numbers[key] = value.map { CareWords.number($0) } }
            for (key, value) in [("command", skill.command), ("unwind", skill.unwind)] where !value.isEmpty { numbers[key] = value.map { CareWords.number($0) }.joined(separator: " ") }
        }
    }
    private func save() {
        var set: [String: JSON] = ["name": .string(skill.id), "entry_pose": seated ? "seated" : "standing"]
        for (key, title) in fields {
            let text = (numbers[key] ?? "").trimmingCharacters(in: .whitespaces)
            guard !text.isEmpty else { continue }
            if key == "command" || key == "unwind" {
                guard let three = CareWords.triple(text) else { trouble = "\(title) needs three numbers with spaces between them."; return }
                set[key] = .array(three.map(JSON.number))
            } else {
                guard let n = Double(text.replacingOccurrences(of: ",", with: ".")), n >= (key == "unwind_s" ? 0 : 0.001), n <= 2 || key == "duration" || key == "unwind_s" else { trouble = "\(title) is not a number that fits."; return }
                set[key] = .number(n)
            }
        }
        if let chain { set["chain"] = .bool(chain) }
        trouble = nil
        ask("Save these settings?", "Save", "Saving", "") { _ = try await care.ask("robot.setSkill", .object(set)); return "Saved. Only a person can start it with these settings." }
    }
    private func ask(_ title: String, _ button: String, _ doing: String, _ extra: String, danger: Bool = false, _ work: @escaping @MainActor () async throws -> String) {
        sure = Sure(symbol: "slider.horizontal.3", title: title, text: (extra.isEmpty ? "" : extra + " ") + "The robot returns to its home pose.", first: "I hold it, or the floor is clear", button: button, danger: danger) {
            care.run(doing, on: .policies) { defer { Task { _ = try? await care.ask("robot.skills") } }; return try await work() }
        }
    }
    private func once() {
        guard let three = CareWords.triple(command) else { model.say("Enter three numbers with spaces between them.", bad: true); return }
        sure = Sure(symbol: "figure.walk", title: "Run \(CareWords.spoken(skill.id)) now?", text: "\(care.name) does it once with \(command), right where it stands.", first: "The floor is clear", button: "Run once", danger: false) {
            model.send("move", ["name": .string(skill.id), "command": .array(three.map(JSON.number))], to: { $0.id == care.id && $0.ready })
        }
    }
}

/// What the robot itself finds. Only to read: whether a network fits is checked in a slot or under Moves.
private struct CataloguePage: View {
    let care: Care
    @State private var text = ""
    @State private var asked = ""
    var body: some View {
        List {
            Group {
                if asked.isEmpty { Section { Text("Search what the robot's own catalogue holds. To use something, open a slot or go to Moves, where it is checked first.").foregroundStyle(Theme.sub) } }
                else {
                    Reading(care: care, call: "policy.search", params: ["query": .string(asked)]) { json in
                        let hits = json["models"].array ?? []
                        Section {
                            if hits.isEmpty { Text("No matches.").foregroundStyle(Theme.sub) }
                            ForEach(Array(hits.enumerated()), id: \.offset) { _, hit in
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(hit["id"].string ?? "").font(.headline)
                                    if let about = hit["description"].string, !about.isEmpty { Text(about).font(.subheadline).foregroundStyle(Theme.sub) }
                                    Text("\(hit["origin"].string ?? "") · \(hit["likes"].int ?? 0) likes · \(hit["downloads"].int ?? 0) downloads").font(.footnote).foregroundStyle(Theme.sub)
                                    if let link = hit["preview"].string, link.hasPrefix("https://huggingface.co/"), let url = URL(string: link) { Link("Preview", destination: url).font(.subheadline) }
                                }
                            }
                        }
                    }
                }
            }
            .listRowBackground(Theme.paper)
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .searchable(text: $text, prompt: "Search").onSubmit(of: .search) { asked = String(text.trimmingCharacters(in: .whitespaces).prefix(80)) }
        .navigationTitle("Robot's catalogue").navigationBarTitleDisplayMode(.inline)
    }
}

/// Something with published versions: the official policies or a detector.
struct EditionSection: View {
    let care: Care
    let topic: CareTopic
    let title, check, install: String
    var params: JSON = [:]
    let warning: String
    var first: String?
    @State private var chosen: String?
    @State private var sure: Sure?
    var body: some View {
        Reading(care: care, call: check, params: params) { json in
            let e = CareEdition(json), wanted = chosen ?? e.suggested ?? ""
            Section {
                FactRow("Installed", e.installed ?? "Nothing")
                FactRow("Newest", e.newest ?? "Unknown")
                if !e.unreachable.isEmpty { Label(e.unreachable, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) }
                if e.versions.count > 1 { Picker("Version", selection: Binding { wanted } set: { chosen = $0 }) { ForEach(e.versions, id: \.self) { Text($0 == e.installed ? "\($0) · installed" : $0).tag($0) } } }
                if !wanted.isEmpty, wanted != e.installed { Button("Install \(wanted)") { ask(wanted) }.disabled(care.isBusy(topic)) }
            } header: { Text(title) }
        }
        .sure($sure)
    }
    private func ask(_ version: String) {
        sure = Sure(symbol: "arrow.down.circle.fill", title: "Install \(version)?", text: warning, first: first, button: "Install", danger: false) {
            care.run("Installing \(version)", on: topic) {
                let answer = try await care.ask(install, .object((params.object ?? [:]).merging(["version": .string(version)]) { $1 }))
                _ = try? await care.ask(check, params); chosen = nil
                return answer["started"].bool == true ? CareWords.away : "Installed \(version)"
            }
        }
    }
}

struct RecognitionPage: View {
    let care: Care
    var body: some View {
        CarePage(topic: .recognition) {
            Section { Text("With these the camera recognises other ducks and people.").foregroundStyle(Theme.sub) }
            JobNote(care: care, topic: .recognition)
            ForEach([("duck", "Ducks"), ("person", "People")], id: \.0) { id, title in
                EditionSection(care: care, topic: .recognition, title: title, check: "detector.check", install: "detector.install", params: ["detector": .string(id)], warning: "The camera link restarts, so the video stops for a moment.")
            }
        }
    }
}
