// clips.mjs: films the dashboard for the docs site.
//
// For each clip below it starts a fresh one with a simulated duck (as `make start` does), opens the dashboard in Chrome,
// sets the stage, then films the steps through the browser's own screencast while a drawn pointer moves to each
// click and held keys show in the corner. scripts/encode_clip.py turns the frames into docs/media/clips/<name>.mp4,
// a poster and a small JSON file that docs/hooks/motion.py reads (`::clip <name>` in a page).
// A clip named <name>-phone is the same thing on a phone, and the site shows it there in place of the wide one.
//
//   cd frontend && node tools/clips.mjs           # every clip
//   cd frontend && node tools/clips.mjs arena     # some of them
//
// Needs the dashboard built (make web), the Python environment (make setup) and Google Chrome, which draws the 3D
// views at full speed. The team arena needs its model files in .data/local/arena (docs/arena.md).
import { spawnSync } from 'node:child_process'
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { chromium } from 'playwright'
import { ROOT, dashboard, sleep } from './dashboard.mjs'

const VIEW = { width: 1280, height: 800 }
const PHONE = { width: 390, height: 780 }

// setup runs before filming starts; run is what the clip shows. about is read to people who cannot see it.
export const CLIPS = {
  flock: {
    about: 'Adding a third simulated duck, then driving all three at once with the W and E keys',
    async setup(d) {
      await d.addDuck('Mallow', 'Lavender')
    },
    async run(d) {
      await d.click(d.page.locator('#to-Duck'))
      await d.click(d.page.getByRole('button', { name: 'Add a duck' }))
      await d.type(d.page.getByLabel('Name'), 'Pip')
      await d.click(d.page.getByRole('button', { name: 'Sky', exact: true }))
      await d.click(d.page.getByRole('button', { name: 'Add duck', exact: true }))
      await sleep(1200)
      await d.click(d.page.getByRole('button', { name: 'Drive', exact: true }))
      await sleep(500)
      await d.hold('w', 2.4)
      await d.hold('e', 1.4)
      await d.hold('w', 1.2)
      await sleep(900)
    },
  },
  controls: {
    about:
      'The Drive panel: walking with the on-screen keys, pulling the head to one side, then an expression',
    async setup(d) {
      await d.page.getByRole('button', { name: 'Drive', exact: true }).click()
      await d.page.mouse.move(500, 420)
    },
    async run(d) {
      await d.press(d.page.getByRole('button', { name: 'Forward' }), 1.8)
      await d.press(d.page.getByRole('button', { name: 'Turn right' }), 1.2)
      await d.pull(d.page.locator('.field-pad').first(), 0.2, 0.7)
      await d.click(d.page.getByRole('button', { name: 'Center' }))
      await sleep(700)
      await d.click(d.page.getByRole('button', { name: 'Excited', exact: true }))
      await sleep(3200)
    },
  },
  games: {
    about: 'Starting Play ball under Roam, then watching the floor map fill in as the duck chases the ball',
    async run(d) {
      await d.click(d.page.getByRole('button', { name: 'Roam', exact: true }))
      await d.click(d.page.getByRole('button', { name: /^Play ball/ }))
      await sleep(11000)
    },
  },
  arena: {
    about: 'The team arena: four simulated ducks trade corners without touching, then rotate a square',
    async setup(d) {
      await d.addDuck('Pip', 'Sky')
      await d.addDuck('Mallow', 'Lavender')
      await d.addDuck('Ash', 'Graphite')
    },
    async run(d) {
      await d.click(d.page.getByRole('button', { name: /^Menu/ }))
      await d.click(d.page.getByRole('option', { name: /^Team arena/ }))
      await sleep(9200)
      await d.click(d.page.getByRole('button', { name: 'Orbit', exact: true }))
      await sleep(9200)
    },
  },
  'controls-phone': {
    view: PHONE,
    about:
      'The dashboard on a phone: the Drive panel opens, and the duck walks and turns while a thumb pushes the round stick',
    async run(d) {
      await d.click(d.page.getByRole('button', { name: 'Drive', exact: true }))
      await sleep(500)
      const stick = d.page.locator('.stick')
      await d.pull(stick, 0.5, 0.12, 2)
      await d.pull(stick, 0.86, 0.36, 1.6)
      await d.pull(stick, 0.5, 0.12, 1.4)
      await sleep(500)
      await d.click(d.page.getByRole('button', { name: 'Excited', exact: true }))
      await sleep(2600)
    },
  },
  'games-phone': {
    view: PHONE,
    about:
      'The dashboard on a phone: Play ball starts under Roam, then the duck walks up to the ball and kicks it',
    async run(d) {
      await d.click(d.page.getByRole('button', { name: 'Roam', exact: true }))
      await sleep(400)
      await d.click(d.page.getByRole('button', { name: /^Play ball/ }))
      await sleep(1500)
      await d.click(d.page.getByRole('button', { name: 'Close panel' }))
      await sleep(10000)
    },
  },
  'flock-phone': {
    view: PHONE,
    about: 'The dashboard on a phone: two simulated ducks walk and turn together',
    async setup(d) {
      await d.addDuck('Mallow', 'Lavender')
      await sleep(2500)
    },
    async run(d) {
      await d.click(d.page.getByRole('button', { name: 'Drive', exact: true }))
      await sleep(500)
      const stick = d.page.locator('.stick')
      await d.pull(stick, 0.5, 0.15, 2)
      await d.pull(stick, 0.8, 0.3, 1.6)
      await d.pull(stick, 0.5, 0.15, 1.6)
      await sleep(900)
    },
  },
}

// A pointer and the held keys, drawn into the page because a screencast shows neither. On a phone it is a fingertip.
function overlay(phone) {
  addEventListener('DOMContentLoaded', () => {
    const style = document.createElement('style')
    style.textContent = `
      #rec-pointer, #rec-keys { inset: auto; margin: 0; padding: 0; border: 0; background: none; overflow: visible; }
      #rec-pointer { position: fixed; left: 0; top: 0; z-index: 2147483647; pointer-events: none; transform: translate(-60px, -60px); }
      #rec-pointer svg { display: block; filter: drop-shadow(0 2px 3px rgba(0, 0, 0, .3)); }
      #rec-pointer::before { content: ""; position: absolute; left: -15px; top: -15px; width: 30px; height: 30px; border-radius: 50%;
        background: rgba(0, 118, 66, .3); opacity: 0; transform: scale(.3); }
      #rec-pointer.is-down::before { animation: rec-press .5s ease-out; }
      @keyframes rec-press { 0% { opacity: 1; transform: scale(.3); } 100% { opacity: 0; transform: scale(1.5); } }
      #rec-keys { position: fixed; left: 24px; bottom: 24px; z-index: 2147483647; display: flex; gap: 6px; pointer-events: none; }
      #rec-keys kbd { display: grid; place-items: center; min-width: 38px; height: 38px; padding: 0 8px; border-radius: 9px;
        font: 600 16px/1 ui-monospace, Menlo, monospace; color: #fff; background: #111714; box-shadow: 0 6px 18px rgba(0, 0, 0, .25); }`
    document.head.append(style)
    const pointer = document.createElement('div')
    pointer.id = 'rec-pointer'
    pointer.innerHTML = phone
      ? '<svg width="44" height="44" viewBox="0 0 44 44" style="margin:-21px 0 0 -20px"><circle cx="22" cy="22" r="17" fill="#111714" fill-opacity=".16" stroke="#fff" stroke-width="2.5"/></svg>'
      : '<svg width="22" height="24" viewBox="0 0 22 24"><path d="M2 1.5l16 9.2-6.9 1.6 4 7.6-3 1.6-4-7.6L3.2 18.6z" ' +
        'fill="#111714" stroke="#fff" stroke-width="1.5" stroke-linejoin="round"/></svg>'
    const keys = document.createElement('div')
    keys.id = 'rec-keys'
    document.body.append(pointer, keys)
    // Both live in the top layer, and go back on top whenever a dialog or menu opens above them.
    const raise = () => {
      for (const el of [keys, pointer]) {
        if (el.matches(':popover-open')) el.hidePopover()
        el.showPopover()
      }
    }
    pointer.popover = keys.popover = 'manual'
    raise()
    new MutationObserver(raise).observe(document.body, { subtree: true, attributeFilter: ['open'] })
    addEventListener('toggle', e => e.target !== pointer && e.target !== keys && raise(), true)
    addEventListener(
      'pointermove',
      e => (pointer.style.transform = `translate(${e.clientX - 2}px, ${e.clientY - 1}px)`),
      true,
    )
    addEventListener(
      'pointerdown',
      () => {
        pointer.classList.remove('is-down')
        void pointer.offsetWidth
        pointer.classList.add('is-down')
      },
      true,
    )
    const typing = e =>
      e.target instanceof Element && e.target.closest('input, textarea, [contenteditable]')
    addEventListener(
      'keydown',
      e => {
        if (e.repeat || typing(e) || keys.querySelector(`[data-key="${e.code}"]`)) return
        const kbd = document.createElement('kbd')
        kbd.dataset.key = e.code
        kbd.textContent = e.key === ' ' ? 'Space' : e.key.toUpperCase()
        keys.append(kbd)
      },
      true,
    )
    addEventListener('keyup', e => keys.querySelector(`[data-key="${e.code}"]`)?.remove(), true)
  })
}

// What a clip's steps can do: move the pointer like a person would, click, type, hold keys and drag sliders.
function director(page, view) {
  let at = { x: view.width / 2, y: view.height / 2 }
  const d = {
    page,
    async to(x, y, ms = 520) {
      const from = at
      const steps = Math.max(8, Math.round(ms / 16))
      for (let i = 1; i <= steps; i++) {
        const k = i / steps
        const ease = k < 0.5 ? 4 * k * k * k : 1 - (-2 * k + 2) ** 3 / 2
        await page.mouse.move(from.x + (x - from.x) * ease, from.y + (y - from.y) * ease)
        await sleep(ms / steps)
      }
      at = { x, y }
    },
    async over(locator) {
      await locator.scrollIntoViewIfNeeded()
      const box = await locator.boundingBox()
      await d.to(box.x + box.width / 2, box.y + box.height / 2)
      await sleep(140)
      return box
    },
    async click(locator) {
      await d.over(locator)
      await page.mouse.down()
      await sleep(90)
      await page.mouse.up()
      await sleep(420)
    },
    async press(locator, seconds) {
      await d.over(locator)
      await page.mouse.down()
      await sleep(seconds * 1000)
      await page.mouse.up()
      await sleep(300)
    },
    async type(locator, text) {
      await d.click(locator)
      await page.keyboard.type(text, { delay: 85 })
      await sleep(300)
    },
    async hold(key, seconds) {
      await page.evaluate(
        () => document.activeElement instanceof HTMLElement && document.activeElement.blur(),
      )
      await page.keyboard.down(key)
      await sleep(seconds * 1000)
      await page.keyboard.up(key)
      await sleep(250)
    },
    // Pulls the knob of a field or the stick from its middle to a place in it, and holds it there.
    async pull(locator, right, down, seconds = 0) {
      await locator.scrollIntoViewIfNeeded()
      const box = await locator.boundingBox()
      await d.to(box.x + box.width / 2, box.y + box.height / 2)
      await page.mouse.down()
      await d.to(box.x + box.width * right, box.y + box.height * down, 600)
      await sleep(seconds * 1000)
      await page.mouse.up()
      await sleep(500)
    },
    async addDuck(name, shell) {
      await page.locator('#to-Duck').click()
      await page.getByRole('button', { name: 'Add a duck' }).click()
      await page.getByLabel('Name').fill(name)
      await page.getByRole('button', { name: shell, exact: true }).click()
      await page.getByRole('button', { name: 'Add duck', exact: true }).click()
      await sleep(1200)
    },
  }
  return d
}

async function film(name, clip, browser, port) {
  const server = await dashboard(port)
  const folder = mkdtempSync(join(tmpdir(), `duck-clip-${name}-`))
  const view = clip.view ?? VIEW
  const phone = view === PHONE
  const page = await browser.newPage({
    viewport: view,
    deviceScaleFactor: 2,
    colorScheme: 'light',
    isMobile: phone,
    hasTouch: phone,
  })
  try {
    await page.addInitScript(overlay, phone)
    await page.addInitScript(() => localStorage.setItem('duck-welcomed', 'yes'))
    await page.goto(server.start)
    await page.getByRole('button', { name: 'Talk', exact: true }).waitFor()
    await sleep(2500)
    const d = director(page, view)
    await clip.setup?.(d)
    await page.mouse.move(view.width / 2, view.height / 2)
    await sleep(800)

    const cdp = await page.context().newCDPSession(page)
    const frames = []
    let writing = Promise.resolve()
    cdp.on('Page.screencastFrame', ({ data, metadata, sessionId }) => {
      const file = `${String(frames.length).padStart(5, '0')}.jpg`
      frames.push({ file, t: metadata.timestamp })
      writing = writing.then(() => writeFileSync(join(folder, file), Buffer.from(data, 'base64')))
      cdp.send('Page.screencastFrameAck', { sessionId }).catch(() => {})
    })
    await cdp.send('Page.startScreencast', {
      format: 'jpeg',
      quality: 90,
      maxWidth: view.width * 2,
      maxHeight: view.height * 2,
      everyNthFrame: 1,
    })
    await sleep(600)
    await clip.run(d)
    await cdp.send('Page.stopScreencast')
    await writing
    const start = frames[0].t
    writeFileSync(
      join(folder, 'frames.json'),
      JSON.stringify({ viewport: view, frames: frames.map(f => ({ ...f, t: f.t - start })) }),
    )
    const rate = frames.length / (frames.at(-1).t - start)
    console.log(`${name}: ${frames.length} frames, ${rate.toFixed(0)} a second`)
    const encoded = spawnSync(
      join(ROOT, '.venv/bin/python'),
      [join(ROOT, 'scripts/encode_clip.py'), folder, name, '--about', clip.about],
      { stdio: 'inherit' },
    )
    if (encoded.status) throw new Error(`encode_clip.py failed for ${name}`)
  } finally {
    await page.close()
    server.stop()
    rmSync(folder, { recursive: true, force: true })
  }
}

const wanted = process.argv.slice(2)
const names = Object.keys(CLIPS).filter(n => !wanted.length || wanted.includes(n))
// The screencast sends frames in device pixels only when Chrome itself starts at twice the scale.
const browser = await chromium.launch({ channel: 'chrome', args: ['--force-device-scale-factor=2'] })
let port = 8400
for (const name of names) await film(name, CLIPS[name], browser, port++)
await browser.close()
