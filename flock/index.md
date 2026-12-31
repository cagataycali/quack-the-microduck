# Ducks and friends

Add as many ducks as you like, drive them one by one or all together, and lend one to a friend.

## Add your ducks

(Film: Two ducks, one set of controls.)

1. Press the duck's name at the top left, choose **Add a duck**, then **A simulated duck** to practise or **A real MicroDuck**. Real ducks need a [deployed dashboard](https://cagataycali.github.io/quack-the-microduck/deployment/).
2. For a real duck, enter its address and the setup code from its card, or scan the card. [Bluetooth setup](https://cagataycali.github.io/quack-the-microduck/deployment/#bluetooth) also works without an address.
3. Give it a name. People and agents use this name, so it must be unique. **Allow movement from this dashboard** starts on. Switch it off for a duck you only watch; change it later in the duck's settings.
4. Wait for “connected”. If the duck does not answer or has another setup code, the window says which, and takes you back to what to change.

The setup code stays on the server and never goes back to a browser. A duck configured in the host's environment keeps its connection there; you can still rename and recolor it.

A duck keeps everything when only its address changes. Give its name to another robot, with a new setup code or by switching between simulated and real, and it starts like a new duck: the recordings, copies of photos, learned moves, places, agent settings and invitations of the old one go, and you enable the controls yourself.

## Control one or many

**All ducks** shows the whole flock. What you do under **Drive**, **Teach** and **Roam** goes to every ticked duck that is ready, at once. If one duck refuses, the others carry on and the message names it.

- **Stop all** and the space bar stop every duck. Each card has its own **Stop**.
- **In conversation, use names:** “Sky and Sun, sit, then chirp”, “everyone, look left”, “Sky, stop”. See [Talk to your duck](https://cagataycali.github.io/quack-the-microduck/agents/).
- Open one duck for the large view, its map and manual recordings. Press the name at the top left to switch to another duck or back to all of them.
- With all ducks open, press **All ducks** and then **Details** to compare their readings.

### On a real duck

A real duck that is new here stays still until you press **Switch motion on** in **Drive**. Look at its camera, posture and battery first. You do this once per duck: **Motion** stays on after Stop, a closed tab, a restart, brief signal loss or a fall. Commands wait while a duck is unsafe or out of touch. To keep a duck still, switch **Motion** off at the top of the panel. Only you can switch it on again.

To learn moves from anyone but Pollen, a real duck needs one setting. See [Moves on a real duck](https://cagataycali.github.io/quack-the-microduck/moves/#on-a-real-duck).

## Invite a friend

1. On a deployed dashboard, open the **Menu** and choose **Invite a friend**.
2. Give a name, pick for how long and which ducks, and decide what your friend can use. **Everything** starts on. Switch it off to choose part by part.
3. Let your friend scan the QR code, or send the link. Your friend needs a browser and no account.

Your friend gets your duck, your agent and your dashboard, not a copy of them. Each switch opens one part:

| Switch | What your friend can do |
| --- | --- |
| **Drive** | Walk, head, body, expressions, sounds, light, combos, games and learned moves |
| **Talk** | Read and write in your conversation, with the same agent and what it remembers |
| **Voice calls** | Speak with your agent from their page |
| **Teach** | Find new moves, add and forget them |
| **Map** | See the map and the depth picture, and send the duck on trips |
| **Photos and volume** | Take photos and change how loud the duck is |
| **Care** | See its health, and use its power, Wi-Fi, updates and photos |
| **Runs** | Watch, review, share and delete recordings |
| **Agents** | Set up the voice, the Thinker and the memory |
| **Settings** | Change the AI model, what agents may do and the ducks |
| **Activity log** | Read who did what, with messages from Telegram |

Whatever is on, they see the chosen ducks and their cameras and can stop them. Runs, Agents, Settings and the log are about all your ducks, also those you did not choose.

Passkeys, phones, AI apps, people on Telegram, the pairing of an audio bridge and invitations always stay yours. With one of those, somebody could come back after their visit.

- **Change it at any time.** Open **Invite a friend**, press the friend's name and flip a switch. Their page follows, without a new link.
- The link opens once, within a day, and then belongs to that browser. The server keeps only a hash of it.
- **Only while I have the dashboard open** starts on: when you leave, your friend can only look.
- **Everyone who may drive can drive at any time.** Nobody has to ask for the controls or give them back. The newest press counts, whoever it is, and the panel says who drives. To keep the duck to yourself, switch off **Drive** for a friend.
- **Talk is one conversation.** Your friend reads all of it, from before too. What people wrote to the duck on Telegram is there only with **Activity log**. The agent may tell them what it remembers. Names show who wrote what. Their messages and calls use your AI account. Leave **Talk** off to keep the conversation to yourself.
- **End visit** ends it at once, or an invitation that nobody opened. The log names who did what.
- [Runs](https://cagataycali.github.io/quack-the-microduck/dataset/) record what guests do too, so tell them. Only the owner can review or export runs.

## Ducks that hear each other

Newer MicroDuck firmware puts a quiet Bluetooth beacon on the air and listens for other ducks. **Ducks nearby**, in a duck's **Details**, lists the ducks it hears, loudest first: right beside it, nearby, across the room or far away.

**Names, signal and firmware**

Hover for the signal strength in dBm. The small window shows the same list in one line. Ducks on this dashboard appear by name, from the beacon id a duck reports or its serial; others by beacon id. Walls, people and the way a duck faces change the signal, so treat it as a rough guide. It needs firmware that lists the ducks it hears (robot API 91 or newer), part of Pollen's autonomy work and not in a release yet. With older firmware the section stays hidden.

## Moves

New moves for one duck or all of them have [a page of their own](https://cagataycali.github.io/quack-the-microduck/moves/).
