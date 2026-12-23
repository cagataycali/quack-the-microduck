import Accelerate
import Foundation

/// Sound as the dashboard wants it: signed 16-bit little-endian, one channel.
public enum AudioPCM {
    public static func data(_ samples: [Float]) -> Data {
        var out = [Int16](repeating: 0, count: samples.count)
        for i in samples.indices {
            let v = samples[i]
            // A broken sample from the hardware must not become a loud crack, or a crash.
            out[i] = v.isFinite ? Int16(max(-1, min(1, v)) * 32767).littleEndian : 0
        }
        return out.withUnsafeBytes { Data($0) }
    }
    public static func samples(_ data: Data) -> [Float] {
        let count = data.count / 2
        var out = [Float](repeating: 0, count: count)
        data.withUnsafeBytes { raw in
            for i in 0..<count { out[i] = Float(Int16(littleEndian: raw.loadUnaligned(fromByteOffset: i * 2, as: Int16.self))) / 32768 }
        }
        return out
    }
    /// How loud it is, 0…1 (root mean square).
    public static func level(_ samples: [Float]) -> Float {
        guard !samples.isEmpty else { return 0 }
        let level = vDSP.rootMeanSquare(samples)
        return level.isFinite ? level : 0
    }
    /// Pieces of at most `limit` bytes, never cutting a sample in two.
    public static func split(_ data: Data, limit: Int) -> [Data] {
        let step = max(2, limit & ~1)
        return stride(from: data.startIndex, to: data.endIndex, by: step).map { Data(data[$0..<min($0 + step, data.endIndex)]) }
    }
}

/// Changes the sample rate of a stream, piece by piece and without a click where the pieces meet.
/// A windowed sinc: simple averaging would fold hiss into the voice, which speech models hear.
public struct AudioResampler: Sendable {
    public let from, to: Double
    private static let phases = 256
    private let step: Double
    private let half: Int
    /// For every phase between two samples, the weight of each sample around it.
    private let weights: [Float]
    private var rest: [Float]
    private var at: Double

    public init(from: Double, to: Double) {
        self.from = from; self.to = to
        step = from / to
        guard from != to else { half = 0; weights = []; rest = []; at = 0; return }
        let pass = min(1, to / from) * 0.94
        let half = Int((14 / min(1, to / from)).rounded(.up))
        self.half = half
        var weights: [Float] = []
        weights.reserveCapacity((Self.phases + 1) * 2 * half)
        for phase in 0...Self.phases {
            let shift = Double(phase) / Double(Self.phases)
            var row: [Double] = (0..<2 * half).map { tap in
                let x = Double(tap - half + 1) - shift
                let sinc = x == 0 ? 1 : sin(.pi * x * pass) / (.pi * x * pass)
                let edge = x / Double(half)
                return abs(edge) >= 1 ? 0 : sinc * (0.42 + 0.5 * cos(.pi * edge) + 0.08 * cos(2 * .pi * edge))
            }
            let sum = row.reduce(0, +)
            row = row.map { $0 / sum }
            weights += row.map(Float.init)
        }
        self.weights = weights
        rest = [Float](repeating: 0, count: half - 1)
        at = Double(half - 1)
    }

    public mutating func callAsFunction(_ input: [Float]) -> [Float] {
        guard from != to else { return input }
        rest += input
        let taps = 2 * half
        var out: [Float] = []
        out.reserveCapacity(Int(Double(input.count) / step) + 2)
        rest.withUnsafeBufferPointer { samples in
            weights.withUnsafeBufferPointer { weights in
                while Int(at) + half < samples.count {
                    let whole = Int(at), exact = (at - Double(whole)) * Double(Self.phases)
                    let phase = min(Self.phases - 1, Int(exact)), mix = Float(exact - Double(phase))
                    var low: Float = 0, high: Float = 0
                    let around = samples.baseAddress! + (whole - half + 1)
                    vDSP_dotpr(around, 1, weights.baseAddress! + phase * taps, 1, &low, vDSP_Length(taps))
                    vDSP_dotpr(around, 1, weights.baseAddress! + (phase + 1) * taps, 1, &high, vDSP_Length(taps))
                    out.append(low + (high - low) * mix)
                    at += step
                }
            }
        }
        // Keep what the next sample still needs.
        let used = min(max(0, Int(at) - half + 1), rest.count)
        rest.removeFirst(used)
        at -= Double(used)
        return out
    }
}
