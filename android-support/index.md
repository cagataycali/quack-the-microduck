# Help with Quack for Android

First aid for the app, our contact, and how to try it without a robot.

**Quack** is a remote for robot ducks, for Android phones and tablets and for Wear OS watches. You see what your duck sees, walk it with two sticks, talk to it and stop it with one button. The app talks to your own Quack dashboard, a free and open-source program that you run on a computer at home.

## Contact

- Write to [cagatay.developer@gmail.com](mailto:cagatay.developer@gmail.com).
- Or open an issue on [GitHub](https://github.com/cagataycali/quack-the-microduck/issues/new/choose). Issues are public, so everyone can read them.

[How to report a problem](https://cagataycali.github.io/quack-the-microduck/android-support/#report-a-problem) says what helps us to help you.

## Try it without a robot

You need no robot, dashboard or account to try the app. Choose **Try the demo flock** on the first screen. Pretend ducks then live inside the app: you can drive them, look through their cameras, see their map and chat with them. What you do there goes to no dashboard and to no AI service.

When you have paired a dashboard, **Settings → Demo flock** switches between the pretend ducks and your own.

## What you need for your own ducks

- A phone or tablet with Android 9 or later. The watch app needs Wear OS 3 or later.
- A Quack dashboard at an `https` address, with simulated ducks or a real [MicroDuck](https://github.com/pollen-robotics/microduck). [Deployment](https://cagataycali.github.io/quack-the-microduck/deployment/) shows how to set one up.

## Installing and updating

[Install it](https://cagataycali.github.io/quack-the-microduck/android-app/#install-it) goes through every step.

| What you see | What to do |
| --- | --- |
| The browser says that the file might be harmful | It says so about every app that does not come from a store. Check that the address begins with `github.com/cagataycali/quack-the-microduck`, then choose **Download anyway**. |
| “Your phone is not allowed to install unknown apps from this source” | Tap **Settings** and switch on **Allow from this source** for the app you opened the file with. |
| Google Play Protect wants to scan the app | Let it, or install without the scan. It asks because Quack does not come from Google Play. |
| A Samsung phone blocks the app | Switch off **Settings → Security and privacy → Auto Blocker**, install Quack and switch it on again. |
| “App not installed” | Your phone has an older Android than 9 or no space left. Or it has a Quack that was signed with another key, such as one you built yourself. Remove that one, then install again. You have to pair the phone again after that. |
| The app on the phone suddenly looks like one for a watch | That is `Quack-watch.apk`. Remove it and install `Quack.apk`. |

## Pairing

On your dashboard, open **Settings → Phones**, type a name and choose **Pair a phone**. In the app, choose **Scan the dashboard's code** and hold the phone in front of the code. [Pair a phone](https://cagataycali.github.io/quack-the-microduck/phones/) has the details.

| What you see | What to do |
| --- | --- |
| “This code no longer works” | A code works once, within five minutes. Choose **Pair a phone** again and scan the new code. |
| “Too many attempts” | Wait a minute, then try again. |
| “The dashboard cannot be reached” | Open the dashboard's address in the browser on the same phone. If it does not open there either, check that the dashboard runs. If it opens only on your Wi-Fi at home, the phone has to be on that Wi-Fi. |
| “The dashboard is not running” | Its address answers, but the dashboard behind it does not. Start it and try again. |
| “That is not a Quack dashboard” | Check the address. If it is right, update the dashboard: older ones cannot pair phones. |
| “… does not use https” | Open the dashboard at its `https` address and make a new code there. |
| “Quack may not use your network” | From Android 17 on, an app needs your permission to reach things on your own network. In Android's settings, open **Apps → Quack → Permissions** and allow **Nearby devices**. |
| The dashboard has no **Phones** in its settings | It was started with `make start` and only answers the computer it runs on. Phones need a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/). |
| The camera does not open or does not read the code | Allow the camera under **Apps → Quack → Permissions** in Android's settings. Or choose **Copy link** beside the code, send the link to your phone and choose **Use a pairing link**. |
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
| “Driving waits for the picture” | See the last line of [Connection and camera](https://cagataycali.github.io/quack-the-microduck/android-support/#connection-and-camera). |

The red **STOP** above the tabs ends walking, trips, games and combos of every duck. A single move that already runs plays to its end, and the motors keep their power. Stop needs a connection: if the app says “Stop unconfirmed”, press again, or pick up the duck. Stay near a real duck while it moves.

## Questions about AI services

| What you see | What to do |
| --- | --- |
| “Send your messages to …?”, or your voice, your camera, or what your duck sees | Your dashboard uses this AI service. Read what is sent, then choose **Allow** or **Not now**. After **Not now**, a message you wrote is back in the text field. The app asks once for each kind and service. |
| “Open Quack first. It asks you once before …” | Widgets, tiles, other apps and the watch cannot ask. Open the app on your phone, send a message there or start the Thinker, and answer the question. Then try again. |
| You want to change your answer | Open **Settings → Privacy**. It has one switch for each kind. A Thinker that is on goes on until you turn it off under **Agents**. |

The app does not ask in the demo flock, or while the dashboard uses its built-in commands or a model in your own network. The [privacy policy](https://cagataycali.github.io/quack-the-microduck/android-privacy/) says what goes to which service.

## Dictation

| What you see | What to do |
| --- | --- |
| “This phone has no speech recognition.” | Some phones without Google's services have none. The microphone on your keyboard may work instead. |
| “Speech recognition on this phone does not know your language yet.” | Dictation uses the language of your phone. Download that language in the settings of your phone's speech recognition, or write. |
| “Quack may not use the microphone.” | Allow the microphone under **Apps → Quack → Permissions** in Android's settings. |

## Widgets, tiles and other apps

| What you see | What to do |
| --- | --- |
| A widget shows an old state | A widget asks for news about every half hour and says how old they are. Tap its arrow or open the app to bring it up to date. Some phones hold apps back to save battery: under **Apps → Quack → Battery**, choose **Unrestricted**. |
| The camera widget shows no picture | It is off until you switch it on. Hold the widget and open its settings. |
| A tile asks you to unlock the phone | Walking, the camera and the chat need an unlocked phone. Stop, looking around, sounds, the light and the battery work on a locked one. |
| No notification while a call or a game runs | Allow notifications under **Apps → Quack → Notifications** in Android's settings. |
| “Stop did not arrive” | The dashboard could not be reached, so the duck may still move. Press **Stop again**, or pick up the duck. |
| Tasker or another app has no effect | Switch on **Allow commands** under **Flock → Shortcuts and widgets → Commands from other apps**, and **May move a real duck** if it should walk. The intent has to be a broadcast and name the package `technology.tiny.quack`. [Commands from other apps](https://cagataycali.github.io/quack-the-microduck/android-app/#commands-from-other-apps) has an example. |

## The watch

| What you see | What to do |
| --- | --- |
| “Open Quack on your phone” | Pair the app on your phone with your dashboard. If the watch still says this afterwards, open Quack on both, with the phone near. Both have to come from the same place: a watch app from the release does not talk to a phone app you built yourself. |
| “To walk and act, keep your phone near.” | Walking, actions, turning the head and switching motion on go through the phone. Without it, the watch needs its key and a connection of its own to stop the ducks, show their state and camera, and answer questions. |
| “Stop unconfirmed. Try again, or pick up the duck.” | Stop did not get through, so the duck may still be walking. Press again, or pick it up. Then check the watch's connection, or bring the phone near. |
| “Dashboard out of reach. Trying again…” | The watch has no way to the dashboard now. Check its Wi-Fi or mobile connection, or bring the phone near. |
| It never changes, on a phone without Google's services | Android has no other way between a phone and a watch. The watch app cannot get its key without them. |

## Battery

Driving keeps the screen on and draws the camera or the duck in 3D all the time, so it uses the most. Leave the **Drive** tab when you are done. The app closes its connection when you leave it, except while a call, a game or the floating camera goes on, so end those too. With **Battery Saver** on, the 3D duck is drawn less often.

## Report a problem

Tell us:

1. what you did, what you expected and what happened, with the words the app showed,
2. the app's version, which is at the end of its **Settings**,
3. your phone, tablet or watch and its Android version,
4. whether the duck is real, simulated or from the demo flock.

A screenshot helps. Leave out pairing codes, keys and the address of your dashboard. Please report a security problem [privately](https://github.com/cagataycali/quack-the-microduck/security/advisories/new), not in an issue.

To take your dashboard and its key off the phone, open **Settings**, choose the dashboard and then **Forget this dashboard**. The [privacy policy](https://cagataycali.github.io/quack-the-microduck/android-privacy/) says what the app keeps and sends.

Quack is an independent project. Pollen Robotics makes the MicroDuck, and does not make, endorse or support this app. Neither does Google.
