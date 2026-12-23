import QuackKit
import SwiftUI

/// The live Thinker: it watches and listens, and answers with a gesture and a line. Lives in `AppModel`.
/// It never starts again by itself, because every turn is paid and moves the duck.
@MainActor @Observable
final class LiveSession {
    enum State: Equatable { case off, connecting, on, ended(String) }
    private(set) var state = State.off
    /// The last thing the duck said, for the status bar and the Lock Screen.
    private(set) var line = ""
    var isOn: Bool { state == .on || state == .connecting }

    /// The duck of the running or the last session.
    private(set) var duck = ""
    private(set) var doing = LiveSessionLink.Doing.watching
    /// The newest last.
    private(set) var reactions: [LiveSessionReaction] = []
    private(set) var turn = 0
    private(set) var started: Date?
    /// The duck hears through its own microphone, and this phone's stays off.
    private(set) var duckListens = false
    /// How loud the phone's microphone is, 0…1.
    private(set) var level = 0.0
    /// Only the iPhone's Settings help.
    private(set) var denied = false
    /// The phone's camera while a simulated duck sees through it.
    private(set) var camera: PhoneCamera?
    var front = true { didSet { if front != oldValue { camera?.turn(front: front) } } }
    /// The live screen shows by itself why a session ended.
    @ObservationIgnored var isShown = false

    @ObservationIgnored private var link: LiveSessionLink?
    @ObservationIgnored private var jobs: [Task<Void, Never>] = []
    @ObservationIgnored private var activity: CallActivity?
    /// This session's name at the microphone. Every session has its own, so one that just ended cannot close the next one's.
    @ObservationIgnored private var ear = ""

    init() {
        CallActivity.clear(.live)
        NotificationCenter.default.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            // The dashboard asks for somebody who watches the duck before every gesture, so nobody watching ends it.
            MainActor.assumeIsolated { self?.finish("The live session ended, because Quack left the screen.") }
        }
    }

    func start(duck id: String, seconds: Int) {
        guard !isOn else { return }
        guard let flock = AppModel.shared.flock, let bird = flock.duck(id) else { state = .ended("Choose a duck first."); return }
        state = .connecting; doing = .watching; line = ""; reactions = []; turn = 0; started = nil; level = 0
        duck = id; denied = false; duckListens = false
        // Before the camera and the microphone open.
        jobs.append(Task { [weak self] in
            do { try await AppModel.shared.sharing { try await flock.api.permit(.live) } }
            catch { if !Task.isCancelled { self?.finish(error is CancellationError ? "" : error.localizedDescription) }; return }
            if !Task.isCancelled { self?.begin(id, seconds, flock) }
        })
    }
    private func begin(_ id: String, _ seconds: Int, _ flock: Flock) {
        guard let bird = flock.duck(id) else { return finish("That duck is gone.") }
        // The screen would lock in the middle of it, and that ends the session.
        UIApplication.shared.isIdleTimerDisabled = true
        // Other screens leave the sound setup alone while this is set. The duck's gestures make sounds of their own.
        AppModel.shared.awake.insert("live")
        activity = CallActivity(.live, duck: id, name: bird.name, line: "Connecting", battery: bird.battery)

        // A real duck has a camera of its own. A simulated one sees through this phone.
        let camera = bird.isReal ? nil : PhoneCamera()
        self.camera = camera
        camera?.onLost = { [weak self, weak camera] in if self?.camera === camera { self?.finish($0) } }
        let link = LiveSessionLink(picture: camera.map { camera in { camera.jpeg($0) } })
        self.link = link
        let ear = "live " + UUID().uuidString
        self.ear = ear
        link.isPresent = { UIApplication.shared.applicationState != .background }
        let listen = { [weak self] in
            do {
                try await PhoneAudio.shared.open(ear, .init(hear: { link.hear($0, rate: $1) }, speaker: nil) { change in
                    switch change {
                    case .held(let why), .failed(let why): self?.finish(why)
                    case .back: break
                    }
                })
            } catch {
                if self?.link === link { self?.denied = (error as? PhoneAudio.Trouble)?.denied == true }
                throw error
            }
            // Ended while the microphone opened.
            if self?.link !== link { PhoneAudio.shared.close(ear) }
        }
        // The dashboard says whether a real duck hears by itself, before this phone's microphone opens.
        if bird.isReal { link.openMicrophone = listen }

        let peer = flock.peer, epoch = bird.live.control.epoch
        jobs.append(Task { [weak self, front] in
            do {
                if let camera {
                    try await camera.start(front: front)
                    try await listen()
                }
            } catch {
                guard let self, self.link === link else { return }
                if (error as? PhoneCamera.Trouble)?.denied == true { self.denied = true }
                return self.finish(error.localizedDescription)
            }
            guard self?.link === link else { return }
            await link.run(LiveSessionStart(peer: peer, duck: id, epoch: epoch, seconds: seconds), over: flock.api.socket("/ws/thinker"))
            guard let self, self.link === link, case .ended(let reason) = link.state else { return }
            self.finish(reason)
        })
        jobs.append(Task { [weak self] in
            while !Task.isCancelled { self?.look(flock, peer); try? await Task.sleep(for: .milliseconds(100)) }
        })
    }
    func stop() { finish("") }

    /// Takes over what changed. Assigning only then keeps still screens still.
    private func look(_ flock: Flock, _ peer: String) {
        guard isOn, let link else { return }
        guard flock.connection == .open, flock.peer == peer else { return finish("The connection broke off. Start the live session again.") }
        guard let bird = flock.duck(duck), bird.live.control.armed else { return finish("The controls changed or expired.") }
        if link.state == .on, state != .on { state = .on; started = .now; duckListens = link.duckListens == true }
        if doing != link.doing { doing = link.doing }
        if turn != link.turn { turn = link.turn }
        if reactions.last != link.reactions.last { reactions = link.reactions; line = reactions.last?.message ?? "" }
        let loud = min(1, Double(link.level) * 8), smooth = max(loud, level * 0.7)
        let new = smooth < 0.02 ? 0 : smooth
        if level != new { level = new }
        activity?.update(line: state == .connecting ? "Connecting" : line.isEmpty ? "Watching and listening" : line, battery: bird.battery, speaking: false)
    }

    private func finish(_ reason: String) {
        guard isOn else { return }
        let link = link
        self.link = nil
        link?.end(reason)
        jobs.forEach { $0.cancel() }; jobs = []
        PhoneAudio.shared.close(ear)
        camera?.stop(); camera = nil
        UIApplication.shared.isIdleTimerDisabled = false
        level = 0; doing = .watching
        state = reason.isEmpty ? .off : .ended(reason)
        activity?.end(reason); activity = nil
        AppModel.shared.awake.remove("live")
        if !reason.isEmpty, !isShown { AppModel.shared.say(reason, bad: true) }
        // The app left the screen while this kept the link. Nothing needs it now.
        if UIApplication.shared.applicationState == .background, !AppModel.shared.keepsAwake { AppModel.shared.flock?.stop() }
    }
}
