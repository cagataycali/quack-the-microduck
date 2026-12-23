import Foundation
import Testing
@testable import QuackKit

/// A dashboard that answers what a test tells it to.
final class MovesBoard: Transport, @unchecked Sendable {
    typealias Reply = @Sendable (URLRequest) async throws -> (Int, String)
    private let lock = NSLock()
    private var log: [URLRequest] = []
    private let reply: Reply
    init(_ reply: @escaping Reply) { self.reply = reply }
    var asked: [URLRequest] { lock.withLock { log } }
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        lock.withLock { log.append(request) }
        let (status, text) = try await reply(request)
        return (Data(text.utf8), HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
    }
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> { AsyncThrowingStream { $0.finish() } }
    func socket(for request: URLRequest) -> any Socket { MovesSocket(self) }
    /// The ducks this dashboard has.
    var ducks: [Duck] { get { lock.withLock { flock } } set { lock.withLock { flock = newValue } } }
    private var flock: [Duck] = []
}
/// Says who the ducks are and then how they are, as the dashboard does.
final class MovesSocket: Socket, @unchecked Sendable {
    struct Ducks: Encodable { var type = "flock"; var ducks: [About] }
    struct State: Encodable { var type = "state", peer = "me"; var ducks: [String: Live] }
    private let dashboard: MovesBoard
    private var said: [About]?
    init(_ dashboard: MovesBoard) { self.dashboard = dashboard }
    func send(_ frame: SocketFrame) async throws {}
    func receive() async throws -> SocketFrame {
        let ducks = dashboard.ducks, about = ducks.map(\.about)
        if said != about { said = about; return .text(String(decoding: try JSONEncoder().encode(Ducks(ducks: about)), as: UTF8.self)) }
        try await Task.sleep(for: .milliseconds(20))
        return .text(String(decoding: try JSONEncoder().encode(State(ducks: Dictionary(uniqueKeysWithValues: ducks.map { ($0.id, $0.live) }))), as: UTF8.self))
    }
    func close() {}
}
func movesBoard(_ reply: @escaping MovesBoard.Reply) -> (API, MovesBoard) {
    let transport = MovesBoard(reply)
    return (API(Dashboard(url: URL(string: "http://127.0.0.1:1")!, token: ""), transport: transport), transport)
}
func movesFolder() -> URL {
    let url = URL.temporaryDirectory.appending(path: "quack-tests-" + UUID().uuidString)
    try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
    return url
}

let movesHub = "https://huggingface.co/datasets/a/b/resolve/main/"
let movesGalleryAnswer = """
{"generated":"2026-12-22T08:55:40.618Z","stale":false,"policies":[
 {"id":"ada/microduck-first-one","description":"Lifts a foot","event":"","rollers":false,"mods":false,"license":"mit","likes":3,"downloads":10,
  "modified":"2026-09-01T00:00:00.000Z","video":"","poster":"","authorVideo":false,"simulator":"https://huggingface.co/spaces/x/y?move=ada%2Fone"},
 {"id":"bo/Microduck_second","description":"","event":"some-event","rollers":true,"mods":false,"license":"","likes":9,"downloads":2,
  "modified":"2026-11-01T00:00:00.000Z","video":"\(movesHub)bo.mp4","poster":"\(movesHub)bo.jpg","authorVideo":true,"simulator":"javascript:alert(1)"},
 {"id":"bo/Microduck_second","description":"twice"},
 {"id":"pollen-robotics/third","likes":"many","mods":true,"video":"http://huggingface.co/plain.mp4"},
 {"id":7}, {"name":"no id"}
]}
"""
let movesClipsAnswer = """
{"ada/microduck-first-one":{"video":"\(movesHub)ada.mp4","poster":"\(movesHub)ada.jpg","webm":"","sha":"abc","authorVideo":false},
 "zoe/only-found-by-search":{"video":"\(movesHub)zoe.mp4","poster":"","authorVideo":true},
 "eve/elsewhere":{"video":"https://huggingface.co.evil.example/x.mp4","poster":""}}
"""

@Suite struct GalleryTests {
    func gallery() throws -> Gallery { try Gallery.read(Data(movesGalleryAnswer.utf8), clips: Data(movesClipsAnswer.utf8)) }

    @Test func readsWhatItUnderstandsAndDropsTheRest() throws {
        let g = try gallery()
        #expect(g.moves.map(\.id) == ["ada/microduck-first-one", "bo/Microduck_second", "pollen-robotics/third"])
        #expect(g.moves.map(\.title) == ["First one", "Second", "Third"])
        #expect(g.moves[0].clip?.sha == "abc" && g.moves[0].clip?.poster != nil && g.moves[1].clip?.byAuthor == true)
        #expect(g.moves[0].simulator != nil && g.moves[1].simulator == nil, "only links to Hugging Face are kept")
        #expect(g.moves[2].clip == nil && g.moves[2].likes == 0 && g.moves[2].official && g.moves[2].author == "Pollen Robotics")
        #expect(g.clips.count == 2 && g.clips["zoe/only-found-by-search"] != nil)
        #expect(g.moves[0].date != nil)
        #expect(try Gallery.read(Data(movesGalleryAnswer.utf8), clips: nil).moves[0].clip == nil, "films are not needed")
        #expect(throws: (any Error).self) { try Gallery.read(Data("<html>".utf8), clips: nil) }
    }
    @Test func onlyHuggingFace() {
        for good in ["https://huggingface.co/a", "https://us.aws.cdn.hf.co/x", "https://cdn-lfs.huggingface.co/x"] { #expect(Hub.allows(URL(string: good)), "\(good)") }
        for bad in ["http://huggingface.co/a", "https://hf.co.example.com", "https://nothf.co", "https://me:pw@huggingface.co/a", "https://huggingface.co:8443/a", "file:///etc/hosts"] {
            #expect(!Hub.allows(URL(string: bad)), "\(bad)")
        }
        #expect(!Hub.allows(nil))
    }
    @Test func filters() throws {
        let moves = try gallery().moves
        func ids(_ change: (inout GalleryFilter) -> Void, saved: Set<String> = []) -> [String] {
            var f = GalleryFilter(); change(&f); return f.apply(to: moves, saved: saved).map(\.owner)
        }
        #expect(ids { _ in } == ["ada", "bo", "pollen-robotics"])
        #expect(ids { $0.text = "FOOT  first" } == ["ada"])
        #expect(ids { $0.text = "first-one" } == ["ada"])
        #expect(ids { $0.text = "foot second" } == [])
        #expect(ids { $0.gear = .feet } == ["ada"])
        #expect(ids { $0.gear = .rollers } == ["bo"])
        #expect(ids { $0.gear = .modified } == ["pollen-robotics"])
        #expect(ids { $0.official = true } == ["pollen-robotics"])
        #expect(ids { $0.filmed = true } == ["ada", "bo"])
        #expect(ids { $0.event = "some-event" } == ["bo"])
        #expect(ids({ $0.saved = true }, saved: ["bo/Microduck_second"]) == ["bo"])
        #expect(ids { $0.order = .likes } == ["bo", "ada", "pollen-robotics"])
        #expect(ids { $0.order = .newest } == ["bo", "ada", "pollen-robotics"])
        #expect(ids { $0.seated = true } == [], "the gallery does not say how a move starts")
    }
    @Test func keepsTheGallery() async throws {
        let dashboard = Dashboard(url: URL(string: "https://a.example")!, token: ""), place = movesFolder()
        let shelf = GalleryShelf(dashboard, folder: place)
        #expect(await shelf.load() == nil)
        let g = try gallery()
        await shelf.save(g)
        #expect(await shelf.load()?.moves == g.moves)
        #expect(await GalleryShelf(.demo, folder: place).load() == nil, "the demo has its own")
    }
}

/// Answers instead of Hugging Face.
final class GalleryStandIn: URLProtocol {
    nonisolated(unsafe) static var requests: [URLRequest] = []
    static let lock = NSLock()
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func startLoading() {
        Self.lock.withLock { Self.requests.append(request) }
        let url = request.url!
        if url.path.hasSuffix("away.mp4") {
            let away = HTTPURLResponse(url: url, statusCode: 302, httpVersion: nil, headerFields: ["Location": "https://elsewhere.example/x.mp4"])!
            client?.urlProtocol(self, wasRedirectedTo: URLRequest(url: URL(string: "https://elsewhere.example/x.mp4")!), redirectResponse: away)
            client?.urlProtocol(self, didReceive: away, cacheStoragePolicy: .notAllowed)
        } else {
            client?.urlProtocol(self, didReceive: HTTPURLResponse(url: url, statusCode: url.path.hasSuffix("gone.mp4") ? 404 : 200, httpVersion: nil, headerFields: nil)!, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data(repeating: 1, count: 1000))
        }
        client?.urlProtocolDidFinishLoading(self)
    }
    override func stopLoading() {}
    static func asked(_ end: String) -> [URLRequest] { lock.withLock { requests.filter { $0.url!.path.hasSuffix(end) } } }
}

@Suite struct GalleryMediaTests {
    func media(limit: Int = 1 << 20) -> GalleryMedia {
        let c = URLSessionConfiguration.ephemeral
        c.protocolClasses = [GalleryStandIn.self]
        return GalleryMedia(folder: movesFolder(), limit: limit, configuration: c)
    }
    @Test func fetchesOnceWithoutSayingWho() async throws {
        let media = media(), url = URL(string: movesHub + "once.mp4")!
        async let a = media.file(url)
        async let b = media.file(url)
        #expect(try await a == b)
        _ = try await media.file(url)
        let asked = GalleryStandIn.asked("once.mp4")
        #expect(asked.count == 1)
        let headers = asked[0].allHTTPHeaderFields ?? [:]
        #expect(headers["User-Agent"] == "Quack" && headers["Accept-Language"] == "*")
        #expect(Set(headers.keys).isSubset(of: ["User-Agent", "Accept-Language", "Accept", "Accept-Encoding"]))
        #expect(!asked[0].allowsConstrainedNetworkAccess, "no film in Low Data Mode")
        _ = try await media.file(URL(string: movesHub + "once.jpg")!)
        #expect(GalleryStandIn.asked("once.jpg")[0].allowsConstrainedNetworkAccess)
    }
    @Test func refusesOtherPlaces() async {
        let media = media()
        for bad in ["https://elsewhere.example/a.mp4", movesHub + "away.mp4", movesHub + "gone.mp4"] {
            await #expect(throws: QuackError.self, "\(bad)") { try await media.file(URL(string: bad)!) }
        }
        #expect(GalleryStandIn.asked("/x.mp4").isEmpty && GalleryStandIn.asked("/a.mp4").isEmpty)
    }
    @Test func makesRoom() async throws {
        let media = media(limit: 2500)
        let urls = (0..<4).map { URL(string: movesHub + "room-\($0).mp4")! }
        for url in urls { _ = try await media.file(url); try await Task.sleep(for: .milliseconds(20)) }
        #expect(await media.kept(urls[0]) == nil)
        #expect(await media.kept(urls[3]) != nil)
    }
}
