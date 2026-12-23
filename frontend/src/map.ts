import type { Duck, Grid, Place, Pose, Sighting } from './api'

/** Something on the map that the duck can be sent to. */
export type Goal = { x: number; y: number; name: string; kind: 'spot' | 'place' | 'thing'; last?: number }
export type Area = { left: number; right: number; low: number; high: number }
/** What the map is looked at from: the spot in the middle, in metres, and how many pixels a metre has. */
export type Look = { x: number; y: number; scale: number }
export type Box = { width: number; height: number }

const reasons: Record<string, string> = {
  boot: 'It has not recognised the room yet.',
  carried: 'Someone carried it.',
  bumped: 'It was bumped.',
  sat: 'It just stood up.',
  fell: 'It fell.',
  contradiction: 'The room looks different.',
}

/** The steps of a combo that make a duck find its own way. The server knows them by these words. */
export const lookAround = 'look all around'
export const explore = 'explore'
/** Looking all around takes four stops. With fewer, the duck has seen only a part of the room. */
const allAround = 4

/** The part of the grid that the duck has seen, in metres. */
export function area({ cells, width, res_m, origin }: Grid): Area | null {
  let [left, right, low, high] = [Infinity, -1, Infinity, -1]
  for (let at = 0; at < cells.length; at++) {
    if (cells[at] === '?') continue
    const x = at % width
    const y = (at - x) / width
    left = Math.min(left, x)
    right = Math.max(right, x)
    low = Math.min(low, y)
    high = Math.max(high, y)
  }
  if (right < 0) return null
  return {
    left: origin[0] + left * res_m,
    right: origin[0] + (right + 1) * res_m,
    low: origin[1] + low * res_m,
    high: origin[1] + (high + 1) * res_m,
  }
}

/** Shows all of an area, clear of what floats on the edges of the picture. */
export function fit(seen: Area, { width, height }: Box, [top, right, bottom, left]: number[]): Look {
  const wide = Math.max(1, seen.right - seen.left)
  const tall = Math.max(1, seen.high - seen.low)
  const scale = Math.max(8, Math.min((width - left - right) / wide, (height - top - bottom) / tall, 170))
  return {
    x: (seen.left + seen.right) / 2 + (right - left) / 2 / scale,
    y: (seen.low + seen.high) / 2 + (top - bottom) / 2 / scale,
    scale,
  }
}

/** Where a spot of the map is on the screen, and the other way round. Up on the screen is +y on the map. */
export const onScreen = (look: Look, box: Box, x: number, y: number): [number, number] => [
  box.width / 2 + (x - look.x) * look.scale,
  box.height / 2 - (y - look.y) * look.scale,
]
export const onMap = (look: Look, box: Box, x: number, y: number): [number, number] => [
  look.x + (x - box.width / 2) / look.scale,
  look.y - (y - box.height / 2) / look.scale,
]

/** Nearer or further, while the spot under the fingers stays there. */
export function zoomed(look: Look, box: Box, by: number, x = box.width / 2, y = box.height / 2): Look {
  const scale = Math.max(8, Math.min(400, look.scale * by))
  const [mx, my] = onMap(look, box, x, y)
  return { x: mx - (x - box.width / 2) / scale, y: my + (y - box.height / 2) / scale, scale }
}

/** Which labels fit beside their marks. The first ones win, and one that is `over` others may cover later marks. */
export function roomy(marks: { at: [number, number]; text: string; over?: boolean }[]) {
  const hit = (a: number[], b: number[]) => a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]
  const dots = marks.map(({ at: [x, y] }) => [x - 11, y - 11, x + 11, y + 11])
  const taken: number[][] = []
  return marks.map(({ at: [x, y], text, over }, i) => {
    const mine = [x + 11, y - 10, x + 16 + text.length * 7.4, y + 10]
    if (taken.some(t => hit(mine, t)) || dots.some((d, j) => j !== i && (j < i || !over) && hit(mine, d)))
      return false
    taken.push(mine)
    return true
  })
}

export const metres = (d: number) => (d < 0.995 ? Math.round(d * 100) + ' cm' : d.toFixed(1) + ' m')
export function ago(seconds: number) {
  if (seconds < 5) return 'just now'
  if (seconds < 90) return Math.round(seconds) + ' s ago'
  if (seconds < 5400) return Math.round(seconds / 60) + ' min ago'
  return Math.round(seconds / 3600) + ' h ago'
}
const far = (a: { x: number; y: number }, b: { x: number; y: number }) => Math.hypot(a.x - b.x, a.y - b.y)

/** Where the duck is, or null while nobody knows. Never the last place of a duck that is lost. */
export function whereabouts(duck: Duck, grid?: Grid): Pose | null {
  const { map } = duck
  if (!duck.online || !map || map.trouble) return null
  return map.seen?.pose ?? (map.seen?.lost ? null : (grid?.pose ?? null))
}

export function away(duck: Duck, grid: Grid | undefined, spot: { x: number; y: number }) {
  const here = whereabouts(duck, grid)
  return here ? metres(far(here, spot)) + ' away' : ''
}

/** What is at a spot, for somebody who is about to send the duck there. */
export function ground({ cells, width, height, res_m, origin }: Grid, x: number, y: number) {
  const [col, row] = [Math.floor((x - origin[0]) / res_m), Math.floor((y - origin[1]) / res_m)]
  const cell = col >= 0 && row >= 0 && col < width && row < height ? cells[row * width + col] : '?'
  return cell === '#'
    ? 'Something stands here, so it stops beside it.'
    : cell === '.'
      ? ''
      : 'It has not seen this part yet and looks for a way.'
}

/** A small camera takes socks for a television for a moment, and then for a cake. Only what it recognised again and again
 *  is somewhere to go. A person passes by quickly. */
export const firm = ({ label, seen = 8 }: Sighting) => seen >= (label === 'person' ? 3 : 8)

/** What the duck saw, the newest of each kind first. What was only in its way has no name to go to. */
export function saw(sightings: Sighting[]) {
  const newest = new Map<string, Sighting>()
  for (const one of [...sightings].sort((a, b) => b.last - a.last))
    if (one.label !== 'obstacle' && !newest.has(one.label)) newest.set(one.label, one)
  return [...newest.values()]
}

/** Words that the server reads as a name, and not as a direction. */
const plain = (name: string) =>
  /^[a-z][a-z0-9_-]*( [a-z0-9_-]+)*$/.test(name) &&
  !/^(the|your|my) |^(forwards?|ahead|back|backwards?|left|right)$/.test(name)

/** The step that sends the duck to a goal. By name where the server finds the same one by it: then it says the name
 *  too, and stops politely short of a person or an animal. */
export function stepTo({ x, y, name, kind, last }: Goal, places: Place[], sightings: Sighting[]) {
  const word = name.toLowerCase()
  const names = places.map(p => p.name.toLowerCase())
  const found =
    kind === 'place'
      ? names.filter(n => n === word).length === 1
      : kind === 'thing' &&
        !names.some(n => n.includes(word) || word.includes(n)) &&
        saw(sightings).some(s => s.label === name && s.last === last)
  return found && plain(word) ? 'go to ' + word : `go to ${x.toFixed(2)} ${y.toFixed(2)}`
}

/** How a trip went, as the activity log has it, without the numbers of a spot that somebody pointed at. */
export const outcome = (text: string) =>
  text
    .replace(/\(-?[\d.]+, -?[\d.]+\)|-?\d+\.\d+ -?\d+\.\d+/g, 'the spot')
    .replace(/(\d+\.\d+) m\b/g, (_, d) => metres(Number(d)))
    .replace(/\. The map has .*/, '')

/** Only agents can name a place, so these are sentences for the agent. The phone apps say the same. */
export const naming = (goal: Goal, name: string, duck: string) =>
  `Name the spot at x ${goal.x.toFixed(2)}, y ${goal.y.toFixed(2)} on ${duck}'s map “${name}”. Do not walk there.`
export const unnaming = (name: string, duck: string) =>
  `Forget the place “${name}” on ${duck}'s map. Do not walk.`

export type Doing = {
  kind: 'waiting' | 'trouble' | 'lost' | 'empty' | 'new' | 'looking' | 'going' | 'playing' | 'here'
  title: string
  detail: string
}

/** What the duck does on its map and what it knows of the room, for somebody who sees both for the first time. */
export function doing(duck: Duck, grid?: Grid): Doing {
  const { name, map, games } = duck
  const { combo } = duck.control
  const say = (kind: Doing['kind'], title: string, detail = ''): Doing => ({ kind, title, detail })
  if (!duck.online) return say('trouble', grid ? 'Its map, as it was last seen' : `${name} is offline`)
  const step = combo?.steps[combo.at] ?? ''
  const left = (map?.route ?? []).reduce(
    (sum, [x, y], i, all) => sum + (i ? Math.hypot(x - all[i - 1][0], y - all[i - 1][1]) : 0),
    0,
  )
  const to = /^go to (?!\()(.+)/.exec(step)
  if (step.startsWith('go to'))
    return say(
      'going',
      to ? 'On its way to ' + to[1] : 'On its way',
      left ? metres(left) + ' to go' : 'Looking for a way',
    )
  if (step === explore)
    return say('going', 'Exploring', 'It walks to the edge of its map and looks around there.')
  if (step === lookAround)
    return say('looking', 'Looking around', 'It turns on the spot and draws what it sees.')
  if (games.includes('solo'))
    return say('playing', 'Wandering', 'It goes where it likes and draws its map on the way.')
  if (map?.trouble) return say('trouble', 'No map right now', map.trouble)
  if (!map?.seen || !grid) return say('waiting', 'Waiting for the map')
  if (map.seen.lost)
    return say(
      'lost',
      'It lost its place',
      [reasons[map.seen.lost], 'Let it look around until it knows the room again.']
        .filter(Boolean)
        .join(' '),
    )
  if (map.seen.collecting) return say('looking', 'Looking around', 'It draws what it sees.')
  if (!map.seen.keyframes)
    return say('empty', 'This room is new', 'It draws a map where it stops and looks.')
  if (map.seen.keyframes < allAround)
    return say('new', 'It knows only a corner of the room', 'There is more to see.')
  const here = whereabouts(duck, grid)
  const near = here && (map.places ?? []).map(p => ({ p, d: far(p, here) })).sort((a, b) => a.d - b.d)[0]
  const where = !near || near.d > 1 ? '' : near.d < 0.25 ? 'It is at ' : 'It is near '
  return say('here', `Where should ${name} go?`, where && where + near!.p.name + '.')
}
