import Foundation
import Testing
@testable import QuackKit

/// What only the demo does. Everything it shares with a real dashboard is compared in `DemoShapeTests`.
@MainActor @Suite struct DemoWorldTests {
    /// Reads until a message of this kind comes.
    func next(_ type: String, from socket: any Socket) async throws -> JSON {
        while true {
            if case .text(let text) = try await socket.receive() {
                let packet = try JSONDecoder().decode(JSON.self, from: Data(text.utf8))
                if packet["type"].string == type { return packet }
            }
        }
    }
    @Test func theStateAfterStopIsStopped() async throws {
        let api = API(.demo, transport: DemoTransport(scenes: [])), socket = api.socket("/ws")
        defer { socket.close() }
        #expect(try await next("state", from: socket)["ducks"]["puddle"]["control"]["paused"] == false)
        // Nobody reads for a while, as on a busy phone.
        try await Task.sleep(for: .milliseconds(400))
        try await api.stop()
        #expect(try await next("state", from: socket)["ducks"]["puddle"]["control"]["paused"] == true)
    }
    @Test func restsWhenNobodyIsConnected() async throws {
        let transport = DemoTransport(scenes: []), api = API(.demo, transport: transport)
        _ = try await api.settings()
        #expect(await !transport.world.isRunning)
        var socket: (any Socket)? = api.socket("/ws")
        _ = try await next("state", from: socket!)
        #expect(await transport.world.isRunning)
        // Forgotten, not closed: a screen that went away must not keep the demo busy.
        socket = nil
        for _ in 0..<200 where await transport.world.isRunning { try await Task.sleep(for: .milliseconds(20)) }
        #expect(await !transport.world.isRunning)
    }
}
