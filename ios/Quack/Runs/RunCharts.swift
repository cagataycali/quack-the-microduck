import Charts
import QuackKit
import SwiftUI

/// The run in numbers, one chart per measurement, all with the same playhead. Drag over one to move it.
struct RunCharts: View {
    let player: RunPlayer
    var body: some View {
        if !player.detail.charts.isEmpty {
            VStack(alignment: .leading, spacing: 12) {
                Text("Measured").font(.title3.bold()).fontDesign(.rounded).padding(.horizontal, 4).accessibilityAddTraits(.isHeader)
                ForEach(player.detail.charts) { RunChartCard(chart: $0, player: player) }
            }
        }
    }
    /// Two colours that stay apart for colour-blind eyes, on paper and in the dark.
    static let colors = [Color(light: 0x008249, dark: 0x27B871), Color(light: 0xE89306, dark: 0xD98A12)]
}

private struct RunChartCard: View {
    let chart: RunChart
    let player: RunPlayer
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(chart.title).font(.headline)
            Values(chart: chart, player: player)
            Lines(chart: chart, end: player.end) { player.pause(); player.seek($0) }.equatable()
                .overlayPreferenceValue(PlotFrame.self) { anchor in GeometryReader { geo in if let anchor { Head(player: player, plot: geo[anchor]) } } }
                .frame(height: 120)
        }
        .padding(16).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
    }

    /// The names and what each line is at the playhead.
    private struct Values: View {
        let chart: RunChart
        let player: RunPlayer
        var body: some View {
            HStack(spacing: 16) {
                ForEach(Array(chart.lines.enumerated()), id: \.element.id) { i, line in
                    HStack(spacing: 6) {
                        if chart.lines.count > 1 { Capsule().fill(RunCharts.colors[i % 2]).frame(width: 14, height: 4) }
                        Text(line.name).foregroundStyle(Theme.sub)
                        Text((chart.value(line, at: player.t).map { CareWords.number(($0 * 100).rounded() / 100) } ?? "—") + (chart.unit.hasPrefix("°") ? "" : " ") + chart.unit).monospacedDigit().foregroundStyle(Theme.ink)
                    }
                }
            }
            .font(.footnote).accessibilityElement(children: .combine)
        }
    }
    /// Drawn once: the playhead is laid over it, not part of it.
    private struct Lines: View, Equatable {
        let chart: RunChart
        let end: Double
        let choose: (Double) -> Void
        nonisolated static func == (a: Self, b: Self) -> Bool { a.chart == b.chart && a.end == b.end }
        var body: some View {
            Chart {
                ForEach(Array(chart.lines.enumerated()), id: \.element.id) { i, line in
                    ForEach(line.points) { p in
                        LineMark(x: .value("Seconds", p.t), y: .value(line.name, p.value), series: .value("Line", line.name)).foregroundStyle(RunCharts.colors[i % 2]).lineStyle(.init(lineWidth: 2, lineJoin: .round)).interpolationMethod(.linear)
                    }
                }
            }
            .chartXScale(domain: 0...max(end, 0.1), range: .plotDimension(padding: 0))
            .chartXAxis { AxisMarks(values: .automatic(desiredCount: 5)) { v in AxisValueLabel { if let s = v.as(Double.self) { Text(Replay.clock(s)) } } } }
            .chartYAxis { AxisMarks(position: .leading, values: .automatic(desiredCount: 3)) { AxisGridLine().foregroundStyle(Theme.line); AxisValueLabel() } }
            .chartXSelection(value: Binding<Double?>(get: { nil }, set: { if let t = $0 { choose(t) } }))
            .chartPlotStyle { $0.anchorPreference(key: PlotFrame.self, value: .bounds) { $0 } }
            .accessibilityLabel(chart.title)
        }
    }
    private struct Head: View {
        let player: RunPlayer
        let plot: CGRect
        var body: some View {
            Rectangle().fill(Theme.ink.opacity(0.7)).frame(width: 1.5, height: plot.height)
                .position(x: plot.minX + plot.width * min(max(player.t / max(player.end, 0.1), 0), 1), y: plot.midY)
                .allowsHitTesting(false).accessibilityHidden(true)
        }
    }
}
private struct PlotFrame: PreferenceKey {
    static let defaultValue: Anchor<CGRect>? = nil
    static func reduce(value: inout Anchor<CGRect>?, nextValue: () -> Anchor<CGRect>?) { value = value ?? nextValue() }
}
