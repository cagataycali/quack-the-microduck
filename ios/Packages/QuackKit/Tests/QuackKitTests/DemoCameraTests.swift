import Foundation
import ImageIO
import Testing
@testable import QuackKit

@MainActor @Suite struct DemoCameraTests {
    /// Views of the flat, for looking at: set DEMO_PICTURES to a folder.
    static let views: [(name: String, x: Double, y: Double, yaw: Double, down: Double)] = [
        ("start", 0, 0, 0, 0), ("sofa", -0.2, -0.1, 3.3, -0.1), ("tv", 0, -0.3, -1.5, -0.1), ("books", 0.45, -0.35, 1.35, -0.15), ("cat", -0.1, -1.05, -0.15, 0.05),
        ("kitchen", 1.8, -0.95, -0.35, -0.25), ("person", 1.75, -0.4, -1.0, -0.45), ("hall", 1.7, 0.65, 0, -0.1), ("bed", 0.2, 1.4, 0.6, -0.1), ("study", -0.8, 1.4, 2.0, -0.1), ("ball", 0.3, -0.72, 0, 0.25),
    ]
    @Test func drawsTheFlat() throws {
        for view in Self.views {
            let shot = DemoShot(eye: DemoEye(x: view.x, y: view.y, yaw: view.yaw, down: view.down), room: .flat, ball: (0.62, -0.72), dot: view.name == "start" ? (0.7, 0.2) : nil)
            let data = shot.jpeg(), source = CGImageSourceCreateWithData(data as CFData, nil)
            let image = source.flatMap { CGImageSourceCreateImageAtIndex($0, 0, nil) }
            #expect(image?.width == 640 && image?.height == 480)
            if let folder = ProcessInfo.processInfo.environment["DEMO_PICTURES"] {
                try data.write(to: URL(fileURLWithPath: folder).appending(path: view.name + ".jpg"))
                print("seen", view.name, shot.things(at: 0).map { "\($0.seen.label) \($0.seen.score) \($0.seen.box)" })
            }
        }
    }
    @Test func recognisesOnlyWhatIsInView() {
        func labels(_ x: Double, _ y: Double, _ yaw: Double, _ down: Double = 0) -> [String] { DemoShot(eye: DemoEye(x: x, y: y, yaw: yaw, down: down), room: .flat).things(at: 0).map(\.seen.label) }
        #expect(labels(-0.1, -1.05, -0.15).contains("cat"))
        // Behind it, and behind a wall.
        #expect(!labels(-0.1, -1.05, 3).contains("cat"))
        #expect(!labels(0.6, 0.5, 1.57).contains("bed"))
    }
    /// A picture has to be ready in time for ten of them a second, with plenty to spare for a watch.
    @Test func drawsQuickly() {
        let shot = DemoShot(eye: DemoEye(x: 0, y: 0, yaw: 0), room: .flat), clock = ContinuousClock()
        let best = (0..<12).map { _ in clock.measure { _ = shot.jpeg() } }.min()!
        print("one picture in", best)
        #expect(best < .milliseconds(60))
    }
}
