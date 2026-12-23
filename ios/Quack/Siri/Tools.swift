#if SIRI_TOOLS
import AppIntents

// Siri AI on iOS 27.3 chooses these from ordinary speech, by their titles and descriptions.
// One tool in the app switches off every spoken App Shortcut, so all of those need their tool here.
// `@AppIntent(.tool)` writes the same line, but does not compile on an intent that iOS 26 also has.
@available(iOS 27.3, *) extension StopDucks: ToolIntent {}
@available(iOS 27.3, *) extension WalkDuck: ToolIntent {}
@available(iOS 27.3, *) extension TurnDuck: ToolIntent {}
@available(iOS 27.3, *) extension LookDuck: ToolIntent {}
@available(iOS 27.3, *) extension SeatDuck: ToolIntent {}
@available(iOS 27.3, *) extension ExpressDuck: ToolIntent {}
@available(iOS 27.3, *) extension SoundDuck: ToolIntent {}
@available(iOS 27.3, *) extension RunMove: ToolIntent {}
@available(iOS 27.3, *) extension ComboDuck: ToolIntent {}
@available(iOS 27.3, *) extension LightDuck: ToolIntent {}
@available(iOS 27.3, *) extension SendDuck: ToolIntent {}
@available(iOS 27.3, *) extension PlayWithDuck: ToolIntent {}
@available(iOS 27.3, *) extension EndGame: ToolIntent {}
@available(iOS 27.3, *) extension AskWhatDuckSees: ToolIntent {}
@available(iOS 27.3, *) extension CheckDucks: ToolIntent {}
@available(iOS 27.3, *) extension SwitchThinker: ToolIntent {}
@available(iOS 27.3, *) extension TalkWithDuck: ToolIntent {}
@available(iOS 27.3, *) extension OpenQuack: ToolIntent {}
@available(iOS 27.3, *) extension TellDuck: ToolIntent {}
#endif
