# Quack for iPhone and Apple Watch

The control panel for the whole flock, in your pocket: see through a duck's eyes, drive it, talk to it, let it think for itself, and stop it from anywhere.

## Principles
1. **The duck is the hero.** Content fills the screen: the duck in 3D, its camera, its map. Controls float over it as Liquid Glass.
2. **Stop is always one tap away.** The bar above the tabs on every screen, the Lock Screen, Control Center, the Action button, the watch, and by voice.
3. **Say what is, in plain words.** The dashboard already explains itself ("Another tab has control"); show its words. Every blocked control says why and offers the way out (Enable controls, Get up, End game, Open Care).
4. **Nothing hard-coded about motion.** Moves, expressions, sounds, colours and ranges come from the dashboard. No motion names in the source, except examples a person can edit.
5. **Real and simulated look different** wherever something would move in a room.
6. **Never pretend.** Stale is shown as stale. A failed action says so.

## Look
- iOS 26 design language: system navigation, `glassEffect`, `glassEffectContainer`, large corner radii, SF Symbols. Colours only from `Theme`: paper and mint, green for go, the duck's amber for highlights, red only for Stop and danger. Light and dark both.
- Titles in `.fontDesign(.rounded)`; numbers `.monospacedDigit()`. The pixel duck (`PixelDuck`) is the logo and appears small: onboarding, empty states, widgets, the watch.
- Motion: `.snappy` springs, `contentTransition(.numericText())` for values, haptics through `sensoryFeedback`. Respect Reduce Motion.
- Short sentences, sentence case, no jargon, no exclamation marks. English only for now, all text through `Text`/`LocalizedStringKey` so it can be translated.
- Accessibility: VoiceOver labels on everything drawn, Dynamic Type up to accessibility sizes without clipped text, 44 pt targets, contrast.

## Screens
| Tab | Holds |
|---|---|
| **Duck** | The 3D twin moving live, or the camera. Name, mood, battery. Agent switches (Voice, Thinker), what the duck is doing now, favourite actions, the ask bar with suggestions. Long details in Telemetry. |
| **Drive** | Full-screen camera with two sticks (walk, turn; look), speed, Stop. Trays: moves, faces, sounds, light, body, combos, games. Landscape, gamepad, keyboard, hold-to-drive. Picture in picture of map or twin. |
| **Map** | The floor map with the duck, places, route and what it saw. Tap to send it there, name a place, wander, forget. Depth and distances. |
| **Talk** | One conversation with every channel in it. Streaming answers with tool cards and pictures. Voice call, live session, agents and memory. |
| **Flock** | All ducks at a glance, choose who is meant, then Care, Moves, Runs, Friends, Settings, add a duck. |

Beyond the app: Siri and Shortcuts, widgets (Home and Lock Screen, StandBy), Control Center and Action button, Live Activity and Dynamic Island, an Apple Watch app with its own complications, and a demo flock that needs no robot.
