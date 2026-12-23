#if os(iOS)
import ActivityKit
import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

/// The Live Activity's pieces, for the Lock Screen, the Dynamic Island, the watch and the car.
struct ActivityCard: View {
    var about: DuckActivity
    var state: DuckActivity.ContentState
    var stale = false
    var ended = false
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 11) {
                DuckHead(about: about).frame(width: 44, height: 44)
                VStack(alignment: .leading, spacing: 1) {
                    Text(about.name).font(.system(size: 17, weight: .bold, design: .rounded)).foregroundStyle(.white).lineLimit(1)
                    ActivityKind(about: about, state: state)
                }
                Spacer(minLength: 6)
                if !ended { ActivityClock(since: about.started).font(.system(size: 17, weight: .semibold, design: .rounded)).foregroundStyle(.white) }
            }
            HStack(alignment: .center, spacing: 12) {
                Text(stale ? "No news from \(about.name)" : state.line).font(.system(size: 15, weight: .medium)).foregroundStyle(.white.opacity(0.85)).lineLimit(3)
                    .frame(maxWidth: .infinity, alignment: .leading).privacySensitive()
                if !ended { ActivityButton(kind: about.kind) }
            }
        }
        .padding(16)
    }
}
struct DuckHead: View {
    var about: DuckActivity
    var body: some View {
        PixelDuck(shell: Catalog.saved().ducks.first { $0.id == about.duck }?.color ?? .cream).padding(5)
            .frame(maxWidth: .infinity, maxHeight: .infinity).background(.white.opacity(0.14), in: .rect(cornerRadius: 13))
    }
}
struct ActivityKind: View {
    var about: DuckActivity
    var state: DuckActivity.ContentState
    var body: some View {
        HStack(spacing: 5) {
            Image(systemName: about.kind.symbol).symbolEffect(.variableColor.iterative, isActive: state.speaking).foregroundStyle(Color(hex: 0x48D98C))
            Text(state.speaking ? "Speaking" : about.kind.title).foregroundStyle(.white.opacity(0.7))
            if let battery = state.battery { Text("· \(battery)%").monospacedDigit().foregroundStyle(battery < 15 ? Color(hex: 0xFF8A80) : .white.opacity(0.7)) }
        }
        .font(.system(size: 13, weight: .medium)).lineLimit(1)
    }
}
/// A running clock takes all the width it is offered, so it is laid over a hidden text of the widest time.
struct ActivityClock: View {
    var since: Date
    var body: some View {
        Text("0:00:00").hidden().overlay(alignment: .trailing) { Text(timerInterval: since...since.addingTimeInterval(8 * 3600), countsDown: false).multilineTextAlignment(.trailing) }
            .monospacedDigit().accessibilityLabel("Running for")
    }
}
struct ActivityButton: View {
    var kind: DuckActivity.Kind
    var wide = false
    var body: some View {
        Button(intent: EndActivity(kind)) {
            Label(kind.button, systemImage: kind == .call ? "phone.down.fill" : "stop.fill").font(.system(size: 15, weight: .bold, design: .rounded)).lineLimit(1)
                .foregroundStyle(.white).padding(.horizontal, 16).frame(maxWidth: wide ? .infinity : nil, minHeight: 42).background(Color(hex: 0xD33B3B), in: .capsule)
        }
        .buttonStyle(.plain)
    }
}
/// On the watch and in the car: who, what, and how long.
struct ActivitySmall: View {
    var about: DuckActivity
    var state: DuckActivity.ContentState
    var body: some View {
        HStack(spacing: 9) {
            DuckHead(about: about).frame(width: 38, height: 38)
            VStack(alignment: .leading, spacing: 1) {
                HStack {
                    Text(about.name).font(.system(size: 15, weight: .bold, design: .rounded)).foregroundStyle(.white).lineLimit(1)
                    Spacer(minLength: 4)
                    ActivityClock(since: about.started).font(.system(size: 12, weight: .semibold)).foregroundStyle(.white.opacity(0.7))
                }
                Text(state.line).font(.system(size: 13, weight: .medium)).foregroundStyle(.white.opacity(0.85)).lineLimit(2).privacySensitive()
            }
        }
        .padding(10)
    }
}
#endif
