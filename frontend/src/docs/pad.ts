// pad.ts: the keys in the opening of "Drive" work. Hold one, on the keyboard or under a finger, and the duck walks;
// let go, and it stops. It moves as it did in the dashboard's simulator: docs/media/scenes/pad.json holds every key
// pressed once, with the part of each that repeats while the key is held (tools/scenes.mjs).
import { sample, type Scene } from './play'

type Pose = [number, number, number]
type Step = { from: number; to: number; speed: Pose }

export async function buildPad(root: HTMLElement, url: string, ready: () => boolean) {
  const caps = new Map(
    [...root.querySelectorAll<HTMLElement>('.scene__keys kbd')].map(kbd => [kbd.textContent!, kbd]),
  )
  const scene: Scene = { ...(await fetch(url).then(r => r.json())), shell: 'cream' }
  const steps = new Map<string, Step>()
  for (const { key, loop } of scene.keys ?? []) {
    if (!loop) continue
    const [a, b] = loop.map(i => scene.frames[i][1])
    const long = (loop[1] - loop[0]) / scene.fps
    // How fast it goes, seen from the duck itself.
    const c = Math.cos(a[2]),
      s = Math.sin(a[2])
    const [x, y] = [(b[0] - a[0]) / long, (b[1] - a[1]) / long]
    steps.set(key, {
      from: loop[0] / scene.fps,
      to: loop[1] / scene.fps,
      speed: [c * x + s * y, c * y - s * x, (b[2] - a[2]) / long],
    })
  }
  const held: string[] = []
  let clock = 0
  let quiet = Infinity // seconds since the last key was let go

  function press(key: string) {
    if (!steps.has(key) || held.includes(key)) return
    if (!held.length) clock = 0
    held.push(key)
    quiet = 0
    caps.get(key)?.classList.add('is-down')
    root.classList.add('is-driven')
  }
  function release(key?: string) {
    for (const one of key ? [key] : [...held]) {
      const i = held.indexOf(one)
      if (i >= 0) held.splice(i, 1)
      caps.get(one)?.classList.remove('is-down')
    }
  }
  const letter = (event: KeyboardEvent) => event.code.replace(/^Key/, '')
  function down(event: KeyboardEvent) {
    const typing = (event.target as HTMLElement).closest?.('input, textarea, select, [contenteditable]')
    if (typing || event.metaKey || event.ctrlKey || event.altKey || !ready() || !steps.has(letter(event)))
      return
    // S would open the site's search.
    event.stopPropagation()
    press(letter(event))
  }
  const up = (event: KeyboardEvent) => release(letter(event))
  const all = () => release()
  addEventListener('keydown', down, true)
  addEventListener('keyup', up, true)
  addEventListener('blur', all)
  for (const [key, cap] of caps) {
    cap.addEventListener('pointerdown', event => {
      event.preventDefault()
      cap.setPointerCapture(event.pointerId)
      press(key)
    })
    for (const end of ['pointerup', 'pointercancel', 'lostpointercapture'] as const)
      cap.addEventListener(end, () => release(key))
    cap.addEventListener('contextmenu', event => event.preventDefault())
  }
  return {
    get quiet() {
      return quiet
    },
    // The duck a moment later. `pose` is where it stands and moves along.
    step(elapsed: number, pose: Pose) {
      if (!held.length) {
        quiet += elapsed
        return { ...sample(scene, 0), pose }
      }
      clock += elapsed
      // The feet follow the last key; the others add their way to it, so W and E together walk a curve.
      const { from, to } = steps.get(held.at(-1)!)!
      const made = sample(scene, from + (clock % (to - from)))
      let [x, y, heading] = pose
      const way = [0, 0, 0]
      for (const key of held) steps.get(key)!.speed.forEach((v, i) => (way[i] += v * elapsed))
      const c = Math.cos(heading),
        s = Math.sin(heading)
      x += c * way[0] - s * way[1]
      y += s * way[0] + c * way[1]
      heading += way[2]
      return { ...made, pose: [x, y, heading] as Pose }
    },
    stop() {
      release()
      removeEventListener('keydown', down, true)
      removeEventListener('keyup', up, true)
      removeEventListener('blur', all)
    },
  }
}
