import Foundation
import Testing
@testable import QuackKit

func fixture(_ name: String) throws -> Data {
    try Data(contentsOf: Bundle.module.url(forResource: "Fixtures/" + name, withExtension: nil)!)
}
func read<T: Decodable>(_ name: String) throws -> T { try JSONDecoder().decode(T.self, from: fixture(name)) }

@Suite struct ModelTests {
    @Test func flockAndState() throws {
        guard case .flock(let about)? = Packet.parse(try fixture("flock.json")) else { Issue.record("no flock"); return }
        #expect(about.first?.id == "duck" && about.first?.moves.count == 3 && about.first?.expressions.contains("curious") == true)
        guard case .state(let s)? = Packet.parse(try fixture("state.json")) else { Issue.record("no state"); return }
        let duck = Duck(about: about[0], live: s.ducks["duck"]!)
        #expect(duck.battery == 86 && duck.live.joints?.count == 15 && duck.live.depth?.seen?.mm.count == 64)
        #expect(duck.live.map?.seen?.pose != nil && duck.live.control.epoch >= 0 && !s.peer.isEmpty)
        guard case .state(let d)? = Packet.parse(try fixture("state-driving.json")) else { Issue.record("no state"); return }
        #expect(d.ducks["duck"]!.control.driving && d.ducks["duck"]!.move!.applied[0] > 0)
    }
    @Test func grid() throws {
        guard case .grid("duck", let g)? = Packet.parse(try fixture("grid.json")) else { Issue.record("no grid"); return }
        #expect(g.cells.count == g.width * g.height && g.floorArea > 0)
        let area = g.seenArea
        #expect(area.cols.count <= g.width + 40 && area.rows.count > 4)
        let at = g.cell(x: g.origin[0] + g.res * 2.5, y: g.origin[1] + g.res * 3.5)
        #expect(at == (2, 3))
    }
    @Test func answers() throws {
        guard case .answer(_, true, let yes)? = Packet.parse(try fixture("ack.json")),
              case .answer(_, false, let no)? = Packet.parse(try fixture("error.json")) else { Issue.record("no answer"); return }
        #expect(yes.contains("yaw 20") && no.contains("does not have that move"))
        let s: Settings = try read("config.json")
        #expect(s.reach.head("yaw") == -170...170 && s.sounds.contains("chirp") && s.agent?.current?.id == "local")
        let a: AgentsInfo = try read("agents.json")
        #expect(a.voice.options.count == 3 && a.thinkers["duck"]?.on == false)
        let runs: Runs = try read("runs.json")
        #expect(runs.runs.count == 2 && runs.enabled)
        let moves: API.Page = try read("moves.json")
        #expect(moves.moves.contains { $0.name == "ground_pick" && $0.official })
        let log: API.Rows = try read("log.json")
        #expect(!log.rows.isEmpty)
        let links: API.Links = try read("firmware.json")
        #expect(links.sim && links.tags.count == 7)
        let ducks: API.Ducks = try read("ducks.json")
        #expect(ducks.ducks.first?.mode == .sim)
    }
    @Test func chatStream() throws {
        var parts: [Part] = []
        for line in String(decoding: try fixture("chat-stream.ndjson"), as: UTF8.self).split(separator: "\n") {
            Part.add(try JSONDecoder().decode(Part.self, from: Data(line.utf8)), to: &parts)
        }
        #expect(parts.count == 2)
        guard case .tool(let tool) = parts[0], case .text(let text) = parts[1] else { Issue.record("wrong parts"); return }
        #expect(tool.ok == true && tool.name == "perform" && text == "Finished look left, chirp")
    }
    @Test func itsReasoningStaysBesideTheWords() throws {
        var talk = Conversation(); talk.send("Fetch it")
        for line in [#"{"type":"reasoning","text":"The basket is behind the chair."}"#, #"{"type":"reasoning","text":"So I turn first."}"#,
                     #"{"type":"text","text":"On my "}"#, #"{"type":"text","text":"way"}"#] {
            talk.hear(try JSONDecoder().decode(Part.self, from: Data(line.utf8)))
        }
        #expect(talk.answer?.parts == [.reasoning("The basket is behind the chair."), .reasoning("So I turn first."), .text("On my way")])
        #expect(talk.answer?.text == "On my way")
        let saved = try JSONDecoder().decode([Part].self, from: JSONEncoder().encode(talk.answer?.parts))
        #expect(saved == talk.answer?.parts)
    }
    @Test func pairing() {
        #expect(PairingLink("quack://pair?url=https%3A%2F%2Fduck.example.com&code=abc")?.url.host == "duck.example.com")
        #expect(PairingLink("quack://pair?url=http%3A%2F%2F192.168.1.5%3A8098&code=abc") != nil)
        for bad in ["quack://pair?url=http%3A%2F%2Fduck.example.com&code=abc", "https://duck.example.com", "quack://pair?url=https%3A%2F%2Fa.b", "quack://pair?url=https%3A%2F%2Fme%3Apw%40a.b&code=x", ""] {
            #expect(PairingLink(bad) == nil, "\(bad)")
        }
    }
    @Test func wholeNumbersStayWhole() { #expect(JSON.object(["a": 1, "b": 0.5]).line.contains("\"a\":1") ) }
}
