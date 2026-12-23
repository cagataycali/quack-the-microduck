// motion.ts: the docs site's 3D scenes. A scene is a recording made in the dashboard's simulator by
// tools/scenes.mjs: the duck's joints, body and travel at 30 frames a second, and the chat that moved it. It plays
// in the dashboard's own twin view (scene.ts), with the chat beside it, so the docs show what the dashboard does
// rather than describe it. docs/hooks/motion.py writes the figure and its transcript; docs/js/docs.js imports this
// module when the figure comes near the screen.
import { createView, type ViewProps } from '../scene'
import { HOLD, playButton, prompter, sample, still, type Scene } from './play'

export { stand } from './stand'
export { tell } from './story'

export async function mount(figure: HTMLElement) {
  if (figure.dataset.mounted) return
  figure.dataset.mounted = 'yes'
  const scene: Scene = await fetch(figure.dataset.scene!).then(r => r.json())
  const chat = prompter(figure, scene)
  const { length } = chat
  const stage = figure.querySelector<HTMLElement>('.scene__stage')!

  const controls = document.createElement('div')
  controls.className = 'scene__controls'
  const toggle = playButton(() => set(!chosen))
  const bar = document.createElement('span')
  bar.className = 'scene__progress'
  bar.innerHTML = '<i></i>'
  controls.append(bar, toggle.button)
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

  function show(at: number) {
    const now = chat.show(at)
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
    toggle.set(play)
    figure.classList.toggle('is-paused', !play)
  }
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
