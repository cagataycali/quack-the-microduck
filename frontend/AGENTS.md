# The dashboard (`frontend/`) and the documentation site (`docs/`)

Read [../AGENTS.md](../AGENTS.md) first. The rules for `docs/` are here too.

## The dashboard

Preact with hooks, strict TypeScript, Vite, three.js. No router, no state library, no component library, no CSS framework. Runtime dependencies are pinned. The build goes to `frontend/dist`, which the server serves.

| File in `src/` | What it owns |
| --- | --- |
| `main.tsx` | Sign-in, the first visit, and the state of the page: which place, which dialog |
| `useFlock.ts` | The only live store: the socket, all ducks, the selection, `send`, `stop`, and who may do what (`ready`, `canWalk`, `free`, `canEnable`) |
| `useDrive.ts` | Hold to move: keys, pad, gamepad, and every way to let go |
| `api.ts` | The server's types, copied **by hand** from Python, and all HTTP helpers |
| `Controls.tsx`, `Dialogs.tsx` | The places and their sections; one `<dialog>` for all dialogs |
| `scene.ts`, `model.ts`, `course.ts` | 3D: view and light, the duck, the practice course of the simulated camera |
| `care/` | The Care page. `care/kit.tsx` has its shared parts |
| `docs/` | The player of the documentation site. Not part of the dashboard |

Four places in a fixed order: **Drive, Talk, Teach, Roam**. They have no addresses; only `#arena` and `#invite=` are read from the URL.

### State and commands

- `/ws` brings `flock` (what the ducks are) and `state` (how they are, 15 times a second). Before the first message every duck is `unknown`: offline, blocked. A new field in `Live` needs a value there.
- `robot.send(action, params, which)` filters the selected ducks by `which`. Take the narrowest filter that is true for the action, and disable the button with the same one. Every command carries `[epoch, stamp]`; never send without.
- A command waits up to 2 seconds for a fresh state. **`drive` never waits and is never repeated.** That is no bug.
- `focus` is the one open duck, `targets` are all that are chosen. What acts uses `targets`, what shows one duck uses `focus` and can handle `null`. After an `await`, `targets` is old.
- Guests see less, but the guard is on the server. A new way to a dialog needs its own `!cfg.guest`.
- Costly senses (map, depth, diagnostics) come only while asked for: `robot.watch(place, sense)` in an effect, `robot.watch(place, '')` in its clean-up.
- `Switch` shows what the server says. A setting that never comes back looks like a dead switch.

### Driving and Stop

Driving ends when the key or finger goes up, the window loses focus, the page is hidden, a text field gets the focus, a dialog opens, the camera picture is old, or the epoch changes. A stick counts only after it was seen at rest. Keep all of these.

`robot.stop` cancels driving here, posts to `control/stop`, then tries the socket, then says "Stop unconfirmed". Without ids it means **every** duck, not only the chosen ones. Its `source` has to be known to `Halt` in `app/server.py`, or the server refuses the Stop. Stop is in the header, in every dialog, on Space and on the gamepad's B. A new full-page view or dialog has to keep all four.

### Look

- Tokens (`--ink`, `--paper`, `--green`, `--amber`, `--signal`, …) for light and dark are in `src/style.css`. Never a colour of your own. `docs/stylesheets/duck.css` holds a copy by hand.
- Size and space make the order, not boxes. No box inside a box.
- A component's CSS is loaded before `style.css` and loses against it when both are equally specific.
- `hidden` loses against `display: flex` in a class. Text fields have 16 px on phones, or iOS zooms in.
- Look at your change in both themes, at 320 px, on a phone lying on its side, with several ducks, as a guest, and before the first state has come.
- Status that changes has `role="status"`, errors `role="alert"`, a button with only an icon `aria-label` and `title`. Respect reduced motion.
- Values from the robot can be missing, because older firmware lacks them. Show "—" or say what is missing. Never 0.

### Safe by construction

- The content policy allows scripts from our own address only: no inline script, no CDN. Vite must not inline files. A new outside host needs a change in `app/server.py` and a very good reason. Today that is only the films of moves from Hugging Face.
- Text from models, moves, friends and logs is never set as HTML. No `innerHTML`, no `dangerouslySetInnerHTML`. `Markdown.tsx` makes elements.
- A key that was saved never comes back from the server.

### 3D

- `scene.ts` draws only when something is `dirty`. What changes the picture has to mark it. `pacer` lets slow machines rest; the tests need it.
- All ducks of the wall share one WebGL context, because browsers allow few. Always call `dispose()`. `import('./scene')` stays lazy.
- The documentation site and the recording tools use the same `scene.ts` and `model.ts`. After a change there, look at `make docs` too: types are checked, looks are not.

## Tests of the dashboard

- `npm test`: small `.ts` files are imported directly by Node. Such a file may not import other sources as values. That is why pure logic lives in files without JSX.
- `npm run e2e`: `tests/browser.mjs` drives Chromium against the real server, which `tests/browser_bridge.py` runs without a port. `DUCK_SUITE=<name>` runs one suite. Three worlds: the demo, the owner with simulated ducks, and the "lab" with one duck that answers like a real one.
- **A new suite has to be named in two places**: at the end of `browser.mjs`, and in the list in `tests/asgi.mjs` if it does not want the owner's world.
- Use the helpers: `click(label)`, `find(text)`, `until(predicate, note, duck)`, `checkA11y`, `narrow`. `until` waits for the **server's** state. Check movement with it, not with what the page shows.
- `service.drives()` counts drive packets. Use it to prove that nothing drove.
- Outside requests are cut off without a message, and an error of the content policy is only a line in the console. Look there.
- A renamed button means a search through `browser.mjs`, `tools/clips.mjs`, `tools/scenes.mjs` and the docs.
- `node tests/icons.mjs` is no test. It overwrites the app's icons.

## The documentation site

MkDocs Material. `mkdocs.yml` has the navigation, `docs/hooks/` Python that runs at build, `docs/overrides/home.html` the landing page, `docs/stylesheets/` and `docs/js/` the rest. `make docs-serve` shows it while you write.

- **A page** is `docs/<name>.md`: a title, then one plain sentence without a link or code. The hook makes the page's opening and description from it. Then `nav` in `mkdocs.yml` and an entry in `docs/hooks/pages.yml`. The build or `tests/test_docs.py` stops when one is missing.
- **Never rename a page.** The apps and other sites link to it. Change its title in `nav`.
- The pages must also read well on GitHub and without JavaScript. Links to files outside `docs/` are normal relative links. Warnings are GitHub alerts (`> [!WARNING]`).
- The site changes pages without loading them anew. Code in `docs/js/docs.js` runs on each page and has to stand being run twice.
- Everything has to work at 320 px, in both themes, and with reduced motion.

Never edit what is generated:

| What | Made by |
| --- | --- |
| Reference pages (agent tools, API, settings) | `docs/hooks/gen.py` from docstrings and routes. Change the code |
| `docs/assets/motion/` (not in Git) | `make docs-motion` |
| `docs/media/scenes/`: 3D scenes | `node tools/scenes.mjs <name>`: records the simulator |
| `docs/media/clips/`: films of the dashboard | `node tools/clips.mjs <name>`: needs Google Chrome |
| `docs/media/story/`, `docs/media/open/`, preview pictures | `npm run docs`, then `node tools/portraits.mjs <name>`: without a name it draws every picture anew |
| Logo and icons | `python3 scripts/logo.py`; a test compares them |
| `public/duck.bin` | `scripts/bake_model.py`, then `tools/optimize-model.mjs`. Then copy it to `ios/Quack/` |

Contributing, Security and Credits on the site are copies of the files in the repository. Privacy policies exist in `docs/` and inside each app, word for word the same.
