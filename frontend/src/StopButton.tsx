import { createContext } from 'preact'
import { useContext } from 'preact/hooks'
import type { Flock } from './useFlock'

export const StopContext = createContext<Flock | null>(null)

export function StopButton() {
  const robot = useContext(StopContext)
  if (!robot) return null
  return (
    <button
      type="button"
      class="stop"
      onClick={() => void robot.stop([], 'button')}
      title="Zero drive velocity and end combos and games"
    >
      <span />
      {robot.ducks.length > 1 ? 'Stop all' : 'Stop'}
    </button>
  )
}
