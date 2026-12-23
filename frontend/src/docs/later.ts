// later.ts: the 3D comes after the page. Words, pictures and scrolling work from the first moment; three.js, the model
// and their shaders follow once the page has loaded, in steps short enough that a tap is answered between them.
// Until then, and without WebGL, a picture of the duck stands in its place.
const idle = (limit: number) =>
  new Promise<void>(done => {
    if ('requestIdleCallback' in window) requestIdleCallback(() => done(), { timeout: limit })
    else setTimeout(done, 24)
  })

// Lets the browser do whatever is waiting, then goes on.
export const breath = () => idle(120)

const LONGEST = 2500 // milliseconds the 3D waits for pictures that are slow to load
let settled: Promise<void> | null = null
const page = () =>
  (settled ??= new Promise<void>(done => {
    if (document.readyState === 'complete') return done()
    addEventListener('load', () => done(), { once: true })
    setTimeout(done, LONGEST)
  }))

// Everything that draws: world.ts, a file of its own. The model is fetched beside it.
export async function draws(model: string) {
  await page()
  await breath()
  fetch(model).catch(() => {})
  const world = await import('./world')
  await breath()
  return world
}
