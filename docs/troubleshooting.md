# Troubleshooting

| What you see | What to do |
| --- | --- |
| A real duck is read-only and nothing moves | Edit the duck under **Ducks** and tick **Allow movement from this dashboard**. Then open **Care → Power** and press **Start**, which powers the joints and stands the duck up. |
| Controls keep pausing after a Stop or a dropped link | When you enable controls, tick **Keep controls on until I press Release**. Then only **Release** turns them off. |
| “Its legs never stepped. The walking policy kept it standing still.” | Put the duck on the floor, check the battery and try again. The dashboard already nudges the gait to start. If it keeps happening, attach the run from **Run dataset** to an issue. |
| The head ends up turned or tipped while walking | The robot keeps the aim from a camera tap or a look. Walking re-centres it, and so does **Center** under **Head**. |
| “… is a community policy, and this robot only fetches policies from pollen-robotics” | Run `duck_set policy allow_community true` on the duck. See [Robot settings](microduck-setup.md#robot-settings). |
| The **Map** stays empty | Run `duck_set map enabled true && sudo systemctl restart mapd` on the duck. |
| The agent says gestures or moves are off | Turn the two agent switches back on in **Settings**, and enable controls for that duck. |
| The duck shows as offline | Check that it is on the same network and that its address has not changed. A DHCP reservation for the duck helps. [Bluetooth](deployment.md#bluetooth) is the fallback. |
| The duck is not **Connected** under **Agents → Voice** | On the duck, run `journalctl -u duck-audio -n 50 --no-pager`. Check the hostname and slug in the service. Pair again if the key was replaced, and repeat [step 5](microduck-setup.md#speech-to-speech-on-the-duck) after an OS update. |

For anything else, open an issue with what you did, what you expected and the dashboard's message. Leave out setup codes, keys and addresses.
