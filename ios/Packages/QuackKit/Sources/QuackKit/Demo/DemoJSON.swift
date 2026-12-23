import Foundation

/// Reading and writing JSON without Codable. The demo writes fifteen states a second, and this is many times quicker.
extension JSON {
    init?(parsing data: Data) {
        guard let any = try? JSONSerialization.jsonObject(with: data, options: .fragmentsAllowed) else { return nil }
        self.init(any)
    }
    private init(_ any: Any) {
        switch any {
        case let v as String: self = .string(v)
        case let v as NSNumber: self = CFGetTypeID(v) == CFBooleanGetTypeID() ? .bool(v.boolValue) : .number(v.doubleValue)
        case let v as [Any]: self = .array(v.map(JSON.init))
        case let v as [String: Any]: self = .object(v.mapValues(JSON.init))
        default: self = .null
        }
    }

    var compact: String { var s = ""; s.reserveCapacity(512); write(to: &s); return s }

    private func write(to s: inout String) {
        switch self {
        case .null: s += "null"
        case .bool(let v): s += v ? "true" : "false"
        case .number(let v):
            if !v.isFinite { s += "null" } else if v == v.rounded(), abs(v) < 1e15 { s += String(Int64(v)) } else { s += "\(v)" }
        case .string(let v): JSON.quote(v, to: &s)
        case .array(let v):
            s += "["
            for (i, one) in v.enumerated() { if i > 0 { s += "," }; one.write(to: &s) }
            s += "]"
        case .object(let v):
            s += "{"
            var first = true
            for (key, one) in v { if !first { s += "," }; first = false; JSON.quote(key, to: &s); s += ":"; one.write(to: &s) }
            s += "}"
        }
    }
    private static func quote(_ v: String, to s: inout String) {
        s += "\""
        if v.utf8.allSatisfy({ $0 >= 32 && $0 != 34 && $0 != 92 }) { s += v } else {
            for u in v.unicodeScalars {
                switch u {
                case "\"": s += "\\\""
                case "\\": s += "\\\\"
                case "\n": s += "\\n"
                default: if u.value < 32 { s += String(format: "\\u%04x", u.value) } else { s.unicodeScalars.append(u) }
                }
            }
        }
        s += "\""
    }

    /// Four decimals, as the dashboard rounds its readings.
    static func reading(_ v: Double) -> JSON { .number((v * 10_000).rounded() / 10_000) }
    static func readings(_ v: [Double]) -> JSON { .array(v.map(reading)) }
    static func maybe(_ v: String?) -> JSON { v.map(JSON.string) ?? .null }
    static func maybe(_ v: Double?) -> JSON { v.map(reading) ?? .null }
    static func strings(_ v: some Sequence<String>) -> JSON { .array(v.map(JSON.string)) }
    /// This object with more or newer fields.
    func with(_ more: [String: JSON]) -> JSON { .object((object ?? [:]).merging(more) { $1 }) }
    /// Two spaces for each level, as the dashboard writes a tool's input.
    var pretty: String { pretty("") }
    private func pretty(_ edge: String) -> String {
        let inner = edge + "  "
        switch self {
        case .array(let all) where !all.isEmpty: return "[\n" + all.map { inner + $0.pretty(inner) }.joined(separator: ",\n") + "\n\(edge)]"
        case .object(let all) where !all.isEmpty: return "{\n" + all.sorted { $0.key < $1.key }.map { inner + JSON.string($0.key).compact + ": " + $0.value.pretty(inner) }.joined(separator: ",\n") + "\n\(edge)}"
        default: return compact
        }
    }
}

/// Random numbers that are the same in every run, so screenshots can be repeated.
struct DemoRandom: RandomNumberGenerator {
    var state: UInt64
    init(seed: UInt64) { state = seed &* 0x9E37_79B9_7F4A_7C15 | 1 }
    mutating func next() -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }
    mutating func key(_ prefix: String = "") -> String { prefix + String(format: "%016llx", next()) }
}
