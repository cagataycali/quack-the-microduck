# Quack for Android phones, tablets and Wear OS

The same app as [Quack for iPhone](../../ios/README.md), and at home on Android: the control panel for the whole flock, in your pocket. See through a duck's eyes, drive it, talk to it, let it think for itself, and stop it from anywhere.

## Principles
They are the [iPhone app's](../../ios/docs/DESIGN.md): the duck is the hero; Stop is always one tap away; say what is, in the dashboard's own plain words; nothing about motion is hard-coded; real and simulated look different; never pretend.

**Same app, native manners.** Same five tabs, same names, same words, same features, same order. What a person learned on one phone holds on the other. What differs is what Android does its own way:

| On iPhone | On Android |
|---|---|
| Liquid Glass bars | Material 3 Expressive: tonal floating bars and trays over the camera, large corners, springy motion |
| SF Symbols | Material Symbols, rounded |
| Swipe back, sheets | Predictive back everywhere, modal bottom sheets, edge to edge |
| Light and dark | Light and dark in Quack's own colours, not the wallpaper's. Stop is always red |
| Haptics, Dynamic Type, VoiceOver | Haptic feedback, font scale up to 200 %, TalkBack, 48 dp targets |
| Home and Lock Screen widgets | Home screen widgets (Glance) |
| Control Center, Action button | Quick Settings tiles, app shortcuts |
| Live Activity, Dynamic Island | An ongoing notification with progress and Stop (a live update where Android has them) |
| Siri and Shortcuts | App shortcuts, the assistant through them, and intents other apps such as Tasker can send |
| Picture in Picture | Picture in Picture |
| iPad, iPhone Duo | Tablets and foldables: two panes when there is room, and layouts that follow the hinge |
| Apple Watch app, complications | Wear OS app, a tile, complications |
| Keychain | A key in Android Keystore encrypts the dashboard's key |

## Reach
Android 9 (API 28) and later; Wear OS 3 and later. The phone app needs no Google services: whoever downloads the APK can use all of it, only the watch link is missing without them.

## Parts
| Module | Holds |
|---|---|
| `kit` | Everything without a screen, plain Kotlin: the dashboard's API and live link, ducks, driving, pairing, voice, the demo flock. Tested on a computer against the dashboard in this repository |
| `look` | Colours, the pixel duck and small parts for phone and watch |
| `app` | The phone app, one package per part, as on iPhone |
| `wear` | The watch app, its tile and complications |
