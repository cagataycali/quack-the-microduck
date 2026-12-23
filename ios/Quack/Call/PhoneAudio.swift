import AVFoundation
import os
import QuackKit
import UIKit

/// The phone's microphone and speaker, shared by a voice call and a live session. It is open exactly as long as somebody
/// uses it, and comes back by itself after Siri, a phone call, or headphones that come and go.
@MainActor @Observable
final class PhoneAudio {
    static let shared = PhoneAudio()

    enum Change { case held(String), back, failed(String) }
    struct User {
        /// Gets the microphone's sound and its sample rate, on the hardware's thread.
        var hear: @Sendable ([Float], Double) -> Void
        var speaker: AudioPlayout?
        var changed: (Change) -> Void
    }
    struct Trouble: LocalizedError {
        var errorDescription: String?
        /// Only the iPhone's Settings help.
        var denied = false
        static let denied = Trouble(errorDescription: "Quack may not use the microphone. Allow it in the iPhone's Settings.", denied: true)
    }
    /// Where the sound comes out.
    struct Route: Equatable {
        var name = "Speaker", symbol = "speaker.wave.2.fill"
        /// The phone's own loudspeaker or earpiece.
        var builtIn = true, loud = true
        /// Headphones or a car can be chosen too.
        var choices = false
    }

    private(set) var route = Route()
    /// The phone takes its own sound out of the microphone.
    private(set) var cancelsEcho = true
    /// Muted from outside, for example by pressing the stem of AirPods.
    @ObservationIgnored var onMute: ((Bool) -> Void)?

    @ObservationIgnored private var users: [String: User] = [:]
    @ObservationIgnored private let engine = Engine()
    @ObservationIgnored private var observers: [NSObjectProtocol] = []
    @ObservationIgnored private var repair: Task<Void, Never>?
    @ObservationIgnored private var watch: Task<Void, Never>?
    @ObservationIgnored private var held = false
    @ObservationIgnored private var loud = true

    /// How long a call waits for the microphone to come back, in seconds.
    private static let patience = 45.0

    // MARK: Use

    static var permission: AVAudioApplication.recordPermission { AVAudioApplication.shared.recordPermission }

    func open(_ name: String, _ user: User) async throws {
        guard await AVAudioApplication.requestRecordPermission() else { throw Trouble.denied }
        try Task.checkCancellation()
        let first = users.isEmpty
        users[name] = user
        engine.serve(Array(users.values))
        guard first else { return }
        do { cancelsEcho = try await engine.start(loud: loud) } catch {
            close(name)
            throw Self.explain(error)
        }
        guard !users.isEmpty else { return }
        held = false
        observe()
        look()
    }
    func close(_ name: String) {
        guard users.removeValue(forKey: name) != nil else { return }
        engine.serve(Array(users.values))
        guard users.isEmpty else { return }
        observers.forEach(NotificationCenter.default.removeObserver); observers = []
        repair?.cancel(); repair = nil
        watch?.cancel(); watch = nil
        held = false
        engine.stop()
    }
    /// Mutes in the system too, so AirPods and the orange dot agree with the app.
    func mute(_ muted: Bool) { try? AVAudioApplication.shared.setInputMuted(muted) }

    /// Loudspeaker or earpiece.
    func toggleSpeaker() {
        loud.toggle()
        try? AVAudioSession.sharedInstance().overrideOutputAudioPort(loud ? .speaker : .none)
        look()
    }

    private static func explain(_ error: Error) -> Trouble {
        if let error = error as? Trouble { return error }
        switch AVAudioSession.ErrorCode(rawValue: (error as NSError).code) {
        case .insufficientPriority, .cannotInterruptOthers, .cannotStartRecording, .isBusy, .siriIsRecording:
            return Trouble(errorDescription: "A phone call or another app is using the microphone. End it and try again.")
        default: return Trouble(errorDescription: "The microphone could not be opened. Close other apps that use it and try again.")
        }
    }

    // MARK: Whatever happens to the hardware

    private func observe() {
        let center = NotificationCenter.default
        func on(_ name: Notification.Name, _ body: @escaping @MainActor (Notification) -> Void) {
            observers.append(center.addObserver(forName: name, object: nil, queue: .main) { note in MainActor.assumeIsolated { body(note) } })
        }
        on(AVAudioSession.interruptionNotification) { [weak self] note in
            guard let self, let raw = note.userInfo?[AVAudioSessionInterruptionTypeKey] as? UInt else { return }
            if raw == AVAudioSession.InterruptionType.began.rawValue { self.hold() } else { self.reopen() }
        }
        on(.AVAudioEngineConfigurationChange) { [weak self] note in
            // An engine that was closed can still report a change. Only the running one counts.
            guard let self, self.engine.owns(note.object) else { return }
            self.settle()
        }
        on(AVAudioSession.routeChangeNotification) { [weak self] note in
            let why = (note.userInfo?[AVAudioSessionRouteChangeReasonKey] as? UInt).flatMap(AVAudioSession.RouteChangeReason.init)
            self?.rerouted(why)
        }
        on(AVAudioSession.mediaServicesWereResetNotification) { [weak self] _ in self?.reopen() }
        on(UIApplication.didBecomeActiveNotification) { [weak self] _ in
            // The end of an interruption is not always reported. Whoever opens the app wants to talk.
            if self?.held == true { self?.reopen() }
        }
        on(AVAudioApplication.inputMuteStateChangeNotification) { [weak self] note in
            if let muted = note.userInfo?[AVAudioApplication.muteStateKey] as? Bool { self?.onMute?(muted) }
        }
        watch = Task { [weak self] in
            var silent = 0
            while !Task.isCancelled {
                try? await Task.sleep(for: .seconds(1))
                guard let self, !Task.isCancelled else { return }
                if self.held || self.repair != nil || self.engine.silence < 4 { if self.engine.silence < 4 { silent = 0 }; continue }
                // It looks as if it runs, but nothing arrives.
                silent += 1
                if silent > 2 { return self.tell(.failed("No sound arrives from the microphone.")) }
                self.reopen()
            }
        }
    }
    private func tell(_ change: Change) { users.values.forEach { $0.changed(change) } }

    private func hold() {
        guard !users.isEmpty, !held else { return }
        held = true
        repair?.cancel()
        engine.pause()
        tell(.held("A phone call, Siri or another app is using the microphone."))
        repair = Task { [weak self] in
            try? await Task.sleep(for: .seconds(Self.patience))
            guard let self, !Task.isCancelled, self.held else { return }
            self.repair = nil
            self.tell(.failed("The microphone was needed elsewhere for too long."))
        }
    }
    /// A new route, and often the start itself, stops the engine. The same engine then only needs another start: a new one
    /// would report a change again, and the microphone would open and close for as long as the call lasts.
    private func settle() {
        guard !users.isEmpty, !held, repair == nil else { return }
        Task { [weak self] in
            // Once at once, so nothing said is lost, and once more when the hardware has settled.
            for wait in [0, 300] {
                try? await Task.sleep(for: .milliseconds(wait))
                guard let self, !self.users.isEmpty, !self.held, self.repair == nil else { return }
                guard await self.engine.resume() else { return self.reopen() }
            }
        }
    }
    private func reopen() {
        guard !users.isEmpty else { return }
        repair?.cancel()
        repair = Task { [weak self] in
            var wait = 0.3
            let limit = ContinuousClock.now + .seconds(Self.patience)
            while let self, !Task.isCancelled, !self.users.isEmpty {
                do {
                    let cancels = try await self.engine.start(loud: self.loud)
                    guard !Task.isCancelled else { return }
                    self.cancelsEcho = cancels
                    self.held = false; self.repair = nil
                    self.look()
                    return self.tell(.back)
                } catch {
                    guard !Task.isCancelled else { return }
                    if .now > limit { self.repair = nil; return self.tell(.failed(Self.explain(error).errorDescription!)) }
                }
                try? await Task.sleep(for: .seconds(wait))
                wait = min(5, wait * 2)
            }
        }
    }
    private func rerouted(_ why: AVAudioSession.RouteChangeReason?) {
        look()
        guard route.builtIn else { return }
        if why == .oldDeviceUnavailable || why == .newDeviceAvailable {
            // Without its headphones the call goes on where it was before them.
            if loud != route.loud { try? AVAudioSession.sharedInstance().overrideOutputAudioPort(loud ? .speaker : .none); look() }
        } else if why == .override { loud = route.loud }
    }
    private func look() {
        let session = AVAudioSession.sharedInstance()
        var new = Route()
        if let out = session.currentRoute.outputs.first {
            new.name = out.portName
            new.builtIn = false; new.loud = false
            switch out.portType {
            case .builtInSpeaker: new = Route()
            case .builtInReceiver: new = Route(name: "iPhone", symbol: "iphone.gen3", builtIn: true, loud: false)
            case .carAudio: new.symbol = "car.fill"
            case .headphones, .usbAudio: new.symbol = "headphones"
            case .bluetoothHFP, .bluetoothLE, .bluetoothA2DP: new.symbol = out.portName.localizedCaseInsensitiveContains("airpods") ? "airpods" : "headphones"
            default: new.symbol = "hifispeaker.fill"
            }
        }
        new.choices = (session.availableInputs ?? []).contains { $0.portType != .builtInMic } || !new.builtIn
        if new != route { route = new }
    }
}

/// AVAudioEngine and the audio session. Everything runs on one queue, because opening the hardware takes long enough to
/// make the screen stutter, and because a stop must never overtake a start.
private final class Engine: @unchecked Sendable {
    private let queue = DispatchQueue(label: "phone-audio", qos: .userInitiated)
    private var engine: AVAudioEngine? { didSet { let id = engine.map(ObjectIdentifier.init); current.withLock { $0 = id } } }
    private var rate = 0.0
    /// The running engine's identity, for threads other than the queue.
    private let current = OSAllocatedUnfairLock<ObjectIdentifier?>(initialState: nil)
    private let desk = Desk()
    private let log = Logger(subsystem: "Quack", category: "audio")

    func serve(_ users: [PhoneAudio.User]) { desk.set(users.map(\.hear), users.compactMap(\.speaker)) }
    /// Seconds since the microphone delivered anything.
    var silence: Double { desk.silence }
    func owns(_ object: Any?) -> Bool { current.withLock { $0 != nil && $0 == (object as? AVAudioEngine).map(ObjectIdentifier.init) } }
    /// Starts the same engine again after a change stopped it. False when it needs a new one.
    func resume() async -> Bool {
        await withCheckedContinuation { c in queue.async { c.resume(returning: self.again()) } }
    }
    private func again() -> Bool {
        guard let engine else { return false }
        // The tap keeps the sample rate it was made with.
        guard engine.inputNode.outputFormat(forBus: 0).sampleRate == rate else { return false }
        if engine.isRunning { return true }
        do { try engine.start() } catch { return false }
        log.notice("Microphone goes on after a change")
        return true
    }

    /// Opens the hardware and says whether it takes its own sound out of the microphone.
    func start(loud: Bool) async throws -> Bool {
        try await withCheckedThrowingContinuation { c in queue.async { c.resume(with: Result { try self.open(loud: loud) }) } }
    }
    /// Closes the hardware but keeps the session, during an interruption.
    func pause() { queue.async { self.close() } }
    func stop() {
        queue.async {
            self.close()
            try? AVAudioApplication.shared.setInputMuted(false)
            try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        }
    }

    private func open(loud: Bool) throws {
        close()
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.playAndRecord, mode: .voiceChat, options: [.allowBluetoothHFP])
        try? session.setPreferredIOBufferDuration(0.02)
        try session.setActive(true)
        // Without this iOS silences haptics while the microphone is on.
        try? session.setAllowHapticsAndSystemSoundsDuringRecording(true)
        if loud, session.currentRoute.outputs.first?.portType == .builtInReceiver { try? session.overrideOutputAudioPort(.speaker) }
        do { try run(cancelling: true) } catch {
            // Some hardware has no echo cancellation. The call then guards against its own echo.
            close()
            try run(cancelling: false)
        }
    }
    private func open(loud: Bool) throws -> Bool {
        try open(loud: loud) as Void
        return engine?.inputNode.isVoiceProcessingEnabled == true
    }
    private func run(cancelling: Bool) throws {
        let engine = AVAudioEngine(), desk = desk
        if cancelling { try engine.inputNode.setVoiceProcessingEnabled(true) }
        let sound = AVAudioFormat(standardFormatWithSampleRate: 48000, channels: 1)!
        let source = AVAudioSourceNode(format: sound) { _, _, frames, list in
            let buffers = UnsafeMutableAudioBufferListPointer(list)
            guard let raw = buffers[0].mData else { return noErr }
            desk.pull(UnsafeMutableBufferPointer(start: raw.assumingMemoryBound(to: Float.self), count: Int(frames)))
            return noErr
        }
        engine.attach(source)
        engine.connect(source, to: engine.mainMixerNode, format: sound)
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "silent") { engine.mainMixerNode.outputVolume = 0 }
        #endif
        // While something else holds the microphone its format is empty, and a tap on it would crash the app.
        let format = engine.inputNode.outputFormat(forBus: 0)
        guard format.sampleRate > 0, format.channelCount > 0 else {
            throw PhoneAudio.Trouble(errorDescription: "This device has no microphone that can be used now.")
        }
        engine.inputNode.installTap(onBus: 0, bufferSize: 1024, format: nil) { buffer, _ in
            guard let samples = buffer.floatChannelData?[0], buffer.frameLength > 0 else { return }
            // With echo cancellation there can be more channels. The first one is the cleaned voice.
            let step = buffer.stride
            let count = Int(buffer.frameLength)
            desk.hear(step == 1 ? Array(UnsafeBufferPointer(start: samples, count: count)) : (0..<count).map { samples[$0 * step] }, buffer.format.sampleRate)
        }
        self.engine = engine; rate = format.sampleRate
        desk.wake()
        engine.prepare()
        do { try engine.start() } catch { close(); throw error }
        log.notice("Microphone on at \(format.sampleRate, privacy: .public) Hz, echo cancellation \(cancelling, privacy: .public)")
    }
    private func close() {
        guard let engine else { return }
        engine.inputNode.removeTap(onBus: 0)
        engine.stop()
        self.engine = nil
        log.notice("Microphone off")
    }

    /// Hands sound to whoever uses it, on the hardware's threads.
    private final class Desk: @unchecked Sendable {
        private let ears = NSLock(), mouth = NSLock()
        private var hears: [@Sendable ([Float], Double) -> Void] = []
        private var speakers: [AudioPlayout] = []
        private var last = ContinuousClock.now
        func set(_ hears: [@Sendable ([Float], Double) -> Void], _ speakers: [AudioPlayout]) {
            ears.withLock { self.hears = hears }
            mouth.withLock { self.speakers = speakers }
        }
        var silence: Double { ears.withLock { (ContinuousClock.now - last) / .seconds(1) } }
        func wake() { ears.withLock { last = .now } }
        #if DEBUG
        /// The simulator often hears nothing. `-hum YES` talks for it.
        private let hums = UserDefaults.standard.bool(forKey: "hum")
        private var hummed = 0
        #endif
        func hear(_ heard: [Float], _ rate: Double) {
            var samples = heard
            #if DEBUG
            if hums {
                for i in samples.indices { let t = Double(hummed + i) / rate; samples[i] = Float(0.09 * sin(2 * .pi * 180 * t) * max(0, sin(2 * .pi * 0.35 * t)) * (0.6 + 0.4 * sin(2 * .pi * 4 * t))) }
                hummed += samples.count
            }
            #endif
            let all = ears.withLock { last = .now; return hears }
            all.forEach { $0(samples, rate) }
        }
        func pull(_ out: UnsafeMutableBufferPointer<Float>) {
            mouth.withLock { speakers.first }?.pull(out) ?? out.update(repeating: 0)
        }
    }
}
