# Siri for the duck app: what works on iOS 26 and iOS 27

Checked on 2026-12-22 with Xcode 27.3 (27C47) and the iOS 27.3 / watchOS 27.3 SDKs. Nothing was tested by voice or on a phone.

Source tags on each claim:
- **[SDK]** read in the `.swiftinterface` files on this Mac.
- **[BUILD]** seen in a real `xcodebuild` of a throwaway app (`build/`), iOS 26.0 target. It includes Apple's metadata step.
- **[DOC]** Apple documentation or support page. **[W26-343]** = WWDC26 session 343, and so on.
- **[INFER]** my conclusion. Test it before you rely on it.

## 0. The short answer

1. "Siri AI kit" is most likely Apple's **Siri AI Developer Preview**, new in iOS 27.3 [INFER on the name]. Put `ToolIntent` on a custom intent, and Siri AI can call it from ordinary speech, with free text [DOC siri-ai-developer-preview].
2. It works only in a build **you sign with a development profile and run from Xcode**, or for **internal** TestFlight testers. In external TestFlight and the App Store the system ignores it [DOC].
3. For everyone else there are **App Shortcuts**: fixed phrases, the app name in every phrase, at most one parameter from a finite list [DOC][BUILD].
4. **Trap: one tool intent in the app makes all its App Shortcuts unavailable to Siri.** They stay in Spotlight, the Shortcuts app and the Action button [DOC bringing-custom-actions]. So every phrase needs a tool that does the same job.
5. With an iOS 26.0 target, `@AppIntent(.tool)` does not compile on a normal intent. Section 5.3 has the fix [BUILD].
6. Siri AI needs a supported phone, language and region (section 2.5). Turkish is announced but not available yet, and iPhones in the EU are excluded [DOC].

## 1. What Siri can do with the app

### 1.1 App Shortcuts (iOS 16+, no setup by the user)

| Rule | Source |
|---|---|
| Every phrase must contain `\(.applicationName)` | [BUILD] error: "Every App Shortcut utterance should contain '${applicationName}'" |
| One parameter per phrase | [BUILD] error: "A single phrase can only use a single parameter" |
| The parameter must be an `AppEnum` or `AppEntity` | [BUILD] error: "'AppEntity' and 'AppEnum' are the only allowed types for 'instruction'" |
| "It's not possible to gather an arbitrary string from the user in the initial utterance" | [W22-10170] |
| At most 10 App Shortcuts per app; at most 1,000 phrases after parameter values are expanded | [DOC HIG App Shortcuts], [W23-10102] |
| Similar wording also matches on iPhone (flexible matching). On Apple Watch the phrase must be exact | [W23-10102] |
| Entity phrases work only after the app has run once and called `updateAppShortcutParameters()` | [W22-10170] |

**"Tell Quack to \<anything>" in one go is not possible with an App Shortcut.** `swiftc -typecheck` accepts it, but the real build fails [BUILD]. The fallback is two steps: "Talk to Duck", then Siri asks "What should I tell the duck?" and takes any text [W22-10170].

**App name.** "Make the duck walk forward" matches word for word only if the app is called *Duck*. Up to three other names can go in `INAlternativeAppNames` in Info.plist, separately for iPhone and watch [DOC]. That (old) page says synonyms need an Intents extension, while [W23-10102] says phrases may use "an app name synonym" and names no such condition. **Test "Quack" as a synonym.**

### 1.2 App schemas (iOS 18+, and the way into Siri AI in iOS 27)

- Domains in the SDK: assistant, audio, books, browser, calendar, camera, clock, files, journal, mail, maps, messages, notes, phone, photos, presentation, reader, reminders, spreadsheet, system, video, visualIntelligence, whiteboard, wordProcessor [SDK].
- Books, browser, files, journaling, presentation, reader, spreadsheet, whiteboard and word processor serve **Shortcuts only**, not Siri [DOC app-schema-domains].
- **No domain fits a robot.** `assistant` holds one schema, the side button in Japan [DOC].
- **`messages` could fit the duck's chat** and gives free text without the preview: "Send a message to Quack in Duck: come here" [INFER from DOC]. Costs:
  - iOS 27 plus Siri AI is needed.
  - Apple wants both `draftMessage` and `sendMessage` [DOC].
  - You need about 9 extra types. My version builds [BUILD] (`snip/Messages.swift`, `snip/MessagesSend.swift`).
  - Apple says to use a schema only where it "genuinely" matches. Use it for the chat, not for hidden motor commands.
- `system.searchInApp` and `system.open` fit any app, but they open the app [DOC].

### 1.3 Custom intents without a schema

- **iOS 26, and iOS 27 outside the preview:** Siri does not pick them from free speech; only their App Shortcut phrases work. For iOS 27 Apple said in June 2026 that Siri AI integration needs a schema [Group Lab 8011]. For iOS 26 this is [INFER] from the App Shortcuts sessions.
- **iOS 27.3 preview:** yes, through `ToolIntent`. Siri chooses by the `title` and `description` of the intent and of each parameter [DOC].
- **When the app name can be left out:** the app is in the foreground, **a Live Activity of the app is active**, or the Siri conversation already mentions the app. Otherwise the request must name the app [DOC].
- **App skills:** `Skills.skillsbundle` with a `SKILL.md` per skill guides Siri through several tools. They are hints, not fixed programs [DOC]. My sample skill compiled into the app [BUILD].
- **Siri Evaluations** scripts requests to Siri from a UI test. It needs a real device [DOC]. My sample type-checks (`snip/uitest/SiriEval.swift`).
- `ToolIntent` does not exist on watchOS or tvOS [SDK].

### 1.4 The other pieces

| Piece | What to know | Source |
|---|---|---|
| `SnippetIntent` (26) | Only these views may hold working buttons. `perform()` is called many times, so it must only read state | [DOC] |
| `IntentDialog`, snippets under Siri AI | Siri AI **might not show or speak** them. Also return the answer as `ReturnsValue<String>` (that it reads the value is [INFER]) | [DOC intentdialog] |
| `supportedModes` (26) | Replaces `openAppWhenRun`, deprecated in 26. `.background`, `.foreground(.immediate / .dynamic / .deferred)` | [SDK][DOC] |
| `continueInForeground` (26) | Opens the app from a background intent, with `.foreground(.dynamic)`. Replaces `ForegroundContinuableIntent` | [SDK][DOC] |
| `requestValue`, `requestChoice` (26), `requestConfirmation` | Follow-up questions while the intent runs | [SDK] |
| `IndexedEntity` | Puts entities in Spotlight so Siri can find them. Not on watchOS. For a handful of ducks an `EnumerableEntityQuery` is enough | [SDK][DOC] |
| On-screen entity | `.appEntityIdentifier(...)` on the view (SwiftUI, 18.4+), so "this duck" can work. For custom entities Siri uses it only in the preview | [SDK][DOC] |
| `LongRunningIntent` (27) | More than 30 s; progress must keep moving | [DOC] |
| `CancellableIntent` (26.4) | Tells you `timeout` or `userCancelled` | [SDK] |
| Confirmation by Siri AI | Siri can ask "are you sure" by itself for actions with side effects | [W26-343] |

## 2. Limits

### 2.1 Time
- **30 seconds** in the background on iOS and watchOS, then the system cancels. `LongRunningIntent` extends it on 27 [DOC longrunningintent][W26-345].
- No page I found says how long Siri waits before it sounds stuck. Aim for under 5 s for moves and under 10 s for "what do you see" [INFER].

### 2.2 Network and process
- `perform()` is async, and Apple's own samples upload files and call servers in it. HTTPS to the dashboard is normal use [DOC].
- Intents that are only in the app target run in the **app process**, started in the background without showing the app [INFER; DOC says it for `LiveActivityIntent`].
- If the same intent is also in an extension, the system prefers the app when it is already running, and otherwise launches the extension [W26-345]. `allowedExecutionTargets` (27) fixes the choice: `.main`, `.appIntentsExtension`, `.widgetKitExtension` [SDK].
- Widget buttons with a plain `AppIntent` run in the **widget extension** by default. `LiveActivityIntent` runs in the app [DOC].
- So the server address and token must be in an App Group and a shared keychain group [INFER].
- A direct LAN connection to a duck needs the local network permission. There is an error for it, `AppIntentError.PermissionRequired.localNetwork` [SDK]. The public dashboard address avoids this [INFER].

### 2.3 Lock screen
- The default policy is `.alwaysAllowed`: the intent runs **while locked** [DOC]. Keep it for Stop. Set `.requiresAuthentication` for walking and for camera answers.
- With `.requiresAuthentication`, one unlocked device is enough: an unlocked watch can run it on a locked iPhone [DOC].
- **Buttons in widgets and Live Activities do nothing on a locked phone** until it is unlocked [DOC]. A Stop button there is not a lock-screen stop. A **control** can run locked, because authentication is an option there [DOC, partly INFER].

### 2.4 Apple Watch, HomePod, AirPods, car
- **Watch:** App Shortcuts must come from a **watchOS app on the watch**. Shortcuts of the iPhone app do not run there [W23-10102]. The preview lists iOS, iPadOS, macOS and visionOS only [DOC].
- **HomePod:** App Shortcuts run through the iPhone (16.2+) and may not open an app. The `full:` text of the dialog is spoken [W23-10102]. HomePod is not on the Siri AI device list [DOC support 127893]. Whether phrases still work there once the app has tools is **unknown**.
- **Car and AirPods:** the same phrases work, voice only [INFER; W26-343 for AirPods].

### 2.5 Languages, regions, devices for Siri AI [DOC support.apple.com/127893, 14 Dec 2026]
- Languages: English, French, Japanese, Korean, Portuguese, Spanish. **Turkish**, Vietnamese, Norwegian and Traditional Chinese are coming "soon" [Apple news, 3 Nov 2026]. Device and Siri language must be the same.
- iPhone 15 Pro or later (not iPhone 15). Watch Series 9, Ultra 2, SE 3 or later, with a Siri AI iPhone nearby.
- **Not in the EU on iOS, iPadOS and watchOS.** Not with a mainland China account. Not under 13. Server features have daily limits.
- App Shortcuts work in each language you translate the phrases into (`AppShortcuts` String Catalog) [W23-10102].

## 3. A Siri-like voice conversation

- **Side button:** `@AppIntent(schema: .assistant.activate)`, iOS 26.2+, entitlement `com.apple.developer.side-button-access.allow`. **Japan only**: a Japanese Apple Account and being in Japan. I found nothing for the US [DOC].
- **Action button (everywhere):** the user picks one of your App Shortcuts or controls [DOC]. Use an intent with `.foreground(.immediate)` that opens the talk screen and starts the audio session.
- **Microphone without opening the app:** `AudioRecordingIntent` must start a Live Activity, or recording stops [DOC].
- **Car:** CarPlay has a **voice-based conversational app** category, iOS 26.4+, entitlement `com.apple.developer.carplay-voice-based-conversation`. You request it from Apple, and an app may not combine it with another CarPlay category [DOC, CarPlay Developer Guide Oct 2026]. Voice must be the main mode at launch, with no text or pictures as answers. I found no region limit.
- Siri itself does not hand over an open conversation. Each Siri turn is one intent call [INFER].

## 4. Widgets, controls, Live Activities

| Item | Fact | Source |
|---|---|---|
| `ControlWidget` | iOS 18+, watchOS 26+. Control Center, Lock Screen, Action button | [SDK][DOC] |
| iPhone controls on the watch | Appear without a watch app and **run on the iPhone**. Controls that open the iPhone app do not appear | [W25-334] |
| Watch app controls | Run on the watch. Control Center, Smart Stack, Action button on Ultra | [W25-334] |
| Widget buttons | `Button(intent:)`. Parameters must already have values; widgets do not ask | [DOC] |
| `WidgetPushHandler` | iOS 26+, watchOS 26+. `apns-push-type: widgets`, topic `<bundle>.push-type.widgets`, body `{"aps":{"content-changed":true}}`. Budgeted, may be late | [SDK][DOC] |
| `ControlPushHandler` | Push for controls, iOS 18+, watchOS 26+ | [SDK] |
| Live Activity on the watch and in CarPlay | Automatic from the iPhone. `.supplementalActivityFamilies([.small])` gives your own layout | [DOC][W25-278] |
| Live Activity limits | 8 h active, no network of its own; updates come from the app or by push | [DOC] |
| CarPlay widgets | iOS 26, all CarPlay cars, `systemSmall`. Touch works on touchscreens | [W25-278] |
| `RelevanceConfiguration` | watchOS 26+ only. Shows the widget in the Smart Stack when relevant | [SDK] |

Push needs an APNs key and a sender on the dashboard server. The widget extension needs the push capability [DOC].

## 5. Recommendation

### 5.1 Build two flavours from one code base
- **Owner's phone:** compile with a flag such as `SIRI_TOOLS`. Tools on, ordinary speech, free text.
- **App Store, external testers, or a phone without Siri AI:** flag off, App Shortcuts only.

Apple says App Store builds may contain the tool code, because the system ignores it there [DOC]. That App Shortcuts then answer Siri as before is [INFER]. The flag removes the doubt, and lets you switch back if the preview misbehaves.

### 5.2 Intents and phrases (app display name "Duck", synonym "Quack")

All run in the **app process, in the background**, except the talk intent.

| Intent | App Shortcut phrases (work on iOS 26+) | Preview speech (27.3) | Locked? |
|---|---|---|---|
| `StopDuckIntent` | "Stop the Duck", "Stop Duck", "Duck stop" | "Stop!" while a Live Activity is active | yes |
| `WalkDuckIntent` | "Make the Duck walk forward / backward / left / right", "Tell Duck to walk forward" | "Make the duck walk forward for five seconds" | no |
| `LookDuckIntent` | "Tell Duck to look down", "Tell the Duck to look left" | "Quack should look at the floor" | yes |
| `AskDuckIntent` | "Ask my Duck what it sees", "What does the Duck see" | "Ask Duck if the door is open" | make it no if the camera is private |
| `RunMoveIntent` | "Make the Duck do \<move>", moves from the server list | same, looser wording | no |
| `TellDuckIntent` | "Give the Duck an order", "Talk to Duck" → Siri asks → free text | "Tell Duck to go to the kitchen and dance" | no |
| `TalkWithDuckIntent` | not in my build. Make it a control or App Shortcut for the Action button, and move "Talk to Duck" here | n/a | opens the app |

- The phrases build [BUILD]. That Siri hears them as written, and the preview column, are [INFER]: say each one on the phone.
- "Tell Quack to look down" depends on the synonym test in 1.1.
- The locked column is my proposal. `snip/Intents.swift` sets the policy only on Stop and Walk; add it to the others.

### 5.3 Swift that is easy to get wrong

The full files in `snip/` type-check for iOS 26.0 with Swift 6 (the shared ones for watchOS 26.0 too) and pass a real iOS build. The code here is shortened from them, so copy from the files. The `SIRI_TOOLS` flag is my addition and is not in the files.

**Tool on an iOS 26 target.** `@AppIntent(.tool)` on an intent available in iOS 26 fails: "'AppIntent' is only available in iOS 27.3 or newer". The macro only writes this extension, so write it yourself:

```swift
#if os(iOS) && SIRI_TOOLS   // ToolIntent is unavailable on watchOS
@available(iOS 27.3, *) extension StopDuckIntent: ToolIntent {}
@available(iOS 27.3, *) extension WalkDuckIntent: ToolIntent {}
#endif
```

The built metadata marks both forms with the same `ToolIntent` protocol [BUILD]. One difference: the macro form is marked "27.3", the hand-written one "any version". I expect iOS 26 to ignore it, but **check on an iOS 26 phone** [INFER]. Apple's documented form is the macro on a separate `@available(iOS 27.3, *)` type.

**A good tool intent:**

```swift
public struct WalkDuckIntent: AppIntent {
    public static let title: LocalizedStringResource = "Walk Duck"
    public static let description: IntentDescription? =
        "Makes the robot duck walk for a short time, then it stops by itself."
    public static let supportedModes: IntentModes = .background
    public static let authenticationPolicy: IntentAuthenticationPolicy = .requiresAuthentication
    @Parameter(title: "Direction", description: "Where to walk", default: .forward)
    public var direction: WalkDirection            // AppEnum: allowed inside a phrase
    @Parameter(title: "Seconds", description: "How long to walk, in seconds, from 1 to 10",
               default: 2, inclusiveRange: (1, 10))
    public var seconds: Double                     // tool only: not allowed inside a phrase
    @Parameter(title: "Duck", description: "Which duck to move")
    public var duck: DuckEntity
    public init() {}
    public func perform() async throws -> some IntentResult & ProvidesDialog {
        try await DuckClient.shared.walk(duck.id, direction, seconds: seconds)
        return .result(dialog: "\(duck.name) is walking.")
    }
}
```

**Free text, with the answer returned as a value too:**

```swift
@Parameter(title: "Instruction", description: "The person's words for the duck, in their own language",
           requestValueDialog: "What should I tell the duck?")
public var instruction: String

public func perform() async throws -> some IntentResult & ReturnsValue<String> & ProvidesDialog {
    let reply = try await DuckClient.shared.tell(duck.id, instruction)
    return .result(value: reply.text, dialog: "\(reply.text)")
}
```

**Phrases, and no "Which duck?" question when there is only one:**

```swift
AppShortcut(intent: WalkDuckIntent(), phrases: [
    "Walk the \(.applicationName)",                          // keep one without a parameter
    "Make the \(.applicationName) walk \(\.$direction)"],
    shortTitle: "Walk", systemImageName: "figure.walk")

// in DuckQuery: read from a local cache, not from the network
public func suggestedEntities() async throws -> [DuckEntity] { await DuckClient.shared.cachedDucks() }
public func defaultResult() async -> DuckEntity? {
    let all = await DuckClient.shared.cachedDucks(); return all.count == 1 ? all.first : nil
}
// in the app, when the duck list or the move list changes:
DuckShortcuts.updateAppShortcutParameters()
```

**Talk screen, interactive snippet, long task, control, Live Activity button:**

```swift
struct TalkWithDuckIntent: AppIntent {
    static let title: LocalizedStringResource = "Talk with Duck"
    static let supportedModes: IntentModes = .foreground(.immediate)
    @MainActor func perform() async throws -> some IntentResult { /* start AVAudioSession */ .result() }
}
func perform() async throws -> some IntentResult & ShowsSnippetIntent {   // in ShowDuckPanelIntent
    .result(snippetIntent: DuckPanelSnippet(duck: duck))                  // DuckPanelSnippet: SnippetIntent
}
@available(iOS 27.0, *) struct DuckPatrolIntent: LongRunningIntent, CancellableIntent {
    static let title: LocalizedStringResource = "Duck Patrol"
    static var allowedExecutionTargets: IntentExecutionTargets { .main }
    func perform() async throws -> some IntentResult {
        try await performBackgroundTask { progress.totalUnitCount = 60 /* keep updating it */ }
            onCancel: { _ in Task { try? await DuckClient.shared.stop("all") } }
        return .result()
    }
}
StaticControlConfiguration(kind: "duck.control.stop") {
    ControlWidgetButton(action: StopDuckIntent()) { Label("Stop duck", systemImage: "stop.fill") }
}
struct StopDuckLiveIntent: LiveActivityIntent { /* same work as Stop; for the Live Activity button */ }
```

### 5.4 Pitfalls
1. **Siri is not an emergency stop.** It needs a network and some seconds, and a model may choose wrongly. The robot must stop by itself when commands end. Every walk needs a time limit on the server side.
2. **Tool on, phrases off** (section 0, point 4). Do not add "just one tool" to a shipped build.
3. **Type-checking is not enough.** The phrase rules, duplicate query names and missing schema properties fail only in a full build [BUILD]. Give every `EntityQuery` a unique type name.
4. **`TellDuck` can swallow everything.** Its description must say "only when no more specific action fits". Check it with Siri Evaluations.
5. **Money.** If Tell and Ask go through the paid chat model, each Siri request costs. Stop, Walk, Look and Run Move should call the server directly.
6. **Camera privacy.** With the default policy, anyone near the locked phone can ask what the duck sees.
7. Do not run a tool or schema and SiriKit `INSendMessageIntent` for the same job. SiriKit is now "legacy support" [DOC].
8. The preview API and behaviour may change [DOC].

### 5.5 Order of work
1. Shared package: entity, query, enums, six intents. App Shortcuts. Test by voice with tools off.
2. Stop control and a Live Activity while driving.
3. `SIRI_TOOLS` flag, then descriptions, then Siri Evaluations on the owner's phone.
4. Watch app with its own App Shortcuts (exact phrases) and controls.
5. Talk screen on the Action button. Ask Apple for the CarPlay entitlement only if the car matters.

### 5.6 Must be tested on a real phone
- Does "Quack" work as an app-name synonym without an Intents extension?
- With tools in a development build: do App Shortcuts answer on a phone without Siri AI, and on HomePod?
- Does Siri AI ask for confirmation before Walk?
- Does an iOS 26 phone accept the metadata of the hand-written `ToolIntent` extension?

## 6. Sources
- developer.apple.com/documentation/appintents: siri-ai-developer-preview, bringing-custom-actions-and-content-to-siri, orchestrating-complex-actions-with-app-skills, toolintent, app-schema-domains, longrunningintent, cancellableintent, intentexecutiontargets, intentauthenticationpolicy, intentdialog, snippetintent, launching-your-voice-based-conversational-app-from-the-side-button-of-iphone; documentation/updates/appintents; documentation/sirievaluations
- developer.apple.com/documentation: widgetkit (controls, push updates, interactivity), activitykit, carplay/voice-based-conversation, sirikit; CarPlay Developer Guide PDF (13 Oct 2026); HIG: Siri, App Shortcuts, Action button
- developer.apple.com/news/?id=gdk2umrf (3 Nov 2026); support.apple.com/en-us/127893 and 121115
- WWDC26: 212, 240, 343, 344, 345, 8011, 8014. WWDC25: 244, 275, 278, 334. WWDC23: 10102. WWDC22: 10169, 10170
