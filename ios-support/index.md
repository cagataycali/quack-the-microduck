# Help with the Quack app

First aid for the app, our contact, and how to try it without a robot.

**Quack: MicroDuck Control** is a remote for robot ducks, for iPhone, iPad and Apple Watch. You see what your duck sees, walk it with two sticks, talk to it and stop it with one button. The app talks to your own Quack dashboard, a free and open-source program that you run on a computer at home.

## Contact

- Write to [cagatay.developer@gmail.com](mailto:cagatay.developer@gmail.com).
- Or open an issue on [GitHub](https://github.com/cagataycali/quack-the-microduck/issues/new/choose). Issues are public, so everyone can read them.

[How to report a problem](https://cagataycali.github.io/quack-the-microduck/ios-support/#report-a-problem) says what helps us to help you.

## Try it without a robot

You need no robot, dashboard or account to try the app. Choose **Try the demo flock** on the first screen. Pretend ducks then live inside the app: you can drive them, look through their cameras, see their map and chat with them. What you do there goes to no dashboard and to no AI service.

When you have paired a dashboard, **Settings → Demo flock** switches between the pretend ducks and your own.

## What you need for your own ducks

- An iPhone or iPad with iOS 26 or iPadOS 26. The watch app needs watchOS 26.
- A Quack dashboard at an `https` address, with simulated ducks or a real [MicroDuck](https://github.com/pollen-robotics/microduck). [Deployment](https://cagataycali.github.io/quack-the-microduck/deployment/) shows how to set one up.

## Pairing

On your dashboard, open **Settings → Phones**, type a name and choose **Pair a phone**. In the app, choose **Scan the dashboard's code** and hold the phone in front of the code. [Pair a phone](https://cagataycali.github.io/quack-the-microduck/phones/) has the details.

| What you see | What to do |
| --- | --- |
| “This code no longer works” | A code works once, within five minutes. Choose **Pair a phone** again and scan the new code. |
| “Too many attempts” | Wait a minute, then try again. |
| “The dashboard cannot be reached” | Open the dashboard's address in Safari on the same phone. If it does not open there either, check that the dashboard runs. If it opens only on your Wi-Fi at home, the phone has to be on that Wi-Fi. |
| “The dashboard is not running” | Its address answers, but the dashboard behind it does not. Start it and try again. |
| “That is not a Quack dashboard” | Check the address. If it is right, update the dashboard: older ones cannot pair phones. |
| “… does not use https” | Open the dashboard at its `https` address and make a new code there. |
| “Quack may not use your network” | The dashboard is on your own network, and the app may not look there yet. In the iPhone's settings, open **Privacy & Security → Local Network** and switch on **Quack**. |
| The dashboard has no **Phones** in its settings | It was started with `make start` and only answers the computer it runs on. Phones need a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/). |
| The camera does not open or does not read the code | Allow the camera for **Quack** in the iPhone's settings. Or choose **Copy link** beside the code, send the link to your phone and choose **Use a pairing link**. |
| “No longer paired” | The dashboard's owner removed this phone. Scan a new code. |

## Connection and camera

| What you see | What to do |
| --- | --- |
| “Out of reach” | The phone has lost the dashboard. The app keeps trying by itself. Check the phone's connection and that the dashboard runs. |
| “… is offline” | The dashboard runs, but it does not reach the duck. See [Troubleshooting](https://cagataycali.github.io/quack-the-microduck/troubleshooting/). |
| “No picture” | The duck sends no pictures now, and the app keeps trying. If the dashboard shows none either, restart the duck under **Care → Power**. |
| “A simulated duck has no camera” | That is normal. Its 3D twin shows everything it does. |
| “The camera picture stopped, so the duck stopped too.” | Driving by camera needs fresh pictures. Move closer to the Wi-Fi. If you can see the duck yourself, choose **Use 3D** and drive on. |

## The duck does not move

| What you see | What to do |
| --- | --- |
| “Another of your screens has control”, or a friend has it | Your dashboard is an older one. [Update it](https://cagataycali.github.io/quack-the-microduck/deployment/#names-updates-and-recovery), and every screen can drive at any time. Until then choose **Take over** or **Take back**. |
| “Motion is off” | Somebody switched it off, or the duck is new here. Put it on a clear, level floor, then choose **Switch motion on**. Only the owner can. |
| The duck has fallen over | Give it a flat floor and some room, then choose **Get up**. |
| “Driving waits for the picture” | See the last line of [Connection and camera](https://cagataycali.github.io/quack-the-microduck/ios-support/#connection-and-camera). |

The red **STOP** above the tabs ends walking, trips, games and combos of every duck. A single move that already runs plays to its end, and the motors keep their power. Stop needs a connection: if the app says “Stop unconfirmed”, press again, or pick up the duck. Stay near a real duck while it moves.

## Questions about AI services

| What you see | What to do |
| --- | --- |
| “Send your messages to …?”, or your voice, your camera, or what your duck sees | Your dashboard uses this AI service. Read what is sent, then choose **Allow** or **Not now**. After **Not now**, a message you wrote is back in the text field. The app asks once for each kind and service. |
| “Open Quack first. It asks you once before …” | Siri, widgets and the watch cannot ask. Open the app on your iPhone, send a message there or start the Thinker, and answer the question. Then try again. |
| You want to change your answer | Open **Settings → Privacy**. It has one switch for each kind. A Thinker that is on goes on until you turn it off under **Agents**. |

The app does not ask in the demo flock, or while the dashboard uses its built-in commands or a model in your own network. The [privacy policy](https://cagataycali.github.io/quack-the-microduck/ios-privacy/) says what goes to which service.

## Siri, widgets and controls

| What you see | What to do |
| --- | --- |
| Siri does not understand | Keep the name Quack in the sentence: “Stop Quack”, “How is Quack”, “Ask Quack what it sees”. The app speaks English, so Siri has to be set to English. **Settings → Siri and Shortcuts** in the app lists what you can say. |
| Siri does not know a duck, a place or a new move | Open the app once while it is connected. Siri learns the new names then. |
| Siri asks you to unlock the phone | Walking, the camera and the chat need an unlocked phone. Stop works on a locked one. |
| A widget shows an old state | iOS decides when widgets refresh, about every quarter of an hour. A widget says how old its state is. |
| The camera widget shows no picture | It is off until you switch it on. Hold the widget, then choose **Edit Widget**. |

## Apple Watch

| What you see | What to do |
| --- | --- |
| “Open Quack on your iPhone” | Pair the app on your iPhone with your dashboard. If the watch still says this afterwards, open Quack on both, with the iPhone near. If that does not help, please [tell us](https://cagataycali.github.io/quack-the-microduck/ios-support/#report-a-problem). |
| “To walk and act, keep your iPhone near.” | Walking, actions, turning the head and switching motion on go through the iPhone. Without it, the watch needs its key and a connection of its own to stop the ducks, show their state and camera, and answer questions. |
| “Stop unconfirmed. Try again, or pick up the duck.” | Stop did not get through, so the duck may still be walking. Press again, or pick it up. Then check the watch's connection, or bring the iPhone near. |
| “Dashboard out of reach. Trying again…” | The watch has no way to the dashboard now. Check its Wi-Fi or mobile connection, or bring the iPhone near. |

## Battery

Driving keeps the screen on and draws the camera or the duck in 3D all the time, so it uses the most. Leave the **Drive** tab when you are done. The app closes its connection when you leave it, except while a call, a game or the floating camera goes on, so end those too. In **Low Power Mode** the 3D duck is drawn less often.

## Report a problem

Tell us:

1. what you did, what you expected and what happened, with the words the app showed,
2. the app's version, which is at the end of its **Settings**,
3. your device and its iOS version,
4. whether the duck is real, simulated or from the demo flock.

A screenshot helps. Leave out pairing codes, keys and the address of your dashboard. Please report a security problem [privately](https://github.com/cagataycali/quack-the-microduck/security/advisories/new), not in an issue.

To take your dashboard and its key off the phone, open **Settings**, choose the dashboard and then **Forget this dashboard**. The [privacy policy](https://cagataycali.github.io/quack-the-microduck/ios-privacy/) says what the app keeps and sends.

Quack is an independent project. Pollen Robotics makes the MicroDuck, and does not make, endorse or support this app.
