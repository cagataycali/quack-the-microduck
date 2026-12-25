#if DEBUG
import notify
import QuackKit
import SwiftUI

/// Launch arguments for pictures and checks in a simulator, which has no phone beside it; see `scripts/watch-shot.sh`.
///   -demo YES               the demo flock, with this app also playing the phone's part, so walking and actions work
///   -dashboard <address>    the same with a local dashboard, and -token <key> for its key
///   -near NO                without a phone in reach
///   -screen <name>          a `WatchScreen`, or enable
///   -ask <words>            asks the agent
///   -push 0.2,0.9           holds the pad there: left and forward, each −1…1
/// The real key and the real phone stay untouched.
///
/// Beside a real phone, `-screen` and `-push` work without the first two. A script has no finger to press Stop with, so:
///   xcrun simctl spawn <watch> notifyutil -p quack.stop
@MainActor
final class WatchStage: WristPipe {
    private static let args = UserDefaults.standard
    static let shared: WatchStage? = {
        if args.bool(forKey: "demo") { return WatchStage(.demo) }
        return args.string(forKey: "dashboard").flatMap(URL.init(string:)).map { WatchStage(Dashboard(url: $0, token: args.string(forKey: "token") ?? "", id: "local", dashboard: "Local")) }
    }()
    static let screen = args.string(forKey: "screen")
    static let path = screen.flatMap(WatchScreen.init(rawValue:)).map { [$0] } ?? []
    static let push: CGSize? = {
        let parts = (args.string(forKey: "push") ?? "").split(separator: ",").compactMap { Double($0) }
        return parts.count == 2 ? CGSize(width: -parts[0], height: -parts[1]) : nil
    }()

    static func obey(_ model: WristModel) {
        var token: Int32 = 0
        notify_register_dispatch("quack.stop", &token, .main) { _ in
            Task { @MainActor in
                NSLog("quack.stop pressed, %@", "\(model.route)")
                await model.stop()
                NSLog("quack.stop answered: %@", model.notice?.text ?? "nothing")
            }
        }
    }

    let model: WristModel
    let reachable: Bool
    private let relay: WristRelay

    private init(_ dashboard: Dashboard) {
        let name = "stage", defaults = UserDefaults(suiteName: name)!
        defaults.removePersistentDomain(forName: name)
        model = WristModel(store: .init(load: { dashboard }, save: { _ in }, defaults: defaults))
        reachable = Self.args.object(forKey: "near") == nil || Self.args.bool(forKey: "near")
        let flock = Flock(API(dashboard)), drive = Drive(flock)
        let box = Box()
        relay = WristRelay(.init(flock: { flock }, drive: { drive }, settings: { box.settings }, choose: { flock.show($0) }))
        model.pipe = self
        guard reachable else { return }
        flock.start()
        Task { box.settings = try? await flock.api.settings() }
        if let words = Self.args.string(forKey: "ask") {
            Task { while model.route != .phone { try? await Task.sleep(for: .milliseconds(100)) }; model.tell(words) }
        }
    }
    private final class Box { var settings: QuackKit.Settings? }

    func ask(_ ask: WristAsk, within seconds: Double) async throws -> WristAnswer { await relay.answer(ask) }
    func tell(_ ask: WristAsk, failed: @escaping @MainActor () -> Void) { if case .drive(let m) = ask { relay.drive(m) } }
}
#endif
