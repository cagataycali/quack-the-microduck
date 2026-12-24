import type { ComponentChildren } from 'preact'
import { useState } from 'preact/hooks'
import { can, nowLabel, type Access, type Duck } from './api'
import type { Panel, Show } from './Controls'
import { Battery, Icon } from './icons'
import { FlockTelemetry, kind, Telemetry, type Pinned } from './Monitor'
import { low, mood } from './mood'
import { Recordings, type Replay } from './Replay'
import { SidePanel } from './SidePanel'
import { still, type Flock } from './useFlock'

const until = (ts: number) =>
  new Date(ts * 1000).toLocaleDateString([], { weekday: 'short' }) + ' ' + nowLabel(ts)

type State = { text: string; warn: boolean; pretend?: boolean }

function doing({ ducks, focus, connection }: Flock): State {
  if (connection === 'lost') return { text: 'Reconnecting…', warn: true }
  if (!ducks.length) return { text: 'Connecting…', warn: false }
  const pretend = (focus ? [focus] : ducks).every(d => d.mode === 'sim')
  if (focus) return { ...mood(focus), pretend }
  const online = ducks.filter(d => d.online)
  const poorly = online.find(d => mood(d).warn && !still(d))
  if (poorly) return { text: poorly.name + ': ' + mood(poorly).text, warn: true }
  return {
    text: `${online.length} of ${ducks.length} online`,
    warn: online.length < ducks.length,
    pretend,
  }
}

function Doing({ text, warn, pretend }: State) {
  return (
    <span class={'doing' + (warn ? ' warn' : '')}>
      {warn ? <Icon name="alert" size={14} /> : <i class="dot" />}
      <span>
        {text}
        {pretend && (
          <span class="pretend">
            , sim<span>ulated</span>
          </span>
        )}
      </span>
    </span>
  )
}

/** Which duck this is and how it is doing. It opens everything about it. */
export function DuckButton({
  robot,
  name,
  on,
  press,
}: {
  robot: Flock
  name: string
  on: boolean
  press: () => void
}) {
  const { ducks, focus } = robot
  return (
    <button
      id="to-Duck"
      class="duck-button"
      aria-expanded={on}
      title="Battery, care, details and your other ducks"
      onClick={press}
    >
      <b>
        <span>{focus?.name ?? (ducks.length > 1 ? 'All ducks' : name)}</span>
        <Icon name="chevron" size={15} rotate={on ? 180 : 0} />
      </b>
      {focus?.online && focus.health.battery && <Battery value={focus.health.battery.percent} />}
      <Doing {...doing(robot)} />
    </button>
  )
}

function Row({
  icon,
  name,
  note,
  warn,
  chosen,
  press,
}: {
  icon: ComponentChildren
  name: string
  note?: string
  warn?: boolean
  chosen?: boolean
  press: () => void
}) {
  return (
    <button class="row" aria-pressed={chosen} onClick={press}>
      <span class={'row-icon' + (warn ? ' warn' : '')}>{icon}</span>
      <span class="row-text">
        <b>{name}</b>
        {note && <small>{note}</small>}
      </span>
      {chosen ? <Icon name="check" size={18} /> : <Icon name="chevron" size={16} rotate={-90} />}
    </button>
  )
}

/** What is wrong and what helps, in one sentence. */
function trouble(duck: Duck) {
  if (!duck.online)
    return duck.error || 'It does not answer. Check that it is switched on and on your network.'
  if (still(duck)) return 'Its motion is off. Open Drive to switch it on.'
  if (duck.mode === 'robot' && duck.control.blocked)
    return duck.control.blocked + '. Open Drive to help it.'
  if (low(duck)) return 'Bring it to its charger soon.'
  return ''
}

export function DuckPanel({
  robot,
  cfg,
  close,
  go,
  show,
  pinned,
  replay,
  setReplay,
}: {
  robot: Flock
  cfg: Access
  close: () => void
  go: (panel: Panel) => void
  show: Show
  pinned: Pinned
  replay: Replay | null
  setReplay: (replay: Replay | null) => void
}) {
  const { ducks, focus } = robot
  const [details, setDetails] = useState(false)
  const name = focus?.name ?? 'All ducks'
  const problem = focus && trouble(focus)
  const pick = (id: string) => {
    robot.show(id)
    close()
  }
  return (
    <SidePanel
      label={'About ' + (focus ? focus.name : 'all ducks')}
      title={name}
      note={focus ? kind(focus) : undefined}
      close={close}
    >
      {focus && (
        <>
          <div class="wellbeing">
            <Doing {...mood(focus)} />
            {focus.online && <Battery value={focus.health.battery?.percent} />}
          </div>
          {focus.away && (
            <p class="flock-note">
              On another Wi-Fi. You reach it over the internet, so it answers a little later.
            </p>
          )}
          {problem && (
            <div class="notice">
              <span>{problem}</span>
              {focus.online && !low(focus) && (
                <button class="primary small" onClick={() => go('Drive')}>
                  Open Drive
                </button>
              )}
            </div>
          )}
        </>
      )}
      {cfg.guest && (
        <p class="flock-note">
          You are here as {cfg.guest.name}, until {until(cfg.guest.expires)}.
        </p>
      )}
      {ducks.length > 1 && (
        <div class="rows">
          {ducks.map(duck => {
            const now = mood(duck)
            return (
              <Row
                key={duck.id}
                icon={now.warn ? <Icon name="alert" size={20} /> : <i class="dot" />}
                name={duck.name}
                note={now.text}
                warn={now.warn}
                chosen={focus?.id === duck.id}
                press={() => pick(duck.id)}
              />
            )
          })}
          <Row
            icon={<Icon name="grid" size={20} />}
            name="All ducks"
            chosen={!focus}
            press={() => pick('')}
          />
        </div>
      )}
      <div class="rows">
        {focus && (
          <>
            {can(cfg, 'care') && (
              <Row
                icon={<Icon name="heart" size={20} />}
                name="Care"
                note="Health, power, Wi-Fi and updates"
                press={() => show('care', focus.id)}
              />
            )}
            {can(cfg, 'settings') && (
              <Row
                icon={<Icon name="sliders" size={20} />}
                name="Settings"
                note="Name, colour and connection"
                press={() => show('duck', focus.id)}
              />
            )}
          </>
        )}
        <details class="details" open={details} onToggle={e => setDetails(e.currentTarget.open)}>
          <summary class="row">
            <span class="row-icon">
              <Icon name="pulse" size={20} />
            </span>
            <span class="row-text">
              <b>Details</b>
              <small>Temperatures, speed and joints{can(cfg, 'runs') && focus && ', recordings'}</small>
            </span>
            <Icon name="chevron" size={16} />
          </summary>
          {details && (
            <>
              <button class="secondary pip-toggle" aria-pressed={pinned.active} onClick={pinned.toggle}>
                <Icon name="pip" size={18} />
                {pinned.active ? 'Close the small window' : 'Keep in a small window'}
              </button>
              {focus ? <Telemetry s={focus} flock={ducks} /> : <FlockTelemetry robot={robot} />}
              {focus && can(cfg, 'runs') && (
                <Recordings duck={focus} replay={replay} setReplay={setReplay} />
              )}
            </>
          )}
        </details>
      </div>
      {can(cfg, 'settings') && (
        <div class="rows">
          <Row
            icon={<Icon name="plus" size={20} />}
            name="Add a duck"
            press={() => {
              close()
              show('duck')
            }}
          />
        </div>
      )}
    </SidePanel>
  )
}
