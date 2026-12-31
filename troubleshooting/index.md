# Troubleshooting

Find what you see, and what to do about it. Most of it is about real ducks.

| What you see | What to do |
| --- | --- |
| A real duck is read-only and nothing moves | Open the duck's settings and switch on **Allow movement from this dashboard**. Then open **Care → Power** and press **Start**, which powers the joints and stands the duck up. |
| “It has fallen over” or “Not started yet” | Press **Get up** (or **Start**) in that notice. The duck’s own standing policy gets it up from its back or side, so give it a flat floor and some room. If it stalls halfway, press it again: that turns the duck off and on, which ends a stand-up that ran out of tries. **Care → Power → Start** does the same. |
| “Motion is off” | Put the duck on a clear, level floor, then press **Switch motion on** in **Drive**. Only the owner can do that. It stays on until the owner switches it off. |
| The duck does something else than you asked | The newest press counts, and somebody else or an agent may have pressed after you. The top of the panel says who. **Menu → Activity log** has the rest. |
| “Its legs never stepped. The walking policy kept it standing still.” | Put the duck on the floor, check the battery and try again. The dashboard already nudges the official walk to start. A walking policy from the library gets no nudge, so try the official one. If it keeps happening, attach the run from **Runs** to an issue. |
| The head ends up turned or tipped while walking | The robot keeps the aim from a camera tap or a look. Walking re-centres it, and so does **Center** under **Drive → Head**. |
| “… is a community policy, and this robot only fetches policies from pollen-robotics” | Run `duck_set policy allow_community true` on the duck. See [Robot settings](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#robot-settings). |
| The **Map** stays empty | Run `duck_set map enabled true && sudo systemctl restart mapd` on the duck. |
| A trip says the map is not answering | `mapd` is off or still starting. See the line above. |
| A trip stops short, saying something stands there | The goal is inside furniture, or something the distance sensor saw is next to it. The duck stops on the nearest open floor. |
| Agents never mention what the duck saw | Switch on **Use the camera** in **Settings → What agents may do**. Only real ducks recognise things. |
| The agent says gestures or moves are off | Turn the two switches back on in **Settings → What agents may do**, and look that **Motion** is on in **Drive**. |
| “The OpenAI account has reached its spending limit” | Raise the limit under [Limits](https://platform.openai.com/settings/organization/limits) of your OpenAI organization. It is separate from your credit, and it counts for every key of the organization. Other providers have a limit like it. |
| The duck shows as offline | Check that it is on the same network and that its address has not changed. A DHCP reservation for the duck helps. With [a small program on the duck](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks) the dashboard also finds it under a new address and on another network. [Bluetooth](https://cagataycali.github.io/quack-the-microduck/deployment/#bluetooth) is the fallback. |
| On a phone's hotspot, the duck is gone for ten seconds every two minutes | It looks for a game controller that is paired but switched off, and Bluetooth and 2.4 GHz Wi-Fi share its radio. Let the hotspot use 5 GHz: on an iPhone, switch off **Maximize Compatibility** under **Settings → Personal Hotspot**. Or switch the controller on, or forget it under **Care → Gamepad**. |
| The duck is not **Connected** under **Agents → Voice** | On the duck, run `journalctl -u duck-audio -n 50 --no-pager`. Check the hostname and slug in the service. Pair again if the key was replaced, and repeat [step 5](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#speech-to-speech-on-the-duck) after an OS update. |
| **Care → Wi-Fi** shows no **Saved networks** | The program that keeps them is not [set up](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks), or its connection is gone. On the duck, run `journalctl -u duck-wifi -n 50 --no-pager`. Until it is back, the duck still joins the networks it knows, but you cannot reach it on another one. |
| “This duck’s Wi-Fi program is older than the dashboard” | Copy the new one to the duck, as [the guide](https://cagataycali.github.io/quack-the-microduck/microduck-setup/#several-wi-fi-networks) says under “To update the program”. |

Trouble with the app on your phone, such as installing, pairing, widgets or the watch? See the help for [iPhone](https://cagataycali.github.io/quack-the-microduck/ios-support/) or [Android](https://cagataycali.github.io/quack-the-microduck/android-support/).

For anything else, open an issue with what you did, what you expected and the dashboard's message. Leave out setup codes, keys and addresses.
