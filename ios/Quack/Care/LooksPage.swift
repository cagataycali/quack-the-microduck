import QuackKit
import SwiftUI

/// The name and looks the robot keeps itself. Its name on this dashboard is on the Flock tab.
struct LooksPage: View {
    let care: Care
    @State private var name: String?
    private let shells = ["cream", "graphite", "lavender", "sky"], patterns = ["none", "banana", "bolts", "flames", "quack", "stars", "wave"]
    var body: some View {
        CarePage(topic: .looks) {
            Reading(care: care, call: "system.info") { info in
                let old = info["name"].string ?? "", new = (name ?? old).trimmingCharacters(in: .whitespaces)
                let shell = info["looks"]["colour"].string ?? "cream", pattern = info["looks"]["pattern"].string ?? "none"
                Section {
                    TextField("Name on the robot", text: Binding { name ?? old } set: { name = String($0.prefix(64)) }).submitLabel(.done).onSubmit { rename(old, new, info) }
                    if !new.isEmpty, new != old { Button("Rename to \(new)") { rename(old, new, info) }.disabled(care.isBusy(.looks)) }
                } header: { Text("Name") } footer: { Text("The name the robot carries on Bluetooth and the network. It can differ from its name in Quack.") }
                Section {
                    HStack { Spacer(); PixelDuck(shell: Shell(rawValue: shell) ?? .cream, animated: true).frame(width: 96, height: 96); Spacer() }.padding(.vertical, 6)
                    choice("Shell", "colour", shell, shells, info)
                    choice("Stickers", "pattern", pattern, patterns, info)
                } header: { Text("Looks") } footer: { Text("Say here how its shell is painted, so that it knows. Nothing on the robot changes colour.") }
                JobNote(care: care, topic: .looks)
                Section("The robot") {
                    FactRow("Serial number", info["serial"].string)
                    FactRow("Running for", info["uptime_seconds"].double.map(CareWords.span))
                }
            }
        }
    }
    private func choice(_ title: String, _ key: String, _ now: String, _ known: [String], _ info: JSON) -> some View {
        Picker(title, selection: Binding { now } set: { dress(key, $0, info) }) {
            ForEach(known.contains(now) ? known : [now] + known, id: \.self) { Text($0 == "none" ? "No stickers" : CareWords.spoken($0)).tag($0) }
        }
        .disabled(care.isBusy(.looks))
    }
    private func keep(_ change: [String: JSON], _ info: JSON) { care.desk.keep(.object((info.object ?? [:]).merging(change) { $1 }), for: "system.info", of: care.id) }
    private func rename(_ old: String, _ new: String, _ info: JSON) {
        guard !new.isEmpty, new != old else { return }
        care.run("Renaming", on: .looks) {
            _ = try await care.ask("system.setName", ["name": .string(new)])
            keep(["name": .string(new)], info); name = nil
            return "The robot is called \(new) now"
        }
    }
    private func dress(_ key: String, _ value: String, _ info: JSON) {
        let looks: JSON = .object(["colour": info["looks"]["colour"].string.map(JSON.string) ?? "cream", "pattern": info["looks"]["pattern"].string.map(JSON.string) ?? "none"].merging([key: .string(value)]) { $1 })
        care.run("Saving", on: .looks) {
            _ = try await care.ask("system.setLooks", looks)
            keep(["looks": looks], info)
            return "The robot will remember its looks"
        }
    }
}
