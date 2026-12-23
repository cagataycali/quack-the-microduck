import QuackKit
import SwiftUI
import WidgetKit

@main
struct QuackWatchWidgets: WidgetBundle {
    var body: some Widget {
        DuckComplication()
        WatchStopControl()
    }
}
