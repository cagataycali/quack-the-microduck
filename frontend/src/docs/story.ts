// story.ts: the landing page's one duck. It stays on the screen while the chapters scroll past, and acts out the one
// in front of the reader: each chapter names a recorded scene, whose chat or keys stand in the chapter itself. The
// next scene goes on where the last one left the duck, so it is one duck from the first line to the last.
import { createView, type ViewOptions, type ViewProps } from '../scene'
import { HOLD, playButton, prompter, sample, still, type Scene } from './play'

type Act = { name: string; scene: Scene; chat: ReturnType<typeof prompter>; view: ViewOptions }

export async function tell(root: HTMLElement) {
  if (root.dataset.mounted) return
  root.dataset.mounted = 'yes'
  const chapters = [...root.querySelectorAll<HTMLElement>('[data-scene]')]
  const stage = root.querySelector<HTMLElement>('.story__stage')!
  const tabs = [...root.querySelectorAll<HTMLAnchorElement>('.story__nav a')]
  const acts = await Promise.all(
    chapters.map(async (chapter): Promise<Act> => {
      const scene: Scene = await fetch(chapter.dataset.scene!).then(r => r.json())
      // One duck, one colour, whatever the scene was recorded in.
      scene.shell = 'cream'
      const { zoom, tilt, azimuth, grid } = chapter.dataset
      const number = (v?: string) => (v == null ? undefined : Number(v))
      return {
        name: chapter.id,
        scene,
        chat: prompter(chapter, scene),
        view: { zoom: number(zoom), tilt: number(tilt), azimuth: number(azimuth), grid: number(grid) },
      }
    }),
  )
  if (!root.isConnected) return

  let act = acts[0]
  let clock = 0
  let playing = !still.matches
  let seen = false
  // Where the duck stood when the act began. The heading runs back to the front, so it never ends up facing away.
  let base = { x: 0, y: 0, heading: 0 }
  let props: ViewProps = sample(act.scene, 0)
  let view: Awaited<ReturnType<typeof createView>> | null = null
  let canvas: HTMLCanvasElement | null = null

  const pause = playButton(() => {
    playing = !playing
    pause.set(playing)
  })
  pause.set(playing)
  root.querySelector('.story__nav')?.append(pause.button)

  async function open() {
    if (canvas) return
    const here = document.createElement('canvas')
    here.setAttribute('role', 'img')
    here.setAttribute('aria-label', 'The duck from the dashboard in 3D, acting out what the text says')
    here.addEventListener('dblclick', () => view?.reset())
    stage.prepend(here)
    canvas = here
    const made = await createView(here, () => props, {
      model: root.dataset.model,
      wheel: false,
      floor: true,
      ...act.view,
    })
    if (canvas !== here) return made.dispose()
    view = made
    view.look(act.view)
    root.classList.add('is-live')
  }
  function close() {
    view?.dispose()
    canvas?.remove()
    view = canvas = null
    root.classList.remove('is-live')
  }

  function begin(next: Act) {
    const [x = 0, y = 0, heading = 0] = props.pose ?? []
    base = { x, y, heading: Math.atan2(Math.sin(heading), Math.cos(heading)) }
    act = next
    clock = 0
    view?.look(act.view)
  }
  function draw(elapsed: number) {
    const rest = still.matches && !playing
    const now = act.chat.show(rest ? act.chat.length : Math.min(clock, act.chat.length))
    const made = sample(act.scene, rest ? (act.scene.still ?? act.scene.seconds) : Math.max(0, now))
    base.heading *= Math.exp(-elapsed / 0.45)
    const c = Math.cos(base.heading),
      s = Math.sin(base.heading)
    const [x, y, heading] = made.pose
    made.pose = [base.x + c * x - s * y, base.y + s * x + c * y, base.heading + heading]
    props = made
    root.style.setProperty('--act', String(Math.min(1, clock / act.chat.length)))
  }

  // The chapter nearest the middle of the reading area is the one the duck acts out. On a narrow screen the duck
  // stands above the words, so reading starts below it.
  const narrow = matchMedia('(max-width: 52em)')
  function choose() {
    const from = narrow.matches ? stage.getBoundingClientRect().bottom : 0
    const middle = from + (innerHeight - from) * (from ? 0.3 : 0.5)
    let near = 0
    let best = Infinity
    chapters.forEach((chapter, i) => {
      const box = chapter.getBoundingClientRect()
      const away = Math.max(box.top - middle, middle - box.bottom, 0)
      if (away < best) [best, near] = [away, i]
    })
    const next = acts[near]
    if (next === act && root.dataset.at) return
    root.dataset.at = next.name
    chapters.forEach((chapter, i) => chapter.classList.toggle('is-on', i === near))
    for (const tab of tabs) {
      if (tab.hash === '#' + next.name) tab.setAttribute('aria-current', 'true')
      else tab.removeAttribute('aria-current')
    }
    if (next !== act) begin(next)
  }

  let frame = 0
  let last = 0
  function tick(time: number) {
    // The site swaps pages without reloading, so a story on a page left behind lets go of everything.
    if (!root.isConnected) return stop()
    frame = requestAnimationFrame(tick)
    const elapsed = Math.min(0.1, (time - (last || time)) / 1000)
    last = time
    if (!seen) return
    choose()
    if (playing) clock += elapsed
    if (clock > act.chat.length + HOLD) begin(act)
    draw(elapsed)
  }
  const visible = new IntersectionObserver(([entry]) => (seen = entry.isIntersecting))
  const near = new IntersectionObserver(([entry]) => (entry.isIntersecting ? void open() : close()), {
    rootMargin: '600px 0px',
  })
  visible.observe(root)
  near.observe(root)
  function stop() {
    cancelAnimationFrame(frame)
    visible.disconnect()
    near.disconnect()
    close()
  }
  frame = requestAnimationFrame(tick)
}
