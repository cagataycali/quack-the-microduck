// scenes.mjs: records the docs site's 3D scenes from the dashboard's own simulator.
//
// For each scene below it starts a fresh dashboard with a simulated duck (`python -m app`, as `make start` does), opens
// the dashboard in a browser, types the requests into the real chat and lets the offline agent and the simulator do
// the rest. Meanwhile it samples the duck's joints, body and travel 50 times a second and notes when each chat
// line appeared. It writes docs/media/scenes/<name>.json, which src/docs/motion.ts plays in the twin view.
//
//   cd frontend && node tools/scenes.mjs            # every scene
//   cd frontend && node tools/scenes.mjs look-turn   # some of them
//
// Needs the dashboard built (make web) and the Python environment (make setup).
import { mkdirSync, writeFileSync } from 'node:fs'
import { join } from 'node:path'
import { chromium } from 'playwright'
import { ROOT, dashboard, sleep } from './dashboard.mjs'

const OUT = join(ROOT, 'docs/media/scenes')
const round = (v, d = 4) => (v == null ? null : Math.round(v * 10 ** d) / 10 ** d)
const FPS = 30

// say: what is typed into chat, in order, each after the duck finished the one before.
// keys: [key, seconds held] pressed on the dashboard instead. shell: the colour it is shown in.
// view: where the camera starts (azimuth, tilt, zoom). still: the moment shown under reduced motion.
// loops: also find the part of every held key that repeats, for the keys that a reader can hold (src/docs/pad.ts).
export const SCENES = {
  hello: { say: ['Say hello', 'Look up, then excited, then wheee'], shell: 'sky' },
  'look-turn': { say: ['Look left, then turn right 45 degrees and chirp'] },
  tour: {
    say: [
      'Look left, then turn right 45 degrees and chirp',
      'Curious, then laugh, then wheee',
      'Lean left, then lean right, then crouch, then stand tall',
    ],
  },
  express: { say: ['Curious, then laugh, then wheee'], shell: 'sky' },
  walk: { say: ['Walk forward 1, then turn left 90 degrees'], view: { zoom: 0.8 } },
  lean: { say: ['Lean left, then lean right, then crouch, then stand tall'], shell: 'lavender' },
  roam: {
    say: [
      'Walk forward 2, then look left, then turn left 70 degrees, then look ahead, then walk forward 2, then look right, then curious',
    ],
    view: { zoom: 0.8 },
  },
  kick: { say: ['Kick right, then kick left'], shell: 'graphite' },
  ball: { say: ['Play ball'], seconds: 14, view: { zoom: 1.25, tilt: 0.42 } },
  drive: {
    keys: [
      ['w', 2.2],
      ['e', 1.4],
      ['w', 1.6],
      ['q', 1.4],
    ],
    view: { zoom: 0.8 },
  },
  pad: { keys: ['w', 's', 'a', 'd', 'q', 'e'].map(key => [key, 2.6]), loops: true },
}

// What the chat shows, in order: a request, a tool card with its state, or a reply.
const readChat = () =>
  [...document.querySelectorAll('.bubble.user, section.tool, .bubble.reply')]
    .filter(el => el.offsetParent)
    .map(el =>
      el.matches('section.tool')
        ? {
            who: 'tool',
            text: el.querySelector('summary strong')?.textContent ?? '',
            state: el.dataset.state ?? '',
          }
        : { who: el.matches('.user') ? 'you' : 'duck', text: el.innerText.trim() },
    )

async function record(name, spec, browser, port) {
  const server = await dashboard(port)
  const page = await browser.newPage({ viewport: { width: 1280, height: 800 } })
  try {
    await page.addInitScript(() => localStorage.setItem('duck-welcomed', 'yes'))
    await page.goto(server.start)
    const box = page.getByRole('textbox', { name: /^Ask / })
    await box.waitFor()
    await sleep(1500)

    const samples = []
    const lines = []
    let zero = Infinity
    let before
    let sampling = true
    // Seconds since recording began; anything sampled before then is dropped.
    const clock = () => (performance.now() - zero) / 1000
    const sampler = (async () => {
      while (sampling) {
        const s = await fetch(`${server.url}/api/state?duck=duck`, { headers: server.headers }).then(r =>
          r.json(),
        )
        const room = s.sim_room || []
        if (clock() >= 0)
          samples.push({
            t: clock(),
            joints: s.joints,
            pose: s.sim_pose || [0, 0, 0],
            body: s.sim_body || [null, 1, 0, 0, 0],
            ball: s.games?.includes('ball') && room.length ? [room[0], room[1]] : 0,
            dot: s.games?.includes('laser') && room.length ? [room[2], room[3]] : 0,
          })
        await sleep(20)
      }
    })()
    // Notes when each chat line first appears, and when a tool card turns from Running to done.
    const watching = { on: true }
    const watcher = (async () => {
      while (watching.on) {
        const now = (await page.evaluate(readChat)).slice(before ?? Infinity)
        const t = clock()
        now.forEach((line, i) => {
          const known = lines[i]
          if (!known) lines[i] = { ...line, t, end: line.state?.startsWith('Running') ? undefined : t }
          else {
            if (line.who === 'tool' && known.end === undefined && !line.state.startsWith('Running'))
              known.end = t
            known.state = line.state
            known.text = line.text || known.text
          }
        })
        await sleep(40)
      }
    })()
    before = (await page.evaluate(readChat)).length
    zero = performance.now()
    const keys = []
    await sleep(500)
    for (const [n, text] of (spec.say ?? []).entries()) {
      // A beat to read the reply, then as long as the docs player takes to type the next request.
      if (n) await sleep(900 + Math.min(1600, 350 + (text.length / 34) * 1000))
      await box.fill(text)
      await box.press('Enter')
      const sent = lines.length
      // Waits for this request's reply, then for the duck to come to rest.
      for (let i = 0; i < 600; i++) {
        await sleep(50)
        if (lines.slice(sent).some(l => l.who === 'duck')) break
      }
      await settle(samples, spec.seconds)
    }
    if (spec.keys) {
      // The movement pad listens while the controls are open and no text box has the focus.
      await page.getByRole('button', { name: 'Drive', exact: true }).click()
      await page.evaluate(() => document.activeElement?.blur())
      for (const [key, held] of spec.keys) {
        const t = clock()
        await page.keyboard.down(key)
        await sleep(held * 1000)
        await page.keyboard.up(key)
        keys.push({ t: round(t, 2), end: round(clock(), 2), key: key.toUpperCase() })
        await sleep(350)
      }
      await settle(samples)
    }
    await sleep(700)
    sampling = false
    watching.on = false
    await Promise.all([sampler, watcher])
    return scene(name, spec, samples, lines, keys)
  } finally {
    await page.close()
    server.stop()
  }
}

// Waits until no joint has moved more than the standing sway (about 0.015 rad) for a second, or a game has run
// its time.
async function settle(samples, seconds) {
  if (seconds) return sleep(seconds * 1000)
  for (let i = 0; i < 100; i++) {
    await sleep(100)
    const recent = samples.slice(-50)
    if (recent.length < 50) continue
    const moving = recent[0].joints.some((v, j) => recent.some(s => Math.abs(s.joints[j] - v) > 0.03))
    if (!moving) return
  }
}

function scene(name, spec, samples, lines, keys) {
  // The scene starts just before the first request or key, and the floor is measured from where the duck stood.
  const begin = Math.max(
    0,
    Math.min(...[...lines.map(l => l.t), ...keys.map(k => k.t)].filter(Number.isFinite)) - 0.3,
  )
  const end = samples.at(-1).t
  const [x0, y0, h0] = samples.find(s => s.t >= begin)?.pose ?? [0, 0, 0]
  const c = Math.cos(-h0),
    s = Math.sin(-h0)
  const local = ([x, y]) => [c * (x - x0) - s * (y - y0), s * (x - x0) + c * (y - y0)]
  const frames = []
  let i = 0
  for (let t = begin; t <= end; t += 1 / FPS) {
    while (i < samples.length - 2 && samples[i + 1].t < t) i++
    const a = samples[i]
    const [x, y] = local(a.pose)
    const spot = at => (at ? local(at).map(v => round(v)) : 0)
    frames.push([
      a.joints.map(v => round(v, 3)),
      [round(x), round(y), round(a.pose[2] - h0)],
      a.body.map(v => round(v)),
      spot(a.ball),
      spot(a.dot),
    ])
  }
  const at = t => round(t - begin, 2)
  return {
    name,
    fps: FPS,
    seconds: round(end - begin, 2),
    shell: spec.shell ?? 'cream',
    view: spec.view,
    still: spec.still,
    chat: lines.map(l => ({
      t: at(l.t),
      who: l.who,
      text: l.text,
      ...(l.who === 'tool' ? { end: at(l.end ?? l.t), took: l.state.replace(/^Done · /, '') } : {}),
    })),
    keys: keys.length ? keys.map(k => ({ ...k, t: at(k.t), end: at(k.end) })) : undefined,
    frames,
  }
}

// What is left of a recording when only its keys count: the duck standing, then for each key the steps that repeat, from
// one moment of the walk to the next that looks the same.
function repeats({ frames, keys, ...rest }) {
  const far = (a, b) => Math.hypot(...a[0].map((v, j) => v - b[0][j]))
  const kept = [frames[0]]
  const loops = keys.map(({ key, t, end }) => {
    const [from, to] = [Math.round((t + 0.5) * FPS), Math.round((end - 0.1) * FPS)]
    let best = [Infinity]
    for (let i = from; i < to; i++)
      for (let j = i + FPS; j < to; j++) {
        const off = far(frames[i], frames[j]) + far(frames[i + 1], frames[j + 1])
        if (off < best[0]) best = [off, i, j]
      }
    const [off, i, j] = best
    console.log(`  ${key}: ${j - i} frames, ${off.toFixed(3)} rad apart`)
    const loop = [kept.length, kept.length + j - i]
    kept.push(...frames.slice(i, j + 1))
    return { key, t: round(loop[0] / FPS, 2), end: round(loop[1] / FPS, 2), loop }
  })
  return { ...rest, seconds: round((kept.length - 1) / FPS, 2), keys: loops, frames: kept }
}

const wanted = process.argv.slice(2)
const unknown = wanted.filter(n => !SCENES[n])
if (unknown.length) {
  console.error(`No scene named ${unknown.join(', ')}. There are: ${Object.keys(SCENES).join(', ')}`)
  process.exit(1)
}
const names = Object.keys(SCENES).filter(n => !wanted.length || wanted.includes(n))
mkdirSync(OUT, { recursive: true })
const browser = await chromium.launch()
let port = 8300
for (const name of names) {
  const recorded = await record(name, SCENES[name], browser, port++)
  const result = SCENES[name].loops ? repeats(recorded) : recorded
  writeFileSync(join(OUT, name + '.json'), JSON.stringify(result) + '\n')
  console.log(
    `${name}: ${result.seconds}s, ${result.frames.length} frames, ` +
      result.chat.map(l => `${l.who}@${l.t}${l.end != null ? '-' + l.end : ''}`).join(' '),
  )
}
await browser.close()
