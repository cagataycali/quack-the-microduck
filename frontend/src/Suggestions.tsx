import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { api, err } from './api'
import { Steady, suggested, type Chip } from './suggest'
import { Icon } from './icons'
import type { Flock } from './useFlock'

/** What stands here until an agent suggests something. */
const fixed: Chip[] = ['Battery?', 'Look left, then chirp', 'Find moves hop'].map(text => ({
  label: text,
  say: text,
}))

/** What can be asked now. The agents set these while they work. */
export function Suggestions({
  robot,
  disabled,
  send,
  notify,
}: {
  robot: Flock
  disabled: boolean
  send: (text: string, byKeyboard: boolean) => void
  notify: (text: string) => void
}) {
  // Somebody who left out all ducks but one talks to that one.
  const duck = robot.targets.length === 1 ? robot.targets[0].id : undefined
  const offered = suggested(robot.chips, duck)
  const wanted = offered.length ? offered : fixed
  const [shown, setShown] = useState(wanted)
  const steady = useRef<Steady | null>(null)
  steady.current ??= new Steady(wanted, setShown)
  const row = steady.current
  useEffect(() => row.offer(wanted), [wanted])
  // The likeliest one comes first, so new ones are shown from the start.
  const strip = useRef<HTMLDivElement>(null)
  useLayoutEffect(() => {
    if (strip.current) strip.current.scrollLeft = 0
  }, [shown])
  // Nobody can take one while an answer comes, so then the next ones need not wait for the pointer to leave.
  useEffect(() => {
    if (disabled) row.release()
  }, [disabled])
  useEffect(() => () => row.close(), [])
  const hold = () => {
    if (!disabled) row.hold()
  }

  return (
    <div class="prompts" role="group" aria-label="Suggestions">
      <div
        class="prompt-row"
        ref={strip}
        onPointerEnter={hold}
        onPointerMove={hold}
        onPointerDown={hold}
        onPointerLeave={() => row.release()}
        onPointerCancel={() => row.release()}
        onScroll={() => {
          hold()
          row.release()
        }}
        onFocusIn={e => {
          if ((e.target as Element).matches(':focus-visible')) hold()
        }}
        onFocusOut={() => row.release()}
      >
        {shown.map(chip => (
          <button
            key={chip.label}
            type="button"
            disabled={disabled}
            title={chip.say === chip.label ? undefined : 'Sends “' + chip.say + '”'}
            onClick={e => {
              if (!row.ready) return
              send(chip.say, e.detail === 0)
            }}
          >
            <span>{chip.label}</span>
          </button>
        ))}
      </div>
      {shown !== fixed && (
        <button
          type="button"
          class="icon"
          aria-label="Clear suggestions"
          title="Clear suggestions"
          disabled={disabled}
          onClick={() =>
            void api(
              'chips' + (duck ? '?duck=' + encodeURIComponent(duck) : ''),
              undefined,
              'DELETE',
            ).catch(e => notify(err(e)))
          }
        >
          <Icon name="close" size={14} />
        </button>
      )}
    </div>
  )
}
