import { err, type Duck } from './api'
import { list } from './agents/states'
import { Icon } from './icons'
import { Switch } from './parts'
import { still, type Flock } from './useFlock'

type Props = { robot: Flock; notify: (text: string) => void }

/** Why these ducks stay still although nothing is wrong with them, for whoever reads it. */
export const whyStill = (ducks: Duck[], guest: boolean) =>
  guest
    ? 'Only the owner can switch it on.'
    : ducks.some(d => d.mode === 'robot')
      ? 'Before you switch it on, look that the floor is clear and level.'
      : 'Nothing moves until you switch it on.'

/** The way to let them move again. A friend cannot do that, so for them there is none. */
export function SwitchOn({ robot, ducks, notify, large }: Props & { ducks: Duck[]; large?: boolean }) {
  if (robot.guest) return null
  return (
    <button
      type="button"
      class={'primary' + (large ? '' : ' small')}
      onClick={() => void robot.motion(true, ducks).then(notify, e => notify(err(e)))}
    >
      Switch motion on
    </button>
  )
}

/** The owner's one switch for everybody. Without it anyone who can open the dashboard can move the duck. */
export function MotionSwitch({ robot, notify }: Props) {
  const ducks = robot.targets.filter(d => d.online && (d.mode === 'robot' ? d.allow_motion : still(d)))
  if (robot.guest || !ducks.length) return null
  const on = ducks.filter(d => !still(d))
  return (
    <Switch
      label="Motion"
      on={on.length > 0}
      change={next =>
        void robot.motion(next, next ? ducks : on).then(
          said => said && notify(said),
          e => notify(err(e)),
        )
      }
    />
  )
}

/** The same where people are without a panel. */
export function StillBar({ robot, notify }: Props) {
  const ducks = robot.targets.filter(d => d.online && still(d) && !d.control.blocked)
  if (!ducks.length) return null
  return (
    <section class="game-bar" aria-label="Motion is off">
      <Icon name="pause" size={20} />
      <div>
        <b>{robot.targets.length > 1 && list(ducks.map(d => d.name)) + ' · '}Motion is off</b>
        {whyStill(ducks, robot.guest)}
      </div>
      <SwitchOn robot={robot} ducks={ducks} notify={notify} />
    </section>
  )
}
