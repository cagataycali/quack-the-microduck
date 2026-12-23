import AppIntents
import SwiftUI

/// Apple's own hint with the phrase for one action, such as `SiriTip(WalkDuck(.forward), id: "walk")` under the sticks.
/// Once closed it stays closed.
struct SiriTip<Action: AppIntent>: View {
    var action: Action
    @AppStorage private var shown: Bool
    init(_ action: Action, id: String) { self.action = action; _shown = AppStorage(wrappedValue: true, "siriTip." + id) }
    var body: some View { if shown { SiriTipView(intent: action, isVisible: $shown) } }
}
