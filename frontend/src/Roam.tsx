import { useState } from 'preact/hooks'
import { api, ask, err, nowLabel, tell, type Access } from './api'
import type { Show } from './Controls'
import { Icon } from './icons'
import { ago, away, firm, saw, unnaming, type Goal } from './map'
import { Now } from './MapView'
import { Play, Playing } from './Play'
import { sure } from './sheet'
import type { Flock } from './useFlock'

type Props = { robot: Flock; cfg: Access; setDialog: Show; notify: (text: string) => void }
type Home = Props & { duck: NonNullable<Flock['focus']> }

/** Where the open duck can go: its places, and what its camera saw lately. */
function Places({ duck, robot, cfg }: Home) {
  const grid = robot.grids[duck.id]
  const { places = [], sightings = [], seen } = duck.map ?? {}
  if (!seen?.keyframes) return null
  const agent = 'agent' in cfg && cfg.agent.provider !== 'local'
  const things = saw(sightings.filter(firm)).slice(0, 4)
  const goals: Goal[] = [
    ...places.map(p => ({ ...p, kind: 'place' as const })),
    ...things.map(({ label, ...s }) => ({ ...s, name: label, kind: 'thing' as const })),
  ]
  return (
    <>
      <div class="goals">
        {goals.map(goal => (
          <button
            key={goal.kind + goal.name}
            class="tile"
            aria-pressed={robot.goal?.x === goal.x && robot.goal.y === goal.y}
            onClick={() => robot.aim(goal)}
          >
            <b>{goal.kind === 'thing' ? goal.name.replace(/^./, c => c.toUpperCase()) : goal.name}</b>
            <small>
              {goal.last ? 'Seen ' + ago(Date.now() / 1000 - goal.last) : away(duck, grid, goal)}
            </small>
          </button>
        ))}
      </div>
      {duck.online && !duck.map?.trouble && !duck.games.length && !duck.control.combo && (
        <p class="hint">
          Tap the map to send it to any spot.
          {agent && !places.length && ' Name a spot there, and you find it here.'}
        </p>
      )}
    </>
  )
}

/** What the map is made of, and how to begin again. */
function AboutMap({ duck, robot, notify, cfg }: Home) {
  const [busy, setBusy] = useState('')
  const { places = [], seen, info, age } = duck.map ?? {}
  const agent = 'agent' in cfg && cfg.agent.provider !== 'local'
  if (!seen?.keyframes) return null
  async function run(what: string, job: () => Promise<unknown>, said: string) {
    setBusy(what)
    try {
      await job()
      if (said) notify(said)
    } catch (e) {
      notify(err(e))
    } finally {
      setBusy('')
    }
  }
  const facts: [string, string][] = [
    ['Places where it looked around', String(seen.keyframes)],
    ...(info?.saved_at ? [['Saved', nowLabel(Number(info.saved_at))] as [string, string]] : []),
    ...(['loops', 'relocalizations', 'island_keyframes'] as const)
      .filter(key => info?.[key] != null)
      .map((key): [string, string] => [
        {
          loops: 'Came back to a known spot',
          relocalizations: 'Found its place again',
          island_keyframes: 'Looks in this part of the map',
        }[key],
        String(info![key]),
      ]),
    ...((age ?? 0) >= 5 ? [['Last heard of', ago(age!)] as [string, string]] : []),
  ]
  return (
    <details class="about-map">
      <summary>
        About this map
        <Icon name="chevron" size={16} />
      </summary>
      <ul class="legend">
        <li>
          <i class="key-floor" /> Floor it has seen
        </li>
        <li>
          <i class="key-wall" /> Something in the way
        </li>
        <li>
          <i class="key-duck" /> The duck, and where it looks
        </li>
        <li>
          <i class="key-spot" /> Where you send it
        </li>
      </ul>
      {facts.map(([name, value]) => (
        <p class="line" key={name}>
          <span>{name}</span>
          <b>{value}</b>
        </p>
      ))}
      {agent &&
        places.map(({ name }) => (
          <p class="line" key={name}>
            <span>{name}</span>
            <button
              class="text-btn"
              disabled={!!busy}
              aria-label={'Remove the name ' + name}
              onClick={async () => {
                if (
                  await sure(
                    `Take the name “${name}” off the map? The map itself stays.`,
                    'Remove it',
                    true,
                  )
                )
                  void run(
                    name,
                    () => ask(unnaming(name, duck.name), robot.peer.current, false, () => {}),
                    '',
                  )
              }}
            >
              {busy === name ? 'Removing…' : 'Remove name'}
            </button>
          </p>
        ))}
      {!agent && <p class="hint">With a model connected in Talk, you can name places on the map.</p>}
      <button
        class="text-btn forget"
        disabled={!!busy}
        onClick={async () => {
          if (
            await sure(
              `Forget this map? ${duck.name} starts a new one where it stands. The names of places and what it saw are gone too.`,
              'Forget the map',
              true,
            )
          )
            void run('map', () => tell(duck.id, 'map.wipe'), 'The map starts again')
        }}
      >
        Forget this map…
      </button>
    </details>
  )
}

/** What ducks do by themselves. The map is a view of the picture, see MapView.tsx. */
export function Roam(props: Props) {
  const { robot, cfg, setDialog, notify } = props
  const duck = cfg.guest ? null : robot.focus
  const playing = robot.targets.some(d => d.online && d.games.length)
  return (
    <div class="roam">
      <Playing robot={robot} notify={notify} />
      {duck && (
        <section class="section whereto">
          {!playing && <Now duck={duck} robot={robot} notify={notify} />}
          <Places {...props} duck={duck} />
        </section>
      )}
      {!duck && !cfg.guest && robot.ducks.length > 1 && (
        <p class="hint one-map">
          Every duck draws its own map. Open one to see it and to send it somewhere.
        </p>
      )}
      <Play robot={robot} guest={!!cfg.guest} notify={notify} enable={() => setDialog('arm')} />
      {!cfg.guest && (
        <p class="hint">
          {cfg.preview ? (
            'On a deployed dashboard, the Thinker lets a duck decide for itself what to do next.'
          ) : (
            <>
              The Thinker lets a duck decide for itself what to do next.{' '}
              <button class="text-btn" onClick={() => setDialog('agents', 'thinker')}>
                Open Agents
              </button>
            </>
          )}
        </p>
      )}
      {duck && <AboutMap {...props} duck={duck} />}
    </div>
  )
}
