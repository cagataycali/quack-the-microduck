import type { Panel } from './Controls'
import type { Place } from './Navigation'
import type { Scene } from './Viewer'

/** What somebody was at. */
type Here = { panel: Panel | Place | null; view: Scene | null; draft: string }
const key = 'duck-updated'
let here: Here | null = null

/** An update loads the page again. Everything is where it was then, and a message tells what happened. */
export function renew() {
  try {
    sessionStorage.setItem(key, JSON.stringify(here ?? {}))
  } catch {}
  location.reload()
}
export const remember = (now: Here) => void (here = now)

function read(): Partial<Here> | null {
  try {
    const text = sessionStorage.getItem(key)
    sessionStorage.removeItem(key)
    return text && JSON.parse(text)
  } catch {
    return null
  }
}
/** What was open before the update that has just loaded this page. */
export const before = read()
