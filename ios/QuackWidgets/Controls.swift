import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

// Control Center, the Lock Screen's corners and the Action button.

struct StopControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "control.stop") {
            ControlWidgetButton(action: StopDucks()) { Label("Stop all ducks", systemImage: "stop.fill") } actionLabel: { running in
                Label(running ? "Stopping" : "Stop all ducks", systemImage: "stop.fill")
            }
            .tint(Theme.stop)
        }
        .displayName("Stop")
        .description("Ends walking, games and combos of every duck, also while the phone is locked.")
    }
}
struct TalkControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        StaticControlConfiguration(kind: "control.talk") {
            ControlWidgetButton(action: TalkWithDuck()) { Label("Talk to your duck", systemImage: "mic.fill") }
        }
        .displayName("Talk")
        .description("Opens a voice call with your duck.")
    }
}
struct ActionControlSettings: ControlConfigurationIntent {
    static let title: LocalizedStringResource = "Duck Action"
    @Parameter(title: "Action") var action: ActionEntity?
    @Parameter(title: "Duck") var duck: DuckEntity?
}
struct ActionControl: ControlWidget {
    var body: some ControlWidgetConfiguration {
        AppIntentControlConfiguration(kind: "control.action", intent: ActionControlSettings.self) { settings in
            let action = settings.action ?? ActionEntity.usual(0)
            ControlWidgetButton(action: DoAction(action ?? ActionEntity(.step, "look ahead"), duck: settings.duck?.id)) {
                Label(action?.label ?? "Choose an action", systemImage: action?.symbol ?? "bird.fill")
            }
            .tint(Theme.green)
        }
        .displayName("Favourite action")
        .description("Your duck does one thing you choose.")
        .promptsForUserConfiguration()
    }
}
struct ThinkerControlSettings: ControlConfigurationIntent {
    static let title: LocalizedStringResource = "Thinker"
    @Parameter(title: "Duck") var duck: DuckEntity?
}
struct ThinkerControl: ControlWidget {
    struct Value { var on: Bool; var duck: DuckEntity?; var name: String; var asks = false }
    struct Provider: AppIntentControlValueProvider {
        func previewValue(configuration: ThinkerControlSettings) -> Value { Value(on: true, duck: configuration.duck, name: configuration.duck?.name ?? "Thinker") }
        func currentValue(configuration: ThinkerControlSettings) async throws -> Value {
            let bird = News.bird(configuration.duck?.id, in: await News.load())
            return Value(on: bird?.thinker ?? false, duck: configuration.duck ?? DuckEntity.all().first { $0.id == bird?.id }, name: bird?.name ?? "Thinker",
                         asks: Consent.phone.wanted(within: 60) == .thinker)
        }
    }
    var body: some ControlWidgetConfiguration {
        AppIntentControlConfiguration(kind: "control.thinker", provider: Provider()) { value in
            ControlWidgetToggle("\(value.name) thinks", isOn: value.on, action: SwitchThinker(duck: value.duck)) { on in
                let label = Label(on ? "Thinker is on" : "Thinker is off", systemImage: "brain")
                // It was pressed before the person allowed the AI service. A control cannot ask.
                if value.asks { label.controlWidgetStatus("Open Quack first") } else { label }
            }
            .tint(Theme.green)
        }
        .displayName("Thinker")
        .description("Lets your duck look around and act by itself.")
    }
}
