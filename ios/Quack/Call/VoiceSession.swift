import QuackKit
import SwiftUI

/// A voice call with the agent, through this phone or a duck's own microphone and speaker. Lives in `AppModel`, so it goes
/// on while other screens are open and, through this phone, while it is locked.
@MainActor @Observable
final class VoiceSession {
    enum State: Equatable { case off, connecting, on, ended(String) }
    enum Through: Hashable { case phone, duck(String) }
    enum Speaker { case nobody, person, duck }

    private(set) var state = State.off
    /// The last thing said, for the status bar and the Lock Screen.
    private(set) var line = ""
    var muted = false { didSet { if muted != oldValue { sound?.muted = muted; PhoneAudio.shared.mute(muted) } } }
    var isOn: Bool { state == .on || state == .connecting }

    /// Whose microphone and speaker the running or the next call uses.
    var through = Through.phone
    /// What the call waits for, in words. Empty while people can talk.
    private(set) var waiting = ""
    private(set) var captions = VoiceCaptions()
    private(set) var speaker = Speaker.nobody
    /// How loud whoever speaks is, 0…1.
    private(set) var level = 0.0
    private(set) var started: Date?
    /// The call ended because this phone may not use its microphone.
    private(set) var denied = false
    /// The call screen shows by itself why a call ended.
    @ObservationIgnored var isShown = false

    @ObservationIgnored private var sound: VoiceLine?
    @ObservationIgnored private var call: VoiceCall?
    @ObservationIgnored private var duckCall: VoiceDuckCall?
    @ObservationIgnored private var jobs: [Task<Void, Never>] = []
    @ObservationIgnored private var activity: CallActivity?
    @ObservationIgnored private var held = ""
    @ObservationIgnored private var lastSpeech = ContinuousClock.now

    init() {
        CallActivity.clear(.call)
        NotificationCenter.default.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated {
                // Nothing keeps the app running then, and the dashboard hangs up when this phone leaves.
                guard let self, self.duckCall != nil else { return }
                self.finish("A call through the duck needs Quack open on this phone.")
            }
        }
    }

    func start() { start(through: through) }
    func start(through way: Through) {
        guard !isOn else { return }
        guard let flock = AppModel.shared.flock else { state = .ended("Pair Quack with your dashboard first."); return }
        through = way
        state = .connecting; waiting = "Calling"; line = ""; captions = VoiceCaptions(); started = nil; denied = false; held = ""
        speaker = .nobody; level = 0
        // Before the microphone opens.
        jobs.append(Task { [weak self] in
            do { try await AppModel.shared.sharing { try await flock.api.permit(.voice) } }
            catch { if !Task.isCancelled { self?.finish(error is CancellationError ? "" : error.localizedDescription) }; return }
            if !Task.isCancelled { self?.dial(way, flock) }
        })
    }
    private func dial(_ way: Through, _ flock: Flock) {
        let duck: Duck? = if case .duck(let id) = way { flock.duck(id) } else { flock.focus ?? (flock.targets.count == 1 ? flock.targets.first : nil) }
        activity = CallActivity(.call, duck: duck?.id ?? "", name: duck?.name ?? "The flock", line: "Calling", battery: duck?.battery)
        switch way {
        case .phone: callHere(flock)
        case .duck(let id): callThere(id, flock)
        }
        jobs.append(Task { [weak self] in
            while !Task.isCancelled { self?.look(flock, duck?.id); try? await Task.sleep(for: .milliseconds(66)) }
        })
    }
    func stop() { finish("") }
    /// Stops the duck in the middle of what it says.
    func interrupt() { sound?.interrupt() }

    // MARK: Through this phone

    private func callHere(_ flock: Flock) {
        AppModel.shared.awake.insert("call")
        let sound = VoiceLine()
        sound.muted = muted
        let call = VoiceCall(line: sound, alive: { [weak flock] in flock?.connection == .open && flock?.peer == $0 }) { [weak flock] in
            guard let flock, AppModel.shared.flock === flock else { return .give(up: "The call ended with the change of the dashboard.") }
            if flock.connection == .signedOut { return .give(up: QuackError.signedOut.errorDescription!) }
            guard flock.connection == .open, !flock.peer.isEmpty else { return .wait }
            return .call(peer: flock.peer, socket: flock.api.socket("/ws/voice"))
        }
        self.sound = sound; self.call = call
        jobs.append(Task { [weak self] in
            // The microphone comes first: without it nobody should pay for a call.
            do {
                try await PhoneAudio.shared.open("call", .init(hear: { sound.hear($0, rate: $1) }, speaker: sound.speaker) { [weak self] in self?.changed($0) })
            } catch {
                guard let self, self.call === call else { return }
                self.denied = (error as? PhoneAudio.Trouble)?.denied == true
                return self.finish(error.localizedDescription)
            }
            // Hung up while the microphone opened.
            guard let self, self.call === call else { return }
            sound.cancelsEcho = PhoneAudio.shared.cancelsEcho
            PhoneAudio.shared.onMute = { [weak self] in self?.muted = $0 }
            if self.muted { PhoneAudio.shared.mute(true) }
            await call.run()
            guard self.call === call, case .ended(let reason) = call.state else { return }
            self.finish(reason)
        })
    }
    private func changed(_ change: PhoneAudio.Change) {
        switch change {
        case .held(let why):
            held = why
            // What the duck still wanted to say was not heard.
            sound?.interrupt()
        case .back: held = ""; sound?.cancelsEcho = PhoneAudio.shared.cancelsEcho
        case .failed(let why): finish(why)
        }
    }

    // MARK: Through the duck

    private func callThere(_ id: String, _ flock: Flock) {
        let call = VoiceDuckCall(id, on: flock)
        duckCall = call
        jobs.append(Task { [weak self] in
            await call.run()
            guard let self, self.duckCall === call, case .ended(let reason) = call.state else { return }
            self.finish(reason)
        })
    }

    // MARK: Both

    /// Takes over what changed. Assigning only then keeps still screens still.
    private func look(_ flock: Flock, _ duck: String?) {
        guard isOn, let now = call?.state ?? duckCall?.state else { return }
        let words = call?.captions ?? duckCall!.captions
        if words != captions { captions = words; line = words.last }
        var wait = held
        switch now {
        case .on: if state != .on { state = .on; started = started ?? .now }
        case .connecting: wait = held.isEmpty ? "Calling" : held
        case .reconnecting: wait = held.isEmpty ? (duckCall == nil ? "Reconnecting" : "Waiting for the duck's microphone") : held; if state != .connecting { state = .connecting }
        case .ended: return
        }
        if waiting != wait { waiting = wait }
        if let sound {
            let duckNow = sound.speaker.level, mine = sound.level
            let new: Speaker = duckNow > 0.004 || sound.speaker.unplayed > 0 ? .duck : mine > 0.02 ? .person : .nobody
            // Pauses between words are part of talking.
            if new != .nobody { lastSpeech = .now }
            if new != speaker, new != .nobody || .now - lastSpeech > .milliseconds(500) { speaker = new }
            let loud = Self.loudness(speaker == .duck ? duckNow : mine)
            let smooth = max(loud, level * 0.78)
            level = smooth < 0.01 ? 0 : smooth
        }
        let bird = duck.flatMap(flock.duck)
        activity?.update(line: waiting.isEmpty ? (line.isEmpty ? "Listening" : line) : waiting, battery: bird?.battery, speaking: speaker == .duck)
    }
    /// Loudness as the ear hears it: −50 dB is nothing, −10 dB is full.
    private static func loudness(_ level: Float) -> Double { min(1, max(0, (20 * log10(Double(max(level, 1e-6))) + 50) / 40)) }

    private func finish(_ reason: String) {
        guard isOn else { return }
        call?.end(reason); duckCall?.end(reason)
        if let words = call?.captions ?? duckCall?.captions { captions = words }
        jobs.forEach { $0.cancel() }; jobs = []
        let wasHere = call != nil
        call = nil; duckCall = nil; sound = nil
        if wasHere { PhoneAudio.shared.onMute = nil; PhoneAudio.shared.close("call") }
        muted = false; waiting = ""; speaker = .nobody; level = 0
        state = reason.isEmpty ? .off : .ended(reason)
        activity?.end(reason); activity = nil
        AppModel.shared.awake.remove("call")
        if !reason.isEmpty, !isShown { AppModel.shared.say(reason, bad: true) }
        // Nothing else needs the link once the call is over and the app is out of sight.
        if UIApplication.shared.applicationState == .background, !AppModel.shared.keepsAwake { AppModel.shared.flock?.stop() }
    }
}
