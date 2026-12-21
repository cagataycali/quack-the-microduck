// motion.ts: the docs site's 3D scenes. A scene is a recording made in the dashboard's simulator by
// tools/scenes.mjs: the duck's joints, body and travel at 30 frames a second, and the chat that moved it. It plays
// in the dashboard's own twin view (scene.ts), with the chat beside it, so the docs show what the dashboard does
// rather than describe it. docs/hooks/motion.py writes the figure and its transcript; docs/js/docs.js imports this
// module when the figure comes near the screen.
import { createView, type ViewOptions, type ViewProps } from '../scene'
import type { Shell } from '../model'

type Pose = [number, number, number]
type Spot = [number, number]
// One sample: 15 joint angles, then x, y and heading on the floor, then the body's height (null on its feet) and
// attitude quaternion, then the ball and the laser dot when a game shows them (0 when not).
type Frame = [number[], Pose, (number | null)[], Spot | 0, Spot | 0]
type Line = { t: number; who: 'you' | 'tool' | 'duck'; text: string; end?: number }
type Key = { t: number; end: number; key: string }
export type Scene = {
  fps: number
  seconds: number
  shell: Shell
  frames: Frame[]
  chat: Line[]
  keys?: Key[]
  view?: Pick<ViewOptions, 'azimuth' | 'tilt' | 'zoom'>
  still?: number
}

const TYPING = 34 // characters a second in the composer
const HOLD = 2.4 // seconds the end stays on screen before the scene starts over
const still = matchMedia('(prefers-reduced-motion: reduce)')

const lerp = (a: number, b: number, k: number) => a + (b - a) * k
function angle(a: number, b: number, k: number) {
  const turn = Math.atan2(Math.sin(b - a), Math.cos(b - a))
  return a + turn * k
}
function spot(a: Spot | 0, b: Spot | 0, k: number): Spot | null {
  if (!a || !b) return a || null
  return [lerp(a[0], b[0], k), lerp(a[1], b[1], k)]
}

// The pose at a moment, between the two samples around it.
function sample(scene: Scene, at: number): ViewProps {
  const { frames, fps } = scene
  const i = Math.max(0, Math.min(frames.length - 1, at * fps))
  const a = frames[Math.floor(i)]
  const b = frames[Math.min(frames.length - 1, Math.floor(i) + 1)]
  const k = i - Math.floor(i)
  const body = a[2].map((v, j) => (v == null ? null : lerp(v, b[2][j] ?? v, k)))
  return {
    color: scene.shell,
    joints: a[0].map((v, j) => lerp(v, b[0][j], k)),
    pose: [lerp(a[1][0], b[1][0], k), lerp(a[1][1], b[1][1], k), angle(a[1][2], b[1][2], k)],
    body: body as ViewProps['body'],
    ball: spot(a[3], b[3], k),
    dot: spot(a[4], b[4], k),
  }
}

function button(label: string, glyph: string) {
  const b = document.createElement('button')
  b.type = 'button'
  b.className = 'scene__btn'
  b.setAttribute('aria-label', label)
  b.innerHTML = glyph
  return b
}
const PLAY = '<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M5 3.2v9.6L12.6 8z"/></svg>'
const PAUSE =
  '<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4.5 3h2.6v10H4.5zm4.4 0h2.6v10H8.9z"/></svg>'

export async function mount(figure: HTMLElement) {
  if (figure.dataset.mounted) return
  figure.dataset.mounted = 'yes'
  const scene: Scene = await fetch(figure.dataset.scene!).then(r => r.json())
  const first = scene.chat.find(line => line.who === 'you')
  // The scene opens with the first request being typed, so the clock starts that long before the recording.
  const lead = first ? Math.min(1.6, 0.35 + first.text.length / TYPING) : 0
  const length = lead + scene.seconds
  const stage = figure.querySelector<HTMLElement>('.scene__stage')!
  const lines = [...figure.querySelectorAll<HTMLElement>('.scene__log > li')]
  const typed = figure.querySelector<HTMLElement>('.scene__typed')
  const keys = new Map(
    [...figure.querySelectorAll<HTMLElement>('.scene__keys kbd')].map(k => [k.textContent, k]),
  )

  const controls = document.createElement('div')
  controls.className = 'scene__controls'
  const toggle = button('Pause', PAUSE)
  const bar = document.createElement('span')
  bar.className = 'scene__progress'
  bar.innerHTML = '<i></i>'
  controls.append(bar, toggle)
  const hint = document.createElement('span')
  hint.className = 'scene__hint'
  hint.textContent = 'Drag to turn'
  stage.append(hint, controls)

  let props: ViewProps = sample(scene, 0)
  let view: Awaited<ReturnType<typeof createView>> | null = null
  let opening: Promise<void> | null = null
  let canvas: HTMLCanvasElement | null = null
  // data-at holds the scene still at one moment, which is how tools/posters.mjs draws each scene's poster.
  const at = figure.dataset.at ? Number(figure.dataset.at) : null
  let clock = at ?? (still.matches ? length : 0)
  let chosen = at == null && !still.matches // whether the reader wants it to play
  let seen = false
  let last = 0
  let frame = 0

  function open() {
    if (opening) return opening
    const here = document.createElement('canvas')
    here.addEventListener('pointerdown', () => figure.classList.add('is-touched'), { once: true })
    here.addEventListener('dblclick', () => view?.reset())
    stage.prepend(here)
    canvas = here
    opening = (async () => {
      const made = await createView(here, () => props, {
        model: figure.dataset.model,
        wheel: false,
        floor: true,
        ...scene.view,
      })
      // Scrolled far away, or the page changed, while the model was loading.
      if (canvas !== here) return made.dispose()
      view = made
      figure.classList.add('is-live')
    })()
    return opening
  }
  function close() {
    view?.dispose()
    canvas?.remove()
    view = canvas = opening = null
    figure.classList.remove('is-live')
  }

  // Shows the chat as it stood at a moment: what was sent, what is running, what was said.
  function show(at: number) {
    const now = at - lead
    for (const [i, li] of lines.entries()) {
      const line = scene.chat[i]
      li.classList.toggle('is-shown', now >= line.t)
      if (line.who === 'tool') li.classList.toggle('is-done', now >= (line.end ?? line.t))
    }
    if (typed) {
      const next = scene.chat.find(line => line.who === 'you' && line.t > now - 0.01)
      const since = next ? now - (next.t - Math.min(1.6, 0.35 + next.text.length / TYPING)) : -1
      typed.textContent = next && since > 0 ? next.text.slice(0, Math.floor(since * TYPING)) : ''
      figure.classList.toggle('is-typing', !!typed.textContent)
    }
    for (const [name, kbd] of keys) {
      kbd.classList.toggle('is-down', !!scene.keys?.some(k => k.key === name && now >= k.t && now < k.end))
    }
    bar.style.setProperty('--done', String(Math.min(1, at / length)))
    const rest = still.matches && !chosen && at == null
    props = sample(scene, rest ? (scene.still ?? scene.seconds) : Math.max(0, now))
  }

  function tick(time: number) {
    // The site swaps pages without reloading, so a scene on a page left behind lets go of everything.
    if (!figure.isConnected) return stop()
    frame = requestAnimationFrame(tick)
    const step = Math.min(0.1, (time - (last || time)) / 1000)
    last = time
    if (!chosen || !seen) return
    clock += step
    if (clock > length + HOLD) {
      // Start over behind a short fade, so the duck does not jump back across the floor.
      figure.classList.add('is-restarting')
      if (clock > length + HOLD + 0.32) {
        clock = 0
        figure.classList.remove('is-restarting')
      }
      return
    }
    show(Math.min(clock, length))
  }

  function set(play: boolean) {
    chosen = play
    if (play && clock >= length) clock = 0
    toggle.innerHTML = play ? PAUSE : PLAY
    toggle.setAttribute('aria-label', play ? 'Pause' : 'Play')
    figure.classList.toggle('is-paused', !play)
  }
  toggle.addEventListener('click', () => set(!chosen))
  set(chosen)
  show(clock)

  // Plays while most of it is on screen, and lets go of its WebGL context when it is far away.
  const visible = new IntersectionObserver(
    ([entry]) => {
      seen = entry.intersectionRatio > 0.3
      if (seen) last = 0
    },
    { threshold: [0, 0.3, 0.6] },
  )
  const near = new IntersectionObserver(([entry]) => (entry.isIntersecting ? void open() : close()), {
    rootMargin: '600px 0px',
  })
  visible.observe(figure)
  near.observe(figure)
  function stop() {
    cancelAnimationFrame(frame)
    visible.disconnect()
    near.disconnect()
    close()
  }
  frame = requestAnimationFrame(tick)
  return stop
}
