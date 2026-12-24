import { useCallback, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { canWalk, type Flock } from './useFlock'

export const directions = [
  ['q', 'Turn left'],
  ['w', 'Forward'],
  ['e', 'Turn right'],
  ['a', 'Step left'],
  ['s', 'Backward'],
  ['d', 'Step right'],
] as const

const alias: Record<string, string> = { arrowup: 'w', arrowdown: 's', arrowleft: 'q', arrowright: 'e' }
const stickValue = (v = 0) => (Math.abs(v) < 0.15 ? 0 : -v)
const limit = (v: number) => Math.max(-1, Math.min(1, v))
const ticking = (el: EventTarget | null) => el instanceof HTMLInputElement && el.type === 'checkbox'
const typing = (el: EventTarget | null) =>
  el instanceof HTMLElement &&
  !ticking(el) &&
  (el.isContentEditable ||
    !!el.closest(
      'input,textarea,select,[contenteditable],[role="textbox"],[role="searchbox"],[role="combobox"],[role="spinbutton"]',
    ))

export function editing(event?: Event) {
  if (event?.composedPath().some(typing)) return true
  let active = document.activeElement
  while (active) {
    if (typing(active)) return true
    active = active.shadowRoot?.activeElement ?? null
  }
  return document.designMode === 'on'
}

/** The keys, buttons and sticks that drive right now. A gamepad's stick is "stick", the one on the screen "thumb". */
export const held = new Set<string>()

export type Hold = ReturnType<typeof useDrive>

/** Driving by key, button and stick. Stop is not in here: it has to work where nothing drives. See useStop. */
export function useDrive(robot: Flock, enabled: boolean, keys: boolean, speed: number, camera: boolean) {
  const [active, setActive] = useState<string[]>([])
  const interval = useRef<number | undefined>(undefined)
  const stick = useRef({ x: 0, y: 0, turn: 0 })
  const centered = useRef(false)
  // Counts only while "thumb" is held, so what is left of an old push can never drive.
  const thumb = useRef({ x: 0, turn: 0, there: (): boolean => false })
  const walking = useRef(false)

  const epoch = robot.targets.map(d => d.id + d.control.epoch).join(' ')
  const release = useCallback(() => {
    if (interval.current != null) {
      clearInterval(interval.current)
      interval.current = undefined
      void robot.send('release', {}, undefined, false).catch(() => {})
    }
    centered.current = false
    walking.current = false
    stick.current = { x: 0, y: 0, turn: 0 }
    held.clear()
    setActive(old => (old.length ? [] : old))
  }, [robot.send])

  const tick = useCallback(() => {
    if (document.hidden || editing() || !held.size) return release()
    const push = held.has('thumb') ? thumb.current : null
    // A finger that the browser forgot to report as gone is no finger.
    if (push && !push.there()) return release()
    const has = (k: string) => Number(held.has(k))
    const x = limit(has('w') - has('s') + stick.current.x + (push?.x ?? 0))
    const y = limit(has('a') - has('d') + stick.current.y)
    const turn = limit(has('q') - has('e') + stick.current.turn + (push?.turn ?? 0))
    if (push && !x && !y && !turn) {
      // The thumb rests in the middle: the duck stands, and the finger may go on from there.
      if (walking.current) void robot.send('release', {}, undefined, false).catch(() => {})
      walking.current = false
      return
    }
    walking.current = true
    void robot.send('drive', { x, y, turn, speed, camera }, canWalk, false).catch(release)
  }, [robot.send, speed, camera, release])

  const down = useCallback(
    (key: string) => {
      if (!enabled || document.hidden || editing() || held.has(key)) return
      held.add(key)
      setActive([...held])
      if (interval.current != null) return
      // The first packet goes last: what it finds may end the hold, and with it the clock.
      interval.current = window.setInterval(tick, 100)
      tick()
    },
    [enabled, tick],
  )

  const up = useCallback(
    (key: string) => {
      if (!held.delete(key)) return
      if (held.size === 0) release()
      else setActive([...held])
    },
    [release],
  )

  /** A finger takes the stick on the screen. `there` says whether it still is on it. */
  const grip = useCallback(
    (x: number, turn: number, there: () => boolean) => {
      if (held.has('thumb')) return
      thumb.current = { x, turn, there }
      down('thumb')
    },
    [down],
  )
  /** The finger moves on. After anything ended the hold this does nothing, until a finger takes the stick anew. */
  const push = useCallback(
    (x: number, turn: number) => {
      if (!held.has('thumb')) return
      thumb.current = { ...thumb.current, x, turn }
      // Starting and standing still are felt at once. In between the next packet is soon enough.
      if (walking.current === !(x || turn)) tick()
    },
    [tick],
  )

  useLayoutEffect(() => {
    if (!enabled) release()
    return release
  }, [enabled, keys, epoch, speed, camera, release])

  useLayoutEffect(() => {
    function focus(event: FocusEvent) {
      if (editing(event)) release()
    }
    function key(event: KeyboardEvent) {
      const k = event.key.toLowerCase()
      if (event.type === 'keyup') {
        up(alias[k] || k)
        return
      }
      if (event.isComposing || event.keyCode === 229 || editing(event)) return release()
      // A shortcut lets go. While Cmd is down macOS reports no key that goes up, and with Option it reports another one.
      if (event.metaKey || event.ctrlKey || event.altKey || event.getModifierState('AltGraph'))
        return release()
      if (event.defaultPrevented || event.shiftKey) return
      if (!enabled || !keys || event.repeat || !directions.some(([name]) => (alias[k] || k) === name))
        return
      event.preventDefault()
      down(alias[k] || k)
    }
    function visibility() {
      if (document.hidden) release()
    }
    window.addEventListener('focusin', focus, true)
    window.addEventListener('compositionstart', release, true)
    window.addEventListener('beforeinput', release, true)
    window.addEventListener('keydown', key)
    window.addEventListener('keyup', key)
    window.addEventListener('blur', release)
    window.addEventListener('pagehide', release)
    window.addEventListener('drive-cancel', release)
    document.addEventListener('visibilitychange', visibility)
    return () => {
      window.removeEventListener('focusin', focus, true)
      window.removeEventListener('compositionstart', release, true)
      window.removeEventListener('beforeinput', release, true)
      window.removeEventListener('keydown', key)
      window.removeEventListener('keyup', key)
      window.removeEventListener('blur', release)
      window.removeEventListener('pagehide', release)
      window.removeEventListener('drive-cancel', release)
      document.removeEventListener('visibilitychange', visibility)
    }
  }, [down, up, release, enabled, keys])

  useLayoutEffect(() => {
    const id = window.setInterval(() => {
      const pad = navigator.getGamepads?.().find(p => p?.connected && p.mapping === 'standard')
      const stop = !!pad?.buttons[1]?.pressed
      const [side, ahead, turn] = [0, 1, 2].map(i => stickValue(pad?.axes[i]))
      const available = enabled && !stop && !!pad && !document.hidden && document.hasFocus() && !editing()
      if (!available || (!side && !ahead && !turn)) {
        stick.current = { x: 0, y: 0, turn: 0 }
        up('stick')
        centered.current = available
      } else if (centered.current) {
        stick.current = { x: ahead, y: side, turn }
        down('stick')
      }
    }, 50)
    return () => clearInterval(id)
  }, [down, up, enabled])
  return { active, down, up, release, grip, push }
}
