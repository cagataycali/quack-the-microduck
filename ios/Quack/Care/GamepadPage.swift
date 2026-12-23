import QuackKit
import SwiftUI

/// A gamepad that talks to the robot itself, without the dashboard or this phone.
struct GamepadPage: View {
    let care: Care
    @State private var found: [CarePad] = []
    @State private var sure: Sure?
    var body: some View {
        CarePage(topic: .gamepad) {
            Section { Text("A gamepad here talks to the robot itself, without Quack. Start powers the joints, and A sits or stands.").foregroundStyle(Theme.sub) }
            JobNote(care: care, topic: .gamepad)
            Reading(care: care, call: "pad.status") { json in
                let pads = CarePad.list(json["pads"])
                Section {
                    if pads.isEmpty { Text("No gamepad is paired.").foregroundStyle(Theme.sub) }
                    ForEach(pads) { pad in
                        HStack(spacing: 12) {
                            Image(systemName: "gamecontroller.fill").foregroundStyle(pad.connected ? Theme.green : Theme.sub)
                            VStack(alignment: .leading, spacing: 2) { Text(pad.name); Text(pad.status).font(.footnote).foregroundStyle(Theme.sub) }
                            Spacer(minLength: 8)
                            Button("Forget") { forget(pad) }.buttonStyle(.borderless).tint(Theme.stop)
                        }
                        .accessibilityElement(children: .combine)
                    }
                    ForEach(found) { pad in Button("Pair \(pad.name)") { pair(pad.id) } }
                    Button { pair(nil) } label: { Label("Pair a gamepad", systemImage: "plus") }.disabled(!care.isNear)
                } header: { Text("Gamepads") } footer: {
                    VStack(alignment: .leading, spacing: 4) {
                        Text("Put the gamepad in pairing mode first, close to the robot.")
                        NearNote(care: care)
                        if let driver = json["driver"].string { Text("Driver: \(driver)") }
                    }
                }
                .disabled(care.isBusy(.gamepad))
                if pads.contains(where: \.connected) { PadTest(care: care) }
            }
            Reading(care: care, call: "pad.bindings") { json in
                Section {
                    ForEach(CareBinding.list(json)) { b in
                        VStack(alignment: .leading, spacing: 4) {
                            Picker(b.id.uppercased(), selection: Binding { b.skill } set: { bind(b, $0) }) {
                                Text("Nothing").tag("")
                                ForEach(names(b.skill), id: \.self) { Text(label($0)).tag($0) }
                                if b.overridden { Text("Back to the original").tag(" default") }
                            }
                            if !b.error.isEmpty { Text(b.error).font(.footnote).foregroundStyle(Theme.amberText) }
                        }
                    }
                } header: { Text("Buttons") } footer: { Text("What each button of the robot's gamepad starts.") }
                .disabled(care.isBusy(.gamepad))
            }
        }
        .sure($sure)
        .onAppear { care.desk.flock.watch("care pad", .pad) }
        .onDisappear { care.desk.flock.watch("care pad", nil) }
    }
    private func names(_ now: String) -> [String] {
        var seen = Set<String>()
        let sits = care.duck.live.seat != nil ? ["sit_toggle"] : []
        return ([now] + care.about.moves.map(\.name) + care.about.expressions + sits).filter { !$0.isEmpty && seen.insert($0).inserted }
    }
    private func label(_ name: String) -> String { care.about.moves.first { $0.name == name }?.label ?? CareWords.spoken(name) }
    private func bind(_ b: CareBinding, _ skill: String) {
        care.run("Saving", on: .gamepad) {
            _ = try await care.ask("pad.bind", .object(["button": .string(b.id)].merging(skill == " default" ? [:] : ["skill": .string(skill)]) { $1 }))
            _ = try? await care.ask("pad.bindings")
            return "\(b.id.uppercased()) changed"
        }
    }
    private func pair(_ mac: String?) {
        care.run(mac == nil ? "Looking for a gamepad" : "Pairing", on: .gamepad) {
            let answer = try await care.ask("pad.pair", mac.map { ["mac": .string($0)] } ?? [:])
            found = CarePad.list(answer["candidates"])
            guard let pad = CarePad(answer["pad"]) else { return found.isEmpty ? "None was in pairing mode" : "Choose which one to pair" }
            _ = try? await care.ask("pad.status")
            return "Paired \(pad.name)"
        }
    }
    private func forget(_ pad: CarePad) {
        sure = Sure(symbol: "gamecontroller", title: "Forget \(pad.name)?", text: "It has to be paired again to come back.", button: "Forget") {
            care.run("Forgetting", on: .gamepad) { _ = try await care.ask("pad.forget", ["mac": .string(pad.id)]); _ = try? await care.ask("pad.status"); return "Forgot \(pad.name)" }
        }
    }
}

private struct PadTest: View {
    let care: Care
    var body: some View {
        let pad = care.duck.live.pad
        Section("Try it") {
            if let trouble = pad?.trouble, !trouble.isEmpty { Text(trouble).foregroundStyle(Theme.amberText) }
            else if let seen = pad?.seen, seen.object != nil {
                let held = (seen["held"].array ?? []).compactMap(\.string).map(CarePad.button)
                Text(held.isEmpty ? "Press a button" : held.joined(separator: " + ")).font(.system(.title, design: .rounded, weight: .bold)).foregroundStyle(held.isEmpty ? Theme.sub : Theme.green)
                    .frame(maxWidth: .infinity, minHeight: 60).contentTransition(.opacity)
                FactRow("Last button", seen["last"].string.map(CarePad.button))
                MoreFacts(title: "Sticks and triggers", facts: (seen["axes"].object ?? [:]).sorted { $0.key < $1.key }.map { CareFact($0.key.replacingOccurrences(of: "ABS_", with: ""), CareWords.plain($0.value)) })
                FactRow("Dropped reports", CareWords.plain(seen["dropped"].isNull ? 0 : seen["dropped"]))
                if let motion = pad?.imu?.seen { MoreFacts(title: "Its motion sensor", facts: CareFact.all(motion)) }
            } else { Text("Press a button on the gamepad to test it.").foregroundStyle(Theme.sub) }
        }
    }
}
