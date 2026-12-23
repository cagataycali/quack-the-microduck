import Foundation
import Testing
@testable import QuackKit

/// A pure note, as `count` samples from `offset`.
func hum(_ count: Int, rate: Double, volume: Float = 0.5, hz: Double = 440, offset: Int = 0) -> [Float] {
    (0..<count).map { volume * Float(sin(2 * .pi * hz * Double($0 + offset) / rate)) }
}
/// What the speaker plays next.
func speakerPlays(_ speaker: AudioPlayout, _ count: Int) -> [Float] {
    var out = [Float](repeating: 9, count: count)
    out.withUnsafeMutableBufferPointer { speaker.pull($0) }
    return out
}

@Suite struct AudioTests {
    @Test(arguments: [(48000.0, 24000.0), (48000, 16000), (44100, 24000), (44100, 16000), (16000, 24000), (8000, 24000), (24000, 48000), (24000, 24000)])
    func resamplingKeepsTimePitchAndLevel(from: Double, to: Double) {
        var convert = AudioResampler(from: from, to: to), out: [Float] = []
        for i in stride(from: 0, to: Int(from), by: 1024) { out += convert(hum(1024, rate: from, offset: i)) }
        let seconds = (from / 1024).rounded(.up) * 1024 / from
        #expect(abs(Double(out.count) - to * seconds) < 32 * max(1, to / from))
        let crossings = zip(out, out.dropFirst()).filter { $0 < 0 && $1 >= 0 }.count
        #expect(abs(Double(crossings) - 440 * seconds) < 3)
        // Leave out the first moment, where the note itself begins with a step.
        let middle = out.dropFirst(200).dropLast(200)
        #expect(middle.max()! > 0.49 && middle.max()! < 0.51)
        // No click where pieces meet: a note this low never jumps from one sample to the next.
        let jump = zip(middle, middle.dropFirst()).map { abs($0 - $1) }.max()!
        #expect(Double(jump) < 0.5 * 2 * .pi * 440 / to * 1.05)
    }
    @Test func resamplingKeepsHissOut() {
        // 15 kHz cannot exist at 16 kHz; averaging would turn it into a whistle at 1 kHz.
        var convert = AudioResampler(from: 48000, to: 16000)
        let out = convert(hum(48000, rate: 48000, hz: 15000)).dropFirst(200)
        #expect(AudioPCM.level(Array(out)) < 0.002)
    }
    @Test func pcm() {
        #expect(AudioPCM.samples(AudioPCM.data([0, 0.5, 2, -2, .nan])).map { ($0 * 100).rounded() } == [0, 50, 100, -100, 0])
        #expect(AudioPCM.data([1]) == Data([0xFF, 0x7F]))
        let pieces = AudioPCM.split(Data(repeating: 1, count: 10_001).dropFirst(), limit: 4097)
        #expect(pieces.map(\.count) == [4096, 4096, 1808] && AudioPCM.split(Data(), limit: 4096).isEmpty)
        #expect(AudioPCM.level([]) == 0 && abs(AudioPCM.level(hum(48000, rate: 48000)) - 0.3535) < 0.001)
    }
    @Test func playoutGathersThenPlaysEverythingInOrder() {
        let speaker = AudioPlayout(rate: 1000, lead: 0.05)
        #expect(!speaker.speaking && speakerPlays(speaker, 10).allSatisfy { $0 == 0 })
        let sound = (1...100).map(Float.init)
        speaker.push(Array(sound[0..<30]))
        #expect(speakerPlays(speaker, 20).allSatisfy { $0 == 0 }, "30 ms are too few to begin")
        speaker.push(Array(sound[30..<100]))
        #expect(abs(speaker.unplayed - 0.1) < 1e-9 && speaker.speaking)
        #expect(speakerPlays(speaker, 70) == Array(sound[0..<70]) && speaker.level > 0)
        #expect(speakerPlays(speaker, 70) == Array(sound[70..<100]) + [Float](repeating: 0, count: 40))
        #expect(speaker.unplayed == 0 && speaker.speaking, "The room still hears the end")
        _ = speakerPlays(speaker, 400)
        #expect(!speaker.speaking && speaker.level == 0)
    }
    @Test func aShortReplyIsNotHeldBack() {
        let speaker = AudioPlayout(rate: 1000, lead: 0.05)
        speaker.push([1, 2, 3])
        let out = (0..<5).flatMap { _ in speakerPlays(speaker, 20) }
        #expect(out.filter { $0 != 0 } == [1, 2, 3])
    }
    @Test func aStutterMakesItGatherMore() {
        let speaker = AudioPlayout(rate: 1000, lead: 0.05)
        let piece = [Float](repeating: 1, count: 60)
        speaker.push(piece); _ = speakerPlays(speaker, 100); speaker.push(piece)
        #expect(speakerPlays(speaker, 20).contains(1), "The first gap is still short")
        _ = speakerPlays(speaker, 100)
        speaker.push(piece)
        #expect(!speakerPlays(speaker, 20).contains(1), "After a stutter 60 ms are too few")
    }
    @Test func flushStopsAtOnceWithoutAClick() {
        let speaker = AudioPlayout(rate: 48000)
        speaker.push([Float](repeating: 0.5, count: 48000))
        _ = speakerPlays(speaker, 12000)
        #expect(abs(speaker.flush() - 0.75) < 1e-9)
        let after = speakerPlays(speaker, 1000)
        #expect(after[0] == 0.5 && after[239] < 0.01 && after[240...].allSatisfy { $0 == 0 })
        #expect(zip(after, after.dropFirst()).allSatisfy { abs($0 - $1) < 0.01 })
        #expect(speaker.flush() == 0)
    }
    @Test func echoGuard() {
        // The same cases as the dashboard's own test.
        var guardian = EchoGuard()
        func say(_ volume: Float, _ speaking: Bool) -> EchoGuard.Verdict {
            guardian.check(level: AudioPCM.level(hum(1024, rate: 48000, volume: volume)), seconds: 1024 / 48000, speaking: speaking)
        }
        #expect(say(0.4, false) == .open)
        for _ in 0..<100 { #expect(say(0.08, true) == .echo) }
        let heard = (0..<20).map { _ in say(0.5, true) }
        #expect(heard.first == .echo && heard.filter { $0 == .interrupt }.count == 1 && heard.last == .open)
        #expect(say(0.08, false) == .open && say(0.08, true) == .echo)
        guardian = EchoGuard(cancelled: true)
        for _ in 0..<100 { #expect(say(0.01, true) == .open) }
        #expect((0..<20).map { _ in say(0.3, true) }.filter { $0 == .interrupt }.count == 1)
    }
    @Test func outboxKeepsOrderAndLetsUrgentGoFirst() async {
        let box = AudioOutbox()
        box.put(.text("a")); box.put(.data(Data([1, 2]))); box.put(.text("now"), urgent: true)
        #expect(box.bytes == 6)
        #expect(await box.next() == .text("now")); #expect(await box.next() == .text("a")); #expect(await box.next() == .data(Data([1, 2])))
        #expect(box.bytes == 0)
        async let later = box.next()
        try? await Task.sleep(for: .milliseconds(20))
        box.put(.text("late"))
        #expect(await later == .text("late"))
        async let last = box.next()
        try? await Task.sleep(for: .milliseconds(20))
        box.close()
        #expect(await last == nil); box.put(.text("x")); #expect(await box.next() == nil)
    }
}
