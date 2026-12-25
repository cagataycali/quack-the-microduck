# The iPhone app

Your flock in your pocket: see what a duck sees, drive it with two sticks, talk to it, and keep Stop close.

**Quack: MicroDuck Control** is a free, open-source remote for MicroDuck robots. It works with your own dashboard, on iPhone, iPad and Apple Watch.

(Picture: Three ducks around an iPhone, which shows what one of them sees and two sticks to drive it)

## Get it

- **[Test it with TestFlight](https://testflight.apple.com/join/SHYrvmfY).** Open this link on your iPhone or iPad. It leads you to TestFlight, Apple's free app for test versions, and from there to Quack. The watch app comes along.
- **App Store:** *Quack: MicroDuck Control* is with Apple for review. The link will be here.
- You can build it from [its source](https://github.com/cagataycali/quack-the-microduck/tree/main/ios) today. See [Build it yourself](https://cagataycali.github.io/quack-the-microduck/ios-app/#build-it-yourself).

You need an iPhone or iPad with iOS 26 or iPadOS 26, and for the watch app watchOS 26. The app is in English.

**No robot yet?** Choose **Try the demo flock** on the first screen. Pretend ducks then live inside the app, with a camera, a map and agents that answer. They need no dashboard, account or network. **Settings → Demo flock** brings them back at any time, and your dashboard stays paired.

## Connect it to your dashboard

1. On a computer or tablet, open your dashboard and go to **Settings → Phones**.
2. Type a name for the phone and choose **Pair a phone**. A code appears.
3. In the app, choose **Scan the dashboard's code** and hold the phone in front of it. The iPhone's own camera app works too.

That is all. Your ducks appear, and Siri and the widgets know them from now on. The code works once, within five minutes. No camera at hand? **Copy link** on the dashboard gives the same code as text, and **Use a pairing link** in the app takes it.

You need a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/). One that you started with `make start` only answers its own computer, so no phone can reach it. Simulated ducks work on a deployed dashboard as well.

**At home and away**

The code holds your dashboard's `https` address, and the app uses that one address everywhere. If you set up the [Cloudflare Tunnel](https://cagataycali.github.io/quack-the-microduck/deployment/), the whole app works on your Wi-Fi and on mobile data alike. If the address only opens in your own network, so does the app.

Pictures and commands take longer on a slow connection. **Settings**, then your dashboard, shows how long a message takes. Driving feels direct below 150 milliseconds.

### How it works, for the curious

The code gives this phone a key of its own. The app then talks straight to your dashboard, with no server of ours in between.

**The code, the key and what it may do**

- **A code, then a key.** The code is a link with the dashboard's address and a one-time secret. The app trades it for a key of its own. Your owner token and passkeys never reach the phone.
- **Where the key lives.** In the keychain of this one device. It does not move to another phone with a backup. Siri and the widgets use the same key, and a paired Apple Watch gets a copy. The dashboard keeps only a fingerprint of it.
- **How they talk.** Over HTTPS and WebSockets, straight to the address in the code. There is no server of ours in between, only what you set up yourself, such as the tunnel. The app refuses an unencrypted address outside your own network, and never follows a redirect with the key.
- **What the key may do.** Everything you can do, except pair or remove phones and manage passkeys.
- **How to end it.** **Remove** under **Settings → Phones** on the dashboard ends the key at once and closes the phone's connections. **Forget this dashboard** in the app deletes the key from the phone.

[Pair a phone](https://cagataycali.github.io/quack-the-microduck/phones/#for-app-developers) has the protocol, if you want to write an app of your own.

### When the connection drops while you drive

The duck stops. The app sends your sticks ten times a second, and the dashboard ends the walk when nothing new has arrived for about a third of a second. It also refuses steering that arrives too late. The app lets go by itself when the camera picture stops, when you open something over the controls and when you leave the app.

After a lost connection you can drive on as soon as the duck answers again. A move that already runs plays to its end.

## Take the tour

(Film: One duck, from its camera to its map. **STOP** stays above the tabs on every screen.)

(Picture: The Duck tab with the duck's camera, its 3D twin and buttons for favourite actions)
**Duck.** Camera and 3D twin, favourites, and one line to ask for anything.

(Picture: The Drive tab with the camera across the screen and two sticks)
**Drive.** Two sticks over the camera or the 3D twin.

(Picture: The floor map with rooms, named places and the duck on its way)
**Map.** Tap a spot to send the duck there.

(Picture: A conversation: asked what it sees, the duck shows its camera picture and answers)
**Talk.** One conversation with your agents, by text or voice.

### See

The **Duck** tab shows the camera and the 3D twin. Tap the small one to swap them, and tap a spot in the large camera picture to make the duck look there. The first chip on the picture says how the duck is and switches its motion on or off. Press **Picture in Picture** to keep the camera in a floating window while you use other apps. The window only shows, it never drives. You can save a picture or a clip of up to a minute to Photos. A simulated duck has no camera, so you see its twin.

On a real duck, the picture shows [AprilTags](https://cagataycali.github.io/quack-the-microduck/dashboard/#see-apriltags-during-a-move) with their names. Tap one and its name goes into your message, so you can write “go to” and tap the tag. **Look** turns the head to it. **Objects** frames what the duck recognises; switch it off for a clear picture. **Depth** shows how far away things are, with the nearest one in blue. If your dashboard uses [Locate Anything](https://cagataycali.github.io/quack-the-microduck/deployment/#choose-what-it-recognises), **Look for** finds what you name.

### Drive

The left stick walks. The right stick turns, or looks around after you tap the eye. Pick one of three paces. The trays below hold moves, faces, sounds, light, body, combos and games. Hold a tile to add it to your favourites.

- Tap the picture and the duck looks there.
- Turn the phone on its side for the whole picture.
- Connect a game controller, or a keyboard with the keys you know from [the dashboard](https://cagataycali.github.io/quack-the-microduck/dashboard/#keys-and-gamepad).
- Choose **All ducks** at the top to drive several at once.

### Map

The duck draws a map of your floor. Tap a spot to send it there or to give the spot a name. The map also shows what the camera recognised and the way the duck goes. **Look around**, **Explore** and **Wander** fill it in. [Let your duck roam](https://cagataycali.github.io/quack-the-microduck/roam/) has more.

### Talk

You see the same conversation as on the dashboard, with what you said by voice or in Telegram. Write, dictate, or send along what the duck sees. Each step of an answer opens when you tap it, and so does **Its reasoning**, when the model shares it. The agent puts suggestions above the text field and changes them while it works.

- **Voice call:** talk with the agent through the phone, also while it is locked, or through [the duck's own microphone and speaker](https://cagataycali.github.io/quack-the-microduck/duck-audio/).
- **Live session:** the agent watches and listens while you show it things. A simulated duck looks through your phone's camera, a real one through its own.
- **Agents:** switch the Thinker on or off, read what the agents remember, and choose what they may do. [Talk to your duck](https://cagataycali.github.io/quack-the-microduck/agents/) explains each one.

Chat, voice and the Thinker use the model and the account you set up on the dashboard. Before something you do first goes to an AI service, the app names the service, lists what is sent and asks you: **Allow** or **Not now**. You can change your answers under **Settings → Privacy**. The [privacy policy](https://cagataycali.github.io/quack-the-microduck/ios-privacy/) says what goes to which service.

(Picture: The Flock tab with buttons for all ducks, and one duck with its live camera)
**Flock.** Every duck, and the way to the rest of the app.

(Picture: The Health page in Care, with battery, temperatures and motors)
**Care.** Health, power, Wi-Fi, updates and the duck's diary.

(Picture: One recorded run with its video, a switch to 3D, and how the duck walked at that moment)
**Runs.** Watch again what a duck did and why.

### Flock, moves, care, runs and friends

| Where | What it does |
| --- | --- |
| **Flock** | All your ducks with battery and state. Add one, find one, switch their motion on or off. |
| **Moves** | The gallery from Hugging Face with films. Rehearse a move in the dashboard's physics, teach it to a duck and run it. See [Teach your duck a trick](https://cagataycali.github.io/quack-the-microduck/moves/). |
| **Care** | Start, rest and restart a real duck, set its Wi-Fi, looks and tags, install updates and see its photos. See [Care](https://cagataycali.github.io/quack-the-microduck/robot/#care). |
| **Runs** | Watch a [run](https://cagataycali.github.io/quack-the-microduck/dataset/) again in 3D, video and sound. Rate it, export it, or send it to Hugging Face. |
| **Friends** | Invite someone with a link or a code, to drive or only to watch, for an hour or up to 30 days. They need a browser, not the app. |

## Siri and Shortcuts

Say “Siri”, then one of these. Nothing has to be set up, but the name **Quack** has to be in the sentence.

| Say | What happens |
| --- | --- |
| “Stop Quack” | Walking, trips, games and combos of every duck end. |
| “Make Quack walk forward” | It walks a short way and stops by itself. Also backward, left and right. |
| “Turn Quack around” | It turns. Also left and right. |
| “Tell Quack to look down” | It moves its head. Also up, left and right. |
| “Send Quack to the kitchen” | It goes to a place you named on the map. |
| “Ask Quack what it sees” | You get its camera picture and an answer. |
| “How is Quack” | Its battery and how it feels. |
| “Tell Quack something” | Siri asks what, and passes it to the agent. |
| “Talk to Quack” | Opens a voice call. |

Siri asks first before it sends a real duck to a place or runs a move that may make it fall. Siri, the widgets and the agent never switch the motion of a real duck on: they say that it is off, and you switch it on in the app. Stop, looking around and the battery work while the phone is locked. Walking, the camera and the chat need an unlocked phone. If Siri says “Open Quack first”, the app has [a question for you](https://cagataycali.github.io/quack-the-microduck/ios-support/#questions-about-ai-services) that Siri cannot ask. The Shortcuts app holds every action, to combine with a time, a place or a tag.

## Widgets, controls and Live Activities

(Picture: Quack's widgets on the Home Screen)
**Widgets.** The flock, one duck with Stop and two actions, its camera, and shortcuts to ask or talk.

(Picture: The page Siri and Shortcuts, with sentences to say)
**Siri.** The app lists what you can say, and lets you try it.

(Picture: A Live Activity on the Lock Screen while the duck is busy)
**Live Activity.** A drive, game or call on the Lock Screen and in the Dynamic Island.

- **Widgets** go on the Home Screen and the Lock Screen. iOS refreshes them about every quarter of an hour, and each says how old its state is. The camera widget stays off until you switch it on in its settings.
- **Controls** for Control Center, the Lock Screen and the Action button: **Stop**, **Talk**, a favourite action and the **Thinker**. Stop also works while the phone is locked.
- **Live Activities** show a drive, a game, a voice call or a live session, each with a button to end it.

## Apple Watch

(Picture: Driving on the watch, with a round pad, a hint at the Digital Crown and the Stop button)
**Watch.** Walk with the pad, turn with the crown, and Stop below.

Before Quack is paired on your iPhone, the watch app shows the duck and the words “Open Quack on your iPhone”. Below that it says: “Pair it with your dashboard there. This watch follows by itself.” Keep the watch app open and the iPhone near until your duck appears.

Drive with a pad on the screen and turn with the Digital Crown, start an action, look through the camera, dictate a question, or stop every duck. A complication shows battery and mood on the watch face.

| | iPhone near | Watch alone |
| --- | --- | --- |
| Stop, state, camera, Thinker | Yes | Yes |
| Questions, also ones that move the duck | Yes | Yes, while its motion is switched on |
| Walk, actions, turn the head, switch motion on, get up | Yes | No, they go through the iPhone |

Alone, the watch needs its key from the iPhone and a Wi-Fi or mobile connection of its own that reaches your dashboard. Without them **Stop does not get through either**, and the watch says: “Stop unconfirmed. Try again, or pick up the duck.”

## iPad

(Picture: Driving on an iPad, with the camera across the screen, both sticks, the map and Stop)

The same app fills an iPad, upright and on its side. In **Drive**, the sticks stay in place while a tray is open beside them.

## Stay safe

> [!WARNING]
> A real duck walks, and the app can move it from another room.
>
> - Keep the duck on a clear, level floor, never on a table, and in sight. Keep people and pets away.
> - A real duck that is new to your dashboard stays still until you press **Switch motion on**, once. The app asks before it does that. Motion then stays on, for every screen, friend and agent, until somebody presses **Switch motion off**. In **Drive**, both are behind the power button at the top right.
> - **STOP** ends walking, trips, games and combos of every duck. A single move that already runs plays to its end, and the motors keep their power.
> - Stop needs a connection. If the app says “Stop unconfirmed”, the duck may still be walking: press again, or pick it up.
> - Everybody who may drive can drive at any time. The newest press counts, on whatever screen.

## Build it yourself

You need a Mac with Xcode 27 and an Apple account. There are no packages to download.

1. Clone the repository and open `ios/Quack.xcodeproj`.
2. In `ios/Config/Quack.xcconfig`, set your own team and a bundle id of your own. Every other name follows from these two.
3. Choose the **Quack** scheme and your phone or a simulator, then run.

In a simulator, start with **Try the demo flock**. `ios/README.md` explains the folders, the scripts and the tests, and [Contributing](https://cagataycali.github.io/quack-the-microduck/project/contributing/#the-iphone-app) how to send a change.

## Help and privacy

[Help with the Quack app](https://cagataycali.github.io/quack-the-microduck/ios-support/) has first aid and our contact. The [privacy policy](https://cagataycali.github.io/quack-the-microduck/ios-privacy/) says what the app keeps and sends.
