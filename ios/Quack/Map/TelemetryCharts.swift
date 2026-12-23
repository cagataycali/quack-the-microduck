import Charts
import QuackKit
import SwiftUI

/// The four values that matter, each with its last minute. A tap opens one large, with a scale to read it by.
struct ReadingTiles: View {
    var duck: Duck
    var readings: Readings
    @State private var open: Readings.Value?
    @Environment(\.dynamicTypeSize) private var type

    var body: some View {
        let columns = Array(repeating: GridItem(.flexible(), spacing: 12), count: type.isAccessibilitySize ? 1 : 2)
        VStack(spacing: 12) {
            LazyVGrid(columns: columns, spacing: 12) {
                ForEach(Readings.Value.allCases) { which in
                    Button { withAnimation(.snappy) { open = open == which ? nil : which } } label: { tile(which) }
                        .buttonStyle(.plain)
                        .accessibilityElement(children: .combine).accessibilityAddTraits(.isButton)
                        .accessibilityHint(open == which ? "Closes the chart" : "Opens the last minute as a chart")
                }
            }
            if let open { MinuteChart(which: open, readings: readings).transition(.opacity.combined(with: .scale(scale: 0.97))) }
        }
        #if DEBUG
        // For a picture: -chart loop
        .onAppear { open = open ?? UserDefaults.standard.string(forKey: "chart").flatMap { wish in Readings.Value.allCases.first { "\($0)" == wish } } }
        #endif
    }
    private func tile(_ which: Readings.Value) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Label(which.title, systemImage: which.symbol).font(.caption.weight(.semibold)).foregroundStyle(Theme.sub)
            Text(Readings.value(which, of: duck.live).map(which.words) ?? "—")
                .font(.system(.title2, design: .rounded, weight: .bold)).foregroundStyle(Theme.ink).contentTransition(.numericText()).lineLimit(1).minimumScaleFactor(0.7)
            Text(detail(which)).font(.caption).foregroundStyle(Theme.sub).lineLimit(1).minimumScaleFactor(0.8)
            Sparkline(samples: readings[which], scale: readings.scale(which)).frame(height: 30).padding(.top, 2)
        }
        .padding(14).frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        .overlay { if open == which { RoundedRectangle(cornerRadius: Theme.radius).strokeBorder(Theme.green, lineWidth: 2) } }
        .contentShape(.rect)
    }
    private func detail(_ which: Readings.Value) -> String {
        let live = duck.live
        guard live.online else { return "Offline" }
        switch which {
        case .battery: return live.health.battery?.volts.map { String(format: "%.2f volts", $0) } ?? " "
        case .loop: return live.loop.map { $0.missed == 0 ? "None missed" : "\(Int(near: $0.missed)) missed" } ?? " "
        case .temperature:
            guard let motors = live.health.motors, let hot = motors.maxC else { return "Computer" }
            return "Motors \(Int(near: hot))°" + (motors.hottest.map { ", \($0.titled.lowercased())" } ?? "")
        case .speed:
            guard let now = live.move?.applied, now.count == 3 else { return " " }
            return hypot(now[0], now[1]) >= 0.01 ? "Walking" : abs(now[2]) >= 0.05 ? "Turning" : "Standing still"
        }
    }
}

extension Readings.Value {
    var title: LocalizedStringKey {
        switch self { case .battery: "Battery"; case .loop: "Control loop"; case .temperature: "Temperature"; case .speed: "Speed" }
    }
    var symbol: String {
        switch self { case .battery: "bolt.fill"; case .loop: "waveform.path.ecg"; case .temperature: "thermometer.medium"; case .speed: "speedometer" }
    }
    func words(_ v: Double) -> String {
        switch self {
        case .battery: "\(Int(near: v))%"
        case .loop: String(format: "%.1f Hz", v)
        case .temperature: String(format: "%.0f °C", v)
        case .speed: String(format: "%.2f m/s", v)
        }
    }
    /// What the number means, for whoever opens the chart.
    var about: LocalizedStringKey {
        switch self {
        case .battery: "Charge left."
        case .loop: "How often a second the robot reads its joints and moves them. It should stay level."
        case .temperature: "The robot’s own computer. Motors are measured apart."
        case .speed: "How fast it is told to walk, after its own limits."
        }
    }
}

private struct Sparkline: View {
    var samples: [Readings.Sample]
    var scale: ClosedRange<Double>
    var body: some View {
        let now = samples.last?.time ?? .now
        Chart(samples) { s in
            AreaMark(x: .value("Time", s.time), yStart: .value("Low", scale.lowerBound), yEnd: .value("Value", s.value), series: .value("Run", s.run)).foregroundStyle(Theme.green.opacity(0.1))
            LineMark(x: .value("Time", s.time), y: .value("Value", s.value), series: .value("Run", s.run))
                .foregroundStyle(Theme.green).lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
        }
        .chartXScale(domain: now.addingTimeInterval(-Readings.span)...now).chartYScale(domain: scale)
        .chartXAxis(.hidden).chartYAxis(.hidden).chartPlotStyle { $0.clipped() }
        .accessibilityHidden(true)
    }
}

private struct MinuteChart: View {
    var which: Readings.Value
    var readings: Readings
    @State private var touched: Date?

    var body: some View {
        let samples = readings[which], now = samples.last?.time ?? .now, start = now.addingTimeInterval(-Readings.span)
        let shown = touched.flatMap { at in samples.min { abs($0.time.timeIntervalSince(at)) < abs($1.time.timeIntervalSince(at)) } }
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline) {
                Text(which.title).font(.system(.headline, design: .rounded))
                Spacer()
                Text(shown.map { "\(which.words($0.value)), \(Int(near: now.timeIntervalSince($0.time))) s ago" } ?? range(samples)).font(.subheadline).monospacedDigit().foregroundStyle(Theme.sub)
            }
            Chart {
                ForEach(samples) { s in
                    AreaMark(x: .value("Time", s.time), yStart: .value("Low", readings.scale(which).lowerBound), yEnd: .value("Value", s.value), series: .value("Run", s.run)).foregroundStyle(Theme.green.opacity(0.1))
                    LineMark(x: .value("Time", s.time), y: .value("Value", s.value), series: .value("Run", s.run))
                        .foregroundStyle(Theme.green).lineStyle(StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
                }
                if let shown {
                    RuleMark(x: .value("Time", shown.time)).foregroundStyle(Theme.sub.opacity(0.5)).lineStyle(StrokeStyle(lineWidth: 1))
                    PointMark(x: .value("Time", shown.time), y: .value("Value", shown.value)).foregroundStyle(Theme.paper).symbolSize(130)
                    PointMark(x: .value("Time", shown.time), y: .value("Value", shown.value)).foregroundStyle(Theme.green).symbolSize(64)
                }
            }
            .chartXScale(domain: start...now).chartYScale(domain: readings.scale(which))
            .chartXAxis {
                AxisMarks(values: [0.0, 20, 40, 60].map { start.addingTimeInterval($0) }) { mark in
                    AxisValueLabel(anchor: mark.index == 0 ? .topLeading : mark.index == 3 ? .topTrailing : .top) {
                        Text(mark.index == 3 ? "now" : "\(60 - mark.index * 20) s ago").font(.caption2).foregroundStyle(Theme.sub)
                    }
                }
            }
            .chartYAxis {
                AxisMarks(position: .trailing, values: .automatic(desiredCount: 4)) { mark in
                    AxisGridLine(stroke: StrokeStyle(lineWidth: 1)).foregroundStyle(Theme.line)
                    AxisValueLabel { if let v = mark.as(Double.self) { Text(which == .speed ? String(format: "%.1f", v) : "\(Int(near: v))").font(.caption2).monospacedDigit().foregroundStyle(Theme.sub) } }
                }
            }
            .chartXSelection(value: $touched).chartPlotStyle { $0.clipped() }
            .frame(height: 170)
            Text(which.about).font(.footnote).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
        }
        .padding(16).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        .accessibilityElement(children: .combine)
    }
    private func range(_ samples: [Readings.Sample]) -> String {
        guard let low = samples.map(\.value).min(), let high = samples.map(\.value).max() else { return "No readings" }
        return which.words(low) == which.words(high) ? "Steady at \(which.words(high))" : "\(which.words(low)) to \(which.words(high))"
    }
}
