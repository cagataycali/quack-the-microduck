import Foundation
import os

/// What the speaker still has to play. The dashboard sends a reply faster than it is spoken, but the first pieces come
/// unevenly, so playing begins a moment after the first piece, and again after a gap.
/// The hardware pulls from its own thread; everything here is measured in samples, not by a clock.
public final class AudioPlayout: @unchecked Sendable {
    public let rate: Double
    private struct State {
        var pieces: [[Float]] = []
        var piece = 0, offset = 0, count = 0
        var playing = false
        var waited = 0
        /// Samples to gather before playing begins. Grows when the network stutters.
        var lead: Int
        /// Samples since the last sound came out of the speaker.
        var quiet: Int
        var level: Float = 0
    }
    private let state: OSAllocatedUnfairLock<State>
    private let shortest, longest: Int

    public init(rate: Double = 48000, lead: Double = 0.06) {
        self.rate = rate
        shortest = Int(rate * lead); longest = Int(rate * 0.24)
        state = OSAllocatedUnfairLock(initialState: State(lead: Int(rate * lead), quiet: Int(rate * 3600)))
    }

    public func push(_ samples: [Float]) {
        guard !samples.isEmpty else { return }
        state.withLock { s in
            // Played pieces are freed here and not on the hardware's thread.
            if s.piece > 0 { s.pieces.removeFirst(s.piece); s.piece = 0 }
            s.pieces.append(samples); s.count += samples.count
        }
    }
    /// Fills `out`, with silence where there is nothing to play.
    public func pull(_ out: UnsafeMutableBufferPointer<Float>) {
        guard let base = out.baseAddress else { return }
        state.withLockUnchecked { s in
            var filled = 0
            if !s.playing, s.count > 0 {
                // The end of a short reply may never fill the lead, so waiting that long is enough too.
                s.playing = s.count >= s.lead || s.waited >= s.lead
                s.waited += out.count
            }
            if s.playing {
                while filled < out.count, s.piece < s.pieces.count {
                    let n = min(out.count - filled, s.pieces[s.piece].count - s.offset)
                    s.pieces[s.piece].withUnsafeBufferPointer { (base + filled).update(from: $0.baseAddress! + s.offset, count: n) }
                    filled += n; s.offset += n; s.count -= n
                    if s.offset == s.pieces[s.piece].count { s.piece += 1; s.offset = 0 }
                }
                if s.count == 0 { s.playing = false; s.waited = 0 }
            }
            if filled < out.count { (base + filled).update(repeating: 0, count: out.count - filled) }
            if filled > 0 {
                // A short gap in the middle of speech was the network: gather more next time.
                if s.quiet > 0, s.quiet < Int(rate * 0.3) { s.lead = min(longest, s.lead * 2) }
                s.quiet = out.count - filled
            } else { s.quiet += out.count }
            var sum: Float = 0
            for i in 0..<filled { sum += base[i] * base[i] }
            s.level = out.count > 0 ? (sum / Float(out.count)).squareRoot() : 0
        }
    }
    /// Forgets what was not played yet, and returns how many seconds that was.
    @discardableResult
    public func flush() -> Double {
        state.withLock { s in
            let left = s.count
            // A few milliseconds fade out: cutting a wave in the middle clicks.
            var tail: [Float] = []
            let fade = Int(rate * 0.005)
            while s.playing, tail.count < fade, s.piece < s.pieces.count {
                tail.append(s.pieces[s.piece][s.offset] * (1 - Float(tail.count) / Float(fade)))
                s.offset += 1
                if s.offset == s.pieces[s.piece].count { s.piece += 1; s.offset = 0 }
            }
            s.pieces = tail.isEmpty ? [] : [tail]
            s.piece = 0; s.offset = 0; s.count = tail.count; s.waited = 0
            s.playing = !tail.isEmpty; s.lead = shortest
            return Double(left) / rate
        }
    }
    /// Seconds not played yet.
    public var unplayed: Double { state.withLock { Double($0.count) / rate } }
    /// Something is being said, or was until just now: the sound needs a moment to leave the room.
    public var speaking: Bool { state.withLock { $0.count > 0 || $0.quiet < Int(rate * 0.35) } }
    /// How loud the speaker is now, 0…1.
    public var level: Float { state.withLock { $0.level } }
}
