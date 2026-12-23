import QuackKit
import SwiftUI

struct ReportPage: View {
    let care: Care
    @State private var file: URL?
    var body: some View {
        CarePage(topic: .report) {
            Section {
                Label("Collects how the robot is, its versions and the logs of its programs into one file.", systemImage: "doc.text.fill")
                Label("Account names, network names, addresses and diary texts are left out.", systemImage: "eye.slash.fill")
                Label("Logs can still hold something private. Look at the file before you send it.", systemImage: "hand.raised.fill")
            }
            .labelStyle(.titleAndIcon).foregroundStyle(Theme.ink)
            Section {
                if let file { ShareLink(item: file) { Label("Share the report", systemImage: "square.and.arrow.up").font(.headline).frame(maxWidth: .infinity) } }
                Button { collect() } label: { Text(file == nil ? "Collect a report" : "Collect again").font(file == nil ? .headline : .body).frame(maxWidth: .infinity) }.disabled(care.isBusy(.report))
            } footer: { Text("This takes a moment: the robot is asked for every log.") }
            JobNote(care: care, topic: .report)
        }
        .onAppear { file = ReportPage.saved(care.id) }
        .onChange(of: care.isBusy(.report)) { file = ReportPage.saved(care.id) }
    }
    static func place(_ duck: String) -> URL { FileManager.default.temporaryDirectory.appending(path: "\(duck)-report.json") }
    static func saved(_ duck: String) -> URL? { let url = place(duck); return FileManager.default.fileExists(atPath: url.path()) ? url : nil }
    private func collect() {
        let id = care.id, api = care.desk.flock.api
        care.run("Collecting the report", on: .report) {
            try await api.supportReport(id).write(to: ReportPage.place(id), options: .completeFileProtection)
            return "The report is ready to share"
        }
    }
}
