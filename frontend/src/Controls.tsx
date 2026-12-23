import { useLayoutEffect, useRef, useState } from 'preact/hooks'
import { err, fmt, getUp, titleCase, type Access, type Duck, type Move } from './api'
import { Body, Head, Light, Sounds, type Act } from './Body'
import { ComboBuilder } from './Combo'
import { neighbours } from './hearing'
import { Battery, Face, Icon } from './icons'
import { Readings } from './Monitor'
import type { Place } from './Navigation'
import { Play } from './Play'
import { directions, editing, useDrive } from './useDrive'
import { canEnable, canWalk, free, ready, type Flock } from './useFlock'
import { Recordings, type Replay } from './Replay'

const favorites = ['curious', 'excited', 'laugh', 'yes', 'no', 'sad']
const shares = [0.5, 0.75, 1]
const labels = ['Gentle', 'Normal', 'Fast']

function DuckReadings({ duck, selected, flock }: { duck: Duck; selected: boolean; flock: Duck[] }) {
  const [open, setOpen] = useState(false)
  return (
    <details class="duck-readings" onToggle={e => setOpen(e.currentTarget.open)}>
      <summary>
        <span class="reading-name">
          {selected && (
            <span role="img" aria-label="Selected" title="Selected">
              <Icon name="check" size={14} />
            </span>
          )}
          <b>{duck.name}</b>
          <small>{!duck.online ? 'Offline' : duck.mode === 'sim' ? 'Simulation' : 'Live'}</small>
          <Battery value={duck.online ? duck.health.battery?.percent : undefined} />
          <Icon name="chevron" size={15} />
        </span>
        <span class="readings">
          <Readings duck={duck} />
        </span>
      </summary>
      {open &&
        (duck.online ? (
          <Telemetry s={duck} flock={flock} />
        ) : (
          <p class="error">{duck.error || 'Waiting for a connection.'}</p>
        ))}
    </details>
  )
}

function FlockTelemetry({ robot }: { robot: Flock }) {
  const { ducks, targets } = robot
  return (
    <section class="section flock-telemetry">
      <div class="section-head">
        <h2>Flock</h2>
        <span class="micro">
          {targets.length} of {ducks.length} selected
        </span>
      </div>
      {ducks.map(duck => (
        <DuckReadings key={duck.id} duck={duck} selected={targets.includes(duck)} flock={ducks} />
      ))}
    </section>
  )
}

function Telemetry({ s, flock }: { s: Duck; flock: Duck[] }) {
  const info = s?.health
  const heard = neighbours(s, flock)
  const [showLoads, setShowLoads] = useState(false)
  const hasLoads = !!(s?.velocities || s?.currents_ma)
  const loads = hasLoads && showLoads
  const degrees = (v: number | undefined) => fmt(v == null ? null : (v * 180) / Math.PI, '°', 1)
  const binary = (v: boolean | null | undefined, yes: string, no: string) =>
    v == null ? '—' : v ? yes : no
  const readiness = [
    ['Board health', binary(s?.health.healthy, 'Healthy', 'Check robot')],
    ['Homing', binary(s?.readiness.homed, 'Homed', 'Pending')],
    ['Policy control', binary(s?.readiness.enabled, 'Enabled', 'Disabled')],
    ['Sit policy', binary(s?.readiness.sitting, 'Seated', 'Inactive')],
    ['Camera', binary(s?.camera, 'Fresh', 'Unavailable')],
  ]
  const joints = ['Hip yaw', 'Hip roll', 'Hip pitch', 'Knee', 'Ankle']
  const groups = [
    ['Left leg', joints, 0],
    ['Head', ['Neck pitch', 'Pitch', 'Yaw', 'Roll', 'Beak'], 5],
    ['Right leg', joints, 10],
  ] as const
  const meters = [
    ['Battery', fmt(info?.battery?.percent, '%'), fmt(info?.battery?.volts, ' V', 2)],
    ['Control loop', fmt(s?.loop?.hz, ' Hz', 1), fmt(s?.loop?.missed, ' missed')],
    ['Board', fmt(info?.cpu_temp_c, ' °C', 1), 'CPU temperature'],
    ['Motors', fmt(info?.motors?.max_c, ' °C', 1), info?.motors?.hottest || 'Highest temperature'],
  ]
  return (
    <div class="telemetry">
      <section class="section">
        <div class="section-head">
          <h2>System</h2>
          <span class="micro">{s.mode === 'sim' ? 'Simulated' : s.online ? 'Live' : 'Offline'}</span>
        </div>
        <div class="meters">
          {meters.map(([label, value, sub]) => (
            <div class="meter" key={label}>
              <span>{label}</span>
              <b>{value}</b>
              <small>{sub}</small>
            </div>
          ))}
        </div>
      </section>
      {s.mode === 'robot' && (
        <section class="section">
          <h2>Robot status</h2>
          {readiness.map(([label, value]) => (
            <div class="line" key={label}>
              <span>{label}</span>
              <b>{value}</b>
            </div>
          ))}
          {info?.reason && <p class="error">{info.reason}</p>}
        </section>
      )}
      {heard.length > 0 && (
        <section class="section">
          <div class="section-head">
            <h2>Ducks nearby</h2>
            <span class="micro">Bluetooth</span>
          </div>
          {heard.map(duck => (
            <div class="line" key={duck.id}>
              <span>
                {duck.name}
                {duck.singing && <small> · singing</small>}
              </span>
              <b title={duck.rssi == null ? undefined : duck.rssi + ' dBm'}>{duck.near}</b>
            </div>
          ))}
        </section>
      )}
      <section class="section">
        <h2>Locomotion</h2>
        <div class="line">
          <span>Policy</span>
          <b>{s?.policy || '—'}</b>
        </div>
        <div class="line">
          <span>Intent limits</span>
          <b>{s?.move?.limited_by?.join(', ') || (s?.move ? 'None' : '—')}</b>
        </div>
        {s?.move?.source && (
          <div class="line">
            <span>Last drive source</span>
            <b>{s.move.source}</b>
          </div>
        )}
        <div class="axis-row muted">
          <span>Velocity</span>
          <span>Requested</span>
          <span>Applied</span>
        </div>
        {['X · m/s', 'Y · m/s', 'Yaw · rad/s'].map((axis, i) => (
          <div class="axis-row" key={axis}>
            <span>{axis}</span>
            <b>{fmt(s?.move?.requested[i], '', 2)}</b>
            <b>{fmt(s?.move?.applied[i], '', 2)}</b>
          </div>
        ))}
      </section>
      <section class="section">
        <div class="section-head">
          <h2>{loads ? 'Velocity & load' : 'Joint angles'}</h2>
          {hasLoads ? (
            <button class="text-btn" onClick={() => setShowLoads(!loads)}>
              {loads ? 'Show angles' : 'Velocity & load'}
            </button>
          ) : (
            <span class="micro">15 axes</span>
          )}
        </div>
        <div class="axis-row muted">
          <span>Joint</span>
          <span>{loads ? 'rad/s' : 'Target'}</span>
          <span>{loads ? 'Current' : 'Measured'}</span>
        </div>
        {groups.map(([name, items, start]) => (
          <details key={name} open={start === 5}>
            <summary>
              {name}
              <Icon name="chevron" size={15} />
            </summary>
            {items.map((label, i) => {
              const index = start + i
              return (
                <div key={label} class="joint">
                  <span>{label}</span>
                  <b>{loads ? fmt(s?.velocities?.[index], '', 2) : degrees(s?.targets?.[index])}</b>
                  <b>{loads ? fmt(s?.currents_ma?.[index], ' mA') : degrees(s?.joints?.[index])}</b>
                </div>
              )
            })}
          </details>
        ))}
      </section>
    </div>
  )
}

/** Talk opens the chat instead. */
export type Panel = Exclude<Place, 'Talk'> | 'Telemetry'

export const sections = [
  ['drive', 'Drive', 'Drive pad', 'gamepad', 'walk speed keyboard controls'],
  ['head', 'Drive', 'Head', 'sliders', 'yaw pitch tilt neck'],
  ['body', 'Drive', 'Body', 'sit', 'beak height lean posture'],
  ['expressions', 'Drive', 'Expressions', 'face', 'faces emotions'],
  ['voice', 'Drive', 'Sounds', 'volume', 'audio mute volume'],
  ['light', 'Drive', 'Light', 'bulb', 'brightness led color'],
  ['moves', 'Teach', 'Moves', 'spark', 'skills policies'],
  ['combo', 'Teach', 'Combo', 'solo', 'sequence steps'],
  ['play', 'Roam', 'Games', 'ball', 'play ball laser theremin follow wander map'],
] as const

export type Section = (typeof sections)[number][0]

export type DialogName =
  | 'jump'
  | 'settings'
  | 'agents'
  | 'runs'
  | 'activity'
  | 'keys'
  | 'arm'
  | 'posture'
  | 'moves'
  | 'friends'
  | 'duck'
  | 'care'

export type Show = (name: DialogName | null, duck?: string) => void

const list = (names: string[]) => names.join(', ')

const quiet = ['head', 'pose', 'mouth', 'light', 'express']

function obstacle(duck: Duck) {
  const { blocked, armed, busy, holder, guest, paused } = duck.control
  if (blocked) return blocked
  if (armed) return ''
  if (busy) return guest ? holder + ' has control' : 'Another tab has control'
  return paused ? 'Controls paused' : 'Monitoring only'
}

function Notices({
  robot,
  guest,
  setDialog,
  enable,
  end,
  wake,
}: {
  robot: Flock
  guest: boolean
  setDialog: Show
  enable: () => void
  end: () => void
  wake: (ducks: Duck[]) => void
}) {
  const { targets, ducks } = robot
  const reasons = new Map<string, Duck[]>()
  for (const duck of targets) {
    const reason = obstacle(duck)
    if (reason) reasons.set(reason, [...(reasons.get(reason) ?? []), duck])
  }
  const waiting = targets.filter(canEnable(guest))
  const real = waiting.some(d => d.mode === 'robot')
  const held = targets.filter(d => d.control.holding)
  return (
    <>
      {!targets.length && (
        <div class="notice">
          {ducks.length ? 'Tick the ducks you want to control' : 'Waiting for dashboard'}
        </div>
      )}
      {[...reasons].map(([reason, stuck], i) => {
        const asleep = stuck.find(d => d.control.blocked && d.allow_motion && d.readiness.enabled === false)
        const lying = stuck.filter(
          d =>
            d.control.blocked &&
            d.mode === 'robot' &&
            d.online &&
            d.allow_motion &&
            (d.safety?.fallen !== false || d.readiness.homed === false),
        )
        return (
          <div class="notice" key={reason}>
            <span>
              {targets.length > 1 && <b>{list(stuck.map(d => d.name))} · </b>}
              {reason}
            </span>
            {stuck.some(d => d.control.blocked && d.games.length) ? (
              <button class="primary small" onClick={end}>
                End game
              </button>
            ) : asleep && !guest ? (
              <button class="primary small" onClick={() => setDialog('care', asleep.id)}>
                Open Care
              </button>
            ) : lying.length > 0 && !guest ? (
              <button class="primary small" onClick={() => wake(lying)}>
                {lying.some(d => d.safety?.fallen !== false) ? 'Get up' : 'Start'}
              </button>
            ) : (
              waiting.length > 0 &&
              i === reasons.size - 1 && (
                <button class="primary small" onClick={() => (real ? setDialog('arm') : enable())}>
                  {waiting.some(d => d.control.busy) ? 'Take back' : real ? 'Enable controls' : 'Resume'}
                </button>
              )
            )}
          </div>
        )
      })}
      {held.length > 0 && (
        <div class="notice granted">
          <span>
            {targets.length > 1 ? list(held.map(d => d.name)) + ' in control' : 'In control'}
            {held.every(d => d.control.keep) && ' · stays on until you release it'}
          </span>
          <button
            class="text-btn"
            onClick={() =>
              void robot.stop(
                held.map(d => d.id),
                'bar',
                true,
              )
            }
          >
            Release
          </button>
        </div>
      )}
    </>
  )
}

const facts = (move: Move) =>
  [
    move.seconds.toFixed(1) + ' s',
    move.travel >= 0.05 && move.travel.toFixed(2) + ' m',
    move.height >= 0.01 && (move.height * 100).toFixed(0) + ' cm up',
  ]
    .filter(Boolean)
    .join(' · ')

export function Controls({
  jump,
  panel,
  reveal,
  robot,
  cfg,
  notify,
  dialog,
  setDialog,
  chatOpen,
  usingCamera,
  cameraStale,
  replay,
  setReplay,
}: {
  jump: { section: Section } | null
  panel: Panel | null
  reveal: (panel: Panel | null) => void
  replay: Replay | null
  setReplay: (replay: Replay | null) => void
  robot: Flock
  cfg: Access
  notify: (text: string) => void
  dialog: DialogName | null
  setDialog: Show
  chatOpen: boolean
  usingCamera: boolean
  cameraStale: boolean
}) {
  const [speed, setSpeed] = useState(1)
  const preset = shares.map(share => Math.round(share * cfg.reach.speed * 100) / 100)
  const [all, setAll] = useState(false)
  const [allMoves, setAllMoves] = useState(false)
  const { targets, focus } = robot
  const scroll = useRef<HTMLDivElement>(null)
  function jumpTo(section: Section) {
    const destination = scroll.current?.querySelector<HTMLElement>('.section.' + section)
    if (!destination) return
    const title = destination.querySelector('h2') ?? destination
    title.tabIndex = -1
    title.focus({ preventScroll: true })
    destination.scrollIntoView({ block: 'start' })
  }
  useLayoutEffect(() => {
    if (!panel || !scroll.current) return
    if (jump) return jumpTo(jump.section)
    scroll.current.scrollTop = 0
    // On a phone the panel is under the stage. Show what it is for, and leave as much of the stage as possible.
    const first = { Drive: '.pad', Teach: '.moves', Roam: '.play', Telemetry: '' }[panel]
    if (first) scroll.current.querySelector(first)?.scrollIntoView({ block: 'nearest' })
    else if (window.getComputedStyle(scroll.current).overflowY === 'visible')
      scroll.current.parentElement?.scrollIntoView({ block: 'start' })
  }, [panel, jump])
  const able = targets.filter(ready)
  const locked = !able.length
  const still = !targets.some(free)
  const shown = focus ?? able[0] ?? null
  const driving = targets.some(d => d.control.driving)
  const armed = targets.some(d => d.control.armed)
  const walkers = targets.filter(canWalk).length
  const measuring = panel === 'Telemetry'
  const driveDisabled = !walkers || cameraStale || !!replay || !!dialog || chatOpen || !panel || measuring
  const hold = useDrive(robot, !driveDisabled, preset[speed], usingCamera)
  useLayoutEffect(() => {
    if (cameraStale && hold.active.length && armed) hold.release()
  }, [cameraStale, hold.active.length, armed, hold.release])
  const available = [...new Set(targets.flatMap(d => d.expressions))]
  const faces = available.length
    ? [
        ...favorites.filter(key => available.includes(key)),
        ...available.filter(key => !favorites.includes(key)),
      ]
    : favorites
  const moves = [...new Map(targets.flatMap(d => d.moves).map(m => [m.name, m])).values()]
  const knows = (name: string) => (d: Duck) =>
    ready(d) && !d.games.includes('solo') && d.moves.some(m => m.name === name)
  const shows = (name: string) => (d: Duck) => free(d) && d.expressions.includes(name)
  const seated = targets.some(d => d.seat != null)
  const canSit = (d: Duck) => d.seat === false && d.locomotion !== 'roller'
  const down = targets.some(canSit) || !targets.some(d => d.seat === true)
  async function command(action: string, params = {}, which = ready) {
    try {
      const reply = await robot.send(action, params, which)
      if (!quiet.includes(action) && (action !== 'volume' || reply.includes('no volume'))) notify(reply)
    } catch (e) {
      notify(err(e))
    }
  }
  async function wake(ducks: Duck[]) {
    try {
      const said = await Promise.all(ducks.map(d => getUp(d.id, robot.peer.current)))
      notify(said.map(s => s.reason).join('. '))
    } catch (e) {
      notify(err(e))
    }
  }
  function express(name: string) {
    if (cfg.with_posture.includes(name)) {
      setDialog('posture')
      return
    }
    void command('express', { name }, shows(name))
  }
  function perform(move: Move) {
    const risky = able.filter(
      d => d.mode === 'robot' && d.moves.some(m => m.name === move.name && !m.trusted),
    )
    if (
      risky.length &&
      !confirm(
        `${move.label} fell over in its rehearsal. Run it on ${list(risky.map(d => d.name))} anyway?`,
      )
    )
      return
    void command('move', { name: move.name }, knows(move.name))
  }
  const act: Act = (action, params) =>
    command(action, params, ['head', 'pose', 'mouth'].includes(action) ? free : ready)

  return (
    <aside class="panel" id="robot-panel" aria-label="Control panel" hidden={!panel}>
      <header class="panel-head">
        <h2>{panel}</h2>
        {!measuring && targets.length > 1 && (
          <small>
            {panel === 'Drive' && walkers > 0 && walkers < targets.length && walkers + ' of '}
            {targets.length} ducks
          </small>
        )}
        {panel === 'Drive' && (
          <label class="section-picker">
            Sections <Icon name="chevron" size={13} />
            <select
              aria-label="Jump to section"
              value=""
              onChange={e => {
                const section = e.currentTarget.value as Section
                e.currentTarget.value = ''
                jumpTo(section)
              }}
            >
              <option value="" disabled>
                Go to section
              </option>
              {sections
                .filter(([, place]) => place === panel)
                .map(([value, , label]) => (
                  <option key={value} value={value}>
                    {label}
                  </option>
                ))}
            </select>
          </label>
        )}
        <button class="icon" aria-label="Close panel" title="Close" onClick={() => reveal(null)}>
          <Icon name="close" />
        </button>
      </header>
      <div class="panel-scroll" ref={scroll}>
        {measuring &&
          (focus ? (
            <>
              <Telemetry s={focus} flock={robot.ducks} />
              {!cfg.guest && <Recordings duck={focus} replay={replay} setReplay={setReplay} />}
            </>
          ) : (
            <FlockTelemetry robot={robot} />
          ))}
        {!measuring && (
          <>
            <Notices
              robot={robot}
              guest={!!cfg.guest}
              setDialog={setDialog}
              enable={() => void command('arm', {}, canEnable(!!cfg.guest))}
              end={() => void command('play', { on: false }, d => d.online && d.games.length > 0)}
              wake={ducks => void wake(ducks)}
            />
            {cameraStale && armed && (
              <div class="notice">
                Drive paused until the camera reconnects. Switch to 3D to drive with the robot in sight.
              </div>
            )}
            {replay && (
              <div class="notice">
                <span>The 3D view shows a recording</span>
                <button class="text-btn" onClick={() => setReplay(null)}>
                  Back to live
                </button>
              </div>
            )}
          </>
        )}
        {/* Hidden, not gone: a combo in the making stays while somebody looks at another panel. */}
        <div hidden={panel !== 'Drive'}>
          <section class="section drive">
            <div class="section-head">
              <h2>Drive pad</h2>
              <label class="speed">
                <span>{preset[speed].toFixed(2)} m/s</span>
                <Icon name="chevron" size={13} />
                <select
                  aria-label="Drive speed"
                  value={speed}
                  onChange={e => setSpeed(+e.currentTarget.value)}
                >
                  {preset.map((v, i) => (
                    <option value={i} key={i}>
                      {labels[i]} · {v.toFixed(2)} m/s
                    </option>
                  ))}
                </select>
              </label>
            </div>
            <div class="pad" aria-label="Hold to drive">
              {directions.map(([key, label], i) => (
                <button
                  key={key}
                  type="button"
                  class={'pad-key ' + (hold.active.includes(key) ? 'held' : '')}
                  disabled={driveDisabled}
                  title={label + ' · hold ' + key.toUpperCase()}
                  aria-label={label}
                  onContextMenu={e => e.preventDefault()}
                  onPointerDown={e => {
                    if (e.button !== 0) return
                    e.preventDefault()
                    if (editing()) e.currentTarget.focus({ preventScroll: true })
                    e.currentTarget.setPointerCapture(e.pointerId)
                    hold.down(key)
                  }}
                  onPointerUp={() => hold.up(key)}
                  onPointerCancel={hold.release}
                  onLostPointerCapture={() => hold.up(key)}
                  onKeyDown={e => {
                    if ([' ', 'Enter'].includes(e.key)) {
                      e.preventDefault()
                      if (!e.repeat && !e.isComposing) hold.down(key)
                    }
                  }}
                  onKeyUp={e => {
                    if ([' ', 'Enter'].includes(e.key)) hold.up(key)
                  }}
                  onBlur={() => hold.up(key)}
                >
                  <Icon
                    name={i === 0 || i === 2 ? 'turn' : 'up'}
                    size={22}
                    flip={i === 2}
                    rotate={[0, 0, 0, -90, 180, 90][i]}
                  />
                  <kbd>{key.toUpperCase()}</kbd>
                </button>
              ))}
            </div>
            {targets.some(d => d.locomotion === 'roller') && (
              <p class="warn">Switch to walk mode to sit or wander.</p>
            )}
            <div class="pad-foot">
              <button class="hint" onClick={() => setDialog('keys')}>
                <Icon name="keyboard" size={16} />
                Hold to move
              </button>
              {seated && (
                <button
                  class="text-btn"
                  disabled={still || driving || (down && !targets.some(canSit))}
                  onClick={() =>
                    void command(
                      'seat',
                      { name: down ? 'sit' : 'stand' },
                      d => free(d) && (down ? canSit(d) : d.seat === true),
                    )
                  }
                >
                  <Icon name="sit" size={16} />
                  {down ? 'Sit down' : 'Stand up'}
                </button>
              )}
            </div>
          </section>
          <Head duck={shown} reach={cfg.reach.head} disabled={still} act={act} />
          <Body duck={shown} reach={cfg.reach.body} disabled={still} walking={driving} act={act} />
          <section class="section expressions">
            <div class="section-head">
              <h2>Expressions</h2>
              {faces.length > 6 && (
                <button class="text-btn" aria-expanded={all} onClick={() => setAll(!all)}>
                  {all ? 'Show less' : 'All ' + available.length}
                  <Icon name="chevron" rotate={all ? 180 : 0} size={14} />
                </button>
              )}
            </div>
            <div class="expression-grid">
              {faces.slice(0, all ? undefined : 6).map(name => (
                <button
                  key={name}
                  class={targets.some(d => d.control.effect === name) ? 'playing' : ''}
                  disabled={driving || !targets.some(shows(name))}
                  onClick={() => express(name)}
                >
                  <Face name={name} />
                  {titleCase(name)}
                </button>
              ))}
            </div>
          </section>
          <Sounds
            robot={robot}
            cfg={cfg}
            duck={shown}
            locked={locked}
            act={act}
            fail={e => notify(err(e))}
          />
          <Light duck={shown} colors={cfg.lights} act={act} />
        </div>
        <div hidden={panel !== 'Teach'}>
          <section class="section moves">
            <div class="section-head">
              <h2>Moves</h2>
              {moves.length > 8 && (
                <button class="text-btn" aria-expanded={allMoves} onClick={() => setAllMoves(!allMoves)}>
                  {allMoves ? 'Show less' : `All ${moves.length} moves`}
                </button>
              )}
            </div>
            {!moves.length && (
              <p class="hint">
                Nothing learned yet.
                {!cfg.guest && ' Find trained moves that people published for this duck.'}
              </p>
            )}
            <div class="move-list">
              {moves.slice(0, allMoves ? undefined : 8).map(move => (
                <button
                  key={move.name}
                  class={targets.some(d => d.control.effect === move.name) ? 'playing' : ''}
                  title={move.about}
                  disabled={driving || !targets.some(knows(move.name))}
                  onClick={() => perform(move)}
                >
                  <b>{move.label}</b>
                  <small>
                    {!move.trusted && 'Falls over · '}
                    {facts(move)}
                  </small>
                </button>
              ))}
            </div>
            {!cfg.guest && (
              <button class="primary find-moves" onClick={() => setDialog('moves')}>
                <Icon name="search" size={16} />
                Find moves
              </button>
            )}
          </section>
          <ComboBuilder
            sounds={cfg.sounds}
            expressions={available}
            moves={moves}
            agent={!cfg.guest}
            disabled={still || driving}
            running={targets.find(d => d.control.combo)?.control.combo ?? null}
            play={steps => void command('combo', { steps }, free)}
          />
        </div>
        <div hidden={panel !== 'Roam'}>
          <Play robot={robot} guest={!!cfg.guest} notify={notify} />
          {!cfg.guest && (
            <p class="hint">
              {cfg.preview ? (
                'On a deployed dashboard, the Thinker lets a duck decide for itself what to do next.'
              ) : (
                <>
                  The Thinker lets a duck decide for itself what to do next.{' '}
                  <button class="text-btn" onClick={() => setDialog('agents')}>
                    Open Agents
                  </button>
                </>
              )}
            </p>
          )}
        </div>
      </div>
    </aside>
  )
}
