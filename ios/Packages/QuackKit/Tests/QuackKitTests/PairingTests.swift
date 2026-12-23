import Foundation
import Testing
@testable import QuackKit

@Suite struct PairingTests {
    static let good = "quack://pair?url=https%3A%2F%2Fduck.example.com&code=abc_-123"

    @Test func readsTheDashboardsCode() throws {
        guard case .link(let link) = ScannedCode(Self.good) else { Issue.record("not read"); return }
        #expect(link.host == "duck.example.com" && link.code == "abc_-123" && link.place == "duck.example.com")
        #expect(ScannedCode("  Here it is:\n\(Self.good)\n") == .link(link))
        #expect(ScannedCode(Self.good).advice == nil)
        #expect(PairingLink("quack://pair?url=http%3A%2F%2F127.0.0.1%3A8112&code=a")?.place == "127.0.0.1:8112")
    }
    @Test(arguments: [
        ("https://duck.example.com/", ScannedCode.page(host: "duck.example.com")),
        ("duck.example.com", .page(host: "duck.example.com")),
        ("quack://pair?url=http%3A%2F%2Fduck.example.com&code=abc", .open(host: "duck.example.com")),
        ("quack://pair?url=https%3A%2F%2Fduck.example.com", .cut), ("quack://pair", .cut), ("quack://open/map", .cut),
        ("WIFI:S:home;T:WPA;P:secret;;", .other), ("hello there", .other), ("", .other), ("3.5 kg", .other),
    ]) func explainsOtherCodes(text: String, kind: ScannedCode) {
        #expect(ScannedCode(text) == kind)
        #expect(kind.advice?.isEmpty == false)
    }

    struct Fixed: Transport {
        var status: Int, body: String
        func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
            #expect(request.url?.path == "/api/phones/claim" && request.httpMethod == "POST")
            if status == 0 { throw QuackError.unreachable }
            return (Data(body.utf8), HTTPURLResponse(url: request.url!, statusCode: status, httpVersion: nil, headerFields: nil)!)
        }
        func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> { AsyncThrowingStream { $0.finish() } }
        func socket(for request: URLRequest) -> any Socket { fatalError() }
    }
    @Test func claims() async throws {
        let link = try #require(PairingLink(Self.good))
        let got = try await link.claim(transport: Fixed(status: 200, body: #"{"token":"t","id":"1","name":"Pocket","dashboard":"Pond","url":"https://duck.example.com"}"#))
        #expect(got.name == "Pocket" && got.dashboard == "Pond" && got.url == link.url && got.token == "t")
    }
    @Test(arguments: [
        (404, #"{"detail":"This pairing code was already used or has run out. Show a new one in Settings."}"#, PairingProblem.used),
        (404, #"{"detail":"Not Found"}"#, .notQuack("duck.example.com")), (404, "<html>", .notQuack("duck.example.com")),
        (200, "<html>Welcome</html>", .notQuack("duck.example.com")), (200, #"{"token":""}"#, .notQuack("duck.example.com")),
        (429, #"{"detail":"Too many attempts"}"#, .tooMany), (502, "", .down("duck.example.com")), (530, "error code: 1033", .down("duck.example.com")),
        (0, "", .unreachable("duck.example.com")),
    ]) func saysWhatWentWrong(status: Int, body: String, problem: PairingProblem) async throws {
        let link = try #require(PairingLink(Self.good))
        await #expect(throws: problem) { try await link.claim(transport: Fixed(status: status, body: body)) }
        #expect(!problem.title.isEmpty && !problem.advice.isEmpty)
    }
    @Test func aUsedCodeNeedsANewScan() {
        #expect(!PairingProblem.used.canRetry && PairingProblem.unreachable("a").canRetry && PairingProblem.localNetwork("a").canRetry)
    }
    @Test func ownNetworkGetsItsOwnAdvice() {
        #expect(PairingProblem.unreachable("192.168.1.5:8098").advice.contains("same network"))
        #expect(!PairingProblem.unreachable("duck.example.com").advice.contains("same network"))
    }
    @Test func aClosedPortIsSilent() async throws {
        let link = try #require(PairingLink("quack://pair?url=http%3A%2F%2F127.0.0.1%3A9&code=a"))
        #expect(await link.path(within: 1) == .silent)
    }
}
