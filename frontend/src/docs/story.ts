// story.ts: the landing page's one duck. It fills the screen while the chapters scroll past, acts out the one in
// front of the reader, and the reader's scrolling flies the camera from one to the next: beside it on its walk, up to
// its face, around its kick, over the flat it maps, and at last into the phone that shows the same duck. Nothing takes
// the scrolling over; the page only reads where it stands. Each chapter names a recorded scene, whose chat or keys
// stand in the chapter itself, and each scene goes on where the last one left the duck.
import { Mesh, ShadowMaterial, type Object3D } from 'three'
import { createView, DUCK, type Shot, type ViewProps } from '../scene'
import { buildBlueprint } from './blueprint'
import { ask } from './ask'
import { scrub } from './page'
import { HOLD, playButton, prompter, sample, still, type Scene } from './play'
import { buildRoom } from './room'

type Moment = [at: number, shot: Partial<Shot>]
type Act = {
  name: string
  box: HTMLElement
  scene: Scene
  chat: ReturnType<typeof prompter>
  film: Moment[]
  // Where on the page the chapter begins to stand still, and for how many pixels it does.
  from: number
  hold: number
  // How far the reader is through it: 0 to 1 while it stands, below and above that on the way in and out.
  p: number
}
type Box = { x: number; y: number; w: number; h: number; r: number }

const PLAIN: Shot = {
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
// The flight, chapter by chapter, for a wide screen, where the words stand on the left.
const WIDE: Record<string, Moment[]> = {
  hello: [
    [0, { size: 0.5, y: -0.38, grid: 0 }],
    [1, { azimuth: -0.85, tilt: 0.12, size: 0.66, y: -0.14, grid: 0.5 }],
  ],
  drive: [
    [0, { azimuth: -1.05, tilt: 0.09, size: 0.62, x: 0.36 }],
    [1, { azimuth: -1.9, tilt: 0.34, size: 0.5, x: 0.36 }],
  ],
  talk: [
    [0, { azimuth: -0.5, tilt: 0.04, size: 1.25, height: 0.2, x: 0.4, y: -0.02, grid: 0.2 }],
    [1, { azimuth: 0.22, tilt: 0.1, size: 1, height: 0.18, x: 0.4, grid: 0.3 }],
  ],
  teach: [
    [0, { azimuth: 0.7, tilt: 0.12, size: 0.7, x: 0.38, grid: 0.7 }],
    [1, { azimuth: -0.35, tilt: 0.2, size: 0.62, x: 0.38, grid: 0.7 }],
  ],
  roam: [
    [0, { azimuth: -0.75, tilt: 0.3, size: 0.42, x: 0.34 }],
    [0.6, { azimuth: -1.5, tilt: 0.92, size: 0, x: 0.45, y: -0.04 }],
    [1, { azimuth: -1.6, tilt: 1.02, size: 0, x: 0.45, y: -0.04 }],
  ],
}
// On a narrow screen the duck stands in the room above the words, however much a phone leaves of it, so its size
// counts in that room's height and it needs no place of its own.
const NARROW: Record<string, Moment[]> = {
  hello: [
    [0, { size: 0.84, grid: 0 }],
    [1, { azimuth: -0.9, tilt: 0.1, size: 1.1, grid: 0.5 }],
  ],
  drive: [
    [0, { azimuth: -1.05, tilt: 0.09, size: 0.86 }],
    [1, { azimuth: -1.95, tilt: 0.36, size: 0.72 }],
  ],
  talk: [
    [0, { azimuth: -0.5, tilt: 0.03, size: 1.36, height: 0.2, grid: 0.2 }],
    [1, { azimuth: 0.22, tilt: 0.1, size: 1.08, height: 0.18, grid: 0.3 }],
  ],
  teach: [
    [0, { azimuth: 0.7, tilt: 0.12, size: 0.86, grid: 0.7 }],
    [1, { azimuth: -0.35, tilt: 0.2, size: 0.82, grid: 0.7 }],
  ],
  roam: [
    [0, { azimuth: -0.75, tilt: 0.34, size: 0.7 }],
    [0.6, { azimuth: -1.5, tilt: 0.86, size: 0 }],
    [1, { azimuth: -1.6, tilt: 0.98, size: 0 }],
  ],
}
// Metres of floor the screen shows once the whole flat is there; a size of 0 in the flight stands for it.
const ACROSS = { narrow: 2.3, wide: 3.9 }
// Where the app's own duck stands on its screen, and how tall: the page's duck lands exactly there.
const IN_APP = { x: 0.5, y: 0.268, size: 0.272, azimuth: -0.58, tilt: 0.245 }
const LOW = 480 // pixels of height under which a wide screen is a phone on its side, as in landing.css
const LANDED = 0.5 // how far into the last chapter the screen has become a phone
const FLAT = { x: 0.575, y: 0.43 }
const CORNER = 0.81 // metres to the hall, where the recorded walk turns
const WAY = CORNER + Math.hypot(0.29, 0.76)

// The duck's shadow falls on a square of floor. Here that floor is seen from afar, so the shadow runs out in a circle
// and the square never shows, not even where a browser cannot compare depths and shades all of it.
function round(scene: Object3D) {
  scene.traverse(part => {
    if (!(part instanceof Mesh && part.material instanceof ShadowMaterial)) return
    part.material.onBeforeCompile = shader => {
      const start = 'void main() {'
      shader.vertexShader = shader.vertexShader.replace(
        start,
        `varying vec2 vFrom;\n${start}\nvFrom = position.xy;`,
      )
      shader.fragmentShader = shader.fragmentShader
        .replace(start, `varying vec2 vFrom;\n${start}`)
        .replace(/}\s*$/, 'gl_FragColor.a *= 1.0 - smoothstep(0.17, 0.34, length(vFrom));\n}')
    }
  })
}

const clamp = (v: number) => Math.min(1, Math.max(0, v))
const smooth = (v: number) => clamp(v) ** 2 * (3 - 2 * clamp(v))
const lerp = (a: number, b: number, k: number) => a + (b - a) * k
const keys = Object.keys(PLAIN) as (keyof Shot)[]

export async function tell(root: HTMLElement) {
  if (root.dataset.mounted) return
  root.dataset.mounted = 'yes'
  const site = root.closest<HTMLElement>('.landing') ?? root
  scrub(site)
  site.querySelectorAll<HTMLElement>('[data-ask]').forEach(box => void ask(box).catch(() => {}))
  const find = <E extends HTMLElement>(name: string) => root.querySelector<E>(name)!
  const boxes = [...root.querySelectorAll<HTMLElement>('[data-scene]')]
  const stage = find('.story__stage')
  const nav = find('.story__nav')
  const thumb = find('.story__thumb')
  const phone = find('.device--main')
  const slot = find('.device--slot')
  const tabs = [...nav.querySelectorAll<HTMLAnchorElement>('a')]
  const narrow = matchMedia('(max-width: 52em)')
  const loaded = new Map<string, Promise<Scene>>()
  const acts = await Promise.all(
    boxes.map(async (box): Promise<Act> => {
      const url = box.dataset.scene!
      if (!loaded.has(url))
        loaded.set(
          url,
          fetch(url).then(r => r.json()),
        )
      // One duck, one colour, whatever the scene was recorded in.
      const scene: Scene = { ...(await loaded.get(url)!), shell: 'cream' }
      return { name: box.id, box, scene, chat: prompter(box, scene), film: [], from: 0, hold: 1, p: -1 }
    }),
  )
  if (!root.isConnected) return
  root.classList.add('is-told')
  const by = Object.fromEntries(acts.map(act => [act.name, act]))

  let act = acts[0]
  let clock = 0
  let playing = !still.matches
  let seen = false
  // Where the duck stood when the act began. The heading runs back to the front, so it never ends up facing away.
  let base = { x: 0, y: 0, heading: 0 }
  let props: ViewProps = sample(act.scene, 0)
  let view: Awaited<ReturnType<typeof createView>> | null = null
  let canvas: HTMLCanvasElement | null = null
  let room: ReturnType<typeof buildRoom> | null = null
  let blueprint: ReturnType<typeof buildBlueprint> | null = null

  const pause = playButton(() => {
    playing = !playing
    pause.set(playing)
  })
  pause.set(playing)
  nav.append(pause.button)

  async function open() {
    if (canvas) return
    const here = document.createElement('canvas')
    here.setAttribute('role', 'img')
    here.setAttribute('aria-label', 'The duck from the dashboard in 3D, acting out what the text says')
    stage.prepend(here)
    canvas = here
    try {
      const made = await createView(here, () => props, {
        model: root.dataset.model,
        wheel: false,
        floor: true,
        azimuth: 0,
        tilt: 0,
        setup({ scene, duck, renderer }) {
          const css = getComputedStyle(root)
          room = buildRoom(css)
          blueprint = buildBlueprint(duck, renderer, css)
          scene.add(room.group, blueprint.level)
          round(scene)
        },
      })
      if (canvas !== here) return made.dispose()
      view = made
      root.classList.add('is-live')
    } catch {
      // Without WebGL the picture of the duck stays, and the page tells its story around that.
      here.remove()
    }
  }
  function close() {
    view?.dispose()
    canvas?.remove()
    view = canvas = room = blueprint = null
    root.classList.remove('is-live')
  }
  // The flat and the drawing take their colours from the page, so a change of theme draws them again.
  const theme = new MutationObserver(() => {
    if (!view) return
    close()
    void open()
  })
  theme.observe(document.body, { attributes: true, attributeFilter: ['data-md-color-scheme'] })

  // ---------------------------------------------------------------- where everything is on the page
  let high = 0
  let wide = 0
  let landing: Box = { x: 0, y: 0, w: 0, h: 0, r: 0 }
  function measure() {
    wide = stage.clientWidth
    high = stage.clientHeight
    const top = root.getBoundingClientRect().top + scrollY
    const head = parseFloat(getComputedStyle(root.querySelector('.chapter__text')!).paddingTop)
    for (const a of acts) {
      a.from = top + a.box.offsetTop
      a.hold = Math.max(
        1,
        a.box.offsetHeight - a.box.querySelector<HTMLElement>('.chapter__text')!.offsetHeight,
      )
      const slim = narrow.matches
      const flat = (DUCK * wide) / (slim ? ACROSS.narrow : ACROSS.wide) / high
      a.film = (slim ? NARROW : WIDE)[a.name] ?? []
      if (!slim) a.film = a.film.map(([p, shot]) => [p, shot.size ? shot : { ...shot, size: flat }])
      if (!a.film.length || !(slim || a === by.hello)) continue
      const words = (name: string) => a.box.querySelector<HTMLElement>(name)!
      const under = (name: string) => words(name).offsetTop + words(name).offsetHeight
      // A phone held sideways has no room under the first line either, so there the duck stands beside it.
      if (!slim && high < LOW) {
        a.film = a.film.map(([p, shot]) => [p, p ? shot : { ...shot, x: 0.5, y: -0.08, size: 0.66 }])
        continue
      }
      // The room the words leave: under the header, or under the first line, and above what stands below.
      const [ceiling, floor] =
        a !== by.hello
          ? [head + (a.box.querySelector('.scene__log') ? 58 : 6), words('.chapter__words').offsetTop + 6]
          : slim
            ? [under('.l-hero'), words('.l-ctas').offsetTop]
            : [under('.l-ctas'), words('.l-none').offsetTop + 20]
      const room = Math.max(110, floor - ceiling)
      a.box.style.setProperty('--room', Math.max(0, floor - head) + 'px')
      a.film = a.film.map(([p, shot]) => {
        const y = 1 - (floor + ceiling) / high
        if (slim) return [p, { ...shot, y, size: shot.size ? (shot.size * room) / high : flat }]
        return [p, p ? shot : { ...shot, y, size: Math.min(0.52, (0.7 * room) / high) }]
      })
    }
    landing = {
      x: slot.offsetLeft,
      y: slot.offsetTop,
      w: slot.offsetWidth,
      h: slot.offsetHeight,
      r: slot.offsetWidth * 0.135,
    }
    const { x, y, size, azimuth, tilt } = IN_APP
    const inside = (b: Box): Partial<Shot> => ({
      azimuth,
      tilt,
      grid: 0,
      size: (size * b.h) / high,
      x: (2 * (b.x + b.w * x)) / wide - 1,
      y: 1 - (2 * (b.y + b.h * y)) / high,
    })
    const whole = { x: 0, y: 0, w: wide, h: high, r: 0 }
    by.phone.film = [
      [0, { ...inside(whole), size: narrow.matches ? size : 0.42, y: narrow.matches ? 0.46 : 0.1 }],
      [LANDED, inside(landing)],
    ]
  }
  const sizes = new ResizeObserver(measure)
  sizes.observe(root)
  sizes.observe(stage)

  function shoot(at: number): Shot {
    let before: [number, Partial<Shot>] | null = null
    let after: [number, Partial<Shot>] | null = null
    for (const a of acts)
      for (const [p, shot] of a.film) {
        const y = a.from + p * a.hold
        if (y <= at) before = [y, shot]
        else after ??= [y, shot]
      }
    before ??= after
    after ??= before
    const k = after![0] > before![0] ? smooth((at - before![0]) / (after![0] - before![0])) : 0
    const [a, b] = [
      { ...PLAIN, ...before![1] },
      { ...PLAIN, ...after![1] },
    ]
    const shot = { ...PLAIN }
    for (const key of keys) shot[key] = lerp(a[key], b[key], k)
    return shot
  }

  // ---------------------------------------------------------------- what the scrolling moves
  let at = scrollY
  function move(elapsed: number) {
    // The picture trails the page by a breath, which takes the steps out of a mouse wheel.
    const away = scrollY - at
    const jump = Math.abs(away) > innerHeight * 3 || still.matches
    at += Math.abs(away) < 0.4 || jump ? away : away * (1 - Math.exp(-elapsed / 0.055))
    for (const a of acts) {
      const p = Math.min(1.6, Math.max(-0.8, (at - a.from) / a.hold))
      if (Math.abs(p - a.p) > 0.0004) a.box.style.setProperty('--p', p.toFixed(4))
      a.p = p
    }
    choose()
    const calm = still.matches
    const shot = shoot(calm ? act.from + act.hold * (act === by.hello ? 0 : 0.75) : at)

    const { roam, teach } = by
    const from = clock - act.chat.lead
    if (act === roam) {
      const [x, y] = [props.pose![0] - base.x, props.pose![1] - base.y]
      const k = calm ? 1 : smooth(roam.p / 0.6)
      shot.ahead = lerp(shot.ahead, FLAT.x - x, k)
      shot.aside = lerp(shot.aside, FLAT.y - y, k)
      room?.group.position.set(-x, -y, 0)
      const left = act.chat.length + HOLD - clock
      const there = calm
        ? 1
        : smooth((roam.p + 0.22) / 0.2) *
          smooth((1.2 - roam.p) / 0.18) *
          smooth((from + 0.15) / 0.5) *
          smooth(left / 0.5)
      const walked = (x < CORNER - 0.02 ? x : CORNER + Math.hypot(x - CORNER, y)) / WAY
      room?.show(calm ? 2 : Math.max(from / 8.5, roam.p * 1.75), there, clamp(walked))
    } else room?.show(0, 0, 0)
    const drawn =
      act === teach || Math.abs(teach.p) < 0.6
        ? smooth((teach.p + 0.24) / 0.3) * (1 - smooth((teach.p - 0.42) / 0.34))
        : 0
    blueprint?.show(calm ? 0 : drawn)
    view?.aim(shot)
    if (drawn || act === roam) view?.redraw()

    // The screen shrinks into the phone.
    const e = calm ? Number(act === by.phone) : smooth(by.phone.p / LANDED)
    const mix = (a: number, b: number) => lerp(a, b, e)
    if (e > 0) {
      const now: Box = {
        x: mix(0, landing.x),
        y: mix(0, landing.y),
        w: mix(wide, landing.w),
        h: mix(high, landing.h),
        r: mix(0, landing.r),
      }
      stage.style.clipPath = `inset(${now.y}px ${wide - now.x - now.w}px ${high - now.y - now.h}px ${now.x}px round ${now.r}px)`
      Object.assign(phone.style, {
        left: now.x + 'px',
        top: now.y + 'px',
        width: now.w + 'px',
        height: now.h + 'px',
        borderRadius: now.r + 'px',
      })
    } else stage.style.clipPath = ''
    root.classList.toggle('is-shrinking', e > 0)
    // The header turns white as the green comes up behind it.
    root.classList.toggle('is-colour', e > 0.35)
    root.style.setProperty('--fan', (calm ? e : clamp((by.phone.p - LANDED + 0.06) / 0.44)).toFixed(4))
    root.style.setProperty('--app', (calm ? e : clamp((by.phone.p - LANDED + 0.1) / 0.12)).toFixed(4))
    slide()
  }

  // The chapter in front of the reader is the one the duck acts out; it changes halfway between two.
  function choose() {
    let next = acts[0]
    for (const [i, a] of acts.entries()) {
      if (!i) continue
      const last = acts[i - 1]
      if (at > (last.from + last.hold + a.from) / 2) next = a
    }
    if (next === act && root.dataset.at) return
    root.dataset.at = next.name
    acts.forEach(a => a.box.classList.toggle('is-on', a === next))
    for (const tab of tabs) {
      if (tab.hash === '#' + next.name) tab.setAttribute('aria-current', 'true')
      else tab.removeAttribute('aria-current')
    }
    if (next !== act) begin(next)
  }
  // The mark in the bar glides with the scrolling rather than jumping from word to word.
  function slide() {
    const spots = tabs.map(tab => ({ tab, act: by[tab.hash.slice(1)] }))
    let [a, b, k] = [spots[0], spots[0], 0]
    for (let i = 1; i < spots.length; i++) {
      const end = spots[i - 1].act.from + spots[i - 1].act.hold
      if (at > end) [a, b, k] = [spots[i - 1], spots[i], smooth((at - end) / (spots[i].act.from - end))]
    }
    // Halfway between two words neither stands on the mark.
    nav.classList.toggle('is-gliding', k > 0.1 && k < 0.9)
    const left = lerp(a.tab.offsetLeft, b.tab.offsetLeft, k)
    thumb.style.transform = `translateX(${left.toFixed(1)}px)`
    thumb.style.width = lerp(a.tab.offsetWidth, b.tab.offsetWidth, k).toFixed(1) + 'px'
  }

  function begin(next: Act) {
    const [x = 0, y = 0, heading = 0] = props.pose ?? []
    base = { x, y, heading: Math.atan2(Math.sin(heading), Math.cos(heading)) }
    act = next
    // The page has no field to watch the first line being typed in, so it is said at once.
    clock = Math.max(0, act.chat.lead - 0.15)
  }
  function draw(elapsed: number) {
    const rest = still.matches && !playing
    // In the phone the duck stands, as it does on the app's screen.
    const stands = act === by.phone
    const now = act.chat.show(rest ? act.chat.length : Math.min(clock, act.chat.length))
    const made = sample(
      act.scene,
      stands ? 0 : rest ? (act.scene.still ?? act.scene.seconds) : Math.max(0, now),
    )
    base.heading *= Math.exp(-elapsed / 0.35)
    const c = Math.cos(base.heading),
      s = Math.sin(base.heading)
    const [x, y, heading] = made.pose
    made.pose = [base.x + c * x - s * y, base.y + s * x + c * y, base.heading + heading]
    props = made
    act.box.dataset.keys = act.scene.keys?.find(k => now >= k.t && now < k.end)?.key ?? ''
  }

  let frame = 0
  let last = 0
  let page = scrollY
  function tick(time: number) {
    // The site swaps pages without reloading, so a story on a page left behind lets go of everything.
    if (!root.isConnected) return stop()
    frame = requestAnimationFrame(tick)
    const elapsed = Math.min(0.1, (time - (last || time)) / 1000)
    last = time
    if (!seen) {
      page = scrollY
      return
    }
    // The faster the page is scrolled, the faster the duck walks.
    const speed = elapsed ? Math.abs(scrollY - page) / elapsed / innerHeight : 0
    page = scrollY
    const hurry = act === by.drive ? 1 + Math.min(1.6, speed * 0.8) : 1
    if (playing) clock += elapsed * hurry
    if (clock > act.chat.length + HOLD) begin(act)
    draw(elapsed)
    move(elapsed)
  }
  const visible = new IntersectionObserver(([entry]) => (seen = entry.isIntersecting))
  const near = new IntersectionObserver(([entry]) => (entry.isIntersecting ? void open() : close()), {
    rootMargin: '600px 0px',
  })
  visible.observe(root)
  near.observe(root)
  function stop() {
    cancelAnimationFrame(frame)
    for (const watcher of [visible, near, sizes, theme]) watcher.disconnect()
    close()
  }
  measure()
  frame = requestAnimationFrame(tick)
}
