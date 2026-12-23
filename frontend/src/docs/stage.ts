// stage.ts: the one duck of the site's large pictures. The landing page's story (story.ts) and the openings of the
// chapter pages (opening.ts) both put it on their stage and fly the camera around it with the reader's scrolling.
//
// The site swaps pages without reloading, so the duck goes along: the page that leaves puts it down, the page that
// comes picks it up where it stands, in the middle of its step, and the shot goes on. Nobody sees it load twice.
import type { Object3D, Scene as World, WebGLRenderer } from 'three'
import type { ViewProps } from '../scene'
import { DUCK, type Shot } from '../shot'
import { breath, draws } from './later'
import { still, type sample } from './play'

export type Moment = [at: number, shot: Partial<Shot>]

export const PLAIN: Shot = {
  azimuth: -0.58,
  tilt: 0.2,
  size: 0.5,
  ahead: 0.009,
  aside: 0,
  height: 0.136,
  x: 0,
  y: 0,
  grid: 1,
}
// Metres of floor the screen shows once the whole flat is there; a size of 0 in a flight stands for it.
const ACROSS = { narrow: 2.3, wide: 3.9 }
export const flatSize = (slim: boolean, wide: number, high: number) =>
  (DUCK * wide) / (slim ? ACROSS.narrow : ACROSS.wide) / high
const FLAT = { x: 0.575, y: 0.43 }
const CORNER = 0.81 // metres to the hall, where the recorded walk turns
const WAY = CORNER + Math.hypot(0.29, 0.76)

export const clamp = (v: number) => Math.min(1, Math.max(0, v))
export const smooth = (v: number) => clamp(v) ** 2 * (3 - 2 * clamp(v))
export const lerp = (a: number, b: number, k: number) => a + (b - a) * k
const keys = Object.keys(PLAIN) as (keyof Shot)[]

export function mix(a: Partial<Shot>, b: Partial<Shot>, k: number) {
  const [from, to] = [
    { ...PLAIN, ...a },
    { ...PLAIN, ...b },
  ]
  const shot = { ...PLAIN }
  for (const key of keys) shot[key] = lerp(from[key], to[key], k)
  return shot
}
// Where the camera is at a place of its flight.
export function fly(flight: Moment[], at: number) {
  const next = flight.findIndex(([place]) => place > at)
  if (next === 0) return mix(flight[0][1], flight[0][1], 0)
  const [from, before] = flight.at(next < 0 ? -1 : next - 1)!
  const [to, after] = flight.at(next)!
  return mix(before, after, to > from ? smooth((at - from) / (to - from)) : 0)
}

// Walks through scene after scene: each goes on where the last one left the duck. Its heading runs back to the front,
// so it never ends up facing away.
export function walker() {
  const base = { x: 0, y: 0, heading: 0 }
  return {
    base,
    from([x, y, heading]: readonly number[]) {
      Object.assign(base, { x, y, heading: Math.atan2(Math.sin(heading), Math.cos(heading)) })
    },
    place(made: ReturnType<typeof sample>, elapsed: number) {
      base.heading *= Math.exp(-elapsed / 0.35)
      const [x, y, heading] = made.pose
      const c = Math.cos(base.heading),
        s = Math.sin(base.heading)
      made.pose = [base.x + c * x - s * y, base.y + s * x + c * y, base.heading + heading]
      return made
    },
  }
}

type Kit = Awaited<ReturnType<typeof draws>>
// What a page leaves behind for the next one.
type Memory = { scene: string; clock: number; base: { x: number; y: number; heading: number }; shot: Shot }
type Held = {
  canvas: HTMLCanvasElement
  scheme: string
  props: ViewProps
  memory: Memory | null
  kit: Kit
  view: Awaited<ReturnType<Kit['createView']>> | null
  room: ReturnType<Kit['buildRoom']>
  blueprint: ReturnType<Kit['buildBlueprint']>
  box: ReturnType<Kit['buildBox']> | null
  world: World
  css: CSSStyleDeclaration
  leaving: number
}
let left: { held: Held; host: HTMLElement } | null = null

const WAIT = 1500 // milliseconds the duck waits between two pages
const scheme = () => document.body.dataset.mdColorScheme ?? ''

export function takeStage(root: HTMLElement, host: HTMLElement, first: ViewProps, label: string) {
  let held: Held | null = null
  let props = first
  // The shot the last page ended with; this page's own takes over from it.
  let last: Shot | null = null
  let since = 0

  // Resolves with what the last page left, when the duck came along from there.
  async function open(): Promise<Memory | null> {
    if (held) return null
    if (left && !left.host.isConnected && left.held.view && left.held.scheme === scheme()) {
      held = left.held
      clearTimeout(held.leaving)
      const { memory } = held
      last = memory?.shot ?? null
      since = performance.now()
      props = { ...held.props, color: first.color }
      held.props = props
      left = { held, host }
      host.prepend(held.canvas)
      held.canvas.setAttribute('aria-label', label)
      held.room.show(0, 0, 0)
      held.blueprint.show(0)
      held.box?.show(0, 0, 0)
      held.view!.redraw()
      root.classList.add('is-live', 'is-taken')
      return memory
    }
    const canvas = document.createElement('canvas')
    canvas.setAttribute('role', 'img')
    canvas.setAttribute('aria-label', label)
    host.prepend(canvas)
    const css = getComputedStyle(root)
    const mine = {
      canvas,
      scheme: scheme(),
      props,
      memory: null,
      view: null,
      box: null,
      css,
      leaving: 0,
    } as unknown as Held
    held = mine
    try {
      const kit = await draws(root.dataset.model!)
      // Scrolled far away, or the page changed, while it was loading.
      if (held !== mine) return null
      mine.kit = kit
      const view = await kit.createView(canvas, () => mine.props, {
        model: root.dataset.model,
        breath,
        wheel: false,
        floor: true,
        azimuth: 0,
        tilt: 0,
        setup({ scene, duck, renderer }: { scene: World; duck: Object3D; renderer: WebGLRenderer }) {
          mine.world = scene
          mine.room = kit.buildRoom(css)
          mine.blueprint = kit.buildBlueprint(duck, renderer, css, breath)
          scene.add(mine.room.group, mine.blueprint.level)
          kit.round(scene)
        },
      })
      if (held !== mine) return (view.dispose(), null)
      mine.view = view
      left = { held: mine, host }
      root.classList.add('is-live')
    } catch {
      // Without WebGL the picture of the duck stays, and the page tells its story around that.
      canvas.remove()
    }
    return null
  }
  function drop(it: Held) {
    it.view?.dispose()
    it.canvas.remove()
    if (left?.held === it) left = null
  }
  function close() {
    if (held) drop(held)
    held = null
    root.classList.remove('is-live')
  }
  // The page is gone. The duck waits a moment for the next one.
  function leave() {
    theme.disconnect()
    const it = held
    held = null
    if (!it || (left?.held === it && left.host !== host)) return
    if (!it.view) return drop(it)
    it.leaving = window.setTimeout(() => drop(it), WAIT)
  }
  // The flat and the drawing take their colours from the page, so a change of theme draws them again.
  const theme = new MutationObserver(() => {
    if (!held?.view) return
    close()
    void open()
  })
  theme.observe(document.body, { attributes: true, attributeFilter: ['data-md-color-scheme'] })

  return {
    open,
    close,
    leave,
    get props() {
      return props
    },
    set props(next: ViewProps) {
      props = next
      if (held) held.props = next
    },
    remember(memory: Memory) {
      if (held) held.memory = memory
    },
    aim(shot: Shot, redraw = false) {
      if (last) {
        const k = still.matches ? 0 : Math.exp((since - performance.now()) / 320)
        shot = mix(shot, last, k)
        if (k < 0.002) last = null
      }
      held?.view?.aim(shot)
      if (redraw) held?.view?.redraw()
      return shot
    },
    reset: () => held?.view?.reset(),
    // The part of the duck that is only drawn, from the head down.
    draw: (share: number) => held?.blueprint?.show(share),
    // Raises the camera over the flat of "Roam", which stands `there` and shows what the duck has `seen` of it.
    over(shot: Shot, base: { x: number; y: number }, high: number, there: number, seen: number) {
      const [x, y] = [props.pose![0] - base.x, props.pose![1] - base.y]
      shot.ahead = lerp(shot.ahead, FLAT.x - x, high)
      shot.aside = lerp(shot.aside, FLAT.y - y, high)
      held?.room?.group.position.set(-x, -y, 0)
      const walked = (x < CORNER - 0.02 ? x : CORNER + Math.hypot(x - CORNER, y)) / WAY
      held?.room?.show(seen, there, clamp(walked))
    },
    away: () => held?.room?.show(0, 0, 0),
    // The box it comes in, which stays where it was opened.
    unpack(share: number, x: number, y: number) {
      if (!held?.view) return
      if (!held.box) held.world.add((held.box = held.kit.buildBox(held.css)).group)
      held.box.show(share, x, y)
    },
  }
}
