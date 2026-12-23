import { useEffect, useRef, useState } from 'preact/hooks'
import { titleCase, type Access, type Duck, type Reach } from './api'
import { Icon } from './icons'
import { Switch } from './parts'
import { ready, type Flock } from './useFlock'

function useHeld<T extends object>(seen: T, disabled: boolean, send: (values: T) => Promise<void>) {
  const [held, setHeld] = useState<T | null>(null)
  const next = useRef<T | null>(null)
  const sending = useRef(false)
  const release = useRef<number | undefined>(undefined)
  const latest = useRef(send)
  latest.current = send
  useEffect(() => {
    if (disabled) setHeld(null)
    return () => {
      next.current = null
      clearTimeout(release.current)
    }
  }, [disabled])

  async function pump() {
    if (sending.current) return
    sending.current = true
    while (next.current) {
      const values = next.current
      next.current = null
      await latest.current(values)
      await new Promise(done => setTimeout(done, 70))
    }
    sending.current = false
    // Only now, however long the duck took to answer. A slider that jumps back too early would send its old value
    // along with the next one.
    clearTimeout(release.current)
    release.current = window.setTimeout(() => setHeld(null), 650)
  }
  function change(values: T) {
    setHeld(values)
    next.current = values
    clearTimeout(release.current)
    void pump()
  }
  return [held ?? seen, change] as const
}

function Slider({
  label,
  name = label,
  value,
  min,
  max,
  unit,
  shown = value,
  disabled,
  change,
}: {
  label: string

  name?: string
  value: number
  min: number
  max: number
  unit: [short: string, spoken: string]

  shown?: number
  disabled: boolean
  change: (value: number) => void
}) {
  const at = (v: number) => ((v - min) / (max - min)) * 100
  const rest = Math.max(min, Math.min(max, 0))
  return (
    <label class="slider">
      <span>{label}</span>
      <input
        type="range"
        disabled={disabled}
        min={min}
        max={max}
        value={value}
        aria-label={name}
        aria-valuetext={shown + ' ' + unit[1]}
        style={{
          '--from': Math.min(at(rest), at(value)) + '%',
          '--to': Math.max(at(rest), at(value)) + '%',
        }}
        onInput={e => change(e.currentTarget.valueAsNumber)}
      />
      <output>
        {shown}
        {unit[0]}
      </output>
    </label>
  )
}

export type Act = (action: string, params: Record<string, number | string | boolean>) => Promise<void>
const degrees: [string, string] = ['°', 'degrees']
const round = (radians: number, [low, high]: [number, number]) =>
  Math.max(low, Math.min(high, Math.round((radians * 180) / Math.PI)))

export function Head({
  duck,
  reach,
  disabled,
  act,
}: {
  duck: Duck | null
  reach: Reach['head']
  disabled: boolean
  act: Act
}) {
  const seen = useRef({ yaw: 0, pitch: 0, roll: 0, neck: 0 })
  if (duck?.head && !duck.control.effect) {
    const [neck, pitch, yaw, roll] = duck.head
    seen.current = {
      yaw: round(yaw, reach.yaw),
      pitch: round(pitch, reach.pitch),
      roll: round(roll, reach.roll),
      neck: round(neck, reach.neck),
    }
  }
  const [rate, setRate] = useState('')
  const [angles, change] = useHeld(seen.current, disabled, values =>
    act('head', { ...values, ...(rate && { alpha: Number(rate) }) }),
  )
  const axes = [
    ['yaw', 'Yaw', 'Head yaw'],
    ['pitch', 'Pitch', 'Head pitch'],
    ['roll', 'Tilt', 'Head tilt'],
    ['neck', 'Neck', 'Neck'],
  ] as const
  return (
    <section class="section head">
      <div class="section-head">
        <h2>Head</h2>
        <button
          class="text-btn"
          disabled={disabled}
          onClick={() => change({ yaw: 0, pitch: 0, roll: 0, neck: 0 })}
        >
          <Icon name="reset" size={14} />
          Center
        </button>
      </div>
      {duck?.mode === 'robot' && (
        <details>
          <summary>Head response</summary>
          <label class="field">
            Response per tick
            <select value={rate} onChange={e => setRate(e.currentTarget.value)}>
              <option value="">Robot default</option>
              <option value="0.1">Smooth · 10%</option>
              <option value="0.4">Quick · 40%</option>
              <option value="1">Immediate</option>
            </select>
          </label>
        </details>
      )}
      {axes.map(([axis, label, name]) => {
        // Left and up read as positive on screen, the opposite of the joints, except the tilt.
        const turn = axis === 'roll' ? 1 : -1
        const [low, high] = reach[axis].map(v => turn * v).sort((a, b) => a - b)
        return (
          <Slider
            key={axis}
            label={label}
            name={name}
            value={turn * angles[axis]}
            shown={angles[axis]}
            min={low}
            max={high}
            unit={degrees}
            disabled={disabled}
            change={value => change({ ...angles, [axis]: turn * value })}
          />
        )
      })}
    </section>
  )
}

export function Body({
  duck,
  reach,
  disabled,
  walking,
  act,
}: {
  duck: Duck | null
  reach: Reach['body']
  disabled: boolean
  walking: boolean
  act: Act
}) {
  const { height = 0, roll = 0, pitch = 0, open = 0 } = duck?.stance ?? {}
  const seated = duck?.seat === true

  const still = disabled || seated || walking
  const [pose, change] = useHeld({ height, roll, pitch }, still, values => act('pose', values))
  const [beak, move] = useHeld({ level: open }, disabled, values => act('mouth', values))
  return (
    <section class="section body">
      <div class="section-head">
        <h2>Body</h2>
        <button
          class="text-btn"
          disabled={disabled}
          onClick={() => {
            if (!still) change({ height: 0, roll: 0, pitch: 0 })
            move({ level: 0 })
          }}
        >
          <Icon name="reset" size={14} />
          Straighten
        </button>
      </div>
      <Slider
        label="Height"
        name="Body height"
        value={pose.height}
        min={reach.height[0]}
        max={reach.height[1]}
        unit={[' mm', 'millimetres']}
        disabled={still}
        change={height => change({ ...pose, height })}
      />
      <Slider
        label="Side"
        name="Lean to the side"
        value={pose.roll}
        min={reach.roll[0]}
        max={reach.roll[1]}
        unit={degrees}
        disabled={still}
        change={roll => change({ ...pose, roll })}
      />
      <Slider
        label="Front"
        name="Lean to the front"
        value={pose.pitch}
        min={reach.pitch[0]}
        max={reach.pitch[1]}
        unit={degrees}
        disabled={still}
        change={pitch => change({ ...pose, pitch })}
      />
      <Slider
        label="Beak"
        name="Beak opening"
        value={Math.round(beak.level * 100)}
        min={0}
        max={100}
        unit={['%', 'percent']}
        disabled={disabled}
        change={level => move({ level: level / 100 })}
      />
    </section>
  )
}

export function Light({ duck, colors, act }: { duck: Duck | null; colors: string[]; act: Act }) {
  const light = duck?.light
  const disabled = !duck || !ready(duck) || !light
  const { on = false, color = 'white', level = 1 } = light ?? {}
  const [lamp, change] = useHeld({ on, name: color, level }, disabled, values => act('light', values))
  return (
    <section class="section light">
      <Switch
        label="Light"
        on={lamp.on}
        disabled={disabled}
        change={next => change({ ...lamp, on: next })}
      />
      <div class="lamps" role="group" aria-label="Light color">
        {colors.map(name => (
          <button
            key={name}
            aria-label={titleCase(name)}
            title={titleCase(name)}
            aria-pressed={lamp.on && lamp.name === name}
            disabled={disabled}
            onClick={() => change({ ...lamp, on: true, name })}
          >
            <i style={{ background: name }} />
          </button>
        ))}
      </div>
      <Slider
        label="Bright"
        name="Brightness"
        value={Math.round(lamp.level * 100)}
        min={5}
        max={100}
        unit={['%', 'percent']}
        disabled={disabled}
        change={value => change({ ...lamp, on: true, level: value / 100 })}
      />
    </section>
  )
}

export function Sounds({
  robot,
  cfg,
  duck,
  locked,
  act,
  fail,
}: {
  robot: Flock
  cfg: Access
  duck: Duck | null
  locked: boolean
  act: Act
  fail: (e: unknown) => void
}) {
  const { muted, toggleAudio, targets, send, hush } = robot
  const [sound, setSound] = useState('greet')
  const [playing, setPlaying] = useState(false)
  const held = useRef(false)
  const loud = duck?.volume ?? null
  const still = locked || !duck || loud == null
  const [volume, change] = useHeld({ level: (loud ?? 0) / 100 }, still, values => act('volume', values))
  const riding = sound === 'wheee'
  useEffect(() => () => void (held.current = false), [])
  function play() {
    if (locked || playing) return
    setPlaying(true)
    window.setTimeout(() => setPlaying(false), 550)
    void act('sound', { name: sound })
  }
  async function ride() {
    if (locked || held.current) return
    held.current = true
    setPlaying(true)
    try {
      while (held.current) {
        await send('sound', { name: 'wheee', on: true }, ready)
        await new Promise(done => setTimeout(done, 110))
      }
      await send('sound', { name: 'wheee', on: false }, ready)
    } catch (e) {
      held.current = false
      fail(e)
    }
    hush()
    setPlaying(false)
  }
  const land = () => {
    held.current = false
  }
  return (
    <section class="section voice">
      <div class="section-head">
        <h2>Sounds</h2>
        {targets.some(d => d.mode === 'sim') && (
          <button class="text-btn" onClick={toggleAudio}>
            <Icon name={muted ? 'mute' : 'volume'} size={15} />
            {muted ? 'Unmute' : 'Mute'}
          </button>
        )}
      </div>
      <div class="sound-row">
        <label class="sound-choice">
          <Icon name="audio" />
          <span>{titleCase(sound)}</span>
          <Icon name="chevron" size={15} />
          <select
            aria-label="Voice-bank sound"
            value={sound}
            onChange={e => setSound(e.currentTarget.value)}
          >
            {cfg.sounds.map(key => (
              <option key={key} value={key}>
                {titleCase(key)}
              </option>
            ))}
          </select>
        </label>
        {riding ? (
          <button
            class={'play-btn hold ' + (playing ? 'held' : '')}
            disabled={locked}
            onContextMenu={e => e.preventDefault()}
            onPointerDown={e => {
              if (e.button !== 0) return
              e.currentTarget.setPointerCapture(e.pointerId)
              void ride()
            }}
            onPointerUp={land}
            onPointerCancel={land}
            onLostPointerCapture={land}
            onKeyDown={e => {
              if (![' ', 'Enter'].includes(e.key)) return
              e.preventDefault()
              if (!e.repeat) void ride()
            }}
            onKeyUp={land}
            onBlur={land}
          >
            <Icon name="audio" size={16} />
            Hold
          </button>
        ) : (
          <button class="play-btn" disabled={locked || playing} onClick={play}>
            {playing ? <Icon name="audio" size={16} /> : <span class="play-icon" />}Play
          </button>
        )}
      </div>
      {!cfg.guest && (
        <Slider
          label="Volume"
          value={Math.round(volume.level * 100)}
          min={0}
          max={100}
          unit={['%', 'percent']}
          disabled={still}
          change={level => change({ level: level / 100 })}
        />
      )}
    </section>
  )
}
