import Foundation
import Testing
@testable import QuackKit

/// The suggestions that agents set: how they are read, how they stand still under a finger, and what the demo offers.
@MainActor @Suite(.serialized) struct ChipsTests {
    static let packet = #"{"type":"chips","all":[],"ducks":{"duck":[{"label":"Battery?","say":"Battery?"},{"label":"Go home","say":"Walk back to your charger"}]}}"#

    @Test func arePutWhereTheyBelong() throws {
        guard case .chips(let chips)? = Packet.parse(Data(Self.packet.utf8)) else { Issue.record("no chips"); return }
        #expect(chips.suggested(for: "duck") == [Chip("Battery?"), Chip("Go home", say: "Walk back to your charger")])
        #expect(chips.suggested(for: "sky").isEmpty && chips.suggested(for: nil).isEmpty)
        let both = Chips(all: [Chip("All sit")], ducks: ["duck": [Chip("Go home")], "sky": []])
        #expect(both.suggested(for: "duck") == [Chip("Go home")] && both.suggested(for: "sky") == [Chip("All sit")] && both.suggested(for: nil) == [Chip("All sit")])
    }
    @Test func oddOnesAreLeftOut() throws {
        let odd: JSON = ["type": "chips", "all": ["words", 4, .null, ["label": ""], ["label": 3], ["label": "A"], ["label": "A", "say": ""], ["label": "A", "say": "B"]], "ducks": ["duck": 7]]
        guard case .chips(let chips)? = Packet.parse(Data(odd.compact.utf8)) else { Issue.record("no chips"); return }
        #expect(chips.all == [Chip("A"), Chip("A", say: "B")] && chips.suggested(for: "duck") == chips.all)
        for json in [#"{"type":"chips"}"#, #"{"type":"chips","all":{},"ducks":[]}"#] {
            guard case .chips(let none)? = Packet.parse(Data(json.utf8)) else { Issue.record("no chips"); return }
            #expect(none == Chips())
        }
    }

    // MARK: Under a finger

    private let one = [Chip("One")], two = [Chip("Two")], three = [Chip("Three")]
    @Test func changeWhenNobodyTouchesThem() async throws {
        let row = SteadyChips(linger: .milliseconds(20), settle: .milliseconds(60))
        #expect(row.shown == nil)
        row.offer(one)
        #expect(row.shown == one && row.isReady)
        row.offer(two)
        #expect(row.shown == two && !row.isReady, "A tap on its way to the old one does not send the new one")
        try await Task.sleep(for: .milliseconds(80))
        #expect(row.isReady)
    }
    @Test func waitForTheFinger() async throws {
        let row = SteadyChips(linger: .milliseconds(40), settle: .zero)
        row.offer(one)
        row.hold(.finger, true)
        row.offer(two); row.offer(three)
        #expect(row.shown == one)
        // The finger starts to scroll and lifts while the row still moves.
        row.hold(.scroll, true); row.hold(.finger, false)
        try await Task.sleep(for: .milliseconds(80))
        #expect(row.shown == one)
        row.hold(.scroll, false)
        #expect(row.shown == one, "The tap still finds its suggestion")
        try await Task.sleep(for: .milliseconds(120))
        #expect(row.shown == three)
        // It comes back before the row has changed.
        row.hold(.finger, true); row.offer(one); row.hold(.finger, false); row.hold(.finger, true)
        try await Task.sleep(for: .milliseconds(80))
        #expect(row.shown == three)
        // What was new is taken back.
        row.offer(three); row.hold(.finger, false)
        try await Task.sleep(for: .milliseconds(120))
        #expect(row.shown == three && row.isReady)
    }
    /// Whoever holds one down wants its menu. Should none open, the words are still not sent.
    @Test func aLongPressSendsNothing() async throws {
        let row = SteadyChips(linger: .milliseconds(40), settle: .zero, press: .milliseconds(60))
        row.offer(one)
        row.hold(.finger, true)
        #expect(row.isReady)
        row.hold(.finger, false)
        #expect(row.isReady, "A tap")
        row.hold(.finger, true)
        try await Task.sleep(for: .milliseconds(90))
        #expect(!row.isReady)
        row.hold(.finger, false); row.hold(.finger, false)
        #expect(!row.isReady, "The button may hear of the lifted finger later")
        try await Task.sleep(for: .milliseconds(120))
        #expect(row.isReady, "VoiceOver and a keyboard touch nothing")
    }

    // MARK: The demo flock

    /// A flock with the link open, showing `duck` or all of them.
    private func demo(_ duck: String?, scenes: [String] = [], _ body: (Flock) async throws -> Void) async throws {
        let flock = Flock(API(.demo, transport: DemoTransport(scenes: scenes)), open: duck)
        flock.start(); defer { flock.stop() }
        for _ in 0..<100 where flock.connection != .open { try await Task.sleep(for: .milliseconds(50)) }
        await flock.nextState()
        try await body(flock)
    }
    /// The first state may have been on its way already.
    private func news(_ flock: Flock) async { await flock.nextState(); await flock.nextState() }
    private func say(_ text: String, _ flock: Flock) async throws -> [Part.Tool] {
        var parts: [Part] = []
        for try await part in flock.api.ask(text, peer: flock.peer) { Part.add(part, to: &parts) }
        await news(flock)
        return parts.compactMap { if case .tool(let tool) = $0 { tool } else { nil } }
    }
    @Test func changeWithTheTalk() async throws {
        try await demo("puddle") { flock in
            #expect(flock.chips == Chips(), "The usual ones stand there until the agent has said something")
            let tool = try #require(try await say("Where are you?", flock).last)
            #expect(tool.name == "set_chips" && tool.ok == true)
            let places = flock.chips.suggested(for: "puddle")
            #expect(places.contains { $0.label != $0.say && $0.say.hasPrefix("Go to the ") } && flock.chips.all.isEmpty, "\(places)")
            _ = try await say("Find moves hop", flock)
            let moves = flock.chips.suggested(for: "puddle")
            #expect(moves != places && moves.first?.label.hasPrefix("Learn ") == true, "\(moves)")
            // Taken ones are used up, and a person can clear the rest.
            try await flock.api.clearChips("puddle"); await news(flock)
            #expect(flock.chips == Chips())
            await #expect(throws: QuackError.self) { try await flock.api.clearChips("nobody") }
        }
    }
    @Test func theFlockHasItsOwn() async throws {
        try await demo(nil) { flock in
            _ = try await say("Hello", flock)
            #expect(!flock.chips.all.isEmpty && flock.chips.ducks.isEmpty)
            _ = try await say("Puddle, where are you?", flock)
            #expect(flock.chips.all.contains { $0.say.hasPrefix("Puddle, go to the ") }, "\(flock.chips.all)")
        }
    }
    /// Biscuit is real and its motion is off, so nothing is offered that it would refuse.
    @Test func offersWhatADuckCanDo() async throws {
        try await demo("biscuit") { flock in
            for text in ["Hello", "Where are you?", "Battery?"] {
                _ = try await say(text, flock)
                let all = flock.chips.suggested(for: "biscuit")
                #expect(!all.isEmpty && !all.contains { $0.say.hasPrefix("Go to") }, "\(text): \(all)")
            }
        }
        try await demo("biscuit", scenes: ["fallen"]) { flock in
            _ = try await say("Battery?", flock)
            #expect(flock.chips.suggested(for: "biscuit").first == Chip("Get up"))
        }
    }
    /// Whatever it suggests, it understands.
    @Test func understandsWhatItSuggests() async throws {
        let world = DemoWorld(seed: 7, scenes: [], rushed: true)
        try await world.checkChips()
    }
}

private extension DemoWorld {
    func checkChips() throws {
        open()
        let topics = content.json["chips"].object ?? [:]
        #expect(topics.count == 10)
        for words in topics.values.flatMap({ $0.array ?? [] }).compactMap(\.string) + ducks[0].places.map({ "Go to the \($0.name)" }) { #expect(mind(words).wish != .lost, "\(words)") }
        chips = ["": (now, [Chip("Battery?"), Chip("Home", say: "Go to the start")]), "plum": (now - Self.chipSeconds, [Chip("Old")]), "gone": (now, [Chip("Who?")])]
        #expect(Chips(chipsJSON()) == Chips(all: [Chip("Battery?"), Chip("Home", say: "Go to the start")]))
        take(chip: "Go to the start")
        #expect(Chips(chipsJSON()).all == [Chip("Battery?")])
    }
}
