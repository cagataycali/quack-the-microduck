import type { TargetedPointerEvent } from 'preact'
import { useEffect, useRef, useState } from 'preact/hooks'
import { api, titleCase, can, type Access, type Duck, type Reach } from './api'
import { Icon } from './icons'
import { Switch } from './parts'
import { ready, type Flock } from './useFlock'

/** What a person set stays on screen until the duck has it, however slow the way there is. Otherwise a slider
 *  jumps back, and the next one of its group sends the old value along. */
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
  // A finger that comes down on a slider may only want to scroll the panel. The browser sets the slider at once, so
  // the duck hears of it when the finger has moved to the side, or has left again without scrolling.
  const finger = useRef<{ x: number; from: number; wants: number | null; slides: boolean } | null>(null)
  function lift(e: TargetedPointerEvent<HTMLInputElement>, kept: boolean) {
    const now = finger.current
    finger.current = null
    if (!now || now.slides) return
    if (kept && now.wants != null) change(now.wants)
    else e.currentTarget.valueAsNumber = now.from
  }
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
        onPointerDown={e => {
          if (e.pointerType === 'touch' && e.isPrimary)
            finger.current = { x: e.clientX, from: value, wants: null, slides: false }
        }}
        onPointerMove={e => {
          const now = finger.current
          if (!now || now.slides || Math.abs(e.clientX - now.x) < 8) return
          now.slides = true
          if (now.wants != null) change(now.wants)
        }}
        onPointerUp={e => lift(e, true)}
        onPointerCancel={e => lift(e, false)}
        onInput={e => {
          const wants = e.currentTarget.valueAsNumber
          if (finger.current && !finger.current.slides) finger.current.wants = wants
          else change(wants)
        }}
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

/** How far a value is from its rest, as a share of the way it can go to that side. */
const share = (value: number, [low, high]: [number, number]) =>
  value < 0 ? -value / low : value / high || 0
const back = (part: number, [low, high]: [number, number]) =>
  Math.round(part < 0 ? -part * low : part * high)

/** A field to pull a knob in, two values at once. Rest is in the middle.
 *  A finger has to take the knob or tap a place: one that slides over the field scrolls the panel instead. */
function Field({
  at,
  hint,
  disabled,
  change,
}: {
  /** Shares of the way to the edges, right and down. */
  at: [number, number]
  hint: string
  disabled: boolean
  change: (right: number, down: number) => void
}) {
  const field = useRef<HTMLDivElement>(null)
  const [pull, setPull] = useState<{ id: number; at: [number, number] } | null>(null)
  function place(e: MouseEvent): [number, number] {
    const { x, y, width, height } = field.current!.getBoundingClientRect()
    // The knob, 44 pixels wide, stays inside.
    const part = (from: number, size: number) =>
      Math.max(-1, Math.min(1, (from - size / 2) / (size / 2 - 24)))
    return [part(e.clientX - x, width), part(e.clientY - y, height)]
  }
  function go(e: MouseEvent, id?: number) {
    if (disabled) return
    const next = place(e)
    if (id != null) setPull({ id, at: next })
    change(...next)
  }
  function take(e: TargetedPointerEvent<HTMLDivElement>) {
    if (e.button !== 0 || disabled || pull) return
    if (e.pointerType !== 'mouse' && !(e.target as Element).closest('.knob')) return
    e.currentTarget.setPointerCapture(e.pointerId)
    go(e, e.pointerId)
  }
  const drop = (e: PointerEvent) => e.pointerId === pull?.id && setPull(null)
  const [right, down] = (!disabled && pull?.at) || at
  return (
    <div
      class={'field-pad' + (disabled ? ' off' : '') + (pull ? ' held' : '')}
      ref={field}
      // The same is under "Exact values", for a keyboard and a screen reader too.
      aria-hidden="true"
      title={hint}
      onClick={go}
      onPointerDown={take}
      onPointerMove={e => e.pointerId === pull?.id && go(e, e.pointerId)}
      onPointerUp={drop}
      onPointerCancel={drop}
      onLostPointerCapture={drop}
    >
      <i
        class="knob"
        style={{
          left: `calc(24px + (100% - 48px) * ${(right + 1) / 2})`,
          top: `calc(24px + (100% - 48px) * ${(down + 1) / 2})`,
        }}
      />
    </div>
  )
}

/** Where the head looks and how the body stands: a field for each, and every value by itself below. */
export function Pose({
  duck,
  reach,
  disabled,
  walking,
  act,
  fail,
}: {
  duck: Duck | null
  reach: Reach
  disabled: boolean
  walking: boolean
  act: Act
  fail: (e: unknown) => void
}) {
  const seen = useRef({ yaw: 0, pitch: 0, roll: 0, neck: 0 })
  if (duck?.head && !duck.control.effect) {
    const [neck, pitch, yaw, roll] = duck.head
    seen.current = {
      yaw: round(yaw, reach.head.yaw),
      pitch: round(pitch, reach.head.pitch),
      roll: round(roll, reach.head.roll),
      neck: round(neck, reach.head.neck),
    }
  }
  const [rate, setRate] = useState('')
  const [head, look] = useHeld(seen.current, disabled, values =>
    act('head', { ...values, ...(rate && { alpha: Number(rate) }) }),
  )
  const { height = 0, roll = 0, pitch = 0, open = 0 } = duck?.stance ?? {}
  const still = disabled || duck?.seat === true || walking
  const [body, stand] = useHeld({ height, roll, pitch }, still, values => act('pose', values))
  const [beak, move] = useHeld({ level: open }, disabled, values => act('mouth', values))
  // Left and up read as positive on screen, the opposite of the joints, except the tilt.
  const mirrored = ([low, high]: [number, number]): [number, number] => [-high, -low]
  const { yaw } = reach.head
  return (
    <section class="section pose">
      <div class="fields">
        <div>
          <div class="section-head">
            <h2>Head</h2>
            <button
              class="text-btn"
              disabled={disabled}
              onClick={() => look({ yaw: 0, pitch: 0, roll: 0, neck: 0 })}
            >
              Center
            </button>
          </div>
          <Field
            at={[share(-head.yaw, mirrored(yaw)), share(head.pitch, reach.head.pitch)]}
            hint="Pull to look around"
            disabled={disabled}
            change={(right, down) =>
              look({ ...head, yaw: -back(right, mirrored(yaw)), pitch: back(down, reach.head.pitch) })
            }
          />
        </div>
        <div>
          <div class="section-head">
            <h2>Body</h2>
            <button
              class="text-btn"
              disabled={disabled}
              onClick={() => {
                if (!still) stand({ height: 0, roll: 0, pitch: 0 })
                move({ level: 0 })
              }}
            >
              Straighten
            </button>
          </div>
          <Field
            at={[share(body.roll, reach.body.roll), -share(body.height, reach.body.height)]}
            hint="Pull to crouch and lean"
            disabled={still}
            change={(right, down) =>
              stand({ ...body, roll: back(right, reach.body.roll), height: back(-down, reach.body.height) })
            }
          />
        </div>
      </div>
      {duck?.glances != null && (
        <Switch
          label="Glances around while idle"
          on={duck.glances}
          change={glances => void api('idle/' + duck.id, { glances }, 'PUT').catch(fail)}
        />
      )}
      <details>
        <summary>
          Exact values
          <Icon name="chevron" size={16} />
        </summary>
        {(
          [
            ['yaw', 'Turn', 'Head turn'],
            ['pitch', 'Nod', 'Head nod'],
            ['roll', 'Tilt', 'Head tilt'],
            ['neck', 'Neck', 'Neck'],
          ] as const
        ).map(([axis, label, name]) => {
          const turn = axis === 'roll' ? 1 : -1
          const [low, high] = turn === 1 ? reach.head[axis] : mirrored(reach.head[axis])
          return (
            <Slider
              key={axis}
              label={label}
              name={name}
              value={turn * head[axis]}
              shown={head[axis]}
              min={low}
              max={high}
              unit={degrees}
              disabled={disabled}
              change={value => look({ ...head, [axis]: turn * value })}
            />
          )
        })}
        {(
          [
            ['height', 'Height', 'Body height', [' mm', 'millimetres']],
            ['roll', 'Side', 'Lean to the side', degrees],
            ['pitch', 'Front', 'Lean to the front', degrees],
          ] as const
        ).map(([axis, label, name, unit]) => (
          <Slider
            key={axis}
            label={label}
            name={name}
            value={body[axis]}
            min={reach.body[axis][0]}
            max={reach.body[axis][1]}
            unit={unit as [string, string]}
            disabled={still}
            change={value => stand({ ...body, [axis]: value })}
          />
        ))}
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
        {duck?.mode === 'robot' && (
          <label class="field">
            How quickly the head follows
            <select value={rate} onChange={e => setRate(e.currentTarget.value)}>
              <option value="">As the duck likes</option>
              <option value="0.1">Smoothly</option>
              <option value="0.4">Quickly</option>
              <option value="1">At once</option>
            </select>
          </label>
        )}
      </details>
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
          <select aria-label="Sound" value={sound} onChange={e => setSound(e.currentTarget.value)}>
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
      {can(cfg, 'photos') && (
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
