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
const handlesSpace = (el: EventTarget | null) =>
  ticking(el) || (el instanceof Element && !!el.closest('button,summary'))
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

export function useDrive(robot: Flock, enabled: boolean, speed: number, camera: boolean) {
  const held = useRef(new Set<string>())
  const [active, setActive] = useState<string[]>([])
  const interval = useRef<number | undefined>(undefined)
  const stick = useRef({ x: 0, y: 0, turn: 0 })
  const centered = useRef(false)
  const stopping = useRef(false)

  const epoch = robot.targets.map(d => d.id + d.control.epoch).join(' ')
  const release = useCallback(() => {
    if (interval.current != null) {
      clearInterval(interval.current)
      interval.current = undefined
      void robot.send('release', {}, undefined, false).catch(() => {})
    }
    centered.current = false
    stick.current = { x: 0, y: 0, turn: 0 }
    if (held.current.size) {
      held.current.clear()
      setActive([])
    }
  }, [robot.send])

  const down = useCallback(
    (key: string) => {
      if (!enabled || document.hidden || editing() || held.current.has(key)) return
      held.current.add(key)
      setActive([...held.current])
      if (interval.current != null) return
      const tick = () => {
        if (document.hidden || editing()) return release()
        const has = (k: string) => Number(held.current.has(k))
        void robot
          .send(
            'drive',
            {
              x: limit(has('w') - has('s') + stick.current.x),
              y: limit(has('a') - has('d') + stick.current.y),
              turn: limit(has('q') - has('e') + stick.current.turn),
              speed,
              camera,
            },
            canWalk,
            false,
          )
          .catch(release)
      }
      tick()
      interval.current = window.setInterval(tick, 100)
    },
    [enabled, robot.send, speed, camera, release],
  )

  const up = useCallback(
    (key: string) => {
      if (!held.current.delete(key)) return
      if (held.current.size === 0) release()
      else setActive([...held.current])
    },
    [release],
  )

  useLayoutEffect(() => {
    if (!enabled) release()
    return release
  }, [enabled, epoch, speed, camera, release])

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
      if (event.defaultPrevented || event.metaKey || event.ctrlKey || event.altKey || event.shiftKey) return
      if (event.code === 'Space' && (held.current.size > 0 || !handlesSpace(event.target))) {
        event.preventDefault()
        if (!event.repeat) void robot.stop([], 'space key')
        return
      }
      if (!enabled || event.repeat || !directions.some(([name]) => (alias[k] || k) === name)) return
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
  }, [down, up, release, robot.stop, enabled])

  useLayoutEffect(() => {
    const id = window.setInterval(() => {
      const pad = navigator.getGamepads?.().find(p => p?.connected && p.mapping === 'standard')
      const stop = !!pad?.buttons[1]?.pressed
      if (stop && !stopping.current) void robot.stop([], 'gamepad')
      stopping.current = stop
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
  }, [down, up, robot.stop, enabled])
  return { active, down, up, release }
}
