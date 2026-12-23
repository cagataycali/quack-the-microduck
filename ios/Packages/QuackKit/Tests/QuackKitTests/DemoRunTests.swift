import Foundation
import Testing
@testable import QuackKit

/// What the demo remembers of its ducks: runs of the last days, and the ones made while it is open.
@MainActor @Suite(.serialized) struct DemoRunTests {
    let api = API(.demo, transport: DemoTransport(scenes: []))

    /// The past is acted out by the ducks themselves, so every kind of run has to come out of it whole.
    @Test func thePastIsThere() async throws {
        let clock = ContinuousClock.now
        let list: Runs = try await api.get("/api/runs")
        let took = clock.duration(to: .now)
        #expect(list.count == 10, "\(list.runs.map { "\($0.title): \($0.status)" })")
        #expect(Set(list.runs.map(\.source)) == ["manual", "chat", "voice", "thinker", "telegram", "guest"])
        #expect(Set(list.runs.map(\.duck)) == ["biscuit", "puddle", "plum"])
        #expect(list.runs.map(\.ts) == list.runs.map(\.ts).sorted(by: >))
        for run in list.runs {
            #expect(run.seconds > 1 && run.frames > 10, "\(run.title) took \(run.seconds) s")
            #expect((run.images > 0) == (run.mode == "robot"), "\(run.title) has \(run.images) pictures")
            let whole: RunDetail = try await api.detail(run: run.id)
            #expect(whole.samples.count == run.frames && !whole.steps.isEmpty && !whole.charts.isEmpty, "\(run.title)")
            if !["manual", "guest"].contains(run.source) {
                #expect(!run.reply.isEmpty && !run.model.isEmpty, "\(run.title)")
                #expect(whole.steps[0].thought.count > 10 && whole.steps[0].ok == true, "\(run.title): \(whole.steps[0].result)")
            }
        }
        #expect(list.runs.filter { $0.status == "stopped" }.count == 1)
        // Slow only on a Mac that is very busy; on a phone it is well under a second.
        #expect(took < .seconds(20), "\(took)")
    }
    @Test func aRunHasItsPictures() async throws {
        let list: Runs = try await api.get("/api/runs", query: ["duck": "biscuit"])
        let run = try #require(list.runs.first), whole = try await api.detail(run: run.id)
        let image = try #require(whole.samples.last?.image), data = try await api.picture(run: run.id, image)
        #expect(data.starts(with: [0xFF, 0xD8]))
        #expect(whole.samples.contains { !$0.sees.isEmpty })
    }
    /// A file that a computer can open.
    @Test func runsCanBeTakenAway() async throws {
        let list: Runs = try await api.get("/api/runs"), id = try #require(list.runs.first?.id)
        let zip = try await api.data("/api/runs/export", query: ["id": id])
        let file = FileManager.default.temporaryDirectory.appending(path: "\(UUID()).zip"), out = Pipe(), tool = Process()
        try zip.write(to: file); defer { try? FileManager.default.removeItem(at: file) }
        tool.executableURL = URL(filePath: "/usr/bin/unzip"); tool.arguments = ["-t", file.path]; tool.standardOutput = out
        try tool.run()
        let said = String(decoding: out.fileHandleForReading.readDataToEndOfFile(), as: UTF8.self)
        tool.waitUntilExit()
        #expect(tool.terminationStatus == 0 && said.contains("frames.jsonl") && said.contains("No errors detected"), "\(said)")
    }
    @Test func nothingHappenedYetInAFreshDemo() async throws {
        let list: Runs = try await API(.demo, transport: DemoTransport(scenes: ["fresh"])).get("/api/runs")
        #expect(list.count == 0)
    }
}
