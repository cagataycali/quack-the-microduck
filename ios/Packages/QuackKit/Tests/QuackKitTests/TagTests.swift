import CoreGraphics
import Foundation
import Testing
@testable import QuackKit

private let basket = AprilTag(id: 198, name: "Sock basket"), waypoint = AprilTag(id: 110, name: "Waypoint 1"), plain = AprilTag(id: 1), dozen = AprilTag(id: 12)

/// The same cases as in the Android app.
@Suite struct TagMentionTests {
    @Test func aTagIsWrittenAtTheEndAndTakenOutAgain() {
        #expect(TagMention.toggle("", basket) == "Sock basket (tag 198) ")
        #expect(TagMention.toggle("Sock basket (tag 198) ", basket) == "")
        #expect(TagMention.toggle("", plain) == "tag 1 ")
        #expect(TagMention.toggle("tag 1 ", plain) == "")
    }
    @Test func whatWasTypedStays() {
        for typed in ["go to", "go to "] {
            let draft = TagMention.toggle(typed, basket)
            #expect(draft == "go to Sock basket (tag 198) ")
            #expect(TagMention.toggle(draft, basket) == "go to ")
        }
        #expect(TagMention.toggle("go to Sock basket (tag 198) and jump", basket) == "go to and jump")
        #expect(TagMention.toggle("first\n", plain) == "first\ntag 1 ")
    }
    @Test func twoTagsHaveACommaBetweenThem() {
        let both = TagMention.toggle(TagMention.toggle("", basket), waypoint)
        #expect(both == "Sock basket (tag 198), Waypoint 1 (tag 110) ")
        #expect(TagMention.toggle(both, basket) == "Waypoint 1 (tag 110) ")
        #expect(TagMention.toggle(both, waypoint) == "Sock basket (tag 198) ")
        let three = TagMention.toggle("go to " + both, plain)
        #expect(three == "go to Sock basket (tag 198), Waypoint 1 (tag 110), tag 1 ")
        #expect(TagMention.toggle(three, waypoint) == "go to Sock basket (tag 198), tag 1 ")
        #expect(TagMention.toggle(three, plain) == "go to " + both)
        #expect(TagMention.toggle(both + "and jump", waypoint) == "Sock basket (tag 198) and jump")
        // Words between them are no list.
        #expect(TagMention.toggle("Sock basket (tag 198) and", waypoint) == "Sock basket (tag 198) and Waypoint 1 (tag 110) ")
        #expect(TagMention.toggle("hello, Waypoint 1 (tag 110) ", waypoint) == "hello, ")
    }
    @Test func aMentionTypedByHandCountsToo() {
        #expect(TagMention.has("look at Sock basket (tag 198)", basket) && TagMention.has("tag 1, please", plain))
        #expect(TagMention.toggle("look at Sock basket (tag 198)", basket) == "look at ")
        #expect(TagMention.toggle("look at tag 1", dozen) == "look at tag 1, tag 12 ")
        // Both places go, or it would stay picked.
        #expect(!TagMention.has(TagMention.toggle("tag 1 and tag 1", plain), plain))
    }
    @Test func oneIsNotTwelve() {
        for other in ["tag 12", "Foo (tag 1)", "Foo (tag 12) ", "stag 1", "tag 1st"] { #expect(!TagMention.has(other, plain), "\(other)") }
        #expect(TagMention.has("tag 12, tag 1.", plain))
        #expect(TagMention.toggle("tag 12 ", plain) == "tag 12, tag 1 ")
        #expect(TagMention.toggle("tag 12, tag 1 ", plain) == "tag 12 ")
        #expect(TagMention.toggle("tag 12, tag 1 ", dozen) == "tag 1 ")
    }
    @Test func theBarListsThemInTheirOrderAndTakesThemAllAway() {
        let draft = "go to Waypoint 1 (tag 110), Sock basket (tag 198) now"
        #expect(TagMention.picked(draft, among: [basket, plain, waypoint]) == [waypoint, basket])
        #expect(TagMention.clear(draft, of: [basket, plain, waypoint]) == "go to now")
        #expect(TagMention.picked("", among: [basket]).isEmpty)
    }
}

@Suite struct TagReadingTests {
    func reading(_ tags: [AprilTag], size: CGSize = CGSize(width: 640, height: 480), issue: String? = "incomplete", lane: TagReading.Lane? = nil) -> TagReading { TagReading(size: size, tags: tags, issue: issue, lane: lane) }
    func tag(_ id: Int, _ x: Double, _ y: Double = 100, tip: Double = 40) -> AprilTag {
        AprilTag(id: id, corners: [.init(x: x - 20, y: y - 20), .init(x: x + 20, y: y - 20), .init(x: x + 20, y: y + 20), .init(x: x - 20, y: y + 20)], center: .init(x: x, y: y),
                 axes: [.init(x: x + tip, y: y), .init(x: x, y: y - tip), .init(x: x, y: y)])
    }

    @Test func readsWhatItCanUse() throws {
        let said = """
        {"frame_time": 12.5, "unavailable": false, "apriltags": {"size": [640, 480], "issue": null, "later": 1, "lane": {"bar_px": [[1, 2], [3, 2], [3, 4], [1, 4]], "center_px": [2, 3], "bar_camera_mm": null},
         "tags": [{"id": 198, "corners_px": [[0, 0], [10, 0], [10, 10], [0, 10]], "center_px": [5, 5], "axes_px": [[15, 5], [5, -5], [4, 6]], "name": "Sock basket", "distance_m": 0.5},
                  {"id": 7, "corners_px": [[0, 0], [10, 0], [10, 10], [0, 10]], "axes_px": null, "name": null}, {"id": 8}, {"corners_px": 4}]}}
        """
        let header = try JSONDecoder().decode(TagHeader.self, from: Data(said.utf8)), found = try #require(header.reading)
        #expect(found.tags.map(\.id) == [198, 7] && found.size.width == 640 && found.lane?.center == CGPoint(x: 2, y: 3) && !header.unavailable)
        #expect(found.tags[0].title == "Sock basket" && found.tags[0].distance == 0.5 && found.tags[0].axes?.count == 3)
        #expect(found.tags[1].title == "Tag 7" && found.tags[1].center == CGPoint(x: 5, y: 5) && found.tags[1].axes == nil)
        for none in [#"{}"#, #"{"apriltags": null, "unavailable": true}"#, #"{"apriltags": {"tags": []}}"#] {
            #expect(try JSONDecoder().decode(TagHeader.self, from: Data(none.utf8)).reading == nil)
        }
    }
    @Test func onePictureThatMissesATagDoesNotMakeItBlink() throws {
        let first = TagReading.steady(nil, reading([tag(5, 100), tag(9, 300)]), now: 10)
        #expect(first?.tags.map(\.late) == [false, false])
        let second = TagReading.steady(first, reading([tag(9, 300)]), now: 10.1)
        #expect(second?.tags.map(\.id) == [5, 9] && second?.tags.map(\.late) == [true, false])
        // It is not kept alive by being kept.
        #expect(TagReading.steady(second, reading([tag(9, 300)]), now: 10.41)?.tags.map(\.id) == [9])
        // Without any reading the tags stay as long, and a tag that comes back is itself again.
        let blind = TagReading.steady(second, nil, now: 10.2)
        #expect(blind?.tags.map(\.late) == [true, true])
        #expect(TagReading.steady(blind, reading([tag(5, 104), tag(9, 300)]), now: 10.3)?.tags.map(\.late) == [false, false])
        #expect(TagReading.steady(blind, nil, now: 11) == nil)
        // Another size is another picture.
        #expect(TagReading.steady(first, reading([], size: CGSize(width: 320, height: 240)), now: 10.1)?.tags.isEmpty == true)
    }
    @Test func arrowsFollowByHalfAndTwoOfOneNumberStayApart() throws {
        let first = TagReading.steady(nil, reading([tag(5, 100, tip: 40), tag(5, 400, tip: 80)]), now: 1)
        let second = try #require(TagReading.steady(first, reading([tag(5, 410, tip: 80), tag(5, 110, tip: 60)]), now: 1.1))
        #expect(second.tags.map { $0.axes![0].x - $0.center.x } == [80, 50])
        #expect(second.tags.map(\.center.x) == [410, 110])
    }
    @Test func theLaneOutlivesOneMissingTag() {
        let lane = TagReading.Lane(bar: [], center: .zero), first = TagReading.steady(nil, reading([tag(194, 100)], issue: nil, lane: lane), now: 1)
        let missed = TagReading.steady(first, reading([]), now: 1.1)
        #expect(missed?.lane == lane && missed?.issue == nil)
        #expect(TagReading.steady(first, reading([], issue: "layout"), now: 1.1)?.lane == nil)
        #expect(TagReading.steady(missed, reading([]), now: 1.5)?.lane == nil)
    }
    @Test func aFingerTakesTheNearestTag() {
        let all = reading([tag(1, 100), tag(2, 160), tag(3, 400)])
        #expect(all.tag(at: .init(x: 126, y: 100), reach: 40)?.id == 1)
        #expect(all.tag(at: .init(x: 134, y: 110), reach: 40)?.id == 2)
        #expect(all.tag(at: .init(x: 260, y: 100), reach: 40) == nil)
        // Inside a large tag, far from its middle.
        #expect(all.tag(at: .init(x: 418, y: 118), reach: 5)?.id == 3)
    }
    @Test func labelsNeverLieOnEachOther() {
        let close = [tag(1, 100), tag(2, 110), tag(3, 120)].map(\.corners), room = CGRect(x: 0, y: 0, width: 640, height: 480), size = CGSize(width: 90, height: 14)
        let places = TagLabels.places(close, sizes: Array(repeating: size, count: 3), in: room)
        #expect(places[0].minY > 120 && places[0].midX == 100)
        for (i, a) in places.enumerated() { for b in places[(i + 1)...] { #expect(!a.intersects(b)) } }
        // At the edges they stay in the picture, above the tag when there is no room below it.
        let edge = TagLabels.places([tag(1, 10, 470).corners], sizes: [size], in: room)[0]
        #expect(edge.minX == 0 && edge.maxY < 450)
    }
    @Test func lookAimsAtTheMiddleOfATag() {
        let reading = TagReading(size: CGSize(width: 640, height: 480), tags: [])
        func to(_ x: Double, _ y: Double) -> [Double] { let a = reading.aim(at: AprilTag(id: 1, center: CGPoint(x: x, y: y))); return [a.x, a.y, a.aspect] }
        #expect(to(319.5, 239.5) == [0, 0, 640.0 / 480])
        #expect(to(159.5, 359.5) == [-0.5, 0.5, 640.0 / 480])
        // A tag at the edge can have its middle outside, and the dashboard refuses more than 1.
        #expect(to(-9, 700) == [-1, 1, 640.0 / 480])
        #expect(AprilTag(id: 198, name: "Sock basket").label == "198 Sock basket" && AprilTag(id: 42).label == "42")
    }
    @Test func theButtonStaysOffTheLabelsAndTheOthers() {
        let room = CGRect(x: 0, y: 0, width: 300, height: 200), size = CGSize(width: 60, height: 44)
        func square(_ x: Double, _ y: Double) -> [CGPoint] { [(0, 0), (40, 0), (40, 40), (0, 40)].map { CGPoint(x: x + $0.0, y: y + $0.1) } }
        let tags = [square(20, 20), square(50, 20), square(270, 150)]
        let labels = TagLabels.places(tags, sizes: Array(repeating: CGSize(width: 30, height: 16), count: 3), in: room)
        let buttons = TagLabels.buttons(tags, labels: labels, size: size, in: room)
        #expect(buttons[0].minY == labels[0].maxY && buttons[0].midX == 40)
        #expect(!buttons[0].intersects(buttons[1]))
        // No room below: over the tag and its label.
        #expect(buttons[2].maxY <= labels[2].minY && buttons[2].maxX <= 300)
        #expect(buttons.allSatisfy { $0.size == size })
    }
}

@Suite struct FoundTests {
    @Test func theFindersBoxesCountWhileItAnswers() throws {
        func live(_ found: String) throws -> Live {
            try JSONDecoder().decode(Live.self, from: Data(#"{"online": true, "sees": [{"label": "cat", "box": [0, 0, 1, 1], "score": 0.8}]\#(found.isEmpty ? "" : ", \"found\": " + found)}"#.utf8))
        }
        let sock = #"[{"label": "sock", "box": [0.1, 0.1, 0.2, 0.2]}, {"label": 4}]"#
        #expect(try live("").shownBoxes.map(\.label) == ["cat"] && live("").found == nil && !live("").away)
        let ok = try live(#"{"words": ["sock"], "state": "ok", "boxes": \#(sock), "age_ms": 500, "moved": false}"#)
        #expect(ok.shownBoxes == [Seen(label: "sock", box: [0.1, 0.1, 0.2, 0.2])] && ok.shownBoxes[0].score == nil && ok.sees[0].score == 0.8)
        #expect(try live(#"{"words": [], "state": "ok", "boxes": \#(sock), "moved": true}"#).shownBoxes.isEmpty)
        #expect(try live(#"{"words": [], "state": "unavailable", "boxes": []}"#).shownBoxes.map(\.label) == ["cat"])
        #expect(try live(#"{"state": "looking"}"#).shownBoxes.isEmpty)
        // A calm screen knows what is looked for, and does not follow every box.
        #expect(ok.calmed.found == Found(words: ["sock"]))
    }
    @Test func saysWhatItFound() {
        let cat = Seen(label: "cat", box: [0, 0, 1, 1]), sock = Seen(label: "sock", box: [0, 0, 1, 1])
        #expect(Found(state: .unavailable).finding == "No answer. These are the usual boxes.")
        #expect(Found(state: .looking, moved: true).finding == "Looking…")
        #expect(Found(boxes: [cat], moved: true).finding == "Looking again…")
        #expect(Found().finding == "Nothing it knows" && Found(words: ["sock"]).finding == "Not in the picture")
        #expect(Found(boxes: [sock, cat, sock]).finding == "2 × sock, cat")
        #expect(Found.words(in: " sock, , red ball ,") == ["sock", "red ball"] && Found.words(in: "").isEmpty)
    }
    @Test func aBoxGlidesAndFadesInsteadOfJumping() {
        func box(_ label: String, _ x: Double, _ wide: Double = 0.2) -> Seen { Seen(label: label, box: [x, 0.1, x + wide, 0.4]) }
        var trail = BoxTrail()
        trail.follow([box("cat", 0.1), box("cat", 0.6), Seen(label: "odd", box: [])], now: 1)
        let ids = trail.boxes.map(\.id)
        #expect(ids.count == 2 && ids[0] != ids[1])
        trail.follow([box("cat", 0.62), box("cat", 0.12)], now: 1.3)
        #expect(trail.boxes.map(\.id) == ids.reversed())
        // One is missed: it stays for a while, and only fades.
        trail.follow([box("cat", 0.62)], now: 1.6)
        #expect(trail.boxes.map(\.late) == [false, true] && trail.boxes.map(\.id) == ids.reversed())
        trail.follow([box("cat", 0.62)], now: 2.6)
        #expect(trail.boxes.count == 1)
        // Another name in the same place takes over at once.
        trail.follow([box("dog", 0.62)], now: 2.7)
        #expect(trail.boxes.map(\.seen.label) == ["dog"])
    }
}

@MainActor @Suite(.serialized) struct TagFeedTests {
    let quick = VideoFeed.Timing(stale: 5, gone: 9, answer: 5, retry: 0.03, slowest: 0.2, linger: 0.05, tick: 0.02)
    nonisolated static func header(_ width: Int = 64) -> SocketFrame {
        .text(#"{"frame_time": 1, "unavailable": false, "apriltags": {"size": [\#(width), 48], "tags": [{"id": 3, "corners_px": [[1, 1], [9, 1], [9, 9], [1, 9]], "center_px": [5, 5]}]}}"#)
    }

    @Test func asksForTagsOnlyWhileSomebodyWantsThem() async throws {
        let (api, transport) = scriptedAPI { $0.onSend = { socket, text in if text == "tags" { socket.say(Self.header()) }; socket.say(.data(picture(64, 48))) } }
        let feed = VideoFeed("duck", api: api, timing: quick)
        let small = Task { await feed.hold() }; defer { small.cancel() }
        try await until { feed.frame != nil }
        #expect(feed.frame?.tags == nil && transport.sockets[0].sent.allSatisfy { $0 == "next" })
        let one = Task { await feed.readTags() }, two = Task { await feed.readTags() }
        try await until { feed.tagReaders == 2 && feed.frame?.tags != nil }
        #expect(feed.frame?.tags?.tags.map(\.id) == [3])
        one.cancel()
        try await until { feed.tagReaders == 1 }
        let number = feed.frame!.number
        try await until { feed.frame!.number > number + 2 }
        #expect(feed.frame?.tags != nil)
        two.cancel()
        try await until { feed.frame?.tags == nil }
        #expect(transport.sockets.count == 1 && transport.sockets[0].sent.last == "next" && feed.state == .fresh)
    }
    @Test func aReadingOfAnotherPictureIsNotShown() async throws {
        let (api, _) = scriptedAPI { $0.onSend = { socket, text in if text == "tags" { socket.say(Self.header(128)) }; socket.say(.data(picture(64, 48))) } }
        let feed = VideoFeed("duck", api: api, timing: quick)
        let view = Task { await feed.hold() }, tags = Task { await feed.readTags() }; defer { view.cancel(); tags.cancel() }
        try await until { (feed.frame?.number ?? 0) > 3 }
        #expect(feed.frame?.tags == nil && !feed.refusesTags && !feed.isBlindToTags)
    }
    @Test func saysWhenTheDashboardCannotReadTags() async throws {
        let (api, _) = scriptedAPI { $0.onSend = { socket, text in if text == "tags" { socket.say(.text(#"{"unavailable": true, "apriltags": null}"#)) }; socket.say(.data(picture(64, 48))) } }
        let feed = VideoFeed("duck", api: api, timing: quick)
        let view = Task { await feed.hold() }, tags = Task { await feed.readTags() }; defer { view.cancel(); tags.cancel() }
        try await until { feed.isBlindToTags }
        #expect(feed.state == .fresh && feed.frame?.tags == nil)
        tags.cancel()
        try await until { !feed.isBlindToTags }
    }
    @Test func anOlderDashboardGoesOnWithoutTags() async throws {
        let (api, transport) = scriptedAPI { $0.onSend = { socket, text in if text == "tags" { socket.end(1008) } else { socket.say(.data(picture(64, 48))) } } }
        let feed = VideoFeed("duck", api: api, timing: quick)
        let view = Task { await feed.hold() }, tags = Task { await feed.readTags() }; defer { view.cancel(); tags.cancel() }
        try await until { (feed.frame?.number ?? 0) > 3 }
        #expect(feed.refusesTags && feed.frame?.tags == nil && transport.sockets.count == 2)
        #expect(transport.sockets[1].sent.allSatisfy { $0 == "next" })
    }
    /// A duck reached over a phone's hotspot may need that long, and the dashboard waits 5 s for it.
    @Test func waitsLongerThanTheDashboard() { #expect(VideoFeed.Timing().answer == 6.5 && VideoFeed.Timing().stale == 1) }

    /// The demo says it as `/ws/video` in `app/server.py` does. A simulated duck has no camera, so the real server cannot be asked here.
    @Test func theDemoAnswersWithTwoTags() async throws {
        let api = API(.demo, transport: DemoTransport(scenes: [])), duck = try #require(try await api.duckRecords().first { $0.mode == .robot })
        let socket = api.socket("/ws/video", query: ["duck": duck.id]); defer { socket.close() }
        try await socket.send(.text("tags"))
        guard case .text(let said) = try await socket.receive(), case .data(let jpeg) = try await socket.receive() else { Issue.record("No header with a picture"); return }
        let json = try #require(JSON(parsing: Data(said.utf8)))
        #expect(Set(json.object!.keys) == ["frame_time", "frame_age_ms", "wait_ms", "unavailable", "apriltags"])
        #expect(Set(json["apriltags"].object!.keys) == ["size", "tags", "issue", "lens_corrected", "lane"])
        #expect(json["apriltags"]["tags"].array!.allSatisfy { Set($0.object!.keys) == ["id", "corners_px", "center_px", "axes_px", "name", "distance_m"] })
        let frame = try #require(await VideoFrame.decode(jpeg, number: 1, header: said))
        #expect(frame.tags?.tags.map(\.title) == ["Tag 42", "Sock basket"])
        try await socket.send(.text("next"))
        guard case .data = try await socket.receive() else { Issue.record("A header that nobody asked for"); return }
    }
    @Test func theDemoLooksForThings() async throws {
        let api = API(.demo, transport: DemoTransport(scenes: [])), all = try await api.duckRecords(), real = try #require(all.first { $0.mode == .robot }), other = try #require(all.first { $0.mode == .sim })
        #expect(try await api.state(other.id).live.found == nil)
        #expect(try await api.state(real.id).live.found != nil)
        let said: JSON = try await api.call("PUT", "/api/look/\(real.id)", ["words": ["sock ", "Sock", "red  ball"]])
        #expect(Set(said.object!.keys) == ["words", "state", "boxes", "age_ms", "moved"] && said["words"] == ["sock", "red ball"] && said["state"] == "looking")
        #expect(try await api.state(real.id).live.found?.words == ["sock", "red ball"])
        #expect(try await api.look(real.id, for: []).words.isEmpty)
        await #expect(throws: QuackError.refused("Look for at most 6 things at once")) { try await api.look(real.id, for: (1...7).map { "thing \($0)" }) }
    }
}

/// NFC tags, which somebody holds to the duck. The others are read by its camera.
@Suite struct ScanTests {
    @Test func theLastTagSaysWhatIsOnIt() throws {
        func live(_ more: String) throws -> Live { try JSONDecoder().decode(Live.self, from: Data("{\"online\": true\(more)}".utf8)) }
        let one = try live(#", "scanned": {"uid": "04a2", "place": "head", "kind": "text", "records": [{"type": "text", "value": "walk_mode"}, {"type": "uri", "value": "dance"}], "at": 1700000000.5}"#)
        #expect(one.scanned?.words(known: ["walk_mode": "Walk"]) == "Walk, dance" && one.scanned?.at == 1_700_000_000.5)
        #expect(one.calmed.scanned == one.scanned)
        #expect(try live(#", "scanned": {"uid": "04a2", "kind": "empty", "records": [], "at": 1}"#).scanned?.words() == "04a2")
        #expect(try live(#", "scanned": null"#).scanned == nil && live("").scanned == nil)
    }
    @Test func answeringIsOnlySentWhenTheDashboardKnowsIt() throws {
        func settings(_ more: String) throws -> Settings { try JSONDecoder().decode(Settings.self, from: Data(#"{"personality": "Calm", "agent_gestures": true\#(more)}"#.utf8)) }
        func sent(_ s: Settings) throws -> JSON { try #require(JSON(parsing: JSONEncoder().encode(Preferences(s)))) }
        let old = try settings(""), new = try settings(#", "agent_tags": true"#)
        #expect(old.agentTags == nil && new.agentTags == true)
        #expect(try sent(old).object?["agent_tags"] == nil && sent(new)["agent_tags"] == true)
        var off = new; off.answersTags = false
        #expect(try sent(off)["agent_tags"] == false)
    }
    @MainActor @Test func thePracticeDuckRemembersOne() async throws {
        let flock = Flock(API(.demo, transport: DemoTransport(scenes: []))); flock.start(); defer { flock.stop() }
        try await until { flock.about.contains { $0.mode == .robot } && flock.about.contains { $0.mode == .sim } }
        let real = try #require(flock.about.first { $0.mode == .robot }), other = try #require(flock.about.first { $0.mode == .sim })
        try await until { flock.live[real.id]?.online == true && flock.live[other.id]?.online == true }
        #expect(flock.live[real.id]?.scanned?.words() == "dance for me" && flock.live[other.id]?.scanned == nil)
    }
}

@Suite struct BoxNameTests {
    private let room = CGRect(x: 0, y: 0, width: 400, height: 300), size = CGSize(width: 50, height: 18)
    private func item(_ id: Int, _ x: Double, _ y: Double, _ w: Double, _ h: Double) -> BoxNames.Item { .init(id: id, box: CGRect(x: x, y: y, width: w, height: h), size: size) }

    @Test func aLargeThingHasItsNameInTheCornerAndASmallOneOverIt() {
        let at = BoxNames.place([item(1, 20, 100, 200, 150), item(2, 300, 200, 40, 60)], in: room)
        #expect(at[1] == CGRect(x: 24, y: 104, width: 50, height: 18))
        #expect(at[2] == CGRect(x: 300, y: 178, width: 50, height: 18))
    }
    @Test func noTwoNamesOverlapAndTheOldestChoosesFirst() {
        let row = (1...6).map { item($0, 100 + Double($0) * 18, 120, 30, 80) }
        let at = BoxNames.place(row.reversed(), in: room), rects = Array(at.values)
        #expect(at[1]?.minY == 98 && at.count > 1 && at.count < 6)
        for (i, a) in rects.enumerated() { for b in rects[(i + 1)...] { #expect(!a.intersects(b)) } }
    }
    @Test func aNameStaysInSightAndFreeOfWhatLiesOverThePicture() {
        #expect(BoxNames.place([item(1, 380, 100, 40, 60)], in: room)[1]?.maxX == 398)
        // At the top there is no room over it.
        #expect(BoxNames.place([item(1, 100, 5, 40, 60)], in: room)[1]?.minY == 69)
        #expect(BoxNames.place([item(1, 100, 100, 40, 60)], in: room, avoiding: [CGRect(x: 0, y: 0, width: 400, height: 90)])[1]?.minY == 164)
        #expect(BoxNames.place([item(1, 100, 100, 40, 60)], in: room, avoiding: [room]).isEmpty)
        // A shelf as tall as the picture has its name inside.
        #expect(BoxNames.place([item(1, 0, -10, 70, 320)], in: room, avoiding: [CGRect(x: 0, y: 0, width: 200, height: 40)])[1] == CGRect(x: 4, y: 278, width: 50, height: 18))
    }
}
