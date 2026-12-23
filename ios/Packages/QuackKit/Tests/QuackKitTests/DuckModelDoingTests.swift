import Foundation
import Testing
@testable import QuackKit

@Suite struct DuckModelDoingTests {
    func duck(_ json: String, name: String = "Pip") throws -> Duck {
        Duck(about: About(id: "pip", name: name), live: try JSONDecoder().decode(Live.self, from: Data(json.utf8)))
    }
    @Test func comboGameAndWalk() throws {
        let d = try duck(#"{"online": true, "control": {"combo": {"steps": ["look left", "curious", "chirp"], "at": 1}}, "games": ["solo"], "move": {"applied": [0.2, 0, 0], "requested": [0.2, 0, 0], "limited_by": []}, "sees": [{"label": "person", "box": [0,0,1,1], "score": 1}, {"label": "cup", "box": [0,0,1,1], "score": 1}, {"label": "person", "box": [0,0,1,1], "score": 1}]}"#)
        let all = d.doings()
        #expect(all.map(\.kind) == [.combo, .game, .walk, .sees])
        #expect(all[0].title == "Curious" && all[0].detail == "2 of 3" && abs(all[0].progress! - 2 / 3.0) < 1e-9)
        #expect(all[2].detail == "0.20 m/s" && all[3].title == "Sees cup, person")
    }
    @Test func agentsByName() throws {
        let d = try duck(#"{"online": true}"#)
        #expect(d.doings(calls: "Sky, Pip", working: "Sky · Thinker · Chat").map(\.kind) == [.call, .work])
        #expect(d.doings(working: "Sky · Thinker").isEmpty)
        #expect(d.doings(working: "Sky · Thinker · Pip · Thinker").first?.title == "Thinking")
        // A name that is only part of another one is somebody else.
        #expect(d.doings(calls: "Pippa").isEmpty)
    }
    @Test func offlineSaysNothingOfItself() throws {
        #expect(try duck(#"{"online": false, "games": ["solo"], "recording": 4}"#).doings().isEmpty)
        #expect(try duck(#"{"online": true}"#).doings().isEmpty)
    }
}
