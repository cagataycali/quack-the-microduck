import { useState } from 'preact/hooks'
import { fmt, titleCase } from '../api'
import { away, Line, Nearby, Reading, day, span, useJob, type Care, type Started } from './kit'

type Health = {
  goal_pwm?: number
  healthy?: boolean
  degraded?: boolean
  reason?: string | null
  battery?: { volts: number; percent: number } | null
  motors?: { hottest?: string; max_c: number; mean_c?: number } | null
  cpu_temp_c?: number | null
  cpu_throttle?: { level: number; max_level?: number; khz: number; max_khz: number } | null
  control_loop?: {
    target_hz: number
    achieved_hz: number | null
    missed: number
    ticks?: number
    last_tick_age_ms?: number
  } | null

  bus?: { consecutive_errors: number; startup_failures: number; missing?: number[] }
  imu?: {
    stale_blocks?: number
    consecutive_stale_blocks?: number
    ready: boolean
    missing?: boolean
  } | null
}

export function HealthTopic({ care }: { care: Care }) {
  return (
    <Reading<Health> care={care} call="robot.health">
      {({ data, again }) => {
        const { battery, motors, cpu_throttle: slow, control_loop: loop, bus, imu } = data
        return (
          <>
            <p class={data.degraded ? 'warn' : data.healthy ? 'said' : 'error'}>
              {data.degraded
                ? data.reason || 'Operating with degraded hardware'
                : data.healthy
                  ? `${care.duck.name} is well`
                  : data.reason || (data.degraded ? 'The board has a fault' : 'Something is wrong')}
            </p>
            <Line label="Battery">
              {battery ? `${battery.percent.toFixed(0)}% · ${battery.volts.toFixed(2)} V` : '—'}
            </Line>
            <Line label="Warmest motor">
              {motors
                ? `${fmt(motors.max_c, ' °C')}${motors.hottest ? ' · ' + titleCase(motors.hottest) : ''}`
                : '—'}
            </Line>
            <Line label="Board">
              {fmt(data.cpu_temp_c, ' °C')}
              {slow && (slow.level ? ` · slowed to ${(slow.khz / 1e6).toFixed(1)} GHz` : ' · full speed')}
            </Line>
            <Line label="Control loop">
              {loop
                ? `${fmt(loop.achieved_hz, ' Hz', 1)} of ${fmt(loop.target_hz)} · ${loop.missed} late`
                : '—'}
            </Line>
            {bus && (
              <Line label="Motor bus">
                {bus.missing?.length
                  ? 'No answer from motor ' + bus.missing.join(', ')
                  : bus.consecutive_errors
                    ? `${bus.consecutive_errors} failed reads in a row`
                    : 'All motors answer'}
              </Line>
            )}
            {imu && (
              <Line label="Balance sensor">
                {imu.missing ? 'Missing' : imu.ready ? 'Ready' : 'Warming up'}
              </Line>
            )}
            <Rows
              rows={[
                ['PWM goal', count(data.goal_pwm)],
                ['Mean motor temperature', count(motors?.mean_c, ' °C')],
                ['Throttle level', slow?.max_level != null && slow.level + ' / ' + slow.max_level],
                ['Loop ticks', count(loop?.ticks)],
                ['Last tick', count(loop?.last_tick_age_ms, ' ms ago')],
                ['Bus startup failures', count(bus?.startup_failures)],
                ['Stale IMU blocks', count(imu?.stale_blocks)],
                ['Consecutive stale blocks', count(imu?.consecutive_stale_blocks)],
              ]}
            />
            <button class="text-btn" onClick={() => void again()}>
              Check again
            </button>
          </>
        )
      }}
    </Reading>
  )
}

const powers: [call: string, label: string, about: string, doing: string, sure: string][] = [
  [
    'robot.enable',
    'Start',
    'Powers the joints, stands up and is ready to walk.',
    'Starting',
    'It stands up and every joint moves.',
  ],
  [
    'home',
    'Return home',
    'Returns to the home pose with policy control off.',
    'Returning home',
    'The joints will move.',
  ],
  [
    'robot.init',
    'Stand stiff',
    'Powers the joints and holds the home pose without balancing.',
    'Standing up',
    'Every joint moves to the home pose.',
  ],
  [
    'robot.rest',
    'Rest',
    'Sits down, then switches its joints off.',
    'Going to rest',
    'It sits down and its joints go soft.',
  ],
  [
    'robot.relax',
    'Go limp',
    'Cuts the power of all joints at once.',
    'Letting go',
    'It collapses right away. Hold it with both hands before you go on.',
  ],
  [
    'robot.rebootMotors',
    'Restart motors',
    'Brings back a motor that switched itself off from heat or strain.',
    'Restarting the motors',
    'It goes limp first and collapses. Hold it with both hands before you go on.',
  ],
  [
    'system.reboot',
    'Restart computer',
    'Takes about a minute. Let the duck rest first.',
    'Restarting',
    'Its joints may go soft while the computer restarts. Let it rest or hold it first.',
  ],
  [
    'robot.shutdown',
    'Shut down',
    'Sits down and switches off. Only its power button wakes it.',
    'Shutting down',
    'You can only switch it on again at the robot itself.',
  ],
]

export function PowerTopic({ care }: { care: Care }) {
  const { duck } = care
  const { run, busy, note } = useJob()
  const { enabled, homed } = duck.readiness
  const [ids, select] = useState<number[]>([])
  return (
    <>
      {!duck.allow_motion && (
        <p class="warn">Movement is off for {duck.name}. Allow it in the duck’s settings first.</p>
      )}
      <Line label="Policy control">{enabled == null ? '—' : enabled ? 'Enabled' : 'Disabled'}</Line>
      <Line label="Homed">{homed == null ? '—' : homed ? 'Yes' : 'No'}</Line>
      <Line label="Limp">{duck.safety?.limp == null ? '—' : duck.safety.limp ? 'Yes' : 'No'}</Line>
      <Line label="Active policy">{duck.policy}</Line>
      {note}
      {powers.map(([call, label, about, doing, sure]) => (
        <div key={call}>
          {call === 'robot.rebootMotors' && (
            <details>
              <summary>Restart {ids.length ? 'motors ' + ids.join(', ') : 'all motors'}</summary>
              <p>Leave all unchecked to restart every motor.</p>
              {[20, 30, 10].map((base, i) => (
                <fieldset class="section-actions" key={base}>
                  <legend>{['Left leg', 'Head and neck', 'Right leg'][i]}</legend>
                  {[0, 1, 2, 3, 4]
                    .map(n => base + n)
                    .map(id => (
                      <label key={id}>
                        <input
                          type="checkbox"
                          checked={ids.includes(id)}
                          onChange={e =>
                            select(e.currentTarget.checked ? [...ids, id] : ids.filter(v => v !== id))
                          }
                        />
                        {id}
                      </label>
                    ))}
                </fieldset>
              ))}
            </details>
          )}
          <div class="deed">
            <button
              class="secondary"
              disabled={busy || !duck.allow_motion || !duck.online}
              onClick={() =>
                void run(
                  doing,
                  async () => {
                    const answer = await care.ask<Started>(
                      call === 'home' ? 'robot.enable' : call,
                      call === 'home' ? { on: false } : call === 'robot.rebootMotors' ? { ids } : {},
                    )
                    return answer.started ? away : `${duck.name} accepted: ${label.toLowerCase()}`
                  },
                  `${label}${call === 'robot.rebootMotors' ? ' (' + (ids.join(', ') || 'all') + ')' : ''}. ${sure} Go on?`,
                )
              }
            >
              {label}
            </button>
            <p>{about}</p>
          </div>
        </div>
      ))}
    </>
  )
}

type Wear = {
  charge_as?: number
  hot_s?: number
  travel_rad?: number
  hottest_c?: number
  torqued_s?: number
  trips?: Record<string, number>
}
type Motor = {
  installed: number
  removed?: number
  identity?: { model: number; firmware: number }
  wear: Wear
}
function MotorHistory({ motor }: { motor: Motor }) {
  const { installed, removed, wear, identity } = motor
  return (
    <Rows
      rows={[
        ['Installed', !!installed && day(installed)],
        ['Retired', !!removed && day(removed)],
        ['Model', count(identity?.model)],
        ['Firmware', count(identity?.firmware)],
        ['Powered', duration(wear.torqued_s)],
        ['Charge', count(wear.charge_as, ' A·s')],
        ['Hot', duration(wear.hot_s)],
        ['Travel', count(wear.travel_rad, ' rad')],
        ['Peak', count(wear.hottest_c, ' °C')],
        ...Object.entries(wear.trips ?? {}).map(([cause, n]): Row => [titleCase(cause), count(n)]),
      ]}
    />
  )
}
type Book = {
  opened: number
  life: Record<string, number> & {
    skills?: Record<string, number>
    tallies?: Record<string, number>
    highs?: Record<string, number>
    lows?: Record<string, number>
  }
  motors: (Motor & { id: number; joint: string; retired?: Motor[] })[]
  events: { at: number; kind: string; text: string }[]
}
type Row = [label: string, value: string | undefined | false]

const duration = (n?: number) => n != null && span(n)
const count = (n: number | undefined, unit = '') => n != null && n.toLocaleString() + unit

function Rows({ rows }: { rows: Row[] }) {
  return (
    <>
      {rows.map(
        ([label, value]) =>
          value && (
            <Line label={label} key={label}>
              {value}
            </Line>
          ),
      )}
    </>
  )
}

export function LifetimeTopic({ care }: { care: Care }) {
  const [text, setText] = useState('')
  const [all, showAll] = useState(false)
  const [listed, setListed] = useState(false)
  const [shared, setShared] = useState('')
  const { run, busy, note } = useJob()
  const { duck } = care
  return (
    <Reading<Book> care={care} call="robot.vetbook">
      {({ data: { opened, life, motors, events }, again }) => {
        const { skills = {}, tallies = {}, highs = {}, lows = {} } = life
        return (
          <>
            <Rows
              rows={[
                ['Since', day(opened)],
                ['Awake', span(life.powered_s)],
                ['Walked', `${life.distance_m.toFixed(0)} m in ${span(life.walking_s)}`],
                ['Stood', span(life.standing_s)],
                ['Sat', span(life.sitting_s)],
                ['Held', !!life.in_hands_s && span(life.in_hands_s)],
                ['Falls', count(life.falls)],
                ['Picked up', count(life.pickups)],
                ['Petted', count(life.pets)],
                ['Songs', count(life.songs)],
                ['Sounds', count(tallies.sounds)],
                ['Beak flaps', count(tallies.beak_flaps)],
                ['Photos', count(tallies.photos)],
                ['Charges', count(life.charges)],
                ['Switched on', count(life.boots, life.boots === 1 ? ' time' : ' times')],
                [
                  'Skills',
                  Object.entries(skills)
                    .map(([name, n]) => `${titleCase(name.replaceAll('-', ' '))} ${n}×`)
                    .join(', '),
                ],
              ]}
            />
            {duck.mode === 'robot' && (
              <details>
                <summary>Activity and maintenance</summary>
                <Rows
                  rows={[
                    ['Joints powered', duration(life.torqued_s)],
                    ['Fallen', duration(life.fallen_s)],
                    ['Theremin', duration(life.theremin_s)],
                    ['Choir', duration(life.singing_s)],
                    [
                      'Turns while walking',
                      life.turned_rad != null && (life.turned_rad / 2 / Math.PI).toFixed(1),
                    ],
                    ['Controller starts', count(life.starts)],
                    ['Version changes', count(life.updates)],
                    ['Soft landings', count(life.soft_landings)],
                    ['Ground picks', count(life.ground_picks)],
                    ['Sat down', count(life.sit_downs)],
                    ['Stood up', count(life.stand_ups)],
                    ['Woke up', count(life.wake_ups)],
                    ['Motor restarts', count(life.motor_reboots)],
                    ['Shutdowns', count(life.power_offs)],
                    ['Bus drops', count(life.bus_drops)],
                    ['Missed ticks', count(life.missed_ticks)],
                    ['Upside down', duration(tallies.upside_down_s)],
                    ['Light on', duration(tallies.flashlight_s)],
                    ['Light activations', count(tallies.flashlight_on)],
                    ['Gait changes', count(tallies.gait_changes)],
                    ['Thermally limited', duration(tallies.throttled_s)],
                    ['Video', duration(tallies.video_s)],
                    ['Media sessions', count(tallies.remote_visits)],
                    ['Floor seen', count(tallies.surface_m2, ' m²')],
                    ['Depth frames', count(tallies.tof_frames)],
                  ]}
                />
              </details>
            )}
            {Object.keys({ ...highs, ...lows }).length > 0 && <h3>Records</h3>}
            <Rows
              rows={[
                ['Hottest CPU', count(life.hottest_cpu_c, ' °C')],
                ['Lowest voltage', !!life.lowest_volts && count(life.lowest_volts, ' V')],
                ['Highest voltage', !!life.highest_volts && count(life.highest_volts, ' V')],
                ['Peak current', count(highs.peak_current_a, ' A')],
                ['Fastest joint', count(highs.joint_speed_dps, '°/s')],
                ['Top speed', highs.top_speed_mps != null && highs.top_speed_mps.toFixed(2) + ' m/s'],
                [
                  'Longest walk without a fall',
                  count(highs.walk_streak_m && Math.round(highs.walk_streak_m), ' m'),
                ],
                ['Fastest spin', highs.spin_dps != null && highs.spin_dps.toFixed(0) + '°/s'],
                [
                  'Steepest tilt it survived',
                  highs.tilt_survived_deg != null && highs.tilt_survived_deg.toFixed(0) + '°',
                ],
                ['Longest on one charge', highs.on_one_charge_s != null && span(highs.on_one_charge_s)],
                [
                  'Nearest thing seen',
                  lows.closest_mm != null && (lows.closest_mm / 10).toFixed(0) + ' cm',
                ],
                [
                  'Farthest thing seen',
                  highs.farthest_mm != null && (highs.farthest_mm / 1000).toFixed(1) + ' m',
                ],
                ['Warmest motor', !!life.hottest_motor_c && life.hottest_motor_c.toFixed(0) + ' °C'],
              ]}
            />
            {motors.length > 0 && (
              <>
                <h3>Motors</h3>
                <table class="wear">
                  <thead>
                    <tr>
                      <th>Joint</th>
                      <th>Turns</th>
                      <th>Hottest</th>
                      <th>Cut out</th>
                    </tr>
                  </thead>
                  <tbody>
                    {motors.map(({ id, joint, wear, retired = [] }) => {
                      const trips = Object.values(wear.trips ?? {}).reduce((sum, n) => sum + n, 0)
                      return (
                        <tr key={id}>
                          <th>
                            {titleCase(joint)}
                            {retired.length > 0 && <small> · replaced {retired.length}×</small>}
                          </th>
                          <td>{Math.round((wear.travel_rad ?? 0) / 2 / Math.PI).toLocaleString()}</td>
                          <td>{fmt(wear.hottest_c, '°')}</td>
                          <td class={trips ? 'warn' : ''}>{trips ? trips + '×' : 'Never'}</td>
                        </tr>
                      )
                    })}
                  </tbody>
                </table>
                {motors.map(m => (
                  <details key={m.id}>
                    <summary>
                      {titleCase(m.joint)} · ID {m.id}
                    </summary>
                    <MotorHistory motor={m} />
                    {m.retired?.map((motor, i) => (
                      <div key={i}>
                        <h4>Previous motor {i + 1}</h4>
                        <MotorHistory motor={motor} />
                      </div>
                    ))}
                  </details>
                ))}
              </>
            )}
            {events.length > 0 && <h3>Diary</h3>}
            {events.length > 12 && (
              <button class="text-btn" onClick={() => showAll(!all)}>
                {all ? 'Latest 12' : 'Show all ' + events.length + ' entries'}
              </button>
            )}
            {events
              .slice(all ? 0 : -12)
              .reverse()
              .map((event, i) => (
                <div class="entry plain" key={i}>
                  <div>
                    <div class="event-meta">
                      {titleCase(event.kind)}
                      <time>{day(event.at)}</time>
                    </div>
                    {event.text}
                  </div>
                </div>
              ))}
            {duck.mode === 'sim' ? (
              <p>This record is of the simulation and starts again with the dashboard.</p>
            ) : (
              <Nearby care={care}>
                <label class="field">
                  New diary note
                  <input
                    value={text}
                    maxLength={400}
                    placeholder="New left foot"
                    onInput={e => setText(e.currentTarget.value)}
                  />
                </label>
                <button
                  class="secondary"
                  disabled={busy || !text.trim()}
                  onClick={() =>
                    void run('Writing', async () => {
                      await care.ask('robot.vetbookNote', { text: text.trim() })
                      setText('')
                      await again()
                      return 'Written into the diary'
                    })
                  }
                >
                  Add note
                </button>
                <label class="check">
                  <input
                    type="checkbox"
                    checked={listed}
                    onChange={e => setListed(e.currentTarget.checked)}
                  />
                  Also show {duck.name} in Pollen’s public gallery
                </label>
                <button
                  class="secondary"
                  disabled={busy}
                  onClick={() =>
                    void run(
                      'Publishing',
                      async () => {
                        const card = await care.ask<{ url: string; pending?: boolean }>('vetbook.share', {
                          listed,
                        })
                        setShared(/^https:\/\//.test(card.url) ? card.url : '')
                        return card.pending ? 'Sent. Hugging Face still has to save it.' : 'Published'
                      },
                      `This puts ${duck.name}’s numbers, without the diary, into a public dataset of the Hugging Face account it is signed in to. Go on?`,
                    )
                  }
                >
                  Publish a card
                </button>
                {shared && (
                  <p>
                    <a href={shared} target="_blank" rel="noreferrer">
                      Open the card
                    </a>
                  </p>
                )}
              </Nearby>
            )}
            {note}
          </>
        )
      }}
    </Reading>
  )
}

type Info = {
  name: string
  serial?: string | null
  uptime_seconds: number
  looks?: { colour: string; pattern: string } | null
}
const shells = ['cream', 'graphite', 'lavender', 'sky']
const patterns = ['none', 'banana', 'bolts', 'flames', 'quack', 'stars', 'wave']

export function NameTopic({ care }: { care: Care }) {
  const [draft, setDraft] = useState<string | null>(null)
  const { run, busy, note } = useJob()
  return (
    <Reading<Info> care={care} call="system.info">
      {({ data, put }) => {
        const looks = data.looks ?? { colour: 'cream', pattern: 'none' }
        const name = draft ?? data.name
        const dress = (change: Partial<typeof looks>) =>
          void run('Saving', async () => {
            const next = { ...looks, ...change }
            await care.ask('system.setLooks', next)
            put({ ...data, looks: next })
            return 'The robot will remember its looks'
          })
        const choice = (label: string, key: 'colour' | 'pattern', known: string[]) => (
          <label class="field">
            {label}
            <select
              value={looks[key]}
              disabled={busy}
              onChange={e => dress({ [key]: e.currentTarget.value })}
            >
              {[...new Set([looks[key], ...known])].map(word => (
                <option key={word} value={word}>
                  {titleCase(word)}
                </option>
              ))}
            </select>
          </label>
        )
        return (
          <>
            <p>
              This is the name the robot itself carries on Bluetooth and the network. It can differ from its
              name on this dashboard.
            </p>
            <label class="field">
              Name on the robot
              <input value={name} maxLength={64} onInput={e => setDraft(e.currentTarget.value)} />
            </label>
            <button
              class="secondary"
              disabled={busy || !name.trim() || name.trim() === data.name}
              onClick={() =>
                void run('Renaming', async () => {
                  await care.ask('system.setName', { name: name.trim() })
                  put({ ...data, name: name.trim() })
                  setDraft(null)
                  return 'Renamed'
                })
              }
            >
              Rename
            </button>
            {choice('Shell', 'colour', shells)}
            {choice('Stickers', 'pattern', patterns)}
            {note}
            <Line label="Serial number">{data.serial}</Line>
            <Line label="Running for">{span(data.uptime_seconds)}</Line>
          </>
        )
      }}
    </Reading>
  )
}
