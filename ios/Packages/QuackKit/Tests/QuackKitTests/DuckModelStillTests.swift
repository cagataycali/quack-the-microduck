import Foundation
import Testing
@testable import QuackKit

@Suite struct DuckModelStillTests {
    @Test func namesStayInTheFolder() {
        #expect(Still(duck: "duck-2", color: .sky, away: false).name == "duck-2.sky.png")
        #expect(Still(duck: "../x/y", color: .cream, away: true).name == "___x_y.cream.away.png")
    }
    @Test func findsOnlyItsOwn() throws {
        let folder = FileManager.default.temporaryDirectory.appending(path: "stills-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: folder) }
        for name in ["duck.sky.png", "duck-2.sky.png"] { try Data().write(to: folder.appending(path: name)) }
        #expect(Still.files(of: "duck", in: folder).map(\.lastPathComponent) == ["duck.sky.png"])
        #expect(Still.files(of: "pip", in: folder).isEmpty)
    }
}
