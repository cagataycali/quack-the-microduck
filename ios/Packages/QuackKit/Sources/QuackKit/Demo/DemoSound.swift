import Foundation

/// Soft quacks and voices, made from sine waves, so the demo has sound without any recordings.
enum DemoSound {
    static let rate = 24_000.0

    /// A quack is a few harmonics that glide down, with a little growl. `notes` are pitch, start and length.
    static func tones(_ notes: [(hz: Double, to: Double, at: Double, long: Double)], volume: Double = 0.22) -> [Int16] {
        let seconds = (notes.map { $0.at + $0.long }.max() ?? 0) + 0.05
        var out = [Double](repeating: 0, count: Int(seconds * rate))
        for note in notes {
            var phase = 0.0
            let first = Int(note.at * rate), n = Int(note.long * rate)
            for i in 0..<n where first + i < out.count {
                let t = Double(i) / Double(n), hz = note.hz + (note.to - note.hz) * t
                phase += 2 * .pi * hz / rate
                let shape = min(1, t * 12) * pow(1 - t, 0.8), growl = 1 + 0.25 * sin(2 * .pi * 38 * Double(i) / rate)
                out[first + i] += shape * growl * (sin(phase) + 0.5 * sin(2 * phase) + 0.28 * sin(3 * phase) + 0.12 * sin(5 * phase))
            }
        }
        return out.map { Int16(max(-1, min(1, $0 * volume)) * 32_000) }
    }
    static func notes(_ name: String, _ variant: Int = 0) -> [(hz: Double, to: Double, at: Double, long: Double)] {
        let up = variant == 0 ? 1.0 : 1.07
        switch name {
        case "greet": return [(420 * up, 520 * up, 0, 0.13), (560 * up, 430 * up, 0.17, 0.22)]
        case "chirp": return [(880 * up, 1250 * up, 0, 0.09), (1000 * up, 1350 * up, 0.12, 0.1)]
        case "coo": return [(330 * up, 270 * up, 0, 0.5)]
        case "inquire": return [(430 * up, 400 * up, 0, 0.12), (430 * up, 680 * up, 0.15, 0.24)]
        case "peck": return [(620 * up, 400 * up, 0, 0.05), (620 * up, 400 * up, 0.12, 0.05), (640 * up, 400 * up, 0.24, 0.05)]
        case "bwep": return [(300 * up, 720 * up, 0, 0.16)]
        case "wheee": return [(500 * up, 1100 * up, 0, 0.45), (1100 * up, 900 * up, 0.42, 0.35)]
        case "alarm": return [(700, 640, 0, 0.16), (700, 640, 0.22, 0.16), (700, 640, 0.44, 0.16)]
        case "sad", "devastated": return [(420, 330, 0, 0.35), (380, 270, 0.45, 0.5), (330, 220, 1.1, 0.7)]
        case "angry", "defiant": return [(360, 260, 0, 0.18), (380, 250, 0.26, 0.2), (400, 240, 0.54, 0.3)]
        case "laugh", "excited": return (0..<6).map { (520 + Double($0 % 2) * 90, 400, Double($0) * 0.16, 0.12) }
        default: return [(440, 540, 0, 0.14), (520, 430, 0.22, 0.2)]
        }
    }
    static func bytes(_ samples: [Int16]) -> Data { samples.withUnsafeBufferPointer { Data(buffer: $0) } }
    static func wav(_ name: String, variant: Int) -> Data {
        let sound = bytes(tones(notes(name, variant)))
        var out = Data()
        func put(_ text: String) { out.append(Data(text.utf8)) }
        func put(_ v: UInt32) { withUnsafeBytes(of: v.littleEndian) { out.append(contentsOf: $0) } }
        func put(_ v: UInt16) { withUnsafeBytes(of: v.littleEndian) { out.append(contentsOf: $0) } }
        put("RIFF"); put(UInt32(36 + sound.count)); put("WAVEfmt "); put(UInt32(16)); put(UInt16(1)); put(UInt16(1))
        put(UInt32(rate)); put(UInt32(rate * 2)); put(UInt16(2)); put(UInt16(16)); put("data"); put(UInt32(sound.count))
        return out + sound
    }
}
