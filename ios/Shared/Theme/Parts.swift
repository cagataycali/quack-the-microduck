import QuackKit
import SwiftUI

/// A battery with its level, green, amber under 30 and red under 15.
struct BatteryLabel: View {
    var percent: Int?
    var body: some View {
        if let percent {
            Label("\(percent)%", systemImage: symbol(percent))
                .foregroundStyle(percent < 15 ? Theme.stop : percent < 30 ? Theme.amberText : Theme.sub)
                .monospacedDigit()
                .accessibilityLabel("Battery \(percent) percent")
        }
    }
    private func symbol(_ p: Int) -> String { p < 13 ? "battery.0percent" : p < 38 ? "battery.25percent" : p < 63 ? "battery.50percent" : p < 88 ? "battery.75percent" : "battery.100percent" }
}
/// A coloured dot for online, offline or needs a look.
struct StatusDot: View {
    var online: Bool
    var warn = false
    var body: some View {
        Circle().fill(!online ? Theme.sub.opacity(0.5) : warn ? Theme.amber : Theme.green).frame(width: 8, height: 8).accessibilityHidden(true)
    }
}
