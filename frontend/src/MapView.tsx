import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'preact/hooks'
import type { TargetedPointerEvent } from 'preact'
import { api, ask, clever, err, type Access, type Duck, type Grid, type Row } from './api'
import type { Show } from './Controls'
import { Icon } from './icons'
import {
  ago,
  area,
  away,
  doing,
  explore,
  firm,
  fit,
  ground,
  lookAround,
  metres,
  naming,
  onMap,
  onScreen,
  outcome,
  roomy,
  whereabouts,
  zoomed,
  type Area,
  type Box,
  type Doing,
  type Goal,
  type Look,
} from './map'
import { calm } from './Gallery'
import { shell } from './Settings'
import { called, trips } from './trips'
import { canEnable, free, type Flock } from './useFlock'
import './map.css'

/** Draws some kinds of cells as one smooth shape: enlarged softly, and filled where they cover more than half. */
function shape(
  { cells, width }: Grid,
  [x0, y0, wide, tall]: number[],
  kinds: string,
  color: string,
  by: number,
) {
  const [small, large] = [document.createElement('canvas'), document.createElement('canvas')]
  ;[small.width, small.height, large.width, large.height] = [wide, tall, wide * by, tall * by]
  const dots = small.getContext('2d')!
  for (let y = 0; y < tall; y++)
    for (let x = 0; x < wide; x++) {
      const [col, row] = [x0 + x, y0 + tall - 1 - y]
      if (col >= 0 && col < width && row >= 0 && kinds.includes(cells[row * width + col] ?? '?'))
        dots.fillRect(x, y, 1, 1)
    }
  const pen = large.getContext('2d', { willReadFrequently: true })!
  pen.drawImage(small, 0, 0, large.width, large.height)
  const image = pen.getImageData(0, 0, large.width, large.height)
  for (let i = 3; i < image.data.length; i += 4) image.data[i] = (image.data[i] - 104) * 5
  pen.putImageData(image, 0, 0)
  pen.globalCompositeOperation = 'source-in'
  pen.fillStyle = color
  pen.fillRect(0, 0, large.width, large.height)
  return large
}

/** The floor and the walls. Its edges reach one cell further than what was seen, so that nothing is cut. */
function Drawing({
  grid,
  seen,
  look,
  box,
  name,
}: {
  grid: Grid
  seen: Area
  look: Look
  box: Box
  name: string
}) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const { res_m: res, origin } = grid
  const cols = Math.round((seen.right - seen.left) / res) + 2
  const rows = Math.round((seen.high - seen.low) / res) + 2
  const by = Math.max(2, Math.min(12, Math.floor(1500 / Math.max(cols, rows))))
  const { theme } = document.documentElement.dataset
  useLayoutEffect(() => {
    const pen = canvas.current!.getContext('2d')!
    pen.canvas.width = cols * by
    pen.canvas.height = rows * by
    const style = getComputedStyle(pen.canvas)
    const part = [
      Math.round((seen.left - origin[0]) / res) - 1,
      Math.round((seen.low - origin[1]) / res) - 1,
      cols,
      rows,
    ]
    pen.drawImage(shape(grid, part, '.#', style.getPropertyValue('--mint'), by), 0, 0)
    pen.drawImage(shape(grid, part, '#', style.getPropertyValue('--text'), by), 0, 0)
  }, [grid.cells, theme])
  const [x, y] = onScreen(look, box, seen.left - res, seen.high + res)
  return (
    <canvas
      ref={canvas}
      class="map-drawing"
      role="img"
      aria-label={`Map that ${name} drew`}
      style={{ transform: `translate(${x}px, ${y}px) scale(${(look.scale * res) / by})` }}
    />
  )
}

/** Where the map is looked at from, and how fingers, mouse and wheel change it. */
function useLook(whole: Look, box: Box) {
  const [own, setOwn] = useState<Look | null>(null)
  const look = own ?? whole
  const now = useRef({ look, box })
  now.current = { look, box }
  const flight = useRef(0)
  const fingers = useRef(new Map<number, [number, number]>())
  /** The press became a drag, so letting go chooses nothing. */
  const dragged = useRef(false)
  const move = (next: Look) => {
    cancelAnimationFrame(flight.current)
    setOwn(next)
  }
  function fly(to: Look, done?: () => void) {
    cancelAnimationFrame(flight.current)
    const from = now.current.look
    const began = performance.now()
    const step = (time: number) => {
      const t = calm() ? 1 : Math.min(1, (time - began) / 260)
      const e = 1 - (1 - t) ** 3
      const mix = (key: keyof Look) => from[key] + (to[key] - from[key]) * e
      setOwn({ x: mix('x'), y: mix('y'), scale: mix('scale') })
      if (t < 1) flight.current = requestAnimationFrame(step)
      else done?.()
    }
    flight.current = requestAnimationFrame(step)
  }
  useEffect(() => () => cancelAnimationFrame(flight.current), [])
  const at = (e: PointerEvent | WheelEvent): [number, number] => {
    const { left, top } = (e.currentTarget as Element).getBoundingClientRect()
    return [e.clientX - left, e.clientY - top]
  }
  return {
    look,
    own: !!own,
    dragged,
    move,
    fly,
    whole: () => fly(whole, () => setOwn(null)),
    down(e: TargetedPointerEvent<HTMLElement>) {
      if (e.button || beside(e)) return
      if (!fingers.current.size) dragged.current = false
      fingers.current.set(e.pointerId, at(e))
    },
    drag(e: TargetedPointerEvent<HTMLElement>) {
      const before = fingers.current.get(e.pointerId)
      if (!before) return
      const [x, y] = at(e)
      const [dx, dy] = [x - before[0], y - before[1]]
      // A finger that taps moves a little too.
      if (!dragged.current && Math.hypot(dx, dy) < 7) return
      dragged.current = true
      e.currentTarget.setPointerCapture(e.pointerId)
      const other = [...fingers.current].find(([id]) => id !== e.pointerId)?.[1]
      fingers.current.set(e.pointerId, [x, y])
      const { look, box } = now.current
      const slid = (part: number) => ({
        ...look,
        x: look.x - (dx * part) / look.scale,
        y: look.y + (dy * part) / look.scale,
      })
      if (!other) return move(slid(1))
      const apart = (p: number[]) => Math.max(1, Math.hypot(p[0] - other[0], p[1] - other[1]))
      move(zoomed(slid(0.5), box, apart([x, y]) / apart(before), (x + other[0]) / 2, (y + other[1]) / 2))
    },
    up: (e: PointerEvent) => void fingers.current.delete(e.pointerId),
    wheel(e: WheelEvent) {
      e.preventDefault()
      const { look, box } = now.current
      move(zoomed(look, box, Math.exp(-e.deltaY * (e.ctrlKey ? 0.01 : 0.002)), ...at(e)))
    },
  }
}

/** How a trip went is only in the activity log. Somebody who sent the duck off wants to hear it. */
function useOutcome({ name, control }: Duck, readable: boolean, notify: (text: string) => void) {
  const step = control.combo?.steps[control.combo.at] ?? ''
  const trip = [explore, lookAround].includes(step) || step.startsWith('go to')
  const under = useRef(false)
  useEffect(() => {
    if (trip) under.current = true
    else if (under.current) {
      under.current = false
      if (control.paused || !readable) return
      void api<{ rows: Row[] }>('log')
        .then(({ rows }) => {
          const last = rows.filter(r => r.duck === name && ['drive', 'warning'].includes(r.kind)).pop()
          if (last) notify(outcome(last.text))
        })
        .catch(() => {})
    }
  }, [trip])
}

type Shared = { duck: Duck; robot: Flock; notify: (text: string) => void }

/** Before anything else, the duck has to see the room. */
export const looksFirst = (kind: Doing['kind']) => ['lost', 'empty', 'new'].includes(kind)

/** What the duck does on its map right now, and the one thing to do about it. */
export function Now({ duck, robot, notify }: Shared) {
  const { kind, title, detail } = doing(duck, robot.grids[duck.id])
  const { lookAround, end } = trips(duck, robot, notify)
  const { combo } = duck.control
  return (
    <div class="map-now">
      <div role="status">
        <b>{title}</b>
        {detail && <span>{detail}</span>}
      </div>
      {combo && ['going', 'looking'].includes(kind) ? (
        <button class="secondary" onClick={end}>
          End
        </button>
      ) : (
        looksFirst(kind) && (
          <button class="primary" disabled={!free(duck)} onClick={() => void lookAround()}>
            Let it look around
          </button>
        )
      )}
    </div>
  )
}

const focus = (el: HTMLElement | null) => el?.focus()

/** The press was on what floats over the map. What was pressed may be gone from the page by now, its path is not. */
const beside = (e: Event) =>
  e.composedPath().some(el => el instanceof Element && el.matches('.map-foot, .map-card'))

/** The spot that was chosen, and what can be done with it. */
function GoalCard({
  duck,
  robot,
  notify,
  cfg,
  goal,
  low,
  tight,
  show,
}: Shared & { cfg: Access; goal: Goal; low: boolean; tight: boolean; show: Show }) {
  const grid = robot.grids[duck.id]
  const [name, setName] = useState<string | null>(null)
  const [asking, setAsking] = useState(false)
  const { control, name: who, games } = duck
  const places = duck.map?.places ?? []
  // Only an agent can name a spot, and the built-in commands of the demo are none.
  const agent = clever(cfg)
  const named = name && places.find(p => p.name.toLowerCase() === name.trim().toLowerCase())
  useEffect(() => {
    if (asking && named) {
      setAsking(false)
      setName(null)
      robot.aim({ ...named, kind: 'place' })
      notify('Named ' + named.name)
    }
  }, [asking, named])
  async function giveName(e: Event) {
    e.preventDefault()
    if (!name?.trim() || asking) return
    setAsking(true)
    try {
      await ask(naming(goal, name.trim(), who), robot.peer.current, false, () => {})
      // The map says whether it worked, a moment after the agent does.
      await new Promise(go => setTimeout(go, 1500))
      setAsking(was => {
        if (was) notify('The agent did not name it. Its answer is in Talk.')
        return false
      })
    } catch (e) {
      setAsking(false)
      notify(err(e))
    }
  }
  const send = `Send ${who} ${goal.kind === 'spot' ? 'here' : 'there'}`
  const off = canEnable(robot.guest)(duck)
  const wait = games.length
    ? 'End the game first.'
    : control.combo
      ? 'It is busy. Send it when it is done.'
      : control.blocked
        ? control.blocked + '.'
        : control.busy
          ? robot.guest
            ? 'Somebody else has the controls.'
            : 'Another of your screens has the controls. Take over first.'
          : ''
  const facts = [goal.last && 'Seen ' + ago(Date.now() / 1000 - goal.last), away(duck, grid, goal)].filter(
    Boolean,
  )
  return (
    <section class={'map-card' + (low ? ' low' : '')} aria-label="Send it there">
      <div class="map-card-head">
        <div>
          <b>{goal.kind === 'spot' ? 'This spot' : called(goal).replace(/^the /, 'The ')}</b>
          <small>{(low ? facts.slice(0, 1) : facts).join(' · ')}</small>
        </div>
        <button class="icon" aria-label="Close" onClick={() => robot.aim(null)}>
          <Icon name="close" size={18} />
        </button>
      </div>
      {goal.kind === 'spot' && grid && ground(grid, goal.x, goal.y) && (
        <p>{ground(grid, goal.x, goal.y)}</p>
      )}
      {name !== null ? (
        <form class="map-name" onSubmit={giveName}>
          <input
            class="search"
            aria-label="Name of this spot"
            placeholder="Kitchen door"
            maxLength={40}
            value={name}
            disabled={asking}
            ref={focus}
            onInput={e => setName(e.currentTarget.value.replace(/["“”]/g, ''))}
          />
          <button class="primary" disabled={asking || !name.trim()}>
            {asking ? 'Asking…' : 'Save'}
          </button>
        </form>
      ) : off ? (
        <>
          {!low && (
            <p>
              {control.busy
                ? (robot.guest ? 'The owner' : control.holder) +
                  ' has the controls. Take over, and the duck stops first.'
                : duck.mode === 'robot'
                  ? 'Controls are off. A real duck moves only after you enable them.'
                  : 'Controls paused. Nothing moves until you go on.'}
            </p>
          )}
          <button
            class="primary"
            onClick={() => {
              if (duck.mode === 'robot') show('arm')
              else void robot.send('arm', {}, d => d.id === duck.id).catch(e => notify(err(e)))
            }}
          >
            {control.busy ? 'Take over' : duck.mode === 'robot' ? 'Enable controls' : 'Resume'}
          </button>
        </>
      ) : (
        <>
          {wait && <p>{wait}</p>}
          <div class="map-card-acts">
            <button
              class="primary"
              aria-label={send}
              disabled={!free(duck)}
              onClick={() => void trips(duck, robot, notify).go(goal)}
            >
              {tight ? 'Send' : send}
            </button>
            {agent && goal.kind !== 'place' && (
              <button class="secondary" onClick={() => setName('')}>
                Name it
              </button>
            )}
          </div>
        </>
      )}
    </section>
  )
}

const mark = { spot: 'pin', place: 'pin', thing: 'eye' } as const

export function MapView({ duck, robot, notify, cfg, show }: Shared & { cfg: Access; show: Show }) {
  const frame = useRef<HTMLDivElement>(null)
  const [box, setBox] = useState<Box>({ width: 0, height: 0 })
  const grid = robot.grids[duck.id]
  const { goal, aim } = robot
  const { places = [], sightings = [], route = [] } = duck.map ?? {}
  useOutcome(duck, robot.may('log'), notify)
  useLayoutEffect(() => {
    const el = frame.current!
    const measure = () => setBox({ width: el.clientWidth, height: el.clientHeight })
    const watcher = new ResizeObserver(measure)
    watcher.observe(el)
    measure()
    return () => watcher.disconnect()
  }, [])
  const here = whereabouts(duck, grid)
  const seen = useMemo(() => (grid ? area(grid) : null), [grid?.cells])
  // Above are the views, below is the ruler, and on a wide screen the small picture is in the corner. A low map has no
  // ruler, and the zoom is beside it.
  const low = box.height < 300
  const wide = box.width > 760
  const whole = useMemo(
    () =>
      fit(seen ?? { left: -1, right: 1, low: -1, high: 1 }, box, [
        low ? 54 : 62,
        wide ? 274 : low ? 112 : 16,
        low ? 12 : 58,
        wide ? 40 : 16,
      ]),
    [seen, box],
  )
  const view = useLook(whole, box)
  const { look } = view
  useEffect(() => {
    // Not passive, or the page would zoom along.
    const el = frame.current!
    el.addEventListener('wheel', view.wheel, { passive: false })
    return () => el.removeEventListener('wheel', view.wheel)
  }, [])
  // A Stop, another duck and leaving the map all mean that nobody goes there now.
  useEffect(() => () => aim(null), [duck.id])
  useEffect(() => {
    if (duck.control.paused) aim(null)
  }, [duck.control.paused])
  useEffect(() => {
    if (!goal) return
    // The card may lie over what was chosen.
    const [x, y] = onScreen(look, box, goal.x, goal.y)
    const card = frame.current!.querySelector<HTMLElement>('.map-card')
    const [right, bottom] = [box.width - 28, (card?.offsetTop ?? box.height) - 18]
    const [dx, dy] = [
      Math.max(28, Math.min(right, x)) - x,
      Math.max(Math.min(low ? 28 : 84, bottom), Math.min(bottom, y)) - y,
    ]
    if (dx || dy) view.fly({ ...look, x: look.x - dx / look.scale, y: look.y + dy / look.scale })
    const escape = (e: KeyboardEvent) => {
      if (e.key !== 'Escape' || document.querySelector('.page-question:not([hidden])')) return
      e.stopPropagation()
      aim(null)
    }
    window.addEventListener('keydown', escape, true)
    return () => window.removeEventListener('keydown', escape, true)
  }, [goal])

  const at = (x: number, y: number) => onScreen(look, box, x, y)
  const chosen = ({ x, y }: { x: number; y: number }) => goal?.x === x && goal.y === y
  const goals: Goal[] = [
    ...places.map(p => ({ ...p, kind: 'place' as const })),
    ...sightings
      .filter(s => s.label !== 'obstacle' && firm(s))
      .sort((a, b) => b.last - a.last)
      .map(({ label, ...s }) => ({ ...s, name: label, kind: 'thing' as const })),
  ].sort((a, b) => Number(chosen(b)) - Number(chosen(a)))
  // The duck's own name comes first, then what was chosen, the places, and what it saw last.
  const [, ...labelled] = roomy([
    { at: here ? at(here.x, here.y) : [-99, -99], text: '' },
    ...goals.map(g => ({ at: at(g.x, g.y), text: g.name, over: g.kind === 'place' || chosen(g) })),
  ])
  const end = route.at(-1)
  const [ruler] = [5, 2, 1, 0.5].filter(m => m * look.scale < 130)
  // The duck glides from one reading to the next, but not when the map itself moves.
  const steady = useRef(look)
  const glides = steady.current === look
  useEffect(() => void (steady.current = look))
  const { kind } = doing(duck, grid)
  return (
    <div
      class="map-view"
      ref={frame}
      onPointerDown={view.down}
      onPointerMove={view.drag}
      onPointerUp={view.up}
      onPointerCancel={view.up}
      onClickCapture={e => {
        if (view.dragged.current && !beside(e)) e.stopPropagation()
      }}
      onClick={e => {
        if (!grid || !seen || beside(e)) return
        const { left, top } = e.currentTarget.getBoundingClientRect()
        const [px, py] = [e.clientX - left, e.clientY - top]
        // On a small map the marks lie close together. The nearest one was meant, and not the one that is on top.
        const [near] = goals
          .map(g => ({ g, off: Math.hypot(at(g.x, g.y)[0] - px, at(g.x, g.y)[1] - py) }))
          .filter(({ off }) => off < 24)
          .sort((a, b) => a.off - b.off)
        const [x, y] = onMap(look, box, px, py)
        aim(near?.g ?? { x, y, name: '', kind: 'spot' })
      }}
    >
      {grid && seen && <Drawing grid={grid} seen={seen} look={look} box={box} name={duck.name} />}
      <svg class="map-lines" aria-hidden="true">
        {route.length > 1 && <polyline points={route.map(([x, y]) => at(x, y).join()).join(' ')} />}
        {end && <circle cx={at(end[0], end[1])[0]} cy={at(end[0], end[1])[1]} r="6" />}
        {sightings
          .filter(s => s.label === 'obstacle')
          .map((s, i) => {
            const [x, y] = at(s.x, s.y)
            return <path key={i} d={`M${x - 4} ${y - 4}l8 8m0-8-8 8`} />
          })}
      </svg>
      {here && (
        <span
          class="map-duck"
          role="img"
          aria-label={duck.name + ' is here'}
          style={{
            transform: `translate(${at(here.x, here.y).join('px, ')}px)`,
            transition: glides ? undefined : 'none',
          }}
        >
          <svg
            width="76"
            height="76"
            viewBox="-38 -38 76 76"
            style={{ transform: `rotate(${-here.yaw}rad)` }}
          >
            <path class="map-gaze" d="M0 0 34-17A38 38 0 0 1 34 17Z" />
            <path class="map-beak" d="M9-8 21 0 9 8Z" />
            <circle class="map-shell" r="12" fill={shell(duck)} />
          </svg>
        </span>
      )}
      {goals.map((g, i) => (
        <button
          key={g.kind + g.name + g.x + g.y}
          class={'map-mark ' + g.kind + (chosen(g) ? ' chosen' : '')}
          style={{ transform: `translate(${at(g.x, g.y).join('px, ')}px)` }}
          aria-label={[g.name, g.last && 'seen ' + ago(Date.now() / 1000 - g.last), away(duck, grid, g)]
            .filter(Boolean)
            .join(', ')}
          aria-pressed={chosen(g)}
          onClick={e => {
            // A key has no spot. Everything else goes on to the map.
            if (e.detail) return
            e.stopPropagation()
            aim(g)
          }}
        >
          <i>
            {(chosen(g) || g.kind === 'thing') && <Icon name={mark[g.kind]} size={chosen(g) ? 18 : 13} />}
          </i>
          {(labelled[i] || chosen(g)) && <span>{g.name}</span>}
        </button>
      ))}
      {goal?.kind === 'spot' && (
        <span
          class="map-mark spot chosen"
          style={{ transform: `translate(${at(goal.x, goal.y).join('px, ')}px)` }}
        >
          <i>
            <Icon name="pin" size={18} />
          </i>
        </span>
      )}
      <div class="map-foot">
        {grid && seen && ruler && !low && (
          <span class="map-ruler" style={{ width: ruler * look.scale + 'px' }}>
            {metres(ruler).replace('.0', '')}
          </span>
        )}
        {!goal &&
          (kind === 'here' ? (
            <p class="map-hint">Tap the map to send {duck.name} there</p>
          ) : (
            <Now duck={duck} robot={robot} notify={notify} />
          ))}
        {grid && seen && (
          <div class="map-zoom">
            {view.own && (
              <button aria-label="Show the whole map" title="Show the whole map" onClick={view.whole}>
                <Icon name="reset" size={18} />
              </button>
            )}
            <button
              aria-label="Zoom out"
              title="Zoom out"
              onClick={() => view.fly(zoomed(look, box, 1 / 1.5))}
            >
              <Icon name="minus" size={18} />
            </button>
            <button aria-label="Zoom in" title="Zoom in" onClick={() => view.fly(zoomed(look, box, 1.5))}>
              <Icon name="plus" size={18} />
            </button>
          </div>
        )}
      </div>
      {goal && (
        <GoalCard
          key={goal.x + ' ' + goal.y}
          duck={duck}
          robot={robot}
          notify={notify}
          cfg={cfg}
          goal={goal}
          low={low}
          tight={low && box.width < 340}
          show={show}
        />
      )}
    </div>
  )
}
