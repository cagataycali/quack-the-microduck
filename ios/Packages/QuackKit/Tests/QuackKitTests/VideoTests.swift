import Foundation
import Testing
@testable import QuackKit

@MainActor @Suite(.serialized) struct VideoTests {
    let quick = VideoFeed.Timing(stale: 0.15, gone: 0.5, answer: 0.3, retry: 0.03, slowest: 0.2, linger: 0.05, tick: 0.02)

    @Test func asksForOnePictureAtATime() async throws {
        let (api, transport) = scriptedAPI { $0.onSend = { socket, text in if text == "next" { socket.say(.data(picture(64, 48))) } } }
        let feed = VideoFeed("pip pip", api: api, timing: quick)
        #expect(transport.sockets.isEmpty && feed.state == .waiting)
        let view = Task { await feed.hold() }
        try await until { (feed.frame?.number ?? 0) >= 3 }
        #expect(feed.state == .fresh && feed.frame!.image.width == 64 && feed.frame!.aspect == 64.0 / 48 && feed.frame!.glow != nil)
        #expect(transport.sockets.count == 1 && transport.sockets[0].path.hasPrefix("/ws/video?duck=pip"))
        #expect(transport.sockets[0].sent.allSatisfy { $0 == "next" })
        view.cancel()
        try await until { transport.sockets[0].isClosed }
        #expect(feed.frame == nil && feed.state == .waiting && feed.viewers == 0)
    }
    @Test func viewsShareOneConnection() async throws {
        let (api, transport) = scriptedAPI { $0.onSend = { socket, _ in socket.say(.data(picture())) } }
        let feed = VideoFeed.shared("duck", on: api)
        #expect(feed === VideoFeed.shared("duck", on: api) && feed !== VideoFeed.shared("other", on: api))
        // Long times, so that a slow Mac does not end what a view just let go.
        feed.timing = .init(stale: 20, gone: 30, answer: 20, linger: 1, tick: 0.02)
        let one = Task { await feed.hold() }, two = Task { await feed.hold() }
        try await until { feed.state == .fresh && feed.viewers == 2 }
        one.cancel()
        try await until { feed.viewers == 1 }
        try await Task.sleep(for: .milliseconds(100))
        #expect(feed.state == .fresh && transport.sockets.count == 1)
        // The big and the small picture change places: the last view goes before the next one comes.
        two.cancel()
        try await until { feed.viewers == 0 }
        let three = Task { await feed.hold() }
        try await Task.sleep(for: .milliseconds(120))
        #expect(transport.sockets.count == 1 && !transport.sockets[0].isClosed && feed.state == .fresh)
        three.cancel()
        try await until { transport.sockets[0].isClosed }
    }
    @Test func saysWhenThePictureIsOldAndThenGone() async throws {
        let (api, _) = scriptedAPI { s in s.onSend = { socket, _ in if socket.sent.count <= 1 && !socket.path.contains("again") { socket.say(.data(picture())) } } }
        var slow = quick; slow.answer = 20; slow.gone = 2
        let feed = VideoFeed("duck", api: api, timing: slow)
        let view = Task { await feed.hold() }; defer { view.cancel() }
        try await until { feed.state == .fresh }
        try await until { feed.state == .stale }
        #expect(feed.frame != nil, "an old picture stays, and says so")
        try await until { feed.state == .gone }
        #expect(feed.frame == nil)
    }
    @Test func comesBackByItselfButNotTooOften() async throws {
        // 1013: the robot sends no pictures now.
        let (api, transport) = scriptedAPI { $0.onSend = { socket, _ in socket.end(1013) } }
        let feed = VideoFeed("duck", api: api, timing: quick)
        let began = ContinuousClock.now
        let view = Task { await feed.hold() }; defer { view.cancel() }
        try await until { transport.sockets.count >= 4 }
        // 30, 51 and 87 ms of rest between them.
        #expect(ContinuousClock.now - began > .milliseconds(165))
        try await until { feed.state == .gone }
    }
    @Test func leavesASilentLinkAndABrokenPicture() async throws {
        let (api, transport) = scriptedAPI { _ in }
        let feed = VideoFeed("duck", api: api, timing: quick)
        let view = Task { await feed.hold() }; defer { view.cancel() }
        try await until { transport.sockets.count == 2 }
        #expect(transport.sockets[0].isClosed)
        transport.sockets[1].say(.data(Data("not a picture".utf8)))
        try await until { transport.sockets.count == 3 }
        #expect(feed.frame == nil)
    }
    @Test func aRemovedPhoneStopsAsking() async throws {
        let (api, transport) = scriptedAPI { $0.end(4401) }
        let feed = VideoFeed("duck", api: api, timing: quick)
        let view = Task { await feed.hold() }; defer { view.cancel() }
        try await Task.sleep(for: .milliseconds(200))
        #expect(transport.sockets.count == 1)
    }
    @Test func smallerForSmallScreens() async throws {
        let small = await VideoFrame.decode(picture(640, 480), number: 1, largest: 160)
        #expect(small?.image.width == 160)
        #expect(await VideoFrame.decode(Data(), number: 1) == nil)
    }
}
