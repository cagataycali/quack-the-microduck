#if DEBUG
import QuackKit
import SwiftUI

/// Launch arguments for pictures and checks without a finger, for example `-turn sideways -push 1 -tray faces`.
@MainActor enum DriveDebug {
    static func start(_ deck: DriveDeck) {
        let args = UserDefaults.standard
        if args.string(forKey: "turn") == "sideways" {
            (UIApplication.shared.connectedScenes.first as? UIWindowScene)?.requestGeometryUpdate(.iOS(interfaceOrientations: .landscapeRight))
        }
        if let scene = args.string(forKey: "show").flatMap(DriveDeck.Scene.init(rawValue:)) { deck.show(scene) }
        if let tray = args.string(forKey: "tray").flatMap(DriveTray.init(rawValue:)) { deck.open(tray) }
        if let steps = args.string(forKey: "steps") { steps.split(separator: "|").forEach { deck.combo.add(String($0)) } }
        if args.bool(forKey: "ask") {
            Task {
                for _ in 0..<80 where AppModel.shared.flock?.focus?.free != true { try? await Task.sleep(for: .milliseconds(100)) }
                DriveGame.all.first(where: \.walks).map(deck.start)
            }
        }
        if let many = args.object(forKey: "ducks").flatMap({ Int("\($0)") }) {
            Task {
                guard let flock = AppModel.shared.flock else { return }
                for _ in 0..<80 where flock.about.isEmpty { try? await Task.sleep(for: .milliseconds(100)) }
                flock.show(nil)
                flock.targets.dropFirst(many).forEach { flock.toggle($0.id) }
            }
        }
        deck.looking = args.bool(forKey: "looking")
        if args.string(forKey: "clipTo") != nil {
            Task {
                guard let flock = AppModel.shared.flock else { return }
                for _ in 0..<100 where flock.focus.map({ VideoFeed.shared($0.id, on: flock.api).state }) != .fresh { try? await Task.sleep(for: .milliseconds(100)) }
                guard let duck = flock.focus else { return }
                let feed = VideoFeed.shared(duck.id, on: flock.api)
                CameraKeeper.shared.clip(feed)
                try? await Task.sleep(for: .seconds(4))
                CameraKeeper.shared.clip(feed)
            }
        }
        guard let push = args.object(forKey: "push").flatMap({ Double("\($0)") }) else { return }
        Task {
            for _ in 0..<50 where AppModel.shared.flock?.connection != .open { try? await Task.sleep(for: .milliseconds(100)) }
            try? await Task.sleep(for: .seconds(1))
            // Long enough for a picture, then let go like a thumb would.
            deck.left(CGPoint(x: 0, y: push)); deck.right(CGPoint(x: push / 2, y: push / 2))
            try? await Task.sleep(for: .seconds(max(1, args.double(forKey: "pushFor"))))
            deck.left(nil); deck.right(nil)
        }
    }
}
#endif
