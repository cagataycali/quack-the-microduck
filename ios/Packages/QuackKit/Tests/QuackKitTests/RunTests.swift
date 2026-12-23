import Foundation
import Testing
@testable import QuackKit

@Suite struct RunTests {
    @Test func aWholeRun() throws {
        let d: RunDetail = try read("run.json")
        #expect(d.run.source == "chat" && d.samples.count == 38 && d.video?.frames == 39 && d.sound?.heard == 3.7)
        #expect(d.sample(at: 0)?.t == d.samples[0].t && d.sample(at: 99)?.t == d.samples.last?.t && d.sample(at: 1.05)!.t <= 1.05)
        // Twelve drive commands are one line, inside the combo that made them, which carries the agent's thought and result.
        #expect(d.steps.map(\.text) == ["Walk forward 1 s, look right, chirp", "Walk forward", "Look: yaw -35°", "Sound: chirp"])
        #expect(d.steps[0].ok == true && !d.steps[0].thought.isEmpty && !d.steps[0].result.isEmpty && !d.steps[0].isPart)
        #expect(d.steps[1].isPart && d.steps[1].count > 8 && d.steps[1].seconds > 0.8)
        #expect(d.charts.map(\.title) == ["Speed", "Head", "Nearest thing", "Motor current"])
        let duck = d.duck(at: 3)
        #expect(duck.isReal && duck.live.joints?.count == 15 && duck.live.simPose?.count == 3)
        #expect(d.samples.contains { $0.image != nil } && d.step(at: 0.5)?.text == "Walk forward")
    }
    @Test func walkingInWords() {
        #expect(RunStep.walk([1, 0, 0]) == "Walk forward" && RunStep.walk([0.5, 0, 0.5]) == "Walk forward, turn left" && RunStep.walk([-1, 0.1, 0]) == "Walk backward")
        #expect(RunStep.walk([0, 0, 0]) == "Stand still" && RunStep.walk([0, -1, -1]) == "Step right, turn right")
    }
    @Test func chartsStaySmallAndKeepTheirPeaks() {
        let points = (0..<5000).map { RunChart.Point(t: Double($0), value: $0 == 3333 ? 9 : 0) }
        let thin = RunChart.thin(points)
        #expect(thin.count <= RunChart.most && thin.contains { $0.value == 9 } && thin == thin.sorted { $0.t < $1.t })
    }
    private func runs(_ list: [(String, Double)], count: Int) throws -> Runs {
        let rows = list.map { #"{"id":"\#($0.0)","ts":\#($0.1),"task":"walk to \#($0.0)","source":"\#($0.0 == "a" ? "chat" : "manual")"}"# }.joined(separator: ",")
        return try JSONDecoder().decode(Runs.self, from: Data(#"{"count":\#(count),"runs":[\#(rows)]}"#.utf8))
    }
    @Test func pagesMerge() throws {
        var all = RunShelf.merge([], try runs([("d", 4), ("c", 3)], count: 4), at: 0)
        all = RunShelf.merge(all, try runs([("c", 3), ("b", 2), ("a", 1)], count: 4), at: 2)
        #expect(all.map(\.id) == ["d", "c", "b", "a"])
        // "c" was deleted elsewhere and "e" is new; older pages stay.
        all = RunShelf.merge(all, try runs([("e", 5), ("d", 4), ("b", 2)], count: 4), at: 0)
        #expect(all.map(\.id) == ["e", "d", "b", "a"])
        #expect(RunShelf.merge(all, try runs([("e", 5)], count: 1), at: 0).map(\.id) == ["e"])
    }
    @Test func filtersAndDays() throws {
        let day = 86_400.0, list = try runs([("a", day * 3), ("b", day * 3 - 10), ("c", day)], count: 3).runs
        #expect(list.filter(RunShelf.Filter(source: "chat").fits).map(\.id) == ["a"] && list.filter(RunShelf.Filter(text: "WALK b").fits).map(\.id) == ["b"])
        var calendar = Calendar(identifier: .gregorian); calendar.timeZone = .gmt
        #expect(RunShelf.days(list, calendar).map { $0.runs.map(\.id) } == [["a"], ["b"], ["c"]])
        #expect(RunShelf.Filter(source: "chat").isWide && !RunShelf.Filter(duck: "duck").isWide)
    }
    @Test func datasetNames() {
        #expect(RunSync.Form(repo: " https://huggingface.co/datasets/me/duck-runs/ ").dataset == "me/duck-runs")
        for bad in ["duck", "me/", "me/a..b", "me/a--b", "me/x y", ""] { #expect(RunSync.Form(repo: bad).dataset == nil, "\(bad)") }
        var form = RunSync.Form(repo: "me/a"); form.token = " hf_abc123 "
        #expect(form.key == "hf_abc123")
        form.token = "hf_"; #expect(form.key == nil)
    }
}
