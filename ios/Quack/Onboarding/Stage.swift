import QuackKit
import SwiftUI

/// The onboarding's stage: ducks looking over the edge of a card that says what happens.
struct Stage<Card: View>: View {
    var shells: [Shell]
    var quacks: Int
    var tap: () -> Void
    /// The app's name over the ducks, where there is room for it.
    var named = false
    @ViewBuilder var card: Card
    @Environment(\.verticalSizeClass) private var height
    @Environment(\.dynamicTypeSize) private var type

    var body: some View {
        let across = height == .compact
        let layout = across ? AnyLayout(HStackLayout(alignment: .bottom, spacing: 0)) : AnyLayout(VStackLayout(spacing: 0))
        layout {
            DuckRow(shells: shells, quacks: quacks, above: named && !type.isAccessibilitySize ? 80 : 0)
                .contentShape(.rect).onTapGesture(perform: tap)
                .frame(maxWidth: across ? .infinity : 560, maxHeight: .infinity, alignment: .bottom)
                .frame(minHeight: type.isAccessibilitySize ? 60 : 170)
                .overlay(alignment: .top) {
                    if named, !type.isAccessibilitySize {
                        Text("Quack").font(.system(size: 46, weight: .heavy, design: .rounded)).foregroundStyle(Theme.green)
                            .padding(.top, 20).accessibilityAddTraits(.isHeader)
                    }
                }
                .padding(.top, 12)
            card.padding(.top, 28).padding(.bottom, 12)
            .frame(maxWidth: across ? 440 : 620)
            .background {
                UnevenRoundedRectangle(topLeadingRadius: 36, topTrailingRadius: 36, style: .continuous).fill(Theme.paper)
                    .shadow(color: .black.opacity(0.10), radius: 24, y: -4).ignoresSafeArea(edges: .bottom)
            }
            .padding(.trailing, across ? 12 : 0)
            // Last, because a padding around it hides it from the stack: then the ducks took half of a small screen.
            .layoutPriority(across ? 0 : 1)
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background { LinearGradient(colors: [Theme.mint, Theme.base], startPoint: .top, endPoint: .bottom).ignoresSafeArea() }
    }
}

/// What a card says, and under it what to do. A small screen or big text makes the words scroll; the buttons stay.
struct StepCard<Words: View, Buttons: View>: View {
    @ViewBuilder var words: Words
    @ViewBuilder var buttons: Buttons
    var body: some View {
        VStack(spacing: 18) {
            ViewThatFits(in: .vertical) {
                inside
                ScrollView { inside }.scrollBounceBehavior(.basedOnSize)
            }
            VStack(spacing: 8) { buttons }
                .padding(.horizontal, 24)
                // Bigger words would push the text above off a small screen. VoiceOver and the large content viewer still help.
                .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        }
    }
    private var inside: some View { VStack(spacing: 20) { words }.padding(.horizontal, 24).frame(maxWidth: .infinity) }
}

/// Up to four ducks, the first one in front. They reach below their frame, so what comes next must cover them.
struct DuckRow: View {
    var shells: [Shell]
    var quacks = 0
    /// Room to leave over the first duck, for the name.
    var above = 0.0
    @State private var up = false
    @Environment(\.accessibilityReduceMotion) private var still
    /// Centre and width as parts of the row's width, how far it sinks, and whether it faces left.
    private static let spots: [(x: CGFloat, width: CGFloat, sink: CGFloat, left: Bool)] = [
        (0.5, 0.62, 0.08, false), (0.12, 0.34, 0.3, false), (0.89, 0.34, 0.3, true), (0.24, 0.24, -0.42, false),
    ]
    var body: some View {
        GeometryReader { box in
            let wide = min(box.size.width, max(0, box.size.height - above) * 1.55)
            ForEach(Array(shells.prefix(Self.spots.count).enumerated()).reversed(), id: \.offset) { n, shell in
                let spot = Self.spots[n], width = wide * spot.width, tall = width
                PixelDuck(shell: shell, animated: true, quacks: n == 0 ? quacks : 0, bust: true)
                    .frame(width: width)
                    .scaleEffect(x: spot.left ? -1 : 1)
                    .position(x: box.size.width / 2 + (spot.x - 0.5) * wide, y: box.size.height - tall / 2 + tall * spot.sink + (up ? 0 : tall))
                    .animation(still ? nil : .spring(duration: 0.7, bounce: 0.35).delay(Double(n) * 0.12 + 0.1), value: up)
                    .transition(.offset(y: tall))
            }
        }
        .onAppear { up = true }
        .accessibilityHidden(true)
    }
}
