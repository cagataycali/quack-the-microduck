import { createContext, type ComponentChildren, type JSX } from 'preact'
import { useContext, useRef } from 'preact/hooks'
import type { Flock } from './useFlock'

export const StopContext = createContext<Flock | null>(null)

/** Whether a press beside a dialog lands on the Stop of the page behind it. It is dimmed there, but still red. */
export const onStop = ({ clientX: x, clientY: y }: MouseEvent) =>
  [...document.querySelectorAll('.stop')].some(button => {
    const { left, right, top, bottom } = button.getBoundingClientRect()
    return !button.closest('dialog') && x >= left && x <= right && y >= top && y <= bottom
  })

/** Acts when a finger comes down. A browser makes no click of a finger that slides a little, or of one that comes
 *  down while a palm rests on the screen, and who grabs for Stop does both. */
export function AtOnce({
  act,
  children,
  ...rest
}: { act: () => void; children: ComponentChildren } & JSX.IntrinsicElements['button']) {
  const pressed = useRef(-Infinity)
  return (
    <button
      type="button"
      {...rest}
      onPointerDown={e => {
        if (e.button !== 0) return
        pressed.current = e.timeStamp
        act()
      }}
      // A key and a screen reader press without a finger. The click of a finger has been heard already.
      onClick={e => {
        if (!e.detail || e.timeStamp - pressed.current > 1000) act()
      }}
    >
      {children}
    </button>
  )
}

export function StopButton() {
  const robot = useContext(StopContext)
  if (!robot) return null
  return (
    <AtOnce
      class="stop"
      act={() => void robot.stop([], 'button')}
      title="Ends walking, trips, games and combos"
    >
      <span />
      {robot.ducks.length > 1 ? 'Stop all' : 'Stop'}
    </AtOnce>
  )
}
