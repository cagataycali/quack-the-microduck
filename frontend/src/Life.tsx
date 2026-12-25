import type { RefObject } from 'preact'
import { can, type Access } from './api'
import { list, thinkerState } from './agents/states'
import type { Hearing } from './CallBar'
import type { Show } from './Controls'
import { Icon, type IconName } from './icons'
import type { Card } from './useAgents'
import { still, type Flock } from './useFlock'
import './life.css'

/** Who sees the switches: the owner and friends who have the agents, on a dashboard that has any. */
export const lively = (cfg: Access) => can(cfg, 'agents') && !cfg.preview

function Pill({
  icon,
  label,
  about,
  on,
  warn,
  hot,
  disabled,
  press,
}: {
  icon: IconName
  label: string
  about: string
  on: boolean
  warn?: boolean
  /** A microphone is open. */
  hot?: boolean
  disabled: boolean
  press: () => void
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={on}
      aria-label={label}
      title={about}
      class={'life-switch' + (warn ? ' warn' : '') + (hot ? ' hot' : '')}
      disabled={disabled}
      onClick={press}
    >
      <Icon name={warn ? 'alert' : icon} size={19} />
      <span>{label}</span>
      <i aria-hidden="true" />
    </button>
  )
}

/** What people switch most: whether a duck lives on its own, and whether it hears and talks. In sight in every place. */
export function Life({
  robot,
  cfg,
  info,
  act,
  busy,
  call,
  speak,
  show,
  notify,
}: Omit<Card, 'info'> & {
  info: Card['info'] | null
  robot: Flock
  cfg: Access
  /** The call of this browser, while there is one. */
  call: Hearing | null
  /** Begins such a call. */
  speak: RefObject<() => void>
  show: Show
  notify: (text: string) => void
}) {
  if (info?.locked) return null
  const ducks = robot.targets
  const names = list(ducks.map(d => d.name)) || cfg.name
  const lost = !info || robot.connection !== 'open' || !ducks.length
  const minds = ducks.flatMap(duck => {
    const thinker = info?.thinkers[duck.id]
    return thinker ? [{ duck, thinker }] : []
  })
  const awake = minds.filter(m => m.thinker.on)
  const trouble = awake.find(m => m.thinker.error)?.thinker.error
  const send = (path: string, body: unknown, method?: string) => act(path, body, method, notify)

  async function think() {
    const change = (id: string, on: boolean) => send('agents/thinker/' + id + '/on', { on }, 'PUT')
    if (awake.length) return void (await Promise.all(awake.map(m => change(m.duck.id, false))))
    const known = minds.filter(m => m.thinker.set_up)
    // The page says what it does and what that costs.
    if (!info?.model || !known.length) return show('agents', 'thinker')
    const done = await Promise.all(known.map(m => change(m.duck.id, true)))
    if (!done.every(Boolean)) return
    const frozen = known.find(m => still(m.duck))
    notify(
      frozen
        ? `${frozen.duck.name} thinks, but its motion is off. Switch it on in Drive.`
        : `${names} ${known.length === 1 ? 'acts by itself' : 'act by themselves'} now. Talk shows what goes on in there.`,
    )
  }

  const devices = info?.voice.devices.filter(d => ducks.some(duck => duck.id === d.slug)) ?? []
  const calling = devices.filter(d => d.active)
  const own = devices.find(d => d.connected)
  const hears = !!call || !!calling.length
  function talk() {
    if (hears) {
      call?.end()
      for (const d of calling) void send('agents/device/' + d.slug + '/stop', {})
    } else if (!info?.voice.ready) show('agents', 'voice')
    else if (own) void send('agents/device/' + own.slug + '/start', { peer: robot.peer.current })
    else speak.current()
  }

  return (
    <div class="life" role="group" aria-label={'What ' + names + ' does on its own'}>
      <Pill
        icon="bulb"
        label="Thinker"
        about={
          trouble
            ? trouble
            : awake.length
              ? `${names}: ${thinkerState(awake[0].thinker)}. Press to end it`
              : `Let ${names} look around, think, talk and do things alone`
        }
        on={!!awake.length}
        warn={!!trouble}
        disabled={lost || busy}
        press={() => void think()}
      />
      {can(cfg, 'voice') && (hears || own || can(cfg, 'talk')) && (
        <Pill
          icon="mic"
          label="Voice"
          about={
            call
              ? 'This microphone is on. Press to end the call'
              : hears
                ? `The microphone of ${list(calling.map(d => d.name))} is on. Press to end the call`
                : own
                  ? `Talk with ${own.name} through its own microphone and speaker`
                  : `Talk with ${names} out loud, through this device`
          }
          on={hears}
          hot={hears}
          disabled={lost || busy}
          press={talk}
        />
      )}
    </div>
  )
}
