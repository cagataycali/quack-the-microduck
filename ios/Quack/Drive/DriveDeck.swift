import QuackKit
import SwiftUI

/// What the Drive screen remembers: what is shown where, how fast, and what the sticks and sliders ask for.
@MainActor @Observable final class DriveDeck {
    enum Scene: String, CaseIterable, Identifiable {
        case camera, twin, map
        var id: String { rawValue }
        var name: LocalizedStringKey { switch self { case .camera: "Camera"; case .twin: "3D duck"; case .map: "Map" } }
        var symbol: String { switch self { case .camera: "video.fill"; case .twin: "bird.fill"; case .map: "map.fill" } }
    }
    enum Pace: Int, CaseIterable, Identifiable {
        case gentle, normal, fast
        var id: Int { rawValue }
        var name: LocalizedStringKey { switch self { case .gentle: "Gentle"; case .normal: "Normal"; case .fast: "Fast" } }
        var symbol: String { switch self { case .gentle: "tortoise.fill"; case .normal: "bird.fill"; case .fast: "hare.fill" } }
        /// Of the duck's own top speed.
        var share: Double { switch self { case .gentle: 0.5; case .normal: 0.75; case .fast: 1 } }
    }
    /// What the person chose to see; nil shows the camera when there is one.
    var chosen: Scene?
    var corner: Scene? { didSet { store.set(corner?.rawValue ?? "none", forKey: "driveCorner") } }
    var pace: Pace { didSet { store.set(pace.rawValue, forKey: "drivePace") } }
    /// The drawer that is open under the picture.
    private(set) var tray: DriveTray?
    /// Where the controls over the picture begin, in the window. What can be pressed on the picture stays above.
    var floor: CGFloat?
    /// Where the small picture lies, in the window.
    var cover: CGRect?
    /// Asked before something that needs a look at the real duck first.
    var question: DriveQuestion?
    /// The combo being put together.
    var combo = DriveCombo()
    /// The right stick moves the head instead of turning the duck.
    var looking = false { didSet { AppModel.shared.drive?.set(.zero, from: "turn"); look(.zero) } }
    var hasGamepad = false
    @ObservationIgnored let store = UserDefaults.standard
    @ObservationIgnored private let stick = GamepadStick()
    @ObservationIgnored private var gaze: Task<Void, Never>?
    @ObservationIgnored private var push = CGPoint.zero

    /// How the head goes: nil leaves it to the robot.
    var response: Double?
    @ObservationIgnored private(set) lazy var head = DriveDial<DriveLook>(send: { [weak self] look in
        try await AppModel.shared.flock?.send("head", look.params(alpha: self?.response), to: \.free)
    }, failed: Self.say)

    @ObservationIgnored private(set) lazy var pose = DriveDial<DrivePose>(send: { pose in
        try await AppModel.shared.flock?.send("pose", ["height": .number(pose.height), "roll": .number(pose.roll), "pitch": .number(pose.pitch)], to: { $0.free && $0.live.seat != true })
    }, failed: Self.say)
    @ObservationIgnored private(set) lazy var beak = DriveDial<Double>(send: { try await AppModel.shared.flock?.send("mouth", ["level": .number($0)], to: \.free) }, failed: Self.say)
    @ObservationIgnored private(set) lazy var volume = DriveDial<Double>(send: { try await AppModel.shared.flock?.send("volume", ["level": .number($0)]) }, failed: Self.say)
    @ObservationIgnored private(set) lazy var light = DriveDial<DriveLamp>(send: {
        try await AppModel.shared.flock?.send("light", ["on": .bool($0.on), "name": .string($0.color), "level": .number($0.level)])
    }, failed: Self.say)

    init() {
        corner = store.string(forKey: "driveCorner").map(Scene.init(rawValue:)) ?? .map
        pace = (store.object(forKey: "drivePace") as? Int).flatMap(Pace.init(rawValue:)) ?? .normal
    }
    static func say(_ error: Error) { AppModel.shared.say(error.localizedDescription, bad: true) }

    var reach: Reach { AppModel.shared.settings?.reach ?? .usual }
    func speed(_ pace: Pace) -> Double { (pace.share * reach.speed * 100).rounded() / 100 }

    func scenes(for duck: Duck) -> [Scene] { CameraView.exists(on: duck) ? Scene.allCases : [.twin, .map] }
    func main(for duck: Duck) -> Scene {
        let all = scenes(for: duck)
        return chosen.flatMap { all.contains($0) ? $0 : nil } ?? all[0]
    }
    func small(for duck: Duck) -> Scene? {
        guard let corner else { return nil }
        let main = main(for: duck), all = scenes(for: duck)
        return corner != main && all.contains(corner) ? corner : all.first { $0 != main }
    }
    /// The big and the small picture change places.
    func swap(for duck: Duck) {
        guard let small = small(for: duck) else { return }
        let old = main(for: duck)
        show(small); corner = old
    }
    func show(_ scene: Scene) {
        // What the person drives by changes, so they start again.
        AppModel.shared.drive?.release()
        chosen = scene
    }

    /// The sticks and a drawer share the lower half of an upright phone, so a drawer ends driving.
    func open(_ tray: DriveTray?) {
        AppModel.shared.drive?.release()
        look(.zero)
        self.tray = tray
    }

    // MARK: What the ducks offer

    /// The duck whose values the sliders show.
    var lead: Duck? {
        let ducks = AppModel.shared.flock?.calm
        return ducks?.focus ?? ducks?.targets.first(where: \.free) ?? ducks?.targets.first
    }
    /// What any of the ducks can do, once each. The dashboard asks only those that know it.
    var moves: [Move] {
        var known = Set<String>()
        return (AppModel.shared.flock?.calm.targets ?? []).flatMap(\.about.moves).filter { known.insert($0.name).inserted }
    }
    var faces: [String] {
        var known = Set<String>()
        return (AppModel.shared.flock?.calm.targets ?? []).flatMap(\.about.expressions).filter { known.insert($0).inserted }
    }

    // MARK: Favourites, the same ones as on the Duck tab

    var shelf: DriveShelf { AppModel.shared.shelf }
    var shown: [DrivePin] { lead.map { shelf.shown(on: $0, sounds: AppModel.shared.settings?.sounds ?? []) } ?? [] }
    func isPinned(_ pin: DrivePin) -> Bool { shelf.isPinned(pin, among: shown) }
    func toggle(_ pin: DrivePin) { shelf.toggle(pin, among: shown) }
    func label(_ pin: DrivePin) -> String { pin.kind == .move ? stepName(pin.name) : pin.name.titled }
    /// A move by its own name, anything else in the dashboard's words.
    func stepName(_ step: String) -> String { moves.first { $0.name == step }?.label ?? step.titled }

    // MARK: Head and body

    var seenLook: DriveLook { DriveLook(lead.flatMap { AppModel.shared.flock?.duck($0.id) }?.live.head, within: reach) }
    func look(_ edit: (inout DriveLook) -> Void) {
        var look = head.held ?? seenLook
        edit(&look)
        head.change(look)
    }
    func straighten() {
        head.change(DriveLook())
        beak.change(0)
        if lead?.live.seat != true { pose.change(DrivePose()) }
    }

    // MARK: Sticks

    func left(_ thumb: CGPoint?) {
        let at = stick.shape(right: Double(thumb?.x ?? 0), up: Double(thumb?.y ?? 0))
        AppModel.shared.drive?.set(.init(x: at.up, y: -at.right), from: "walk")
    }
    func right(_ thumb: CGPoint?) {
        if looking {
            let at = stick.shape(right: Double(thumb?.x ?? 0), up: Double(thumb?.y ?? 0))
            look(CGPoint(x: at.right, y: at.up))
        } else { AppModel.shared.drive?.set(.init(turn: -stick.shape(Double(thumb?.x ?? 0))), from: "turn") }
    }
    /// Moves the head on while it is pushed. It stays where it is when the stick is let go.
    func look(_ push: CGPoint) {
        self.push = push
        guard push != .zero else { gaze?.cancel(); gaze = nil; return }
        guard gaze == nil else { return }
        let reach = reach
        var look = head.held ?? seenLook
        gaze = Task { [weak self] in
            var last = ContinuousClock.now
            while !Task.isCancelled, let self {
                let now = ContinuousClock.now, step = (now - last) / .seconds(1)
                last = now
                look.move(right: self.push.x, up: self.push.y, seconds: step, within: reach)
                self.head.change(look)
                try? await Task.sleep(for: .milliseconds(33))
            }
        }
    }
    /// One short step that ends by itself.
    func step(_ name: String) { AppModel.shared.send("combo", ["steps": [.string(name)]], to: \.free, quiet: true) }
}
