import type { ComponentChildren, TargetedPointerEvent } from 'preact'
import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { Icon, type IconName } from './icons'
import { shape } from './push'
import { directions, editing, held, type Hold } from './useDrive'

const looks: Record<string, [icon: IconName, rotate: number, flip?: boolean]> = {
  q: ['turn', 0],
  w: ['up', 0],
  e: ['turn', 0, true],
  a: ['up', -90],
  s: ['up', 180],
  d: ['up', 90],
}

/** How many pixels beside a button a finger may drift before it has left it. */
const OFF = 44

/** A button that drives while it is held, by a finger, the mouse or Space and Enter. */
export function HoldKey({
  name,
  hold,
  disabled,
  children,
}: {
  name: (typeof directions)[number][0]
  hold: Hold
  disabled: boolean
  children?: ComponentChildren
}) {
  const label = directions.find(([key]) => key === name)![1]
  const [icon, rotate, flip] = looks[name]
  return (
    <button
      type="button"
      class={'pad-key ' + (hold.active.includes(name) ? 'held' : '')}
      disabled={disabled}
      title={label + ' · hold ' + name.toUpperCase()}
      aria-label={label}
      onContextMenu={e => e.preventDefault()}
      onPointerDown={e => {
        if (e.button !== 0) return
        e.preventDefault()
        if (editing()) e.currentTarget.focus({ preventScroll: true })
        e.currentTarget.setPointerCapture(e.pointerId)
        hold.down(name)
      }}
      onPointerMove={e => {
        // A finger that slid away has left the button, though the button still hears of it.
        if (!hold.active.includes(name) || !e.currentTarget.hasPointerCapture(e.pointerId)) return
        const { left, right, top, bottom } = e.currentTarget.getBoundingClientRect()
        const off = Math.max(left - e.clientX, e.clientX - right, top - e.clientY, e.clientY - bottom)
        if (off > OFF) hold.up(name)
      }}
      onPointerUp={() => hold.up(name)}
      onPointerCancel={hold.release}
      onLostPointerCapture={() => hold.up(name)}
      onKeyDown={e => {
        if ([' ', 'Enter'].includes(e.key)) {
          e.preventDefault()
          if (!e.repeat && !e.isComposing) hold.down(name)
        }
      }}
      onKeyUp={e => {
        if ([' ', 'Enter'].includes(e.key)) hold.up(name)
      }}
      onBlur={() => hold.up(name)}
    >
      <Icon name={icon} size={22} flip={flip} rotate={rotate} />
      {children}
    </button>
  )
}

/** Where a finger may be, in shares of the way from the middle to the rim, before it has left the stick. */
const FAR = 2.2

/** One round stick for a thumb: up and down walk, the sides turn, and letting go stands still.
 *
 *  Everything that ends the hold goes through `hold.release`, and the finger that is still down is then nothing:
 *  only a new one takes the stick. The finger lifts, the system takes it, it slides far away, a second one comes
 *  down anywhere, the page turns or changes its size, or whatever useDrive.ts watches for. */
export function Stick({ hold, disabled, says }: { hold: Hold; disabled: boolean; says?: string }) {
  const plate = useRef<HTMLDivElement>(null)
  const [at, setAt] = useState<[number, number]>([0, 0])
  const finger = useRef<number | null>(null)
  const { release } = hold
  const on = hold.active.includes('thumb')

  useLayoutEffect(() => release, [release])
  useEffect(() => {
    const turned = () => held.has('thumb') && release()
    window.addEventListener('resize', turned)
    return () => window.removeEventListener('resize', turned)
  }, [release])

  /** The place of the finger in shares of the way to the rim, right and up. The panel may still be sliding in. */
  function place(e: PointerEvent): [number, number] {
    const { x, y, width, height } = plate.current!.getBoundingClientRect()
    // The knob is 42 % of the plate, and stays inside it.
    const reach = width * 0.27
    return [(e.clientX - x - width / 2) / reach, (y + height / 2 - e.clientY) / reach]
  }
  function show([right, up]: [number, number]) {
    const over = Math.max(1, Math.hypot(right, up))
    setAt([right / over, up / over])
  }
  function take(e: TargetedPointerEvent<HTMLDivElement>) {
    if (e.button !== 0 || disabled || held.has('thumb')) return
    e.preventDefault()
    const el = e.currentTarget
    if (editing()) el.focus({ preventScroll: true })
    el.setPointerCapture(e.pointerId)
    const id = e.pointerId
    finger.current = id
    const where = place(e)
    const [right, up] = shape(...where)
    show(where)
    hold.grip(up, -right, () => el.isConnected && el.hasPointerCapture(id))
  }
  function move(e: PointerEvent) {
    if (e.pointerId !== finger.current || !held.has('thumb')) return
    const where = place(e)
    if (Math.hypot(...where) > FAR) return release()
    const [right, up] = shape(...where)
    show(where)
    hold.push(up, -right)
  }
  function drop(e: PointerEvent) {
    if (e.pointerId !== finger.current) return
    finger.current = null
    hold.up('thumb')
  }
  return (
    <div
      class={'stick' + (on ? ' held' : '') + (disabled ? ' off' : '')}
      ref={plate}
      tabIndex={-1}
      role="img"
      aria-label={says || 'Stick. Push to walk and turn, let go to stop'}
      onContextMenu={e => e.preventDefault()}
      onPointerDown={take}
      onPointerMove={move}
      onPointerUp={drop}
      onPointerCancel={drop}
      onLostPointerCapture={drop}
    >
      {(['w', 'e', 's', 'q'] as const).map(name => {
        const [icon, rotate, flip] = looks[name]
        return (
          <span class={'way ' + name} key={name}>
            <Icon name={icon} size={20} flip={flip} rotate={rotate} />
          </span>
        )
      })}
      <i
        class="knob"
        style={on ? { transform: `translate(${at[0] * 64}%, ${-at[1] * 64}%)` } : undefined}
      />
    </div>
  )
}

/** One thumb drives. What a second finger wants is not clear, so it ends the walk, wherever it comes down. */
export function useOneFinger({ release }: Hold) {
  const first = useRef<number | null>(null)
  const second = useRef<number | null>(null)
  useEffect(() => {
    const down = (e: PointerEvent) => {
      second.current = null
      if (first.current == null || first.current === e.pointerId || !held.size) return
      second.current = e.pointerId
      release()
    }
    const gone = (e: PointerEvent) => {
      if (e.pointerId === first.current) first.current = null
    }
    window.addEventListener('pointerdown', down, true)
    window.addEventListener('pointerup', gone, true)
    window.addEventListener('pointercancel', gone, true)
    return () => {
      window.removeEventListener('pointerdown', down, true)
      window.removeEventListener('pointerup', gone, true)
      window.removeEventListener('pointercancel', gone, true)
    }
  }, [release])
  /** For what holds the stick and the buttons: the second finger ends the walk and does not take over. */
  return (e: PointerEvent) => {
    if (second.current === e.pointerId) e.stopPropagation()
    else first.current = e.pointerId
  }
}
