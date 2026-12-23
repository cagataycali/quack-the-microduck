// ask.ts: "Your AI app" on the landing page. The scrolling types a request into the app and sends it, and the duck
// beside it carries it out, from a recording of the same request in the simulator. page.ts writes how far the reader
// is into --p. Under reduced motion the exchange simply stands there, finished, with a picture of the duck.
import { createView, DUCK, type Shot, type ViewProps } from '../scene'
import { sample, still, type Scene } from './play'

// Where in the scrolling the request has been typed, is sent, and has reached the duck.
const TYPED = 0.3
const SENT = 0.36
const THERE = 0.5

const clamp = (v: number) => Math.min(1, Math.max(0, v))
const smooth = (v: number) => clamp(v) ** 2 * (3 - 2 * clamp(v))
const lerp = (a: number, b: number, k: number) => a + (b - a) * k

export async function ask(root: HTMLElement) {
  if (root.dataset.mounted || still.matches) return
  root.dataset.mounted = 'yes'
  const find = (name: string) => root.querySelector<HTMLElement>(name)!
  const stage = find('.ask__stage')
  const place = find('.ask__duck')
  const typed = find('.ask__typed')
  const words = find('.ask__you').textContent!.trim()
  // The part of the recording that belongs to the request, in seconds.
  const [from, to] = root.dataset.part!.split(' ').map(Number)
  const scene: Scene = { ...(await fetch(root.dataset.scene!).then(r => r.json())), shell: 'cream' }
  const end = scene.chat.find(line => line.who === 'tool' && line.t >= from)?.end ?? to
  if (!root.isConnected) return

  let clock = from
  let props: ViewProps = sample(scene, clock)
  let view: Awaited<ReturnType<typeof createView>> | null = null
  let canvas: HTMLCanvasElement | null = null

  // The duck stands where its picture does.
  let at = { x: 0, y: 0, room: 0.5 }
  // On a screen too low to hold the exchange still, it stands there finished.
  let quick = false
  function measure() {
    const [a, b] = [stage.getBoundingClientRect(), place.getBoundingClientRect()]
    if (!a.height) return
    quick = root.offsetHeight - a.height < 40
    at = {
      x: (2 * (b.left + b.width / 2 - a.left)) / a.width - 1,
      y: 1 - (2 * (b.top + b.height / 2 - a.top)) / a.height,
      room: Math.min(b.height, b.width * 1.25) / a.height,
    }
  }
  const sizes = new ResizeObserver(measure)
  sizes.observe(stage)
  sizes.observe(place)

  async function open() {
    if (canvas) return
    const here = document.createElement('canvas')
    canvas = here
    stage.append(here)
    try {
      const made = await createView(here, () => props, {
        model: root.dataset.model,
        wheel: false,
        floor: true,
        azimuth: 0,
        tilt: 0,
      })
      // Scrolled far away, or the page changed, while the model was loading.
      if (canvas !== here) return made.dispose()
      view = made
      root.classList.add('is-live')
    } catch {
      // Without WebGL the picture of the duck stays.
      here.remove()
    }
  }
  function close() {
    view?.dispose()
    canvas?.remove()
    view = canvas = null
    root.classList.remove('is-live')
  }

  function show(elapsed: number) {
    const p = quick ? 1 : parseFloat(root.style.getPropertyValue('--p')) || 0
    const sent = p >= SENT
    const text = sent ? '' : words.slice(0, Math.round(clamp((p - 0.03) / (TYPED - 0.03)) * words.length))
    if (typed.textContent !== text) typed.textContent = text
    if (p < THERE) clock = from
    else clock = Math.min(to, clock + elapsed)
    root.classList.toggle('is-ready', text === words)
    root.classList.toggle('is-sent', sent)
    root.classList.toggle('is-running', sent && p > SENT + 0.03)
    root.classList.toggle('is-done', clock >= end)
    props = sample(scene, clock)
    // It listens to the app, then turns to the reader.
    const turn = smooth((p - 0.3) / 0.6)
    const shot: Shot = {
      azimuth: lerp(0.95, 0.25, turn),
      tilt: lerp(0.1, 0.24, turn),
      size: at.room * lerp(0.78, 0.84, turn),
      ahead: 0.009,
      aside: 0,
      height: DUCK * 0.53,
      x: at.x,
      y: at.y,
      grid: 1,
    }
    view?.aim(shot)
  }

  let frame = 0
  let last = 0
  let seen = false
  function tick(time: number) {
    // The site swaps pages without reloading, so a section on a page left behind lets go of everything.
    if (!root.isConnected) return stop()
    frame = requestAnimationFrame(tick)
    const elapsed = Math.min(0.1, (time - (last || time)) / 1000)
    last = time
    if (seen) show(elapsed)
  }
  const visible = new IntersectionObserver(([entry]) => (seen = entry.isIntersecting))
  const near = new IntersectionObserver(([entry]) => (entry.isIntersecting ? void open() : close()), {
    rootMargin: '600px 0px',
  })
  visible.observe(root)
  near.observe(root)
  function stop() {
    cancelAnimationFrame(frame)
    for (const watcher of [visible, near, sizes]) watcher.disconnect()
    close()
  }
  root.classList.add('is-told')
  measure()
  frame = requestAnimationFrame(tick)
}
