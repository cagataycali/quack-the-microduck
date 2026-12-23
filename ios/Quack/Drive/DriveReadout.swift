import QuackKit
import SwiftUI

/// How fast the duck really goes beside what it was asked, and what held it back.
struct DriveReadout: View {
    var duck: Duck
    /// Metres a second at full stick.
    var speed: Double
    var body: some View {
        let does = duck.move?.applied ?? [], asked = duck.move?.requested ?? [], limits = duck.move?.limitedBy ?? []
        let going = length(does), wanted = length(asked), spin = does.count > 2 ? abs(does[2]) * 180 / .pi : 0
        HStack(spacing: 8) {
            Image(systemName: spin > 3 && going < 0.02 ? "arrow.triangle.2.circlepath" : "gauge.with.needle").foregroundStyle(Theme.green)
            if spin > 3, going < 0.02 {
                Text("\(Int(near: spin))° a second").contentTransition(.numericText())
            } else {
                HStack(spacing: 4) {
                    Text(going, format: .number.precision(.fractionLength(2))).fontWeight(.semibold).contentTransition(.numericText())
                    if wanted > going + 0.02 { Text("of \(wanted, format: .number.precision(.fractionLength(2)))").foregroundStyle(Theme.faint) }
                    Text("m/s").foregroundStyle(Theme.faint)
                }
            }
            if !limits.isEmpty {
                Text("held back by \(limits.map { $0.replacingOccurrences(of: "_", with: " ") }.joined(separator: ", "))").foregroundStyle(Theme.amberText).lineLimit(1)
            }
        }
        .font(.footnote).monospacedDigit()
        .padding(.horizontal, 12).frame(height: 32)
        .glassEffect(.regular, in: .capsule)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("It walks \(going, format: .number.precision(.fractionLength(2))) metres a second")
    }
    private func length(_ v: [Double]) -> Double { v.count > 1 ? hypot(v[0], v[1]) : 0 }
}
extension Duck {
    /// What it does on the walking stick, as shares of full speed to the right and up. Nil while it stands.
    func walks(_ speed: Double) -> CGPoint? {
        guard let v = live.move?.applied, v.count > 1, hypot(v[0], v[1]) > 0.01, speed > 0 else { return nil }
        let x = -v[1] / speed, y = v[0] / speed, much = max(1, hypot(x, y))
        return CGPoint(x: x / much, y: y / much)
    }
    /// What it does on the turning stick. A whole stick is one radian a second.
    var turns: CGPoint? {
        guard let v = live.move?.applied, v.count > 2, abs(v[2]) > 0.03 else { return nil }
        return CGPoint(x: min(1, max(-1, -v[2])), y: 0)
    }
}
