# Drive your duck

Hold the controls, take your MicroDuck for a walk, and see what it sees.

**Hold W, and it walks. Let go, and it stops.** Open **Drive** in your dashboard. A real duck that is new here waits until you press **Switch motion on**. [Stay safe](https://cagataycali.github.io/quack-the-microduck/quickstart/#stay-safe) first.

(Film: **Drive** opens the panel. Hold an arrow to walk, turn the head, tap an expression. || **Drive** opens the controls. Push the stick, and it walks. Let go, and it stops.)

### On a real duck

The picture is what its own camera sees. The small view shows its body, which follows its motors.

(Film: A real duck stands up, walks forward and back, looks around and sits down.)

(Film: Hold **W** and it walks, let go and it stops. Then a curious face, a few steps back, a turn to each side and a laugh. The film runs a little faster than the duck.)

## Keys and gamepad

| Input | What it does |
| --- | --- |
| W S, A D, Q E | Walk, step sideways and turn while **Drive** is open. ↑ ↓ ← → walk and turn too. On a phone, push the round stick with one thumb: up walks, to the side turns, and further out is faster. |
| Gamepad sticks | The left stick walks and the right stick turns, in **Drive**, **Teach** and **Roam**. Center them before moving again after typing. |
| Space, or B on a gamepad | **Stop**. Both work on every screen, whatever is open. In a text field Space writes a space, and when you move around with Tab it presses the focused button. |
| ⌘ K or Ctrl K | Open the **Menu** and search it for a duck, a control or a tool. Use ↑ and ↓ to choose and Enter to open. |
| / | Open **Talk**. Enter sends and Shift Enter starts a new line. |
| Esc | Close the panel or the menu. In a page inside a dialog it goes back one step. |

The duck also stops walking when you press ⌘, Ctrl or Alt, type in a field, open Talk or hide the panel, when a second finger touches the screen, and when the connection or the page goes away. Turn a phone on its side to drive with the whole picture in view.

## What you look at

A real duck opens with **Camera**, with its 3D model small beside it. A simulated duck, or one that sends no picture, opens in **3D**. The view you choose stays until you load the page again.

| View | What it shows |
| --- | --- |
| **3D** | The duck as it stands now. Drag to orbit, pinch or scroll to zoom. |
| **Camera** | What a real duck sees. A simulated duck shows a practice room from its head. Click on something and the duck looks at it. The buttons in the corner save a photo or a clip from a real duck. |
| **Map** | The duck's own floor map. Press a spot or a place to send the duck there. |
| **Objects**, a button in the camera view | Frames and names what the duck recognises. Switch it off for a clear picture: that hides the frames on this screen, while the duck and its agents go on recognising things. **Find** switches it on again. |
| **Depth**, a button in the camera view | How far away things are. The picture gets a few distances, with the nearest one in blue, and a light blue that is stronger where something is near. Tags and recognised things say their distance behind their name, such as `cup · 59 cm`. Point the mouse at a spot to read the distance there. The sensor looks at the middle of the picture, so there are none at the edges. |

### Keep its head still

A real duck glances around by itself while it is idle. Switch **Glances around while idle** off below **Head** and it looks straight ahead, or stays where you point it. Agents can do this too, for example when you ask for a steady picture. It works while the dashboard is connected to the duck, also with motion off. When nobody uses the dashboard for a while, the duck glances around again.

### See AprilTags during a move

In **Camera** on a real duck, **AprilTags** is on from the start. Each tag gets an outline, its number and name, and three arrows: red **X** to the tag's right, green **Y** to its top and blue **Z** straight out of its face. The arrows need a camera with a calibrated lens. A tag that the camera misses for a moment fades out within half a second instead of blinking. Open **Data** for names, distances from the camera, centre pixels and the age of the picture when displayed. **All 64 distances** in there shows every value of the distance sensor.

The names and sizes are those of the [printable MicroDuck objects](https://cagataycali.github.io/microduck-objects/): 110 is Waypoint 1, 198 the Sock basket. Any other 36h11 tag shows its number alone. The distance assumes the tag was printed at its original size. Your [agents](https://cagataycali.github.io/quack-the-microduck/agents/) get the names too when they look through the camera.

Press a tag to pick it for your agent, and press it again to leave it out. You can pick several. Picked tags turn green, and their names go into your message, such as “look at Sock basket (tag 198), Waypoint 1 (tag 110)”. Then press **Ask**, add your words and send. The duck [turns its head or its body](https://cagataycali.github.io/quack-the-microduck/agents/#what-you-can-say) to them. Anywhere else in the picture a press still makes it look there.

To look at a tag right away, point at it and press **Look** below it. On a touchscreen the button comes with the tag that you pick. Like every press in the picture, it needs motion on.

This browser remembers when you switch **AprilTags** off or on again. You can check the view with motion switched off.

When agents may use the camera, people, pets and everyday things in the picture get a box with their name. If you [chose Locate Anything](https://cagataycali.github.io/quack-the-microduck/deployment/#choose-what-it-recognises), it names more things, and there is a **Find** button beside **AprilTags**. Press it and type what you want to see, such as `sock, white basket`, and only those get a box. **Clear** brings everything back. The boxes follow when the duck looks around, and fade when it walks until the next answer.

On the printed sock lane, show all four floor tags (194–197). The dashed rectangle estimates where the printed bar should be. Tag 198 marks the basket sign separately. **Lane 4/4** in **Data** means the printed layout agrees with the camera picture. The sock and clip can still be elsewhere. The dashboard shows these measurements without steering the duck or changing the move.

[Runs](https://cagataycali.github.io/quack-the-microduck/dataset/) keep the measurements alongside camera frames even with the overlay off. **Record clip** saves just the camera picture.

## Find your way around

**Drive**, [**Talk**](https://cagataycali.github.io/quack-the-microduck/agents/), [**Teach**](https://cagataycali.github.io/quack-the-microduck/moves/) and [**Roam**](https://cagataycali.github.io/quack-the-microduck/roam/) stand at the top of the dashboard, and at the bottom of the screen on a phone. They lead to everything a duck does, and all open in the same panel: beside the picture on a computer, over its lower part on a phone, where you drag it up for more room.

The duck's name at the top left has its battery and what it is doing beside it. Press it for everything about that duck: **Care**, its settings, **Details** and your other ducks. Everything else is in the **Menu**. The first visit offers a short welcome, and the menu has it again.

| Where | What it is for |
| --- | --- |
| **Add a duck**, under the duck's name | A second duck, or a tenth. Open one, or **All ducks**, and tick the ones that follow the controls. See [Ducks and friends](https://cagataycali.github.io/quack-the-microduck/flock/). |
| **Care**, under the duck's name | Health and lifetime. For a real duck also power, Wi-Fi, updates, photos, tags and logs. See [Care](https://cagataycali.github.io/quack-the-microduck/robot/#care). |
| **Get up** | At the top of the panel when a real duck has fallen or not started. One press hands it to its standing policy. |
| **Agents**, in Talk and in the menu | The Thinker, voice, Telegram and what they remember. See [Talk to your duck](https://cagataycali.github.io/quack-the-microduck/agents/). |
| **[Runs](https://cagataycali.github.io/quack-the-microduck/dataset/)**, in the menu | Everything the ducks did, to watch again, rate and share. |
| **Team arena**, in the menu | Four ducks in one physics scene. See [Team arena](https://cagataycali.github.io/quack-the-microduck/arena/). |
| **Settings**, in the menu | From the top: your ducks, the agent and what agents may do, phones, friends and AI apps, sounds and the theme of this browser, then passkeys, the activity log and **Lock now**. |

The dashboard works in the browser of your phone. The app for [iPhone](https://cagataycali.github.io/quack-the-microduck/ios-app/) and [Android](https://cagataycali.github.io/quack-the-microduck/android-app/) adds widgets, a floating camera window, a Stop on the locked phone and an app for your watch.

## Watch and record

(Picture: Telemetry for one duck: battery, control loop, temperatures, requested and applied speeds, and joint angles)

The picture shows how the duck's body is doing: its warmest motor, its board, and how often per second it corrects its balance (**Loop**, 50 is normal). A motor turns amber from 60 °C, ten degrees before it switches itself off, and the board when it slows down to cool off. Let the duck sit for a while then.

Press the duck's name and open **Details** for all readings: temperatures, motion, target and measured joint angles, and what the servos draw when the duck reports it.

- **Keep in a small window** keeps status, battery, speed and temperature in view while you do something else. Some browsers open a separate window with **Stop**; others pin the readings in the dashboard.
- **Record**, further down in Details, saves up to ten minutes of movement to replay in 3D.
- **[Runs](https://cagataycali.github.io/quack-the-microduck/dataset/)** are recorded by themselves whenever a duck does something, with all sensors, and with a real duck's camera and microphone.

A simulated duck's readings are generated. A real duck's never are.

## Stop

**Stop** brings the walking speed of every duck to zero and ends trips, games and combos. What waited after them is gone too. After Stop, anybody can go on at once.

To keep a real duck still, switch **Motion** off at the top of the panel. Then nobody can move it, no friend and no agent, until you switch it on again.

**The newest press counts.** While a combo, a trip or a game runs, press an arrow or another button and the duck does that instead. The agent can do the same, or line up what comes next. A learned move plays to its end first.

On a phone, **Stop** stays at the same place on every page and in every dialog, and it acts the moment your finger comes down, also with a palm on the glass. While the duck can hear you, a microphone sign with **End** stays in sight.

> [!WARNING]
> Stop cannot turn the motors off, cancel a running physical skill or override another controller.
