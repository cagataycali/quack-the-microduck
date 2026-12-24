import QuackKit
import SwiftUI

/// The Duck tab: one duck large and alive, or all of them together.
struct HomeScreen: View {
    @Environment(Flock.self) private var flock
    var body: some View {
        TabStack(tab: .duck) {
            // Only who is shown is read here; how a duck is belongs to the parts that show it.
            HomeContent(focus: flock.about.count == 1 ? flock.about.first?.id : flock.about.first { $0.id == flock.open }?.id,
                        ducks: flock.about.count, connection: flock.connection)
                .equatable()
        }
        .onAppear { GlanceKeeper.shared.start() }
    }
}

private struct HomeContent: View, Equatable {
    var focus: String?
    var ducks: Int
    var connection: Flock.Connection
    var body: some View {
        Group {
            if connection == .signedOut { HomeUnpaired() }
            else if let focus { HomeDuck(id: focus) }
            else if ducks > 1 { HomeFlock() }
            else { HomeWaiting(connection: connection) }
        }
        .background(Theme.stage)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if ducks > 0, connection != .signedOut {
                ToolbarItem(placement: .topBarLeading) { DuckPicker() }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    if focus != nil { NavigationLink(value: Screen.telemetry) { Label("Telemetry", systemImage: "waveform.path.ecg") } }
                    NavigationLink(value: Screen.settings) { Label("Settings", systemImage: "gearshape") }
                }
            }
        }
    }
}

/// One duck: its picture, how it is, and the things one does most.
private struct HomeDuck: View {
    var id: String
    @Environment(\.dynamicTypeSize) private var type
    var body: some View {
        ScrollView {
            HomeStack(spacing: 18) {
                HomeHero(id: id)
                HomeActions(id: id)
                Group {
                    // Motion has its chip on the picture. What else keeps the duck from moving needs more words.
                    ControlsNotice(onDuckPage: true)
                    if type.isAccessibilitySize { AskBar().padding(.horizontal, -12) }
                    HomeAgents(id: id)
                }
                .padding(.horizontal, 20)
            }
            .frame(maxWidth: 760)
            .frame(maxWidth: .infinity)
            .padding(.bottom, 20)
        }
        .ignoresSafeArea(edges: .top)
        .scrollIndicators(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .defaultScrollAnchor(HomeStack.start)
        .safeAreaInset(edge: .bottom, spacing: 0) { if !type.isAccessibilitySize { HomeAsk() } }
        .id(id)
    }
}

/// Puts things below each other. A part with nothing to say has no height and leaves no gap either.
struct HomeStack: Layout {
    var spacing: CGFloat
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) -> CGSize {
        let sizes = subviews.map { $0.sizeThatFits(.init(width: proposal.width, height: nil)) }.filter { $0.height > 0 }
        return CGSize(width: proposal.width ?? sizes.map(\.width).max() ?? 0, height: sizes.map(\.height).reduce(0, +) + spacing * CGFloat(max(0, sizes.count - 1)))
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) {
        var y = bounds.minY
        for view in subviews {
            let height = view.sizeThatFits(.init(width: bounds.width, height: nil)).height
            view.place(at: CGPoint(x: bounds.minX, y: y), proposal: .init(width: bounds.width, height: height))
            if height > 0 { y += height + spacing }
        }
    }
    /// -scrolled YES starts at the end of the page, for pictures.
    static var start: UnitPoint? {
        #if DEBUG
        if UserDefaults.standard.bool(forKey: "scrolled") { return .bottom }
        #endif
        return nil
    }
}

/// The ask bar on a calm ground, so that the page does not show between its parts and the bars below.
/// With very large text it would cover too much, so there it is a part of the page instead.
struct HomeAsk: View {
    var body: some View {
        AskBar().frame(maxWidth: .infinity).background {
            LinearGradient(stops: [.init(color: Theme.stage.opacity(0), location: 0), .init(color: Theme.stage.opacity(0.94), location: 0.2), .init(color: Theme.stage, location: 1)],
                           startPoint: .top, endPoint: .bottom)
                .padding(.top, -26).ignoresSafeArea(edges: .bottom).allowsHitTesting(false)
        }
    }
}

/// Over which part of the page a heading stands.
struct HomeTitle<Trailing: View>: View {
    var text: LocalizedStringKey
    @ViewBuilder var trailing: Trailing
    init(_ text: LocalizedStringKey, @ViewBuilder trailing: () -> Trailing = { EmptyView() }) { self.text = text; self.trailing = trailing() }
    var body: some View {
        HStack(alignment: .firstTextBaseline) {
            Text(text).font(.headline).fontDesign(.rounded).accessibilityAddTraits(.isHeader)
            Spacer()
            trailing
        }
        .foregroundStyle(Theme.ink)
    }
}
