import QuackKit
import SwiftUI

/// Everything about its joints and its switch. What only needs a tap is a row; what makes it fall asks first and waits
/// until somebody says they hold it.
struct PowerPage: View {
    let care: Care
    @State private var sure: Sure?
    @State private var motors: Set<Int> = []
    @State private var choosing = false
    /// Kept apart from the live state, so the page is not drawn again with every reading.
    @State private var online = false

    private struct Deed: Identifiable {
        var id: String
        var symbol, title, about, doing, sure: String
        var first: String?
        var danger = false
    }
    private let gentle = [
        Deed(id: "robot.enable", symbol: "play.fill", title: "Start", about: "Powers the joints, stands up and is ready to walk.", doing: "Starting", sure: "It stands up and every joint moves. Clear the floor around it and keep your hands away."),
        Deed(id: "robot.rest", symbol: "moon.fill", title: "Rest", about: "Sits down, then switches its joints off.", doing: "Going to rest", sure: "It sits down and its joints go soft."),
        Deed(id: "home", symbol: "house.fill", title: "Return home", about: "Returns to the home pose with policy control off.", doing: "Returning home", sure: "The joints will move, and it no longer balances by itself afterwards."),
        Deed(id: "robot.init", symbol: "figure.stand", title: "Stand stiff", about: "Powers the joints and holds the home pose without balancing.", doing: "Standing up", sure: "Every joint moves to the home pose. It does not balance there."),
    ]
    private let hold = "I hold it with both hands"

    var body: some View {
        CarePage(topic: .power) {
            PowerState(care: care, online: $online)
            JobNote(care: care, topic: .power)
            Section { ForEach(gentle) { row($0) } } header: { Text("Joints") }
            Section {
                row(Deed(id: "robot.relax", symbol: "bolt.slash.fill", title: "Motors off now", about: "Cuts the power of all joints at once. It collapses.", doing: "Letting go",
                         sure: "It collapses right away, wherever it stands.", first: hold, danger: true))
                DisclosureGroup(isExpanded: $choosing) {
                    ForEach([(20, "Left leg"), (30, "Head and neck"), (10, "Right leg")], id: \.0) { base, name in
                        VStack(alignment: .leading, spacing: 8) {
                            Text(name).font(.subheadline).foregroundStyle(Theme.sub)
                            HStack(spacing: 8) { ForEach(0..<5) { motor(base + $0) } }
                        }
                        .padding(.vertical, 4)
                    }
                } label: { Text(motors.isEmpty ? "Which motors: all" : "Which motors: \(motors.sorted().map(String.init).joined(separator: ", "))") }
                row(Deed(id: "robot.rebootMotors", symbol: "arrow.clockwise", title: motors.isEmpty ? "Restart all motors" : "Restart \(motors.count == 1 ? "this motor" : "these \(motors.count) motors")",
                         about: "Brings back a motor that switched itself off from heat or strain.", doing: "Restarting the motors",
                         sure: "It goes limp first and collapses.", first: hold, danger: true))
            } header: { Text("When a motor fails") }
            Section {
                row(Deed(id: "system.reboot", symbol: "arrow.triangle.2.circlepath", title: "Restart the computer", about: "Takes about a minute.", doing: "Restarting",
                         sure: "\(care.name) is away for about a minute, and its joints may go soft while the computer restarts.", first: "It rests, or I hold it", danger: true))
                row(Deed(id: "robot.shutdown", symbol: "power", title: "Shut down", about: "Sits down and switches off. Only its power button wakes it.", doing: "Shutting down",
                         sure: "You cannot switch it on again from here. Somebody has to press the power button on the robot itself.", first: "Somebody is with the robot", danger: true))
            } header: { Text("Computer") }
        }
        .sure($sure)
        #if DEBUG
        .onAppear { if UserDefaults.standard.bool(forKey: "powerAsk") { sure = Sure(symbol: "bolt.slash.fill", title: "Motors off now?", text: "It collapses right away, wherever it stands.", first: hold, button: "Motors off now") {} } }
        #endif
    }

    private func motor(_ id: Int) -> some View {
        let on = motors.contains(id)
        return Button { if on { motors.remove(id) } else { motors.insert(id) } } label: {
            Text("\(id)").font(.body.weight(.medium)).monospacedDigit().frame(maxWidth: .infinity, minHeight: 44)
                .foregroundStyle(on ? Theme.onGreen : Theme.ink).background(on ? Theme.green : Theme.base, in: .rect(cornerRadius: 10))
        }
        .buttonStyle(.plain).accessibilityLabel("Motor \(id)").accessibilityAddTraits(on ? .isSelected : [])
    }

    private func row(_ deed: Deed) -> some View {
        Button {
            sure = Sure(symbol: deed.symbol, title: deed.title + "?", text: deed.sure, first: deed.first, button: deed.title, danger: deed.danger) { go(deed) }
        } label: {
            HStack(spacing: 14) {
                Image(systemName: deed.symbol).foregroundStyle(deed.danger ? Theme.stop : Theme.green).frame(width: 26)
                VStack(alignment: .leading, spacing: 2) {
                    Text(deed.title).foregroundStyle(deed.danger ? Theme.stop : Theme.ink)
                    Text(deed.about).font(.footnote).foregroundStyle(Theme.sub)
                }
            }
            .padding(.vertical, 2)
        }
        .disabled(!care.about.allowMotion || care.isBusy(.power) || !online)
    }

    private func go(_ deed: Deed) {
        let params: JSON = deed.id == "home" ? ["on": false] : deed.id == "robot.rebootMotors" ? ["ids": .array(motors.sorted().map { .number(Double($0)) })] : [:]
        care.run(deed.doing, on: .power) {
            let answer = try await care.ask(deed.id == "home" ? "robot.enable" : deed.id, params)
            return answer["started"].bool == true ? CareWords.away : "\(care.name) accepted: \(deed.title.lowercased())"
        }
    }
}

/// What its joints do now. A view of its own, because it changes all the time.
private struct PowerState: View {
    let care: Care
    @Binding var online: Bool
    var body: some View {
        let duck = care.duck, ready = duck.live.readiness
        Section {
            if !care.about.allowMotion {
                Label { Text("Movement is off for \(care.name). Allow it in the duck's settings on the Flock tab first.") } icon: { Image(systemName: "hand.raised.fill").foregroundStyle(Theme.amber) }
            }
            if !duck.live.online { Label("\(care.name) is away.", systemImage: "wifi.slash").foregroundStyle(Theme.sub) }
            FactRow("Balancing by itself", said(ready.enabled))
            FactRow("In its home pose", said(ready.homed))
            FactRow("Limp", said(duck.live.safety?.limp))
            if let policy = duck.live.policy, !policy.isEmpty { FactRow("Doing", CareWords.spoken(policy)) }
        }
        .onChange(of: duck.live.online, initial: true) { online = $1 }
    }
    private func said(_ value: Bool?) -> String? { value.map { $0 ? "Yes" : "No" } }
}
