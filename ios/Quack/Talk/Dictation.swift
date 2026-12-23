import AVFoundation
import QuackKit
import Speech
import SwiftUI

/// Turns speech into text for the message field, on the phone itself where it can.
@MainActor @Observable
final class Dictation {
    enum State: Equatable { case off, starting, on }
    private(set) var state = State.off { didSet { Self.isListening = state != .off } }
    /// The microphone is in use, so nothing else may change the audio setup.
    private(set) static var isListening = false
    /// Why it stopped, in words.
    var problem = ""
    /// The way out is in the Settings app.
    private(set) var refused = false
    /// How loud it is, 0…1.
    private(set) var level = 0.0

    @ObservationIgnored private var engine: AVAudioEngine?
    @ObservationIgnored private var request: SFSpeechAudioBufferRecognitionRequest?
    @ObservationIgnored private var task: SFSpeechRecognitionTask?
    @ObservationIgnored private var text = DictatedText()
    @ObservationIgnored private var write: (String) -> Void = { _ in }
    @ObservationIgnored private var observer: NSObjectProtocol?
    /// Rises with each start, so an answer from an earlier one is ignored.
    @ObservationIgnored private var turn = 0

    var isOn: Bool { state != .off }

    /// `names`: words the recognizer would not expect, such as the ducks' names.
    func start(after typed: String, names: [String], write: @escaping (String) -> Void) {
        guard state == .off else { return }
        state = .starting; problem = ""; refused = false
        text = DictatedText(after: typed); self.write = write
        turn += 1
        let mine = turn
        Task {
            guard await AVAudioApplication.requestRecordPermission() else { return end("Quack may not use the microphone.", refused: true) }
            guard await Self.allowed() else { return end("Quack may not turn speech into text.", refused: true) }
            guard turn == mine, state == .starting else { return }
            do { try listen(names, mine) } catch { end("The microphone is not available now.") }
        }
    }
    func stop() {
        guard state != .off else { return }
        turn += 1
        request?.endAudio(); task?.cancel()
        close(); state = .off
    }

    private func end(_ why: String, refused: Bool = false) { stop(); problem = why; self.refused = refused }

    private func listen(_ names: [String], _ mine: Int) throws {
        guard let recognizer = SFSpeechRecognizer() ?? SFSpeechRecognizer(locale: Locale(identifier: "en_US")), recognizer.isAvailable else {
            return end("Speech recognition is not available now.")
        }
        let request = SFSpeechAudioBufferRecognitionRequest()
        request.shouldReportPartialResults = true
        request.taskHint = .dictation
        request.addsPunctuation = true
        request.requiresOnDeviceRecognition = recognizer.supportsOnDeviceRecognition
        request.contextualStrings = names
        let session = AVAudioSession.sharedInstance()
        try session.setCategory(.record, mode: .default, options: .duckOthers)
        try? session.setAllowHapticsAndSystemSoundsDuringRecording(true)
        try session.setActive(true)
        let engine = AVAudioEngine()
        // Without a free microphone the format is empty, and a tap with it would crash.
        guard engine.inputNode.outputFormat(forBus: 0).sampleRate > 0 else { throw QuackError.refused("") }
        self.request = request; self.engine = engine
        Self.tap(engine.inputNode, into: request) { [weak self] level in Task { @MainActor in self?.level = level } }
        engine.prepare()
        try engine.start()
        task = Self.recognize(recognizer, request) { [weak self] words, final, failed in
            Task { @MainActor in self?.heard(words, final: final, failed: failed, mine) }
        }
        // A phone call or headphones that come out end it. A tap starts it again.
        observer = NotificationCenter.default.addObserver(forName: AVAudioSession.interruptionNotification, object: nil, queue: .main) { [weak self] _ in
            MainActor.assumeIsolated { self?.stop() }
        }
        state = .on
    }
    private func heard(_ words: String?, final: Bool, failed: Bool, _ mine: Int) {
        guard turn == mine else { return }
        if let words { text.hear(words, final: final); write(text.text) }
        if failed { stop() }
    }
    private func close() {
        engine?.inputNode.removeTap(onBus: 0); engine?.stop()
        if engine != nil { try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation) }
        engine = nil; request = nil; task = nil; level = 0
        if let observer { NotificationCenter.default.removeObserver(observer) }
        observer = nil
    }

    // These call back on other threads, so they must not belong to the main actor.
    nonisolated private static func allowed() async -> Bool {
        await withCheckedContinuation { c in SFSpeechRecognizer.requestAuthorization { c.resume(returning: $0 == .authorized) } }
    }
    nonisolated private static func recognize(_ recognizer: SFSpeechRecognizer, _ request: SFSpeechRecognitionRequest,
                                              _ report: @escaping @Sendable (String?, Bool, Bool) -> Void) -> SFSpeechRecognitionTask {
        recognizer.recognitionTask(with: request) { result, error in
            // On the phone a pause ends a sentence without `isFinal`; the metadata gives it away.
            let final = result.map { $0.isFinal || $0.speechRecognitionMetadata != nil } ?? false
            report(result?.bestTranscription.formattedString, final, error != nil || result?.isFinal == true)
        }
    }
    nonisolated private static func tap(_ input: AVAudioInputNode, into request: SFSpeechAudioBufferRecognitionRequest, _ report: @escaping @Sendable (Double) -> Void) {
        input.installTap(onBus: 0, bufferSize: 2048, format: input.outputFormat(forBus: 0)) { buffer, _ in
            request.append(buffer)
            guard let samples = buffer.floatChannelData?[0], buffer.frameLength > 0 else { return }
            var sum: Float = 0
            for i in 0..<Int(buffer.frameLength) { sum += samples[i] * samples[i] }
            let loud = 20 * log10(max(1e-6, (sum / Float(buffer.frameLength)).squareRoot()))
            report(Double(max(0, min(1, (loud + 50) / 40))))
        }
    }
}
