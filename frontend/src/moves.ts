import type { Move } from './api'
import type { Frame, Replay } from './Replay'

/** A move as a simulated duck did it, 50 pictures a second. */
export type Practice = {
  hz: number
  frames: number[][]
  text: string
  ok: boolean
  tipped: boolean
  name: string
  seconds: number
}

/** What a simulated duck did in the rehearsal that can break a real one, or nothing. */
export const mishap = (stood: boolean, tipped: boolean) =>
  !stood ? 'fell over' : tipped ? 'tipped over' : ''

/** Where a move was published. A move that the robot came with has no source, and nothing to rehearse from. */
export function origin({ source }: Pick<Move, 'source'>) {
  const at = source.lastIndexOf('@')
  if (at < 1) return null
  const id = source.slice(0, at)
  return { id, sha: source.slice(at + 1), repo: id.split('#')[0] }
}

/** “2 s”, “0.5 s”. */
export const lasts = (seconds: number) => Number(seconds.toFixed(1)) + ' s'

/** How far it gets and how high, for somebody who clears the floor for it. */
export const reach = ({ travel, height }: Pick<Move, 'travel' | 'height'>) =>
  [
    travel >= 0.05 && `moves ${Math.round(travel * 100)} cm`,
    height >= 0.01 && `${Math.round(height * 100)} cm off the floor`,
  ]
    .filter(Boolean)
    .join(', ')

/** Plays a rehearsal like a recording. It goes on until somebody has seen enough: many moves last only a second. */
export function rehearsal(run: Practice): Replay {
  const frames: Frame[] = run.frames.map((values, i) => ({
    t: i / run.hz,
    body: [values[2], values[3], values[4], values[5], values[6]],
    pose: [values[0], values[1], 0],
    joints: values.slice(7),
    policy: run.name,
    effect: null,
  }))
  return { take: { id: run.name, ts: 0, seconds: run.seconds }, frames, title: 'Rehearsal' }
}

/** The words of a step as people read them: “walk forward 1” is a second of walking. */
export function stepName(step: string, moves: Pick<Move, 'name' | 'label'>[]) {
  const move = moves.find(m => m.name === step)
  if (move) return move.label
  const words = step
    .replaceAll('_', ' ')
    .replace(/ (\d+(\.\d+)?)( s)?$/, ', $1 s')
    .replace(/\(-?[\d.]+, -?[\d.]+\)/, 'a spot')
  return words.charAt(0).toUpperCase() + words.slice(1)
}
