import QuackKit
import SwiftUI

/// The robot's vet book: what it did, how its motors wear, and its diary.
struct LifetimePage: View {
    let care: Care
    var body: some View {
        CarePage(topic: .lifetime) {
            JobNote(care: care, topic: .lifetime)
            Reading(care: care, call: "robot.vetbook") { LifeSections(care: care, life: CareLife($0)) }
            if care.isReal { DiaryNote(care: care); ShareCard(care: care) }
        }
    }
}

/// A line of one's own in the diary, such as a new foot.
private struct DiaryNote: View {
    let care: Care
    @State private var text = ""
    var body: some View {
        let new = text.trimmingCharacters(in: .whitespacesAndNewlines)
        Section {
            TextField("New left foot", text: Binding { text } set: { text = String($0.prefix(400)) }, axis: .vertical).accessibilityLabel("New diary note")
            Button("Write into the diary") {
                care.run("Writing", on: .lifetime) {
                    _ = try await care.ask("robot.vetbookNote", ["text": .string(new)]); text = ""
                    _ = try? await care.ask("robot.vetbook")
                    return "Written into the diary"
                }
            }
            .disabled(new.isEmpty)
        } header: { Text("New note") } footer: { NearNote(care: care) }
        .disabled(!care.isNear || care.isBusy(.lifetime))
    }
}

/// Puts its numbers where everybody can see them.
private struct ShareCard: View {
    let care: Care
    @State private var listed = false
    @State private var card: URL?
    @State private var sure: Sure?
    var body: some View {
        Section {
            Toggle("Also show it in Pollen's gallery", isOn: $listed).tint(Theme.green)
            Button("Publish a card…") {
                sure = Sure(symbol: "globe", title: "Publish \(care.name)'s card?", text: "Its numbers, without the diary, go into a public dataset of the Hugging Face account the robot is signed in to\(listed ? ", and into Pollen's public gallery" : ""). Everybody can see them.", button: "Publish", danger: false) {
                    care.run("Publishing", on: .lifetime) {
                        let answer = try await care.ask("vetbook.share", ["listed": .bool(listed)])
                        card = answer["url"].string.flatMap(URL.init).flatMap { $0.scheme == "https" ? $0 : nil }
                        return answer["pending"].bool == true ? "Sent. Hugging Face still has to save it." : "The card is published"
                    }
                }
            }
            if let card { Link("Open the card", destination: card) }
        } header: { Text("Show others") }
        .disabled(!care.isNear || care.isBusy(.lifetime))
        .sure($sure)
    }
}

private struct LifeSections: View {
    let care: Care
    let life: CareLife
    @State private var all = false
    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: 4) {
                Text(distance).font(.system(.largeTitle, design: .rounded, weight: .bold)).monospacedDigit()
                Text("walked" + (life.opened.map { " since \($0.formatted(date: .long, time: .omitted))" } ?? "") + ", awake for \(CareWords.span(life.awake))").foregroundStyle(Theme.sub)
            }
            .padding(.vertical, 4).accessibilityElement(children: .combine)
        } footer: { if !care.isReal { Text("This is the simulation's own record. It starts again with the dashboard.") } }
        if !life.time.isEmpty {
            Section("How it spends its time") {
                let most = life.time.map(\.seconds).max() ?? 1
                ForEach(life.time) { row in
                    VStack(alignment: .leading, spacing: 6) {
                        FactRow(row.name, CareWords.span(row.seconds))
                        ProgressView(value: most > 0 ? row.seconds / most : 0).tint(Theme.green).accessibilityHidden(true)
                    }
                }
            }
        }
        Section("So far") { ForEach(life.facts) { FactRow($0) } }
        if !life.records.isEmpty { Section("Records") { ForEach(life.records) { FactRow($0) } } }
        if !life.motors.isEmpty { Section { ForEach(life.motors) { MotorRow(motor: $0, most: life.motors.map(\.turns).max() ?? 1) } } header: { Text("Motors") } footer: { Text("Turns so far. Open one for its history.") } }
        if care.isReal, !life.activity.isEmpty { Section { MoreFacts(title: "Activity and maintenance", facts: life.activity) } }
        if !life.diary.isEmpty {
            Section("Diary") {
                ForEach(all ? life.diary : Array(life.diary.prefix(12))) { entry in
                    VStack(alignment: .leading, spacing: 3) {
                        Text(entry.text.isEmpty ? entry.kind : entry.text)
                        Text("\(entry.kind) · \(entry.date.formatted(date: .abbreviated, time: .shortened))").font(.caption).foregroundStyle(Theme.sub)
                    }
                    .accessibilityElement(children: .combine)
                }
                if life.diary.count > 12 { Button(all ? "Show the latest 12" : "Show all \(life.diary.count) entries") { withAnimation { all.toggle() } } }
            }
        }
    }
    private var distance: String { life.distance >= 1000 ? String(format: "%.1f km", life.distance / 1000) : "\(Int(near: life.distance)) m" }
}

private struct MotorRow: View {
    let motor: CareLife.Motor
    let most: Double
    var body: some View {
        DisclosureGroup {
            ForEach(motor.facts) { FactRow($0) }
            ForEach(Array(motor.retired.enumerated()), id: \.offset) { i, facts in
                DisclosureGroup("The motor before\(motor.retired.count > 1 ? " · \(i + 1)" : "")") { ForEach(facts) { FactRow($0) } }
            }
        } label: {
            VStack(alignment: .leading, spacing: 6) {
                HStack(alignment: .firstTextBaseline) {
                    Text(motor.joint)
                    Spacer(minLength: 8)
                    Text("\(Int(near: motor.turns).formatted()) · \(Int(near: motor.hottestC))°").font(.subheadline).monospacedDigit().foregroundStyle(Theme.sub)
                }
                ProgressView(value: most > 0 ? min(motor.turns / most, 1) : 0).tint(Theme.green)
                if motor.cutouts > 0 || !motor.retired.isEmpty {
                    Label([motor.cutouts > 0 ? "Cut out \(motor.cutouts)×" : "", motor.retired.isEmpty ? "" : "replaced \(motor.retired.count)×"].filter { !$0.isEmpty }.joined(separator: ", "), systemImage: "exclamationmark.triangle.fill")
                        .font(.caption).foregroundStyle(Theme.amberText)
                }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("\(motor.joint), motor \(motor.id)")
            .accessibilityValue("\(Int(near: motor.turns)) turns, hottest \(Int(near: motor.hottestC)) degrees" + (motor.cutouts > 0 ? ", cut out \(motor.cutouts) times" : ""))
        }
    }
}
