import QuackKit
import SwiftUI

struct HealthPage: View {
    let care: Care
    var body: some View {
        CarePage(topic: .health) {
            Reading(care: care, call: "robot.health", every: care.isBluetooth ? nil : 5) { json in
                let h = CareHealth(json)
                if !care.duck.live.online { Section { Away(name: care.name) } }
                else { Section {
                    HStack(alignment: .firstTextBaseline, spacing: 10) {
                        Image(systemName: h.degraded || h.healthy == false ? "exclamationmark.triangle.fill" : "heart.fill")
                            .foregroundStyle(h.healthy == false && !h.degraded ? Theme.stop : h.degraded ? Theme.amber : Theme.green)
                        Text(verdict(h)).font(.headline)
                    }
                    .accessibilityElement(children: .combine)
                } }
                Section("Power") {
                    if let percent = h.percent {
                        VStack(alignment: .leading, spacing: 8) {
                            FactRow("Battery", "\(Int(near: percent))%" + (h.volts.map { String(format: " · %.2f V", $0) } ?? ""))
                            ProgressView(value: min(max(percent, 0), 100), total: 100).tint(percent < 15 ? Theme.stop : percent < 30 ? Theme.amber : Theme.green).accessibilityHidden(true)
                        }
                    } else { FactRow("Battery", nil) }
                }
                Section("Temperature") {
                    FactRow("Warmest motor", h.hottestC.map { CareWords.number($0, "°C") + (h.hottest.isEmpty ? "" : " · " + CareWords.spoken(h.hottest)) })
                    FactRow("Board", h.boardC.map { CareWords.number($0, "°C") })
                    if let level = h.slowed { FactRow("Board speed", level == 0 ? "Full" : h.gigahertz.map { String(format: "Slowed to %.1f GHz", $0) } ?? "Slowed down") }
                }
                Section {
                    if let hz = h.hz { FactRow("Control loop", "\(CareWords.number(hz, "Hz"))" + (h.targetHz.map { " of \(CareWords.number($0))" } ?? "")); FactRow("Late", h.late.map { "\($0)" }) }
                    if let bus = h.busText { FactRow("Motor bus", bus) }
                    if let balance = h.balance { FactRow("Balance sensor", balance) }
                    MoreFacts(title: "More numbers", facts: h.more)
                } header: { if h.hz != nil || h.busText != nil || h.balance != nil || !h.more.isEmpty { Text("Nerves") } }
            }
        }
    }
    /// The management link can still answer when the duck itself is out of reach. "Is well" would then promise too much.
    private struct Away: View {
        let name: String
        var body: some View {
            HStack(alignment: .firstTextBaseline, spacing: 10) {
                Image(systemName: "wifi.slash").foregroundStyle(Theme.sub).accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("\(name) is offline").font(.headline)
                    Text("These numbers come from its settings program and may be old.").font(.footnote).foregroundStyle(Theme.sub)
                }
            }
            .accessibilityElement(children: .combine)
        }
    }
    private func verdict(_ h: CareHealth) -> String {
        if h.degraded { return h.reason.isEmpty ? "It works, but a part of its hardware does not." : h.reason }
        if h.healthy == false { return h.reason.isEmpty ? "Something is wrong." : h.reason }
        return h.healthy == true ? "\(care.name) is well" : "\(care.name) did not say how it is."
    }
}
