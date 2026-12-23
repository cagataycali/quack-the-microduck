import SwiftUI
import WidgetKit

@main
struct QuackWidgets: WidgetBundle {
    var body: some Widget {
        FlockWidget()
        DuckWidget()
        AskWidget()
        TalkWidget()
        PictureWidget()
        DuckLiveActivity()
        StopControl()
        TalkControl()
        ActionControl()
        ThinkerControl()
    }
}
