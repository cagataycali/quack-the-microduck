// play.ts: what a recorded scene shows at a moment. Both players of the docs site use it: motion.ts for a scene in a
// page and story.ts for the landing page's one duck. A scene is made by tools/scenes.mjs from the dashboard's own
// simulator: the duck's joints, body and travel at 30 frames a second, and the chat or the keys that moved it.
import type { ViewOptions, ViewProps } from '../scene'
import type { Shell } from '../model'

type Pose = [number, number, number]
type Spot = [number, number]
// One sample: 15 joint angles, then x, y and heading on the floor, then the body's height (null on its feet) and
// attitude quaternion, then the ball and the laser dot when a game shows them (0 when not).
type Frame = [number[], Pose, (number | null)[], Spot | 0, Spot | 0]
type Line = { t: number; who: 'you' | 'tool' | 'duck'; text: string; end?: number }
// `loop` is the part of a held key that repeats, in frames (pad.ts).
type Key = { t: number; end: number; key: string; loop?: [number, number] }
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
export const HOLD = 2.4 // seconds the end stays on screen before the scene starts over
export const still = matchMedia('(prefers-reduced-motion: reduce)')

const lerp = (a: number, b: number, k: number) => a + (b - a) * k
export function angle(a: number, b: number, k: number) {
  const turn = Math.atan2(Math.sin(b - a), Math.cos(b - a))
  return a + turn * k
}
function spot(a: Spot | 0, b: Spot | 0, k: number): Spot | null {
  if (!a || !b) return a || null
  return [lerp(a[0], b[0], k), lerp(a[1], b[1], k)]
}

// The pose at a moment, between the two samples around it.
export function sample(scene: Scene, at: number): ViewProps & { pose: Pose } {
  const { frames, fps } = scene
  const i = Math.min(frames.length - 1, Math.max(0, at * fps))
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

const typingTime = (text: string) => Math.min(1.6, 0.35 + text.length / TYPING)

// The chat and the keys beside a duck, as they stood at a moment: what was typed, sent, running and said.
export function prompter(root: HTMLElement, scene: Scene) {
  const first = scene.chat.find(line => line.who === 'you')
  // A scene opens with its first request being typed, so its clock starts that long before the recording.
  const lead = first ? typingTime(first.text) : 0
  const lines = [...root.querySelectorAll<HTMLElement>('.scene__log > li')]
  const typed = root.querySelector<HTMLElement>('.scene__typed')
  const keys = new Map(
    [...root.querySelectorAll<HTMLElement>('.scene__keys kbd')].map(k => [k.textContent, k]),
  )
  return {
    lead,
    length: lead + scene.seconds,
    show(at: number) {
      const now = at - lead
      for (const [i, li] of lines.entries()) {
        const line = scene.chat[i]
        li.classList.toggle('is-shown', now >= line.t)
        if (line.who === 'tool') li.classList.toggle('is-done', now >= (line.end ?? line.t))
      }
      if (typed) {
        const next = scene.chat.find(line => line.who === 'you' && line.t > now - 0.01)
        const since = next ? now - (next.t - typingTime(next.text)) : -1
        typed.textContent = next && since > 0 ? next.text.slice(0, Math.floor(since * TYPING)) : ''
        root.classList.toggle('is-typing', !!typed.textContent)
      }
      for (const [name, kbd] of keys)
        kbd.classList.toggle(
          'is-down',
          !!scene.keys?.some(k => k.key === name && now >= k.t && now < k.end),
        )
      return now
    },
  }
}

const PLAY = '<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M5 3.2v9.6L12.6 8z"/></svg>'
const PAUSE =
  '<svg viewBox="0 0 16 16" aria-hidden="true"><path d="M4.5 3h2.6v10H4.5zm4.4 0h2.6v10H8.9z"/></svg>'

export function playButton(press: () => void) {
  const button = document.createElement('button')
  button.type = 'button'
  button.className = 'scene__btn'
  button.addEventListener('click', press)
  return {
    button,
    set(playing: boolean) {
      button.innerHTML = playing ? PAUSE : PLAY
      button.setAttribute('aria-label', playing ? 'Pause' : 'Play')
    },
  }
}
