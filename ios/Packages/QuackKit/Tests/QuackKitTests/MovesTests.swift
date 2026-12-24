import Foundation
import Testing
@testable import QuackKit

func movesPolicy(_ id: String = "ada/one#policy.onnx", sha: String = "v1", seconds: Double? = 2, seated: Bool = false, problem: String = "") -> Policy {
    let j: JSON = ["id": .string(id), "sha": .string(sha), "name": "one", "label": "One", "author": "ada", "seconds": seconds.map(JSON.number) ?? .null,
                   "seated": .bool(seated), "command": [0.5, 0, 0], "problem": .string(problem)]
    return try! j.decode()
}
func movesDuck(_ id: String = "a", real: Bool = false, moves: [Move] = [], _ change: (inout Live) -> Void = { _ in }) -> Duck {
    var live = Live()
    live.online = true; live.control.armed = true; live.control.blocked = nil; live.seat = false
    change(&live)
    return Duck(about: About(id: id, name: id.uppercased(), mode: real ? .robot : .sim, allowMotion: true, moves: moves), live: live)
}
let movesOne = Move(name: "one", label: "One", source: "ada/one#policy.onnx@v1")

@Suite struct MovesCheckTests {
    @Test func whoCanLearn() {
        #expect(MoveLesson(movesDuck()) == .ready)
        #expect(MoveLesson(movesDuck { $0.online = false }) == .offline("Offline"))
        #expect(MoveLesson(movesDuck { $0.online = false; $0.error = "No answer" }).reason == "No answer")
        #expect(MoveLesson(movesDuck(real: true) { $0.control.blocked = "Not started"; $0.readiness = Readiness(enabled: false) }) == .asleep("Not started"))
        #expect(MoveLesson(movesDuck(real: true) { $0.control.blocked = "It has fallen over"; $0.safety = Safety(fallen: true) }) == .down("It has fallen over"))
        #expect(MoveLesson(movesDuck(real: true) { $0.control.blocked = "Hot" }) == .blocked("Hot"))
        #expect(MoveLesson(movesDuck(real: true) { $0.games = [.ball] }) == .playing)
        #expect(MoveLesson(movesDuck { $0.control.effect = "one" }) == .busy("One"))
        #expect(MoveLesson(movesDuck(real: true) { $0.control.armed = false; $0.control.busy = true }) == .ready, "learning needs no controls")
    }
    @Test func whoCanRun() {
        #expect(MoveCheck(movesDuck(), move: nil, seated: false) == .unknown)
        #expect(MoveCheck(movesDuck(), move: movesOne, seated: false) == .go)
        #expect(MoveCheck(movesDuck(), move: movesOne, seated: nil) == .go)
        #expect(MoveCheck(movesDuck { $0.seat = true }, move: movesOne, seated: false) == .stand)
        #expect(MoveCheck(movesDuck { $0.seat = true }, move: movesOne, seated: nil) == .go, "the dashboard decides")
        #expect(MoveCheck(movesDuck(), move: movesOne, seated: true) == .sit)
        #expect(!MoveCheck(movesDuck { $0.seat = nil }, move: movesOne, seated: true).canRun)
        #expect(MoveCheck(movesDuck { $0.control.armed = false }, move: movesOne, seated: false) == .enable)
        #expect(MoveCheck(movesDuck { $0.games = [.solo] }, move: movesOne, seated: false) == .blocked("Playing a game"))
        #expect(MoveCheck(movesDuck { $0.games = [.ball] }, move: movesOne, seated: false) == .go)
        var fell = movesOne; fell.trusted = false
        #expect(MoveCheck(movesDuck(), move: fell, seated: false) == .go, "a simulated duck may fall")
        #expect(MoveCheck(movesDuck(real: true), move: fell, seated: false) == .ask)
        #expect(MoveCheck(movesDuck(real: true), move: movesOne, seated: false) == .go)
    }
    @Test func knownMovesOfSeveralDucks() {
        var fell = movesOne; fell.trusted = false
        let two = Move(name: "two", label: "Two")
        let all = KnownMove.all(of: [movesDuck("a", moves: [two, movesOne]), movesDuck("b", moves: [fell])].map(\.about))
        #expect(all.map(\.id) == ["two", "one"])
        #expect(all[1].versions.count == 2 && !all[1].trusted && all[0].trusted)
        #expect(movesOne.origin?.id == "ada/one#policy.onnx" && movesOne.origin?.sha == "v1" && two.origin == nil)
        #expect(GalleryMove(movesOne)?.repo == "ada/one" && GalleryMove(two) == nil)
    }
    @Test func facts() {
        #expect(Move(name: "x", label: "X", seconds: 2.84, travel: 0.35, height: 0.031).facts == ["2.8\u{A0}s", "moves 35\u{A0}cm", "3\u{A0}cm off the floor"].joined(separator: MoveFacts.dot))
        #expect(Move(name: "x", label: "X", seconds: 0.5, travel: 0.049, height: 0.004).facts == "0.5\u{A0}s")
        #expect(MoveFacts.effect(travel: 1.24, height: 0) == ["moves 1.2\u{A0}m"])
    }
}

@Suite struct RehearsalTests {
    static func answer(ok: Bool, frames: Int = 101) -> String {
        let frame = "[0.1,0.2,0.03,1,0,0,0" + String(repeating: ",0.5", count: 15) + "]"
        return """
        {"name":"one","seconds":2,"ok":\(ok),"travel":0.35,"height":0.03,"text":"\(ok ? "It stayed up." : "It fell over.")","hz":50,
         "frames":[\(Array(repeating: frame, count: frames).joined(separator: ",")),[1,2]]}
        """
    }
    @Test func replay() throws {
        let p = try JSONDecoder().decode(Practice.self, from: Data(Self.answer(ok: true).utf8))
        #expect(p.frames.count == 101 && p.length == 2, "a broken frame is left out")
        for time in [-1, 0, 1.234, 99] {
            let duck = try #require(p.duck(at: time))
            #expect(duck.live.joints?.count == 15 && duck.live.simPose == [0.1, 0.2, 0] && duck.live.simBody == [0.03, 1, 0, 0, 0])
        }
        let bare = try JSONDecoder().decode(Practice.self, from: Data(#"{"ok":false}"#.utf8))
        #expect(bare.length == 0 && bare.duck(at: 0) == nil)
    }
}

@MainActor @Suite struct TrainerTests {
    func flock(_ ducks: [Duck], _ reply: @escaping MovesBoard.Reply) async throws -> (Flock, MovesBoard) {
        let (api, transport) = movesBoard(reply)
        transport.ducks = ducks
        let flock = Flock(api)
        flock.start()
        for _ in 0..<400 where flock.about.count != ducks.count || flock.connection != .open { try await Task.sleep(for: .milliseconds(5)) }
        return (flock, transport)
    }
    func settle(_ trainer: MoveTrainer) async throws {
        for _ in 0..<400 where trainer.busy { try await Task.sleep(for: .milliseconds(5)) }
        #expect(!trainer.busy)
    }
    static let taught = #"{"results":[{"id":"a","name":"A","ok":true,"text":"A learned one."},{"id":"b","name":"B","ok":false,"text":"Wait for the duck to be idle"}],"names":{"a":"one"},"message":"x"}"#

    @Test func rehearsesFirstThenTeaches() async throws {
        let (flock, transport) = try await flock([movesDuck("a", real: true), movesDuck("b")]) { r in
            (200, r.url!.path.hasSuffix("rehearse") ? RehearsalTests.answer(ok: true) : Self.taught)
        }
        let trainer = MoveTrainer(movesPolicy(), flock: flock)
        var told: [Outcome] = []
        trainer.onDone = { told = trainer.results }
        trainer.teach(["a", "b"])
        #expect(trainer.busy)
        trainer.teach(["a"])
        try await settle(trainer)
        #expect(transport.asked.map { $0.url!.path } == ["/api/moves/rehearse", "/api/moves"])
        #expect(transport.asked[0].url!.query == "frames=true")
        #expect(trainer.results.map(\.ok) == [true, false] && told == trainer.results && trainer.practice?.ok == true)
        let body = try JSONDecoder().decode(JSON.self, from: transport.asked[1].httpBody!)
        #expect(body["ducks"] == ["a", "b"] && body["anyway"] == false && body["sha"] == "v1")
    }
    @Test func aFallNeedsAYesForARealDuck() async throws {
        let (flock, transport) = try await flock([movesDuck("a", real: true), movesDuck("b")]) { r in
            (200, r.url!.path.hasSuffix("rehearse") ? RehearsalTests.answer(ok: false) : Self.taught)
        }
        let trainer = MoveTrainer(movesPolicy(), flock: flock)
        trainer.teach(["a"])
        try await settle(trainer)
        #expect(trainer.phase == .asking(["a"]) && transport.asked.count == 1)
        trainer.cancel()
        #expect(trainer.phase == .idle)
        trainer.teachAnyway([])
        #expect(trainer.phase == .idle)
        trainer.teach(["a"])
        try await settle(trainer)
        trainer.teachAnyway(["a"])
        #expect(trainer.isTeaching)
        try await settle(trainer)
        #expect(transport.asked.count == 2)
        #expect(try JSONDecoder().decode(JSON.self, from: transport.asked[1].httpBody!)["anyway"] == true)
        // A simulated duck may fall as often as it likes.
        trainer.teach(["b"])
        try await settle(trainer)
        #expect(transport.asked.count == 3 && trainer.phase == .idle)
    }
    @Test func stoppingTheWaitEndsItQuietly() async throws {
        let (flock, transport) = try await flock([movesDuck("a")]) { _ in throw QuackError.unreachable }
        let trainer = MoveTrainer(movesPolicy(), flock: flock)
        var ended = 0
        trainer.onDone = { ended += 1 }
        trainer.teach(["a"])
        trainer.cancel()
        #expect(trainer.phase == .idle && ended == 1, "whoever kept the phone awake for it must hear of it")
        for _ in 0..<100 where transport.asked.isEmpty { try await Task.sleep(for: .milliseconds(5)) }
        #expect(trainer.trouble == nil && ended == 1)
        trainer.cancel()
        #expect(ended == 1)
    }
    @Test func saysWhyItFailed() async throws {
        let (flock, _) = try await flock([movesDuck("a")]) { _ in (409, #"{"detail":"Cannot reach Hugging Face from this server"}"#) }
        let trainer = MoveTrainer(movesPolicy(), flock: flock)
        trainer.rehearse()
        try await settle(trainer)
        #expect(trainer.trouble == "Cannot reach Hugging Face from this server" && trainer.practice == nil)
    }
    @Test func aLostAnswerIsLookedUpOnTheDucks() async throws {
        let (flock, transport) = try await flock([movesDuck("a"), movesDuck("b")]) { r in
            if r.url!.path.hasSuffix("rehearse") { return (200, RehearsalTests.answer(ok: true)) }
            throw QuackError.unreachable
        }
        let trainer = MoveTrainer(movesPolicy(), flock: flock)
        trainer.patience = 2
        trainer.teach(["a", "b"])
        for _ in 0..<200 { if case .checking = trainer.phase { break }; try await Task.sleep(for: .milliseconds(5)) }
        transport.ducks = ([movesDuck("a", moves: [movesOne]), movesDuck("b")])
        for _ in 0..<800 where trainer.busy { try await Task.sleep(for: .milliseconds(5)) }
        #expect(trainer.results.map(\.ok) == [true, false])
    }
    @Test func optionsMakeAnotherRehearsal() async throws {
        let (flock, transport) = try await flock([movesDuck("a")]) { _ in (200, RehearsalTests.answer(ok: true)) }
        let trainer = MoveTrainer(movesPolicy(seconds: nil), flock: flock)
        #expect(trainer.lesson().seconds == nil, "the dashboard chooses")
        trainer.rehearse()
        try await settle(trainer)
        trainer.options.seconds = 6
        #expect(trainer.practice == nil)
        trainer.rehearse()
        try await settle(trainer)
        let body = try JSONDecoder().decode(JSON.self, from: transport.asked[1].httpBody!)
        #expect(body["seconds"] == 6 && body["command"] == [0.5, 0, 0])
    }
    @Test func aGoodRehearsalNeedsNoAnyway() async throws {
        let (flock, transport) = try await flock([movesDuck("a", real: true)]) { _ in (200, RehearsalTests.answer(ok: true)) }
        let trainer = MoveTrainer(movesPolicy(), flock: flock)
        trainer.teachAnyway(["a"])
        #expect(!trainer.busy && transport.asked.isEmpty, "nobody was warned yet")
        #expect(flock.chosen.map(\.id) == flock.targets.map(\.id))
    }
    @Test func versions() async throws {
        let (flock, _) = try await flock([]) { _ in (200, "{}") }
        let trainer = MoveTrainer(movesPolicy(sha: "v2"), flock: flock)
        #expect(trainer.known(by: movesDuck(moves: [movesOne]).about) == nil && trainer.outdated(on: movesDuck(moves: [movesOne]).about) && !trainer.outdated(on: movesDuck().about))
        #expect(MoveTrainer(movesPolicy(), flock: flock).known(by: movesDuck(moves: [movesOne]).about) == movesOne)
    }
}

@MainActor @Suite struct MovesLibraryTests {
    func open(in place: URL = movesFolder(), _ reply: @escaping MovesBoard.Reply) -> (MovesLibrary, MovesBoard) {
        let (api, transport) = movesBoard(reply)
        let store = UserDefaults(suiteName: "quack-tests-" + UUID().uuidString)!
        return (MovesLibrary(Flock(api), shelf: GalleryShelf(api.dashboard, folder: place), store: store), transport)
    }
    @Sendable static func answers(_ r: URLRequest) async throws -> (Int, String) {
        switch r.url!.path {
        case "/api/moves/gallery": (200, movesGalleryAnswer)
        case "/api/moves/previews": (200, movesClipsAnswer)
        default: (200, """
            {"more":\(!r.url!.query!.contains("skip=2")),"moves":[
             {"id":"ada/microduck-first-one#policy.onnx","sha":"1","label":"First one","seated":false},
             {"id":"zoe/only-found-by-search#policy.onnx","sha":"2","label":"Search","seated":true,"problem":""}]}
            """)
        }
    }
    @Test func opensFromTheShelfForADay() async {
        let place = movesFolder()
        let (first, asked) = open(in: place, Self.answers)
        await first.open()
        #expect(first.shown.count == 3 && first.events == ["some-event"] && asked.asked.count == 2)
        let (second, quiet) = open(in: place) { _ in throw QuackError.unreachable }
        await second.open()
        #expect(second.shown.count == 3 && quiet.asked.isEmpty, "younger than a day")
        await second.refresh()
        #expect(second.shown.count == 3 && second.trouble != nil, "an old gallery is better than none")
    }
    @Test func searchesTheHubAfterAPause() async throws {
        let (library, transport) = open(Self.answers)
        await library.open()
        library.filter.text = "fir"
        library.filter.text = "first"
        #expect(library.shown.map(\.owner) == ["ada"] && library.hub.loading)
        for _ in 0..<300 where library.hub.loading { try await Task.sleep(for: .milliseconds(10)) }
        #expect(library.found.map(\.owner) == ["zoe"], "without what the gallery shows")
        #expect(library.found[0].clip != nil && library.found[0].seated == true)
        #expect(transport.asked.filter { $0.url!.path == "/api/moves" }.count == 1)
        library.filter.text = ""
        #expect(library.found.isEmpty && library.shown.count == 3)
    }
    @Test func looksForSittingMovesPageByPage() async {
        let (library, transport) = open(Self.answers)
        await library.open()
        library.filter.seated = true
        #expect(library.shown.isEmpty)
        await library.lookFurther()
        #expect(library.sitting.map(\.owner) == ["zoe"] && library.further.rows.count == 2 && library.further.more)
        await library.lookFurther()
        #expect(library.further.rows.count == 2 && !library.further.more, "the same rows are not counted twice")
        #expect(transport.asked.last!.url!.query!.contains("skip=2"))
    }
    @Test func remembersBookmarks() async {
        let (library, _) = open(Self.answers)
        await library.open()
        library.toggleSaved("bo/Microduck_second")
        library.filter.saved = true
        #expect(library.shown.map(\.owner) == ["bo"])
        library.toggleSaved("bo/Microduck_second")
        #expect(library.shown.isEmpty)
    }
}

/// Against a local dashboard with a simulated duck; it reads the public Hub. Set QUACK_TEST_URL.
@MainActor @Suite(.serialized, .enabled(if: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] != nil))
struct MovesLiveTests {
    let api = API(Dashboard(url: URL(string: ProcessInfo.processInfo.environment["QUACK_TEST_URL"] ?? "http://127.0.0.1:1")!, token: ""))

    @Test func theWholeGallery() async throws {
        let start = ContinuousClock.now
        let g = try await api.library()
        let took = ContinuousClock.now - start
        #expect(g.moves.count > 100 && g.clips.count > g.moves.count && took < .seconds(20))
        #expect(g.moves.filter { $0.clip != nil }.count > g.moves.count / 2)
    }
    @Test func learnRunForget() async throws {
        let flock = Flock(api)
        flock.start(); defer { flock.stop() }
        for _ in 0..<100 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
        let id = try #require(flock.about.first?.id), before = flock.duck(id)!.moves
        let result: Result<Void, Error>
        do { result = .success(try await learnAndRun(id, on: flock)) } catch { result = .failure(error) }
        // Whatever happened, the duck is left as it was.
        await flock.halt([id])
        await flock.nextState()
        for new in flock.duck(id)!.moves where !before.contains(new) { #expect(try await api.forget(move: new.name, duck: id).contains("forgot")) }
        try result.get()
    }
    /// What the screens say about refusals comes from the server, so its words and codes must keep arriving.
    @Test func refusals() async throws {
        await #expect(throws: QuackError.self) { try await api.searchMoves("nobody-at-all-1/no-such-thing") }
        #expect(try await api.searchMoves("qqzzxxqqzzxx").moves.isEmpty)
        await #expect(throws: QuackError.self) { try await api.forget(move: "no-such-move", duck: "duck") }
        let official = try await api.searchMoves(Hub.official).moves
        #expect(official.allSatisfy(\.official) && official.contains { !$0.problem.isEmpty } && official.contains { $0.endless })
        // One duck's trouble is an outcome, not an error of the whole request.
        let impossible = try #require(official.first { !$0.problem.isEmpty })
        let answer = try await api.teach(.init(impossible, ducks: ["duck"]))
        #expect(answer.names.isEmpty && answer.results.first?.ok == false && answer.results.first?.text.isEmpty == false)
        await #expect(throws: QuackError.self) { try await api.practise(.init(impossible)) }
    }
    @Test func endlessMovesTakeTheirLengthFromThePerson() async throws {
        let flock = Flock(api)
        let policy = try #require(try await api.searchMoves(Hub.official).moves.first { $0.endless })
        let trainer = MoveTrainer(policy, flock: flock)
        trainer.options.seconds = 1.5
        trainer.options.command = [0.2, 0, 0]
        trainer.rehearse()
        for _ in 0..<900 where trainer.busy { try await Task.sleep(for: .milliseconds(100)) }
        let practice = try #require(trainer.practice, "\(trainer.trouble ?? "")")
        #expect(practice.seconds == 1.5 && practice.length > 1.5)
    }
    @Test func aSittingDuckStandsUpFirst() async throws {
        let flock = Flock(api)
        flock.start(); defer { flock.stop() }
        for _ in 0..<100 where flock.connection != .open || flock.about.isEmpty { try await Task.sleep(for: .milliseconds(50)) }
        let id = try #require(flock.about.first?.id)
        for _ in 0..<300 where flock.duck(id)!.moves.isEmpty { try await Task.sleep(for: .milliseconds(100)) }
        let move = try #require(flock.duck(id)!.moves.first)
        try await Remote.takeControls(of: id, on: flock)
        func seat(_ name: String, _ down: Bool) async throws {
            _ = try await flock.send("seat", ["name": .string(name)], ids: [id])
            for _ in 0..<100 where flock.duck(id)!.live.seat != down || !flock.duck(id)!.ready { try await Task.sleep(for: .milliseconds(50)) }
        }
        try await seat("sit", true)
        #expect(MoveCheck(flock.duck(id)!, move: move, seated: false) == .stand)
        await #expect(throws: QuackError.self) { try await flock.send("move", ["name": .string(move.name)], ids: [id]) }
        try await seat("stand", false)
        #expect(MoveCheck(flock.duck(id)!, move: move, seated: false) == .go)
        await flock.halt([id], release: true)
        for _ in 0..<100 where !flock.duck(id)!.live.control.paused { try await Task.sleep(for: .milliseconds(50)) }
        #expect(MoveCheck(flock.duck(id)!, move: move, seated: false) == .enable)
        try await flock.enable(ids: [id])
        #expect(flock.duck(id)!.ready)
    }
    func learnAndRun(_ id: String, on flock: Flock) async throws {
        let library = MovesLibrary(flock, shelf: GalleryShelf(api.dashboard, folder: movesFolder()), store: UserDefaults(suiteName: "quack-tests-live")!)
        // Any short move by somebody else that the duck does not know yet.
        let policy = try #require(try await api.searchMoves().moves.first { p in
            !p.official && p.problem.isEmpty && !p.seated && (p.seconds ?? 99) < 4 && !flock.duck(id)!.moves.contains { $0.source == p.source }
        })
        #expect(try await library.policies(policy.repo).contains { $0.source == policy.source })
        let trainer = library.trainer(for: policy)
        trainer.teach([id])
        for _ in 0..<900 where trainer.busy { try await Task.sleep(for: .milliseconds(100)) }
        #expect(trainer.trouble == nil && trainer.results.first?.ok == true, "\(trainer.trouble ?? trainer.results.first?.text ?? "")")
        #expect((trainer.practice?.frames.count ?? 0) > 50)
        for _ in 0..<100 where trainer.known(by: flock.duck(id)!.about) == nil { try await Task.sleep(for: .milliseconds(50)) }
        let move = try #require(trainer.known(by: flock.duck(id)!.about))
        try await Remote.takeControls(of: id, on: flock)
        #expect(MoveCheck(flock.duck(id)!, move: move, seated: policy.seated) == .go)
        _ = try await flock.send("move", ["name": .string(move.name)], ids: [id])
        await flock.nextState()
        #expect(flock.duck(id)!.live.control.effect == move.name)
    }
}
