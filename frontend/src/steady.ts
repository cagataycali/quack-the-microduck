/* What a detector finds comes and goes from one picture to the next, also when nothing moves. These two keep
   the marks over the live camera still. Runs show every reading as it was measured. */
import type { Duck } from './api'
import type { Point, Reading } from './AprilTags'

/** How long a tag stays, fading out, after the last picture that showed it. */
const HOLD = 400
export const apart = (a: Point, b: Point) => Math.hypot(a[0] - b[0], a[1] - b[1])

/** One picture that misses a tag must not make it blink, and the arrows follow without trembling. */
export function steady(last: Reading | null, next: Reading | null, now: number): Reading | null {
  if (last && next && String(last.size) !== String(next.size)) last = null
  const before = (last?.tags ?? []).filter(tag => now - tag.at! < HOLD)
  const tags = (next?.tags ?? []).map(tag => {
    const same = before
      .filter(old => old.id === tag.id)
      .sort((a, b) => apart(a.center_px, tag.center_px) - apart(b.center_px, tag.center_px))[0]
    if (same) before.splice(before.indexOf(same), 1)
    const axes_px = tag.axes_px?.map((tip, i) => {
      const old = same?.axes_px?.[i]
      return tip.map((v, k) =>
        old ? tag.center_px[k] + (v - tag.center_px[k] + old[k] - same.center_px[k]) / 2 : v,
      ) as Point
    })
    return { ...tag, axes_px, at: now, late: false }
  })
  const late = before.map(tag => ({ ...tag, late: true }))
  if (!next) return late.length ? { ...last!, tags: late } : null
  const held = !next.lane && next.issue === 'incomplete' && late.length ? last?.lane : null
  return {
    ...next,
    tags: [...tags, ...late].sort((a, b) => a.id - b.id),
    ...(held && { lane: held, issue: null }),
  }
}

type Box = Omit<Duck['sees'][number], 'score'>
export type Kept = Box & { key: number; at: number; late: boolean }
/** Something the camera watch misses once stays this long, fading out. */
const KEEP = 1200
let keys = 0

function shared([ax, ay, bx, by]: Box['box'], [cx, cy, dx, dy]: Box['box']) {
  const both =
    Math.max(0, Math.min(bx, dx) - Math.max(ax, cx)) * Math.max(0, Math.min(by, dy) - Math.max(ay, cy))
  return both / ((bx - ax) * (by - ay) + (dx - cx) * (dy - cy) - both || 1)
}

/** Follow each box from one look to the next, so it glides to its new place instead of jumping or blinking. */
export function follow(last: Kept[], sees: Box[], now: number): Kept[] {
  const before = last.filter(old => now - old.at < KEEP)
  const here = sees.map(box => {
    const [same] = before
      .filter(old => old.label === box.label && shared(old.box, box.box) > 0.1)
      .sort((a, b) => shared(b.box, box.box) - shared(a.box, box.box))
    if (same) before.splice(before.indexOf(same), 1)
    return { ...box, key: same?.key ?? ++keys, at: now, late: false }
  })
  const gone = before.filter(old => !here.some(box => shared(old.box, box.box) > 0.3))
  return [...here, ...gone.map(old => ({ ...old, late: true }))]
}
