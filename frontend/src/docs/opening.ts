// opening.ts: how a chapter page opens. Its duck fills the screen under the title, and as the reader scrolls the camera
// goes on with the shot the landing page began: behind the duck on its walk, up to its face, around the drawing that
// turns real, over the flat it maps. Meanwhile the title makes room for the first thing to do. Then the page follows.
// docs/hooks/opener.py writes the opening, stylesheets/open.css lays it out; both work without this script.
import { buildPad } from './pad'
import { angle, HOLD, playButton, prompter, sample, still, type Scene } from './play'
import { clamp, flatSize, fly, lerp, smooth, takeStage, walker, type Moment } from './stage'

type Flight = { wide: Moment[]; narrow: Moment[] }
// On a narrow screen the duck stands in the room the words leave, so its size counts in that room's height.
const FLIGHTS: Record<string, Flight> = {
  // "What is MicroDuck?" measures it: it turns to the side and stands still for that.
  about: {
    wide: [
      [0, { azimuth: 0.3, tilt: 0.07, size: 0.62, x: 0.36, y: 0, grid: 0.3 }],
      [0.6, { azimuth: -0.95, tilt: 0.09, size: 0.68, x: 0.4, y: 0.02, grid: 0.5 }],
      [1, { azimuth: -0.95, tilt: 0.09, size: 0.68, x: 0.4, y: 0.02, grid: 0.5 }],
    ],
    narrow: [
      [0, { azimuth: 0.3, tilt: 0.07, size: 0.84, grid: 0.3 }],
      [0.6, { azimuth: -0.95, tilt: 0.09, size: 0.78, x: -0.2, grid: 0.5 }],
      [1, { azimuth: -0.95, tilt: 0.09, size: 0.78, x: -0.2, grid: 0.5 }],
    ],
  },
  // "Connect an AI app" begins where the landing page's picture of an AI app ends (ask.ts).
  app: {
    wide: [
      [0, { azimuth: 0.45, tilt: 0.12, size: 0.62, x: 0.36, y: 0, grid: 0.6 }],
      [1, { azimuth: -0.5, tilt: 0.22, size: 0.6, x: 0.38, y: 0, grid: 0.8 }],
    ],
    narrow: [
      [0, { azimuth: 0.45, tilt: 0.12, size: 0.8, grid: 0.6 }],
      [1, { azimuth: -0.5, tilt: 0.24, size: 0.78, grid: 0.8 }],
    ],
  },
  quickstart: {
    wide: [
      [0, { azimuth: -0.42, tilt: 0.24, size: 0.4, x: 0.5, y: -0.04, grid: 0.4 }],
      [0.5, { azimuth: -0.72, tilt: 0.32, size: 0.42, x: 0.48, y: -0.04, grid: 0.6 }],
      [1, { azimuth: -1, tilt: 0.16, size: 0.58, x: 0.42, grid: 1 }],
    ],
    narrow: [
      [0, { azimuth: -0.42, tilt: 0.2, size: 0.74, grid: 0.4 }],
      [0.5, { azimuth: -0.7, tilt: 0.28, size: 0.6, grid: 0.6 }],
      [1, { azimuth: -1, tilt: 0.16, size: 0.74 }],
    ],
  },
  drive: {
    wide: [
      [0, { azimuth: -1.15, tilt: 0.1, size: 0.7, x: 0.36 }],
      [1, { azimuth: -2.62, tilt: 0.3, size: 0.52, x: 0.36, y: -0.06 }],
    ],
    narrow: [
      [0, { azimuth: -1.05, tilt: 0.09, size: 0.88 }],
      [1, { azimuth: -2.62, tilt: 0.3, size: 0.9 }],
    ],
  },
  talk: {
    wide: [
      [0, { azimuth: -0.5, tilt: 0.05, size: 0.98, height: 0.165, x: 0.38, grid: 0.4 }],
      [1, { azimuth: 0.3, tilt: 0.04, size: 1.36, height: 0.208, x: 0.48, y: 0.02, grid: 0.2 }],
    ],
    narrow: [
      [0, { azimuth: -0.5, tilt: 0.05, size: 0.94, grid: 0.5 }],
      [1, { azimuth: 0.3, tilt: 0.03, size: 1.12, height: 0.158, grid: 0.2 }],
    ],
  },
  teach: {
    wide: [
      [0, { azimuth: 0.72, tilt: 0.1, size: 0.76, x: 0.38, grid: 0.8 }],
      [1, { azimuth: -0.55, tilt: 0.2, size: 0.66, x: 0.38, grid: 0.8 }],
    ],
    narrow: [
      [0, { azimuth: 0.72, tilt: 0.1, size: 0.88, grid: 0.8 }],
      [1, { azimuth: -0.55, tilt: 0.22, size: 0.84, grid: 0.8 }],
    ],
  },
  roam: {
    wide: [
      [0, { azimuth: -0.95, tilt: 0.42, size: 0.36, x: 0.36, y: -0.1 }],
      [0.75, { azimuth: -1.5, tilt: 0.98, size: 0, x: 0.42, y: -0.04 }],
      [1, { azimuth: -1.57, tilt: 1.06, size: 0, x: 0.42, y: -0.04 }],
    ],
    narrow: [
      [0, { azimuth: -0.95, tilt: 0.46, size: 0.5 }],
      [0.75, { azimuth: -1.5, tilt: 0.92, size: 0 }],
      [1, { azimuth: -1.57, tilt: 1, size: 0 }],
    ],
  },
  robot: {
    wide: [
      [0, { azimuth: -0.6, tilt: 0.12, size: 0.76, x: 0.36, grid: 0.6 }],
      [1, { azimuth: 0.95, tilt: 0.26, size: 0.7, x: 0.38, grid: 0.8 }],
    ],
    narrow: [
      [0, { azimuth: -0.6, tilt: 0.12, size: 0.9, grid: 0.6 }],
      [1, { azimuth: 0.95, tilt: 0.28, size: 0.86, grid: 0.8 }],
    ],
  },
  // The page that is not there: the duck walks out of it.
  lost: {
    wide: [[0, { azimuth: -2.5, tilt: 0.3, size: 0.42, x: 0.34, y: -0.05 }]],
    narrow: [[0, { azimuth: -2.5, tilt: 0.3, size: 0.66 }]],
  },
}
const BEHIND = -2.62 // where the camera follows a duck that is driven, from its nose
const QUIET = 6 // seconds without a key until the duck walks by itself again

export async function unfold(root: HTMLElement) {
  if (root.dataset.mounted) return
  root.dataset.mounted = 'yes'
  const name = root.dataset.opening!
  const find = <E extends HTMLElement>(part: string) => root.querySelector<E>(part)
  const stick = find('.open__stick')!
  const box = find('.open__stage')!
  const title = find('.open__text')!
  const first = find('.open__first')
  const facts = find('.open__facts') // measures that stand around the duck and go with it
  // One duck, one colour, on every page.
  const scene: Scene = { ...(await fetch(root.dataset.scene!).then(r => r.json())), shell: 'cream' }
  if (!root.isConnected) return
  const recorded = root.dataset.scene!.split('/').at(-1)!
  const chat = prompter(root, scene)
  const stage = takeStage(
    root,
    box,
    sample(scene, 0),
    root.querySelector('img')?.alt || 'The duck from the dashboard in 3D',
  )
  const walk = walker()
  const narrow = matchMedia('(max-width: 59.9375em)')

  // data-at holds it at one place of its flight and one moment of its scene, with the duck in the middle: that is how
  // tools/portraits.mjs draws its pictures.
  const held = root.dataset.at?.split(' ').map(Number)
  let clock = still.matches ? chat.length : Math.max(0, chat.lead - 0.15)
  let playing = !still.matches
  let seen = false
  let p = 0
  let pad: Awaited<ReturnType<typeof buildPad>> | null = null
  if (root.dataset.pad && !still.matches)
    void buildPad(root, root.dataset.pad, () => seen && p > 0.25).then(made => {
      if (root.isConnected) pad = made
      else made.stop()
    })

  const pause = playButton(() => {
    playing = !playing
    pause.set(playing)
  })
  pause.set(playing)
  box.append(pause.button)

  // ---------------------------------------------------------------- where everything is
  let flight: Moment[] = []
  let top = 0
  let hold = 1
  let quick = false
  function measure() {
    const [wide, high] = [box.clientWidth, box.clientHeight]
    if (!wide || !high) return
    const slim = narrow.matches && !held
    const flat = flatSize(slim, wide, high)
    top = root.getBoundingClientRect().top + scrollY
    hold = Math.max(1, root.offsetHeight - stick.offsetHeight)
    quick = root.offsetHeight - stick.offsetHeight < 40
    const shots = FLIGHTS[name][slim ? 'narrow' : 'wide']
    if (!slim) {
      flight = shots.map(([at, shot]) => [at, shot.size ? shot : { ...shot, size: flat }])
      return
    }
    // The room the words leave: under the title and its sentence at first, then above the first thing to do.
    let rooms = [
      [0, high],
      [0, high],
    ]
    if (!quick && first) {
      const { paddingTop, paddingBottom } = getComputedStyle(first)
      const words = high - first.offsetTop - parseFloat(paddingTop)
      const head = parseFloat(getComputedStyle(stick).paddingTop) + 8
      // Where a chat floats over the duck, the request and the tool it started have their own place above it.
      let said = 0
      for (const line of first.querySelectorAll<HTMLElement>('.scene__you, .scene__tool'))
        said += line.offsetHeight + 9
      root.style.setProperty('--words', words + 'px')
      root.style.setProperty('--room', Math.max(110, high - words - head) + 'px')
      rooms = [
        [title.offsetTop + title.offsetHeight + 8, high - parseFloat(paddingBottom)],
        [head + said, high - words - 6],
      ]
    }
    // Without a first thing to do the words stay, and the duck stands under them.
    if (!first) rooms = [[title.offsetTop + title.offsetHeight + 8, high - 72]]
    flight = shots.map(([at, shot]) => {
      const [ceiling, floor] = rooms[at > 0.3 ? 1 : 0]
      const room = Math.max(110, floor - ceiling)
      return [
        at,
        {
          ...shot,
          y: 1 - (floor + ceiling) / high,
          size: shot.size ? (shot.size * room) / high : Math.min(flat, (0.3 * room) / high),
        },
      ]
    })
  }
  const sizes = new ResizeObserver(measure)
  sizes.observe(root)
  sizes.observe(box)
  if (first) sizes.observe(first)
  sizes.observe(title)

  // The duck comes along from the last page, and goes on with what it did there.
  async function open() {
    const memory = await stage.open()
    if (!memory) return
    if (memory.scene === recorded) {
      clock = memory.clock
      Object.assign(walk.base, memory.base)
    } else walk.from(stage.props.pose ?? [0, 0, 0])
  }

  let at = scrollY
  let chase = 0
  let grip = 0
  let page = scrollY
  function draw(elapsed: number) {
    // The faster the page is scrolled, the faster the duck walks.
    const speed = elapsed ? Math.abs(scrollY - page) / elapsed / innerHeight : 0
    page = scrollY
    const walking = name === 'drive' || name === 'quickstart'
    const unpacked = name !== 'quickstart' || still.matches ? 1 : smooth((p - 0.3) / 0.2)
    if (pad && pad.quiet < QUIET) {
      stage.props = pad.step(elapsed, stage.props.pose as [number, number, number])
      if (pad.quiet >= QUIET) {
        root.classList.remove('is-driven')
        walk.from(stage.props.pose!)
        clock = 0
      }
      return
    }
    if (held) clock = held[1] + chat.lead
    else if (playing && unpacked === 1) clock += elapsed * (walking ? 1 + Math.min(1.6, speed * 0.8) : 1)
    if (clock > chat.length + HOLD) {
      walk.from(stage.props.pose!)
      clock = Math.max(0, chat.lead - 0.15)
    }
    const rest = still.matches && !playing
    const now = chat.show(rest ? chat.length : Math.min(clock, chat.length))
    const made = walk.place(
      sample(scene, rest ? (scene.still ?? scene.seconds) : Math.max(0, now)),
      elapsed,
    )
    // It is not out of its box yet: back to where it began.
    if (unpacked < 1) {
      made.pose = made.pose.map(v => v * unpacked) as typeof made.pose
      if (!unpacked) {
        clock = 0
        Object.assign(walk.base, { x: 0, y: 0, heading: 0 })
      }
    }
    // Nobody can measure a duck that dances.
    if (name === 'about') {
      const calm = still.matches ? 1 : smooth((p - 0.12) / 0.3)
      const standing = sample(scene, 0)
      made.joints = made.joints!.map((v, i) => lerp(v, standing.joints![i], calm))
      made.body = made.body!.map((v, i) =>
        v == null ? v : lerp(v, standing.body![i] ?? v, calm),
      ) as typeof made.body
    }
    stage.props = made
  }
  function move(elapsed: number) {
    const away = scrollY - at
    const jump = Math.abs(away) > innerHeight * 3 || still.matches
    at += Math.abs(away) < 0.4 || jump ? away : away * (1 - Math.exp(-elapsed / 0.055))
    const now = held?.[0] ?? (quick ? 0 : clamp((at - top) / hold))
    if (Math.abs(now - p) > 0.0004 || !root.style.getPropertyValue('--p'))
      root.style.setProperty('--p', now.toFixed(4))
    if (first) root.classList.toggle('is-first', now > 0.35)
    p = now
    const calm = still.matches
    const shot = fly(flight, calm ? 0.8 : p)
    if (held)
      Object.assign(
        shot,
        { x: 0, y: 0, grid: 0 },
        name === 'roam' ? { size: held[0] ? 0.138 : 0.8 } : { size: held[2] ?? 0.84 },
      )
    const pose = stage.props.pose as [number, number, number]
    if (name === 'drive') {
      // The camera comes round behind the duck and stays there, whichever way it turns.
      const driven = root.classList.contains('is-driven')
      grip += (Number(driven) - grip) * (1 - Math.exp(-elapsed / 0.4))
      const wanted = pose[2] * (driven || calm ? 1 : smooth((p - 0.1) / 0.6))
      chase += angle(chase, wanted, 1 - Math.exp(-elapsed / 0.5)) - chase
      shot.azimuth = lerp(shot.azimuth, BEHIND, grip) + chase
    }
    if (name === 'roam') {
      const { base } = walk
      const from = clock - chat.lead
      const there =
        calm || p > 0.5
          ? smooth(calm ? 1 : (chat.length + HOLD - clock) / 0.5) * smooth(calm ? 1 : (from + 0.15) / 0.5)
          : smooth((from + 0.15) / 0.5) * smooth((chat.length + HOLD - clock) / 0.5)
      stage.over(
        shot,
        base,
        calm ? 1 : smooth(p / 0.75),
        there,
        calm ? 2 : Math.max(0.12 + from / 8, p * 1.75),
      )
    }
    if (name === 'teach') stage.draw(calm ? 0 : 1 - smooth((p - 0.22) / 0.5))
    if (name === 'quickstart') stage.unpack(calm ? 1 : Math.max(0.001, p / 0.62), pose[0], pose[1])
    const shown = stage.aim(shot, name === 'roam' || name === 'teach' || name === 'quickstart')
    if (facts) {
      const [wide, high] = [box.clientWidth, box.clientHeight]
      facts.style.setProperty('--tall', (shown.size * high).toFixed(1) + 'px')
      facts.style.setProperty('--tall-x', (((1 + shown.x) / 2) * wide).toFixed(1) + 'px')
      facts.style.setProperty('--tall-y', (((1 - shown.y) / 2) * high).toFixed(1) + 'px')
    }
    stage.remember({ scene: recorded, clock, base: { ...walk.base }, shot: shown })
  }

  // Who comes to the first thing with the keyboard sees it too.
  first?.addEventListener('focusin', () => {
    if (!quick && p < 0.5) scrollTo({ top: top + hold * 0.7, behavior: 'instant' })
  })

  let frame = 0
  let time = 0
  function tick(now: number) {
    // The site swaps pages without reloading, so an opening on a page left behind lets go of everything.
    if (!root.isConnected) return stop()
    frame = requestAnimationFrame(tick)
    const elapsed = Math.min(0.1, (now - (time || now)) / 1000)
    time = now
    if (!seen) {
      page = scrollY
      return
    }
    draw(elapsed)
    move(elapsed)
  }
  const visible = new IntersectionObserver(([entry]) => (seen = entry.isIntersecting))
  const near = new IntersectionObserver(([entry]) => (entry.isIntersecting ? void open() : stage.close()), {
    rootMargin: '600px 0px',
  })
  visible.observe(root)
  near.observe(root)
  function stop() {
    cancelAnimationFrame(frame)
    for (const watcher of [visible, near, sizes]) watcher.disconnect()
    pad?.stop()
    stage.leave()
  }
  measure()
  root.classList.add('is-told')
  seen = true
  frame = requestAnimationFrame(tick)
}
