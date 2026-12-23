# Ducks and friends

Add as many ducks as you like, drive them one by one or all together, and lend one to a friend.

## Add your ducks

::clip flock | Two ducks, one set of controls.

1. Press the duck's name at the top left, choose **Add a duck**, then **A simulated duck** to practise or **A real MicroDuck**. Real ducks need a [deployed dashboard](deployment.md).
2. For a real duck, enter its address and the setup code from its card, or scan the card. [Bluetooth setup](deployment.md#bluetooth) also works without an address.
3. Give it a name. People and agents use this name, so it must be unique. **Allow movement from this dashboard** starts on. Switch it off for a duck you only watch; change it later in the duck's settings.
4. Wait for “connected”. If the duck does not answer or has another setup code, the window says which, and takes you back to what to change.

The setup code stays on the server and never goes back to a browser. A duck configured in the host's environment keeps its connection there; you can still rename and recolor it.

A duck keeps everything when only its address changes. Give its name to another robot, with a new setup code or by switching between simulated and real, and it starts like a new duck: the recordings, copies of photos, learned moves, places, agent settings and invitations of the old one go, and you enable the controls yourself.

## Control one or many

**All ducks** shows the whole flock. What you do under **Drive**, **Teach** and **Roam** goes to every ticked duck that is ready, at once. If one duck refuses, the others carry on and the message names it.

- **Stop all** and the space bar stop every duck. Each card has its own **Stop**.
- **In conversation, use names:** “Sky and Sun, sit, then chirp”, “everyone, look left”, “Sky, stop”. See [Talk to your duck](agents.md).
- Open one duck for the large view, its map and manual recordings. Press the name at the top left to switch to another duck or back to all of them.
- With all ducks open, press **All ducks** and then **Details** to compare their readings.

### On a real duck

Every real duck needs **Enable controls** once; one confirmation covers all the ticked ones. Check its camera, posture and battery first. With **Keep controls on until I press Release**, Stop, a closed tab, a restart, brief signal loss or a fall never ask again. Commands wait while a duck is unsafe or out of touch.

To learn moves from anyone but Pollen, a real duck needs one setting. See [Moves on a real duck](moves.md#on-a-real-duck).

## Invite a friend

1. On a deployed dashboard, open the **Menu** and choose **Invite a friend**.
2. Pick whether your friend may drive or only watch, for how long, and which ducks. One sentence sums it up before you create the invitation.
3. Let your friend scan the QR code, or send the link. Your friend needs a browser and no account.

| | Owner | Friend who drives | Friend who watches |
| --- | --- | --- | --- |
| See the chosen ducks and their cameras | all | yes | yes |
| Stop the ducks they can see | yes | yes | yes |
| Drive, head, body, expressions, sounds, light, combos, games, learned moves | yes | yes | no |
| Map, depth, volume, photos, Care | yes | no | no |
| Find and add moves, chat, voice, recordings, log, settings | yes | no | no |

- The link opens once, within a day, and then belongs to that browser. The server keeps only a hash of it.
- **Only while I have the dashboard open** starts on: when you leave, your friend's controls pause.
- **Take back** returns a duck to you and **End** ends the visit, both at once. An invitation that nobody opened ends the same way. The log names who did what.
- [Runs](dataset.md) record what guests do too, so tell them. Only the owner can review or export runs.

## Ducks that hear each other

Newer MicroDuck firmware puts a quiet Bluetooth beacon on the air and listens for other ducks. **Ducks nearby**, in a duck's **Details**, lists the ducks it hears, loudest first: right beside it, nearby, across the room or far away.

??? note "Names, signal and firmware"
    Hover for the signal strength in dBm. The small window shows the same list in one line. Ducks on this dashboard appear by name, from the beacon id a duck reports or its serial; others by beacon id. Walls, people and the way a duck faces change the signal, so treat it as a rough guide. It needs firmware that lists the ducks it hears (robot API 91 or newer), part of Pollen's autonomy work and not in a release yet. With older firmware the section stays hidden.

## Moves

New moves for one duck or all of them have [a page of their own](moves.md).
