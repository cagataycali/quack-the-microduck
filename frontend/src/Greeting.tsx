import { clever, err, type Access, type Duck } from './api'
import { list } from './agents/states'
import type { Show } from './Controls'
import { canEnable, type Flock } from './useFlock'

/** Opens a page of settings from the conversation. */
export function Fix({ label, press }: { label: string; press: () => void }) {
  return (
    <button type="button" class="primary small" onClick={press}>
      {label}
    </button>
  )
}

/** Why ducks that answer do not move, and the way to change that. */
export function Waiting({
  robot,
  ducks = robot.targets,
  show,
  notify,
}: {
  robot: Flock
  /** Which ones it is about. Without them, all that somebody talks to. */
  ducks?: Duck[]
  show: Show
  notify: (text: string) => void
}) {
  const { guest } = robot
  const asks = ducks.filter(canEnable(guest))
  if (!asks.length) return null
  const real = asks.some(d => d.mode === 'robot')
  const elsewhere = asks.some(d => d.control.busy)
  const who = list(asks.map(d => d.name))
  return (
    <div class="notice">
      <span>
        {elsewhere
          ? `${guest ? 'The owner has' : 'A friend has'} the controls of ${who}, so nothing moves from here.`
          : asks.every(d => d.control.paused)
            ? `${who} ${asks.length > 1 ? 'are' : 'is'} paused, and will not move until you go on.`
            : `${who} will not move until you enable the controls.`}
      </span>
      <Fix
        label={elsewhere ? (guest ? 'Take over' : 'Take back') : real ? 'Enable controls' : 'Resume'}
        press={() =>
          real
            ? show('arm')
            : void robot
                .send('arm', {}, d => canEnable(guest)(d) && ducks.some(x => x.id === d.id))
                .then(notify, e => notify(err(e)))
        }
      />
    </div>
  )
}

/** The first words in an empty conversation. What to say stands right below. */
export function Greeting({
  robot,
  cfg,
  show,
  calling,
}: {
  robot: Flock
  cfg: Access
  show: Show
  calling: boolean
}) {
  const { targets, ducks } = robot
  if (robot.connection === 'lost')
    return (
      <div class="greeting">
        <h3>One moment.</h3>
        <p>Your dashboard does not answer. Trying again…</p>
      </div>
    )
  if (!ducks.length || robot.connection !== 'open') return null
  const names = targets.map(d => d.name)
  const one = targets.length === 1
  const model = clever(cfg)
  const away = targets.length > 0 && targets.every(d => !d.online)
  return (
    <div class="greeting">
      <h3>
        {!targets.length
          ? 'Who should listen?'
          : away
            ? `${list(names)} ${one ? 'is' : 'are'} offline.`
            : one
              ? `Hi, I’m ${names[0]}.`
              : targets.length < 4
                ? `Hi, we’re ${list(names)}.`
                : `Hi, there are ${targets.length} of us.`}
      </h3>
      <p>
        {!targets.length ? (
          'Tick a duck, or say its name.'
        ) : away ? (
          cfg.guest ? (
            'You can look around until it is back.'
          ) : (
            `You can still ask what ${one ? 'it remembers' : 'they remember'}.`
          )
        ) : calling ? (
          'Just talk. Say what to do, or ask anything.'
        ) : model ? (
          one ? (
            'Tell me what to do, in your own words.'
          ) : (
            'Tell us what to do. Say a name, or “everyone”.'
          )
        ) : cfg.guest ? (
          `${one ? 'I' : 'We'} know short commands, like these.`
        ) : cfg.agent?.locked ? (
          `This is the demo. ${one ? 'I' : 'We'} know short commands, like these.`
        ) : (
          <>
            {one ? 'I' : 'We'} know short commands, like these.{' '}
            <button type="button" class="text-btn" onClick={() => show('settings', 'agent')}>
              Connect a model
            </button>{' '}
            to talk freely.
          </>
        )}
      </p>
    </div>
  )
}
