import { err, type Duck } from './api'
import { explore, lookAround, stepTo, type Goal } from './map'
import { sure } from './sheet'
import { ready, type Flock } from './useFlock'

/** Asks before real ducks walk by themselves. A simulated one has no floor to clear. */
export async function floorIsClear(ducks: Duck[], does: string) {
  const names = ducks
    .filter(d => d.mode === 'robot')
    .map(d => d.name)
    .join(', ')
  return (
    !names ||
    (await sure(
      `${names} will ${does}. Is the floor clear, with no stairs or edges?`,
      'The floor is clear',
    ))
  )
}

/** “Kitchen”, but “the cat”. */
export const called = ({ kind, name }: Goal) => (kind === 'thing' ? 'the ' + name : name)

/** What a duck can do on its own map. Each start asks first where a real duck would walk. */
export function trips(duck: Duck, robot: Flock, notify: (text: string) => void) {
  const mine = (d: Duck) => d.id === duck.id
  async function walk(step: string, does: string) {
    if (!(await floorIsClear([duck], does))) return
    try {
      await robot.send('combo', { steps: [step] }, d => mine(d) && ready(d))
      robot.aim(null)
    } catch (e) {
      notify(err(e))
    }
  }
  return {
    go: (goal: Goal) =>
      walk(
        stepTo(goal, duck.map?.places ?? [], duck.map?.sightings ?? []),
        'walk without you ' + (goal.kind === 'spot' ? 'to this spot' : 'to ' + called(goal)),
      ),
    lookAround: () => walk(lookAround, 'turn on the spot without you'),
    explore: () => walk(explore, 'walk without you to where its map ends'),
    /** Only Stop ends a trip on the way. This one stops no other duck. */
    end: () => void robot.stop([duck.id], 'bar'),
  }
}
