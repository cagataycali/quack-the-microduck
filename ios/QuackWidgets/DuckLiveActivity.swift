import ActivityKit
import QuackKit
import SwiftUI
import WidgetKit

struct DuckLiveActivity: Widget {
    var body: some WidgetConfiguration {
        ActivityConfiguration(for: DuckActivity.self) { context in
            ActivityBody(context: context)
                .activityBackgroundTint(Color(hex: 0x14201A)).activitySystemActionForegroundColor(.white)
                .widgetURL(URL(string: "quack://open/\(context.attributes.kind.screen)"))
        } dynamicIsland: { context in
            DynamicIsland {
                DynamicIslandExpandedRegion(.leading) {
                    HStack(spacing: 9) {
                        DuckHead(about: context.attributes).frame(width: 38, height: 38)
                        VStack(alignment: .leading, spacing: 0) {
                            Text(context.attributes.name).font(.system(size: 16, weight: .bold, design: .rounded)).lineLimit(1)
                            ActivityKind(about: context.attributes, state: context.state)
                        }
                        .fixedSize(horizontal: true, vertical: false)
                    }
                    .padding(.leading, 4)
                }
                DynamicIslandExpandedRegion(.trailing) {
                    ActivityClock(since: context.attributes.started).font(.system(size: 16, weight: .semibold, design: .rounded)).padding(.trailing, 6).padding(.top, 9)
                }
                DynamicIslandExpandedRegion(.bottom) {
                    HStack(spacing: 12) {
                        Text(context.isStale ? "No news from \(context.attributes.name)" : context.state.line).font(.system(size: 15, weight: .medium)).foregroundStyle(.white.opacity(0.85)).lineLimit(2)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        ActivityButton(kind: context.attributes.kind)
                    }
                    .padding(.horizontal, 4).padding(.top, 6)
                }
            } compactLeading: {
                PixelDuck(shell: Catalog.saved().ducks.first { $0.id == context.attributes.duck }?.color ?? .cream).frame(width: 27).padding(.leading, 2)
            } compactTrailing: {
                Image(systemName: context.attributes.kind.symbol).symbolEffect(.variableColor.iterative, isActive: context.state.speaking).foregroundStyle(Color(hex: 0x48D98C))
            } minimal: {
                PixelDuck(shell: Catalog.saved().ducks.first { $0.id == context.attributes.duck }?.color ?? .cream).padding(1)
            }
            .widgetURL(URL(string: "quack://open/\(context.attributes.kind.screen)"))
            .keylineTint(Color(hex: 0x48D98C))
        }
        .supplementalActivityFamilies([.small])
    }
}
private struct ActivityBody: View {
    var context: ActivityViewContext<DuckActivity>
    @Environment(\.activityFamily) private var family
    var body: some View {
        if family == .small { ActivitySmall(about: context.attributes, state: context.state) }
        else { ActivityCard(about: context.attributes, state: context.state, stale: context.isStale, ended: context.activityEnded) }
    }
}
private extension ActivityViewContext<DuckActivity> {
    var activityEnded: Bool { Activity<DuckActivity>.activities.first { $0.id == activityID }.map { [.ended, .dismissed].contains($0.activityState) } ?? false }
}

#Preview("Call", as: .content, using: DuckActivity(duck: "example", name: "Pip", kind: .call, started: .now)) { DuckLiveActivity() } contentStates: {
    DuckActivity.ContentState(line: "I can see the door. It is open.", battery: 86, speaking: true)
    DuckActivity.ContentState(line: "Listening", battery: 86)
}
#Preview("Island", as: .dynamicIsland(.expanded), using: DuckActivity(duck: "example", name: "Pip", kind: .game, started: .now)) { DuckLiveActivity() } contentStates: {
    DuckActivity.ContentState(line: "Ball game · Approaching · 0.62 m away", battery: 40)
}
