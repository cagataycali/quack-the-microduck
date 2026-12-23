import Foundation
import Testing
@testable import QuackKit

@Suite struct ConversationTests {
    func user(_ id: Int, _ text: String, _ channel: String = "chat") -> Row { Row(id: id, ts: Double(id), kind: "user", actor: "operator", text: text, channel: channel) }
    func reply(_ id: Int, _ text: String, _ channel: String = "chat") -> Row { Row(id: id, ts: Double(id), kind: "reply", actor: "agent", text: text, channel: channel, parts: [.text(text)]) }
    func lines(_ c: Conversation, _ channel: Channel? = nil) -> [String] { c.entries(in: channel).map { $0.delivery == .answering ? "…" + c.answer!.text : $0.row.text } }

    @Test func aMessageKeepsItsPlaceAndItsView() {
        var c = Conversation()
        c.take(newer: [user(1, "hi"), reply(2, "Quack")], after: 0)
        c.send("battery")
        #expect(c.isAnswering && c.entries().map(\.delivery) == [.saved, .saved, .sending, .answering])
        let ids = c.entries().map(\.id)
        c.hear(.tool(.init(id: "a", name: "status")))
        c.hear(.tool(.init(id: "a", name: "status", ok: true, text: "86%")))
        c.hear(.text("It is ")); c.hear(.text("86%"))
        #expect(c.answer?.parts.count == 2 && c.answer?.text == "It is 86%")
        // The history can bring the saved answer before the stream has said that it is done.
        c.take(newer: [user(5, "battery"), reply(9, "It is 86%")], after: 2)
        #expect(lines(c) == ["hi", "Quack", "battery", "…It is 86%"])
        #expect(c.entries().map(\.id) == ids)
        c.finish()
        #expect(!c.isAnswering && !c.isUnsettled && lines(c) == ["hi", "Quack", "battery", "It is 86%"])
        #expect(c.entries().map(\.id) == ids, "the same views stay")
        #expect(c.cursor == 9)
    }
    @Test func theAnswerStaysUntilItsSavedLineArrives() {
        var c = Conversation()
        c.send("hello", newest: 40)
        c.hear(.text("Quack")); c.finish()
        #expect(c.isUnsettled && lines(c) == ["hello", "…Quack"])
        // An older line with the same words is not ours.
        c.take(newer: [user(12, "hello"), reply(13, "Quack")], after: 0)
        #expect(c.isUnsettled && lines(c) == ["hello", "Quack", "hello", "…Quack"])
        c.take(newer: [user(41, "hello"), reply(42, "Quack")], after: 13)
        #expect(!c.isUnsettled && lines(c) == ["hello", "Quack", "hello", "Quack"])
    }
    @Test func somebodySaysStopInBetween() {
        var c = Conversation()
        c.send("dance")
        c.hear(.tool(.init(id: "a", name: "perform")))
        c.take(newer: [user(1, "dance"), user(2, "stop"), reply(3, "Stopped")], after: 0)
        #expect(lines(c) == ["dance", "stop", "Stopped", "…"])
        c.hear(.text("I danced")); c.finish()
        c.take(newer: [reply(4, "I danced")], after: 3)
        #expect(!c.isUnsettled && lines(c) == ["dance", "stop", "Stopped", "I danced"])
    }
    @Test func aBrokenStreamThatAnsweredAnyway() {
        var c = Conversation()
        c.send("sing"); c.hear(.text("I "))
        c.fail("The answer broke off.")
        #expect(c.answer?.state == .failed("The answer broke off.") && c.answer?.received == true)
        c.take(newer: [user(1, "sing"), reply(2, "I sang")], after: 0)
        #expect(!c.isUnsettled && lines(c) == ["sing", "I sang"])
    }
    @Test func anAnswerThatBrokeOffCanBeAskedAgain() {
        var c = Conversation()
        c.send("dance", picture: true)
        c.hear(.tool(.init(id: "a", name: "perform")))
        c.fail("No connection")
        guard case .tool(let tool)? = c.answer?.parts.first else { Issue.record("no tool"); return }
        #expect(tool.ok == false, "nothing spins for ever")
        let cut = Row(id: 2, ts: 2, kind: "interrupted", actor: "agent", text: "Reply interrupted", parts: [.tool(.init(id: "a", name: "perform", ok: false, text: "No result received."))])
        c.take(newer: [user(1, "dance"), cut], after: 0)
        #expect(c.entries().map(\.delivery) == [.saved, .answering])
        let again = c.retry(c.answer!.id)
        #expect(again?.text == "dance" && again?.picture == true)
        #expect(lines(c) == ["dance", "Reply interrupted"])
    }
    @Test func aMessageThatNeverArrivedIsNotLost() {
        var c = Conversation()
        c.take(newer: [user(1, "hi")], after: 0)
        c.send("first"); c.fail("Unreachable")
        #expect(c.entries().map(\.delivery) == [.saved, .failed, .answering])
        let lost = c.entries()[1].id
        c.send("second"); c.hear(.text("Yes")); c.finish()
        c.take(newer: [user(2, "second"), reply(3, "Yes")], after: 1)
        #expect(Set(lines(c)) == ["hi", "first", "second", "Yes"] && c.entries().first { $0.id == lost }?.delivery == .failed)
        #expect(c.retry(lost)?.text == "first" && !lines(c).contains("first"))
    }
    @Test func stopping() {
        var c = Conversation()
        c.send("sing"); c.stop()
        #expect(c.entries().map(\.delivery) == [.sending], "an answer without words shows nothing")
        c.take(newer: [user(1, "sing")], after: 0)
        #expect(!c.isUnsettled)
        c.send("sing"); c.hear(.text("La ")); c.stop()
        c.take(newer: [user(2, "sing")], after: 1)
        #expect(lines(c) == ["sing", "sing", "…La "], "stays until the saved line is there")
        c.take(newer: [Row(id: 3, ts: 3, kind: "interrupted", actor: "agent", text: "Reply interrupted", parts: [.text("La ")])], after: 2)
        #expect(!c.isUnsettled && c.entries().count == 3)
        c.send("again"); c.stop(); c.take(newer: [], after: 3)
        #expect(c.entries().last?.delivery == .failed, "it was stopped before it left")
        c.hear(.text("late"))
        #expect(c.answer?.text == "", "a piece that comes too late changes nothing")
    }
    @Test func picturesAtTheTopBelongToTheQuestion() {
        var c = Conversation()
        c.send("what do you see?", picture: true)
        c.hear(.pictures([Picture(key: "k", label: "Duck camera")]))
        #expect(c.entries()[0].row.parts.count == 1 && c.answer!.parts.isEmpty)
        c.hear(.tool(.init(name: "camera", images: [Picture(key: "l", label: "Now")], ok: true)))
        c.hear(.text("A cat"))
        #expect(c.entries()[0].row.parts.count == 1 && c.answer!.parts.count == 2)
    }
    @Test func paging() {
        var c = Conversation()
        c.take(newer: (61...100).map { user($0, "\($0)") }, after: 0)
        #expect(c.more && c.cursor == 100)
        c.take(older: (21...60).map { user($0, "\($0)") })
        #expect(c.rows.map(\.id) == Array(21...100) && c.more)
        c.take(older: (1...20).map { user($0, "\($0)") })
        #expect(c.rows.count == 100 && !c.more)
        // The same page twice changes nothing.
        c.take(older: (1...20).map { user($0, "\($0)") }); c.take(newer: [user(100, "100"), user(101, "101")], after: 99)
        #expect(c.rows.map(\.id) == Array(1...101))
        // After a long time away a full page may hide a gap.
        c.take(newer: (300...339).map { user($0, "\($0)") }, after: 101)
        #expect(c.rows.first?.id == 300 && c.more)
        c.take(older: (180...299).map { user($0, "\($0)") })
        c.trim(over: 100, to: 50)
        #expect(c.rows.count == 50 && c.more && c.cursor == 339)
    }
    @Test func onlyOneChannel() {
        var c = Conversation()
        c.take(newer: [user(1, "hi"), user(2, "hey", "telegram"), reply(3, "Hello", "telegram"), reply(4, "Quack")], after: 0)
        c.send("more")
        #expect(lines(c, .telegram) == ["hey", "Hello"] && lines(c, .chat) == ["hi", "Quack", "more", "…"])
    }
    @Test func oneAnswerAtATime() {
        var c = Conversation()
        c.send("one"); c.send("two")
        #expect(lines(c) == ["one", "…"])
    }
    @Test func copying() {
        #expect(reply(1, "Quack").copyText == "Quack")
        #expect(Row(id: 1, ts: 0, kind: "interrupted", actor: "agent", text: "Reply interrupted", parts: [.tool(.init(name: "status", ok: true, text: "86%"))]).copyText == "86%")
    }
}

@Suite struct MarkdownTests {
    @Test func blocks() {
        let b = MarkdownBlock.read("# Title\nOne\ntwo **bold**\n\n1. a\n2. b\n   - c\n\n- [x] done\n\n> said\n\n| A | B |\n|:--|--:|\n| 1 |  |\n\n---\n```swift\nlet a = 1\n```")
        #expect(b.count == 8)
        guard case .heading(1, let title) = b[0], case .paragraph(let p) = b[1], case .list(let numbers) = b[2], case .list(let tasks) = b[3],
              case .quote(let quote) = b[4], case .table(let table) = b[5], case .rule = b[6], case .code("swift", "let a = 1") = b[7] else { Issue.record("\(b)"); return }
        #expect(String(title.characters) == "Title" && String(p.characters) == "One\ntwo bold")
        #expect(numbers.map(\.mark) == ["1.", "2."] && numbers[1].blocks.count == 2)
        #expect(tasks[0].done == true && tasks[0].blocks[0].plain == "done" && quote[0].plain == "said")
        #expect(table.sides == [.left, .right] && table.header.count == 2 && table.rows[0].map { String($0.characters) } == ["1", ""])
    }
    @Test func nothingLoadsAndOnlyWebLinksWork() {
        let b = MarkdownBlock.read("![a cat](https://x.com/cat.png) [call](tel:112) [app](quack://open/drive) [ok](https://a.com) https://b.com")
        guard case .paragraph(let p) = b[0] else { Issue.record("no text"); return }
        #expect(p.runs.allSatisfy { $0.imageURL == nil } && String(p.characters).hasPrefix("a cat"))
        #expect(p.runs.compactMap { $0.link?.absoluteString } == ["https://x.com/cat.png", "https://a.com", "https://b.com"])
    }
    @Test func growing() {
        func said(_ t: String) -> String { MarkdownBlock.read(t, growing: true).map(\.plain).joined(separator: "|") }
        #expect(said("It is **86") == "It is 86" && said("It is **86*") == "It is 86" && said("It is **") == "It is")
        #expect(said("Run `ls -") == "Run ls -" && said("See [the do") == "See the do" && said("See [docs](https://a.c") == "See docs")
        guard case .paragraph = MarkdownBlock.read("Things:\n-", growing: true)[0], case .code(_, "a **b")? = MarkdownBlock.read("```\na **b", growing: true).first else {
            Issue.record("a dash became a heading, or code lost its marks"); return
        }
        for n in 0...60 { _ = said(String("# A\n\n1. **b** `c` [d](https://e.f)\n\n```x\ny\n```\n| a |\n|--|\n| **b** |".prefix(n))) }
    }
    @Test func summaries() { #expect(MarkdownBlock.summary("\n**Battery** 86%\n\nmore") == "Battery 86%" && MarkdownBlock.summary("") == "") }
}

@Suite struct DictationTests {
    @Test func sentencesAreAdded() {
        var d = DictatedText(after: "Please")
        d.hear("look"); d.hear("look left"); d.hear("look left then"); #expect(d.text == "Please look left then")
        d.hear("Look left, then chirp.", final: true)
        d.hear(""); d.hear("And sit"); d.hear("", final: true)
        #expect(d.text == "Please Look left, then chirp. And sit")
    }
    @Test func aSilentRestartKeepsTheWords() {
        var d = DictatedText()
        d.hear("walk forward two"); d.hear("walk forward two steps"); d.hear("then"); d.hear("then sit down")
        #expect(d.text == "walk forward two steps then sit down")
        var c = DictatedText()
        c.hear("Luke left"); c.hear("Look left"); #expect(c.text == "Look left")
    }
}

@Suite struct ThinkerRulesTests {
    @Test func theBridgeCommandNamesTheDashboard() {
        #expect(API(Dashboard(url: URL(string: "https://duck.example.com")!, token: "")).audioBridge(for: "pip") == "python3 duck_audio.py wss://duck.example.com/ws/duck-audio/pip")
        #expect(API(Dashboard(url: URL(string: "http://127.0.0.1:8104")!, token: "")).audioBridge(for: "pip") == "python3 duck_audio.py ws://127.0.0.1:8104/ws/duck-audio/pip")
    }
    func agents(_ thinker: String = "", model: Bool = true, device: String = "", people: String = "", voice: Bool = false) throws -> AgentsInfo {
        try JSONDecoder().decode(AgentsInfo.self, from: Data("""
        {"locked":false,"model":\(model),"voice":{"provider":"openai","active":\(voice),"ready":true,"options":[],"devices":[\(device)]},
         "telegram":{"on":true,"state":"on","people":[\(people)]},"thinkers":{"duck":{"on":true,"state":"on","speak":true,\(thinker)"minutes":0}},"notes":[]}
        """.utf8))
    }
    func settings(_ change: (inout Settings) -> Void = { _ in }) throws -> Settings {
        var s: Settings = try read("config.json")
        s.agentCamera = true; s.agentGestures = true; s.agentMoves = true
        change(&s)
        return s
    }
    func duck(real: Bool = true, keep: Bool = false) -> Duck {
        var live = Live(); live.online = true; live.control.keep = keep
        return Duck(about: About(id: "duck", name: "Pip", mode: real ? .robot : .sim), live: live)
    }
    @Test func theModel() throws {
        let none = ThinkerRules(agents: try agents(model: false), duck: duck(), settings: try settings())
        #expect(none.think?.fix == .settings && none.live != nil)
        let other = ThinkerRules(agents: try agents("\"video\":false,"), duck: duck(), settings: try settings())
        #expect(other.think == nil && other.live?.contains("GPT-6.3 Astra") == true && !other.showsSenses)
        let ready = ThinkerRules(agents: try agents("\"video\":true,\"gestures\":true,"), duck: duck(keep: true), settings: try settings())
        #expect(ready.gestures == nil && ready.showsSenses && ready.canThinkNow)
    }
    @Test func moving() throws {
        let info = try agents("\"gestures\":true,")
        #expect(ThinkerRules(agents: info, duck: duck(), settings: try settings()).gestures?.fix == .controls)
        #expect(ThinkerRules(agents: info, duck: duck(real: false), settings: try settings()).gestures == nil)
        #expect(ThinkerRules(agents: info, duck: duck(keep: true), settings: try settings { $0.agentGestures = false }).gestures?.fix == .settings)
        #expect(ThinkerRules(agents: info, duck: duck(keep: true), settings: try settings { $0.agentMoves = false }).gestures?.fix == .settings)
    }
    @Test func theDucksOwnSenses() throws {
        let away = ThinkerRules(agents: try agents("\"video\":true,"), duck: duck(), settings: try settings())
        #expect(away.senses?.fix == .voice && away.speak?.fix == .voice)
        let near = ThinkerRules(agents: try agents("\"video\":true,", device: "{\"slug\":\"duck\",\"name\":\"Pip\",\"paired\":true,\"connected\":true}"), duck: duck(), settings: try settings())
        #expect(near.senses == nil && near.speak?.fix == nil && near.audio?.words == "Connected")
        #expect(ThinkerRules(agents: near.agents, duck: duck(), settings: try settings { $0.agentCamera = false }).senses?.fix == .settings)
    }
    @Test func whatNeedsAYes() throws {
        let on = ThinkerRules(agents: try agents("\"gestures\":true,"), duck: duck(), settings: nil)
        var next = on.thinker!.settings
        #expect(on.question(before: next) == nil, "nothing changed")
        next.minutes = 15; #expect(on.question(before: next) == nil, "slower is cheaper")
        next.on = false; #expect(on.question(before: next) == nil)
        let still = ThinkerRules(agents: try agents(), duck: duck(), settings: nil)
        next = still.thinker!.settings; next.gestures = true
        #expect(still.question(before: next)?.contains("walk by itself") == true)
        #expect(ThinkerRules(agents: still.agents, duck: duck(real: false), settings: nil).question(before: next) == nil)
        next = still.thinker!.settings; next.senses = true
        #expect(still.question(before: next)?.contains("21") == true)
    }
    @Test func words() throws {
        #expect(ThinkerSettings.turnsADay(0) == 21_600 && ThinkerSettings.turnsADay(15) == 96)
        let info = try agents("\"telegram\":true,\"thinking\":true,")
        #expect(info.thinkers["duck"]?.words == "Thinking" && info.telegram.words == "Nobody yet" && info.voice.words == "Ready")
        #expect(ThinkerRules(agents: info, duck: duck(), settings: nil).telegram?.fix == .telegram && !ThinkerRules(agents: info, duck: duck(), settings: nil).canThinkNow)
        let some = try agents("\"telegram\":true,", people: "{\"id\":1,\"name\":\"Ada\"}")
        #expect(some.telegram.words == "1 person" && ThinkerRules(agents: some, duck: duck(), settings: nil).telegram == nil)
    }
}
