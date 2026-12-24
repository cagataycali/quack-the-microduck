import type { Duck } from './api'
import { metres } from './map'

/** What the distance sensor in the head says about the camera picture. It has 8 by 8 zones, and tells for each how far
 *  away the nearest thing in it is and where in the picture that is. */
export type Seen = NonNullable<NonNullable<Duck['depth']>['seen']>
type Hit = { i: number; mm: number; x: number; y: number }

/** The zones that hit something in the picture, and how far apart they are. Places count in heights of the picture,
 *  so that a step to the side is as long as one down. */
export type Field = { hits: Hit[]; gap: number; aspect: number }

/** From 1 for right in front of the beak to 0 for 2.5 m and more. */
export const nearness = (mm: number) => 1 - Math.min(1, Math.max(0, (mm - 80) / 2400)) ** 0.6

export const away = (mm: number) => metres(mm / 1000)

const share = (values: number[], part: number) =>
  values.sort((a, b) => a - b)[Math.floor((values.length - 1) * part)]

/** A sensor trembles by a centimetre or two. Small changes come in slowly, large ones at once. */
export function settle(old: Seen | null, seen: Seen): Seen {
  if (!old || old.mm.length !== seen.mm.length) return seen
  const mm = seen.mm.map((now, i) => {
    const before = old.mm[i]
    return now == null || before == null || Math.abs(now - before) > before * 0.12
      ? now
      : before + (now - before) * 0.2
  })
  return { ...seen, mm }
}

export function field({ mm, at, cols }: Seen, aspect: number): Field | null {
  const spots = mm.map((far, i) => {
    const spot = at?.[i]
    return far == null || !spot ? null : { i, mm: far, x: spot[0] * aspect, y: spot[1] }
  })
  const gaps: number[] = []
  spots.forEach((spot, i) => {
    const next = i % cols < cols - 1 && spots[i + 1]
    if (spot && next) gaps.push(Math.hypot(next.x - spot.x, next.y - spot.y))
  })
  return gaps.length ? { hits: spots.filter(spot => spot != null), gap: share(gaps, 0.5), aspect } : null
}

/** How far away things are at a place, from the zones around it. `sure` goes from 1 to 0 where the sensor's view ends. */
export function measure({ hits, gap }: Field, x: number, y: number) {
  let [sum, all] = [0, 0]
  for (const hit of hits) {
    const apart = ((hit.x - x) ** 2 + (hit.y - y) ** 2) / (gap * gap)
    if (apart > 7) continue
    const weight = Math.exp(-apart)
    // Between a near and a far thing there is nothing halfway, so the near one counts more.
    sum += weight / hit.mm
    all += weight
  }
  return all ? { mm: all / sum, sure: Math.min(1, Math.max(0, (all - 0.8) / 1.4)) } : null
}

/** How far away a thing in a box is, or null where the sensor does not look. Around a thing the box also has some of
 *  what is behind it, so the nearer zones in it count. */
export function inBox(depth: Field, [x0, y0, x1, y1]: number[]) {
  const [left, right] = [x0 * depth.aspect, x1 * depth.aspect]
  const inside = depth.hits.filter(({ x, y }) => x >= left && x <= right && y >= y0 && y <= y1)
  if (inside.length)
    return share(
      inside.map(hit => hit.mm),
      0.25,
    )
  const at = measure(depth, (left + right) / 2, (y0 + y1) / 2)
  return at && at.sure > 0.5 ? at.mm : null
}

/** The nearest distance in each ninth of what the sensor sees, at the middle of that ninth. */
export function ninths({ rows, cols }: Seen, { hits }: Field) {
  const parts = new Map<number, Hit[]>()
  for (const hit of hits) {
    const row = Math.floor((Math.floor(hit.i / cols) * 3) / rows)
    const key = row * 3 + Math.floor(((hit.i % cols) * 3) / cols)
    parts.set(key, [...(parts.get(key) ?? []), hit])
  }
  const mean = (all: Hit[], of: 'x' | 'y') => all.reduce((sum, hit) => sum + hit[of], 0) / all.length
  return [...parts]
    .sort(([a], [b]) => a - b)
    .map(([key, all]) => ({
      key,
      mm: Math.min(...all.map(hit => hit.mm)),
      x: mean(all, 'x'),
      y: mean(all, 'y'),
    }))
}
