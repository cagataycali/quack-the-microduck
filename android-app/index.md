# The Android app

Your flock in your pocket: see what a duck sees, drive it with two sticks, talk to it, and keep Stop close.

**Quack for Android** is an open-source remote for MicroDuck robots. It works with your own dashboard, on phones, tablets and Wear OS watches. It is free, and it needs no account and no Google services.

(Picture: Five screens of the app: a duck with its camera, driving with two sticks, the floor map, a chat about what the duck sees, and driving from a watch)

## Get it

**[Download Quack.apk](https://github.com/cagataycali/quack-the-microduck/releases/latest/download/Quack.apk)** for phones and tablets with Android 9 or later. The app is in English. It is not in Google Play, so your phone asks a few questions the first time. [Install it](https://cagataycali.github.io/quack-the-microduck/android-app/#install-it) goes through them.

- **For a watch** with Wear OS 3 or later there is a second file, `Quack-watch.apk`. [On your watch](https://cagataycali.github.io/quack-the-microduck/android-app/#on-your-watch) says how to get it there.
- **All versions**, with what is new in each, are on the [release page](https://github.com/cagataycali/quack-the-microduck/releases).
- You can also [build it yourself](https://cagataycali.github.io/quack-the-microduck/android-app/#build-it-yourself).

**No robot yet?** Choose **Try the demo flock** on the first screen. Pretend ducks then live inside the app, with a camera, a map and agents that answer. They need no dashboard, account or network. **Settings → Demo flock** brings them back at any time, and your dashboard stays paired.

### Install it

You have never installed an app from outside Google Play? These are all the steps. The words differ a little from phone to phone.

1. Open this page on your phone and tap **[Download Quack.apk](https://github.com/cagataycali/quack-the-microduck/releases/latest/download/Quack.apk)**. The browser may warn you that this kind of file can harm your phone. It says so about every app that does not come from a store. Choose **Download anyway**.
2. Open the file from the browser's message, or later from **Downloads** in your Files app.
3. The first time, Android says that your browser may not install unknown apps. Tap **Settings**, switch on **Allow from this source** and go back.
4. Tap **Install**.
5. Google Play Protect may ask to **scan the app**, because it has not seen it before. The scan sends details of the app to Google, nothing of yours from inside it, and takes a moment. That is a good idea with any app from outside Google Play. Quack also installs without it.
6. Open **Quack**. You can now take the permission of step 3 away from your browser again.

**If the phone says no**

| If the phone says no | What to do |
| --- | --- |
| There is no way to allow it, on a Samsung | **Auto Blocker** blocks apps from outside the stores. Open **Settings → Security and privacy → Auto Blocker**, switch it off, install Quack and switch it on again. |
| There is no way to allow it, on another phone | **Advanced Protection** (Android 16 and later) does the same. A phone from work or school may not allow it at all. |
| “App not installed” | Your phone has an older Android than 9 or no space left, or it has a Quack that was signed with another key, such as one you built. Remove that one first. |

> [!NOTE]
> Only take Quack from this page or from the project's [release page](https://github.com/cagataycali/quack-the-microduck/releases). If somebody sends you the file, [check it](https://cagataycali.github.io/quack-the-microduck/android-app/#check-the-file) first.

### Update it

The app does not update itself, and it does not look for updates. Download the new file in the same way and tap **Update**. Your dashboard stays paired and your settings stay. The version you have is at the end of the app's **Settings**.

To hear about new versions, open the project on [GitHub](https://github.com/cagataycali/quack-the-microduck), then choose **Watch → Custom → Releases**. That needs a GitHub account.

Every version is signed with the same key, and Android installs an update only when the key is the same. So nobody else can slip you a changed Quack as an update.

Google plans [more checks](https://developer.android.com/developer-verification) for apps from outside the stores from 2027 on. If they change these steps, this page will say how.

### Check the file

Nobody has to do this, but everybody can. You need a computer with the file on it.

**Is the download complete, and does it come from us?**

**Is the download complete and unchanged?** The release page has a file `SHA256SUMS.txt` with a long number for each app. Yours has to be the same.

```sh
sha256sum Quack.apk                  # Linux
shasum -a 256 Quack.apk              # Mac
certutil -hashfile Quack.apk SHA256  # Windows
```

**Does it come from us?** `apksigner`, a part of the [Android SDK build tools](https://developer.android.com/tools/apksigner), shows who signed it:

```sh
apksigner verify --print-certs Quack.apk
```

The SHA-256 digest of the certificate has to be this one, for both apps and for every version:

```text
CA:AC:08:0D:0D:EA:83:B6
51:C8:97:5B:36:4D:FF:55
7A:52:21:E7:E6:12:F9:F0
CE:00:E3:20:19:9D:AE:3F
```

`apksigner` writes the same number in small letters and without the colons: `caac080d0dea83b651c8975b364dff557a5221e7e612f9f0ce00e320199dae3f`.

## Connect it to your dashboard

1. On a computer or tablet, open your dashboard and go to **Settings → Phones**.
2. Type a name for the phone and choose **Pair a phone**. A code appears.
3. In the app, choose **Scan the dashboard's code** and hold the phone in front of it.

That is all. Your ducks appear, and widgets and tiles know them from now on. The code works once, within five minutes. No camera at hand? **Copy link** on the dashboard gives the same code as text, and **Use a pairing link** in the app takes it. If you open that link on the phone, it leads to Quack too.

You need a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/). One that you started with `make start` only answers its own computer, so no phone can reach it. Simulated ducks work on a deployed dashboard as well.

**At home and away**

The code holds your dashboard's `https` address, and the app uses that one address everywhere. If you set up the [Cloudflare Tunnel](https://cagataycali.github.io/quack-the-microduck/deployment/), the whole app works on your Wi-Fi and on mobile data alike. If the address only opens in your own network, so does the app.

Pictures and commands take longer on a slow connection. **Settings**, then your dashboard, shows how long a message takes. Driving feels direct below 150 milliseconds.

### How it works, for the curious

The code gives this phone a key of its own. The app then talks straight to your dashboard, with no server of ours in between.

**The code, the key and what it may do**

- **A code, then a key.** The code is a link with the dashboard's address and a one-time secret. The app trades it for a key of its own. Your owner token and passkeys never reach the phone.
- **Where the key lives.** On this one phone, encrypted with a second key that never leaves Android's Keystore. It is in no backup and does not move to another phone. Widgets and tiles use the same key, and a watch gets a copy from the phone. The dashboard keeps only a fingerprint of it.
- **How they talk.** Over HTTPS and WebSockets, straight to the address in the code. There is no server of ours in between, only what you set up yourself, such as the tunnel. The app refuses an unencrypted address outside your own network, and never follows a redirect to another address with the key.
- **What the key may do.** Everything you can do, except pair or remove phones and manage passkeys.
- **How to end it.** **Remove** under **Settings → Phones** on the dashboard ends the key at once and closes the phone's connections. **Forget this dashboard** in the app deletes the key from the phone.

[Pair a phone](https://cagataycali.github.io/quack-the-microduck/phones/#for-app-developers) has the protocol, if you want to write an app of your own.

### When the connection drops while you drive

The duck stops. The app sends your sticks ten times a second, and the dashboard ends the walk when nothing new has arrived for about a third of a second. It also refuses steering that arrives too late. The app lets go by itself when the camera picture stops, when you open something over the controls and when you leave the app.

After a lost connection you can drive on as soon as the duck answers again. A move that already runs plays to its end.

## Take the tour

**STOP** stays above the tabs on every screen.

(Picture: The Duck tab with the duck's 3D twin, its camera and a line to ask for anything)
**Duck.** Camera and 3D twin, favourites, and one line to ask for anything.

(Picture: The Drive tab with the camera across the screen and two sticks)
**Drive.** Two sticks over the camera or the 3D twin.

(Picture: The floor map with rooms, named places and the duck on it)
**Map.** Tap a spot to send the duck there.

(Picture: A conversation with the agents about what the duck sees)
**Talk.** One conversation with your agents, by text or voice.

### See

The **Duck** tab shows the camera and the 3D twin. Tap the small one to swap them, and tap a spot in the large camera picture to make the duck look there. The first chip on the picture says how the duck is and switches its motion on or off. Press **Picture in Picture** to keep the camera in a floating window while you use other apps. The window shows the picture and has a Stop button. It never drives. You can save a picture or a clip of up to a minute to your gallery. A simulated duck has no camera, so you see its twin.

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

You see the same conversation as on the dashboard, with what you said by voice or in Telegram. Write, dictate, or send along what the duck sees. Each step of an answer opens when you tap it, and so does **Its reasoning**, when the model shares it.

- **Voice call:** talk with the agent through the phone, also while it is locked, or through [the duck's own microphone and speaker](https://cagataycali.github.io/quack-the-microduck/duck-audio/).
- **Live session:** the agent watches and listens while you show it things. A simulated duck looks through your phone's camera, a real one through its own.
- **Agents:** switch the Thinker on or off, read what the agents remember, and choose what they may do. [Talk to your duck](https://cagataycali.github.io/quack-the-microduck/agents/) explains each one.

Chat, voice and the Thinker use the model and the account you set up on the dashboard. Before something you do first goes to an AI service, the app names the service, lists what is sent and asks you: **Allow** or **Not now**. You can change your answers under **Settings → Privacy**. The [privacy policy](https://cagataycali.github.io/quack-the-microduck/android-privacy/) says what goes to which service.

(Picture: The Flock tab with search, buttons for the chosen ducks, and one duck with its live camera)
**Flock.** Every duck, and the way to the rest of the app.

(Picture: Care, with how the duck is, its battery and temperatures, and an update that is ready)
**Care.** Health, power, Wi-Fi, updates and the duck's diary.

(Picture: The list of recorded runs, each with what the duck did, when, and who started it)
**Runs.** Watch again what a duck did and why.

### Flock, moves, care, runs and friends

| Where | What it does |
| --- | --- |
| **Flock** | All your ducks with battery and state. Add one, find one, switch their motion on or off. |
| **Moves** | The gallery from Hugging Face with films. Rehearse a move in the dashboard's physics, teach it to a duck and run it. See [Teach your duck a trick](https://cagataycali.github.io/quack-the-microduck/moves/). |
| **Care** | Start, rest and restart a real duck, set its Wi-Fi, looks and tags, install updates and see its photos. See [Care](https://cagataycali.github.io/quack-the-microduck/robot/#care). |
| **Runs** | Watch a [run](https://cagataycali.github.io/quack-the-microduck/dataset/) again in 3D, video and sound. Rate it, export it, or send it to Hugging Face. |
| **Friends** | Invite someone with a link or a code, to drive or only to watch, for an hour or up to 30 days. They need a browser, not the app. |

## Outside the app

**Flock → Shortcuts and widgets** shows everything in this chapter in the app itself. Its **Add** buttons put widgets on your home screen, if your launcher allows that, and tiles into Quick Settings, from Android 13 on.

### Widgets

Hold a free place on your home screen, choose **Widgets** and look for **Quack**. Hold a widget to change its size, its duck or its buttons.

| Widget | What it does |
| --- | --- |
| **Duck** | One duck, with Stop and two actions of your choice. |
| **Flock** | How all your ducks are doing. |
| **Camera** | The last picture your duck's camera took. It stays off until you switch it on in its settings. |
| **Ask** | Opens the chat with your duck. |
| **Talk** | Opens a voice call with your duck. |
| **Duck command** | One command of your choice as an icon, such as a favourite move. |

A widget asks your dashboard for news about every half hour, when you open the app, and when you tap its arrow. It says how old its news is.

### Quick Settings tiles

Swipe down twice from the top of the screen, tap the pencil and drag the tiles you want into the panel: **Stop ducks**, **Talk to duck**, **Wake or rest**, **Duck action** and **Thinker**. Hold a tile to choose its duck or its command.

**On a locked phone**, Stop, looking around, sounds, the light and the battery work at once. Walking, the camera and the chat ask you to unlock it first.

Widgets, tiles, other apps and the agent never switch the motion of a real duck on. They say that it is off, and you switch it on in the app. A walk or a trip that you start from one of them goes on when you leave Quack, with **Stop** in its notification.

### The app's icon

Hold the icon of Quack for **Stop**, **Talk**, **Ask** and your ducks by name.

### Share with Quack

Share a text from any app and choose **Quack**: it becomes a message to your duck, which you can still change before you send it. A picture of a pairing code works too. Your duck takes no other pictures; it sees only through its own camera.

### Notifications

| Kind | When |
| --- | --- |
| **While something runs** | During a call, a live session, a game, a drive or a trip. It shows what the duck does and has a button to stop it. It makes no sound. From Android 16 on it can stand beside the clock as a live update. |
| **Stop did not arrive** | A Stop from a widget, a tile or a notification could not reach your duck. It rings, because the duck may still walk. |
| **Answers** | What came of something you asked for outside the app, and questions before a real duck walks by itself. |
| **Your ducks** | A real duck's battery runs low, or it fell over. While the app is closed it asks your dashboard about every half hour, so do not count on it in a hurry. |

You can silence each kind by itself in Android's settings. The app works without notifications too; the buttons on the locked screen are missing then.

### Commands from other apps

Automation apps such as Tasker or MacroDroid can give your ducks commands: look at the camera when the doorbell rings, or let the duck rest at ten. Other apps may do nothing until you switch on **Allow commands** under **Flock → Shortcuts and widgets → Commands from other apps**. There you also find the key they need, and a second switch, **May move a real duck**. Allow that one only where the floor is clear, with no stairs or edges: another app cannot look.

**Every field and every command for Tasker, MacroDroid and adb**

In Tasker, add the action **Send Intent** with these values:

| Field | Value |
| --- | --- |
| Action | `technology.tiny.quack.action.` and the name of the command, such as `technology.tiny.quack.action.CHECK` |
| Package | `technology.tiny.quack` |
| Target | **Broadcast Receiver** |
| Extra | `key:` and the key from the app |
| Extra | what the command needs, such as `direction:left` |

| Command | Extras, and what it does |
| --- | --- |
| `STOP` | Ends walking, trips, games and combos. It needs no key, only the switch. |
| `WALK` | `direction`: forward, backward, left or right. `metres` or `seconds` if you like. |
| `TURN` | `direction`: left, right or around. `degrees` if you like. |
| `LOOK` | `direction`: up, down, left, right or ahead. `degrees` if you like. |
| `SIT`, `STAND` | Sits down, stands up. |
| `GO` | `place`: a place you named on the map. |
| `EXPRESSION`, `SOUND`, `MOVE` | `name`: one that your duck knows. |
| `STEPS` | `steps`: several in a row, such as `walk forward 2, look left`. |
| `LIGHT` | `colour`, `percent`, and `on`: true or false. |
| `TELL` | `message`: what the agent should do or answer. |
| `SEE` | The agent looks through the camera and answers. `question` if you like. |
| `CHECK` | The battery and how the duck feels. |
| `THINKER` | `on`: true or false. Without it, the Thinker changes over. |
| `WAKE`, `REST` | Starts a real duck, or lets it sit down and go soft. |
| `END_GAME` | Ends the game that runs. |

Every command takes the extra `duck` with a name. Without it, Quack means the duck you last looked at in the app.

**To get the answer**, add the extra `reply` with the package name of the app that asks, for Tasker `net.dinglisch.android.taskerm`. It then gets a broadcast `technology.tiny.quack.action.ANSWER` with `ok` (true or false), `text`, `action` (the name of the command) and `id` (what you sent as `id`).

Trips, moves that may make a duck fall, and waking or resting a real duck still ask you first, in a notification. Until you answer, `ok` is false and `text` holds the question. A second answer follows.

From a computer with `adb` it looks like this:

```sh
adb shell am broadcast -p technology.tiny.quack \
  -a technology.tiny.quack.action.LOOK \
  --es key <key> --es direction left
```

Links open a screen of the app: `quack://open/drive`, or `map`, `talk`, `call`, `flock`, `moves`, `care`, `runs` and so on.

## On your watch

(Picture: Driving on a round watch, with a pad and the Stop button)
**Watch.** Walk with the pad, turn with the crown, and Stop below.

Drive with a pad on the screen and turn with the crown or the edge of the watch, start an action, look through the camera, ask a question by voice or keyboard, or stop every duck. There is a **tile** with Stop, and your watch face can show the duck's battery, its mood or a Stop button. **Stop ducks** also stands in the list of apps by itself.

| | Phone near | Watch alone |
| --- | --- | --- |
| Stop, state, camera, Thinker | Yes | Yes |
| Questions, also ones that move the duck | Yes | Yes, while its motion is switched on |
| Walk, actions, turn the head, switch motion on, get up | Yes | No, they go through the phone |

Alone, the watch needs its key from the phone and a Wi-Fi or mobile connection of its own that reaches your dashboard. Without them **Stop does not get through either**, and the watch says: “Stop unconfirmed. Try again, or pick up the duck.”

### Get it onto the watch

> [!WARNING]
> This part is for people who are not afraid of a command line. A watch cannot install a downloaded file by itself, so a computer has to do it, with a developer's tool. The phone app is complete without the watch.

You need a watch with Wear OS 3 or later, a phone with Google Play services, because Android has no other way between a phone and a watch, and a computer with [`adb`](https://developer.android.com/tools/releases/platform-tools) in the same Wi-Fi as the watch.

1. On the computer, download **[Quack-watch.apk](https://github.com/cagataycali/quack-the-microduck/releases/latest/download/Quack-watch.apk)**. Install `Quack.apk` on the phone from the same release.
2. On the watch, open **Settings → About watch** and tap **Build number** seven times. On a Galaxy Watch it is **Software version**, under **Software information**. **Developer options** then appear in the settings.
3. There, switch on **ADB debugging** and **Wireless debugging**, and allow your Wi-Fi.
4. Under **Wireless debugging**, choose **Pair new device**. The watch shows a code and an address. Type them on the computer:

    ```sh
    adb pair <address>:<port>
    ```

5. Go back one step. The address there has another port. Connect to it and install the app:

    ```sh
    adb connect <address>:<port>
    adb -s <address>:<port> install Quack-watch.apk
    ```

6. Switch **ADB debugging** off again. It costs battery, and nobody should reach your watch that way.

Updates go the same way. There are also apps for the phone that take over the computer's part, such as *Wear Installer 2*. They are not ours, and we have not tested them.

> [!WARNING]
> Never open `Quack-watch.apk` on the phone. Both apps have the same name for Android, because only then they may talk to each other. The watch app would take the place of the phone app. If it happened, remove Quack and install `Quack.apk` again.

### The first time

Pair the phone with your dashboard first. Then open Quack on the watch with the phone near, and wait until your duck appears. Before that, the watch shows the duck and the words “Open Quack on your phone”. Below that it says: “Pair it with your dashboard there. This watch follows by itself.”

## Tablets and foldables

(Picture: Driving on a tablet, with the camera across the screen, both sticks, the map and Stop)

The same app fills a tablet, upright and on its side. The tabs then stand at the edge, and there is room for two things beside each other.

## What the app may do

Android asks you about each of these at the moment you first need it. You can say no, and change your mind in Android's settings under **Apps → Quack → Permissions**.

| Permission | What for | Without it |
| --- | --- | --- |
| **Camera** | Scanning the dashboard's code and a duck's setup label, and showing a simulated duck something in a live session | Use the pairing link. |
| **Microphone** | Voice calls, live sessions and dictation | Write instead. |
| **Notifications** (Android 13 and later) | What runs now with Stop, and [the other kinds](https://cagataycali.github.io/quack-the-microduck/android-app/#notifications) | The app works, only quietly. |
| **Nearby devices** (Android 17 and later) | Reaching a dashboard on your own network. Android calls that “nearby devices”. | A dashboard with a public address still works. The watch asks for this too; without it, it needs the phone near. |
| **Storage** (Android 9 only) | Saving a picture or clip to your gallery | You cannot save them there. |

The app does not ask for your location, your contacts or your files, and it cannot look through your gallery. It has access to the internet and may keep running while a call, a game or a trip goes on, as every such app does.

**No Google services needed.** The app also runs on phones without them, such as those with GrapheneOS or LineageOS. Only the way to a watch is missing there. Dictation needs a speech recognition on the phone; a phone without one says so.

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

You need JDK 21 and the Android SDK. Gradle fetches the rest.

```sh
git clone https://github.com/cagataycali/quack-the-microduck.git
cd quack-the-microduck/android
scripts/build.sh app
```

The app is then in `app/build/outputs/apk/debug/`. It is signed with a key of your own, so it cannot update a downloaded Quack, and the other way round. Start with **Try the demo flock**. [`android/README.md`](https://github.com/cagataycali/quack-the-microduck/blob/main/android/README.md) explains the parts, the scripts and the tests, and [Contributing](https://cagataycali.github.io/quack-the-microduck/project/contributing/#the-android-app) how to send a change.

## Help and privacy

[Help with the Android app](https://cagataycali.github.io/quack-the-microduck/android-support/) has first aid and our contact. The [privacy policy](https://cagataycali.github.io/quack-the-microduck/android-privacy/) says what the app keeps and sends.

The duck's 3D shape comes from Pollen Robotics' MicroDuck and is shared under [CC BY-NC-SA 4.0](https://creativecommons.org/licenses/by-nc-sa/4.0/). Quack is an independent project. It is not made, endorsed or supported by Pollen Robotics or Google. Android, Google Play and Wear OS are trademarks of Google LLC.
