import QuackKit
import SwiftUI

/// NFC stickers: touch the duck with one and it does what the sticker says.
struct TagsPage: View {
    let care: Care
    @State private var kind = ""
    @State private var own = ""
    @State private var seen: CareTag?
    var body: some View {
        let tags = care.links?.tags ?? [:], text = kind.isEmpty ? own.trimmingCharacters(in: .whitespacesAndNewlines) : kind
        CarePage(topic: .tags) {
            Section { Text("Touch the duck with an NFC sticker and it does what the sticker says. Any blank NTAG sticker works.").foregroundStyle(Theme.sub) }
            if let scan = care.duck.live.scanned {
                Section {
                    TimelineView(.periodic(from: .now, by: 5)) { now in
                        FactRow("Last tag", scan.words(known: tags) + ", " + MapAge.words(now.date.timeIntervalSince1970 - scan.at))
                    }
                }
            }
            if care.desk.job(care.id, .tags)?.doing == TagsPage.waiting {
                Section {
                    VStack(spacing: 12) {
                        Image(systemName: "wave.3.right").font(.system(size: 44)).foregroundStyle(Theme.green).symbolEffect(.variableColor.iterative, options: .repeating)
                        Text(TagsPage.waiting).font(.headline).multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity).padding(.vertical, 16).accessibilityElement(children: .combine)
                }
            } else { JobNote(care: care, topic: .tags) }
            Section {
                Picker("It says", selection: $kind) { ForEach(tags.sorted { $0.value < $1.value }, id: \.key) { Text($0.value).tag($0.key) }; Text("Something else").tag("") }
                if kind.isEmpty { TextField("Text on the sticker", text: Binding { own } set: { own = String($0.prefix(300)) }, axis: .vertical) }
                Button("Write a sticker") {
                    care.run(TagsPage.waiting, on: .tags) {
                        let answer = try await care.ask("nfc.write", ["text": .string(text)])
                        guard answer["written"].bool == true else { throw QuackError.refused(answer["reason"].string ?? "No sticker was written.") }
                        return "The sticker is ready"
                    }
                }
                .disabled(text.isEmpty)
            } header: { Text("Make one") } footer: { NearNote(care: care) }
            .disabled(!care.isNear || care.isBusy(.tags))
            Section {
                Button("Read a sticker") {
                    seen = nil
                    care.run(TagsPage.waiting, on: .tags) {
                        let answer = try await care.ask("nfc.read")
                        guard answer["read"].bool == true else { throw QuackError.refused(answer["reason"].string ?? "No sticker was read.") }
                        seen = CareTag(answer, known: tags)
                        return ""
                    }
                }
                if let seen {
                    FactRow("Sticker", seen.id)
                    ForEach(seen.facts) { FactRow($0) }
                    if seen.facts.isEmpty { Text(seen.reason.isEmpty ? "The sticker is empty." : seen.reason).foregroundStyle(Theme.sub) }
                }
            } header: { Text("Look at one") }
            .disabled(!care.isNear || care.isBusy(.tags))
            Section {
                Button("Ignore stickers for a minute") { hold(true, "Stickers do nothing for one minute") }
                Button("Listen again") { hold(false, "Listening for stickers") }
            } footer: { Text("Useful while you stick one on the duck itself.") }
            .disabled(!care.isNear || care.isBusy(.tags))
        }
        // The list may arrive after the page opened. What somebody chose or wrote stays.
        .onChange(of: tags.isEmpty, initial: true) { if kind.isEmpty, own.isEmpty { kind = tags.min { $0.value < $1.value }?.key ?? "" } }
    }
    private static let waiting = "Hold the sticker to the duck now"
    private func hold(_ on: Bool, _ said: String) { care.run("Saving", on: .tags) { _ = try await care.ask("nfc.hold", ["on": .bool(on)]); return said } }
}
