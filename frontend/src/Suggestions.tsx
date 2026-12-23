import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { api, err } from './api'
import { starters, Steady, suggested } from './suggest'
import { Icon } from './icons'
import type { Flock } from './useFlock'

/** What can be asked now. The agents set these while they work. */
export function Suggestions({
  robot,
  model,
  disabled,
  send,
  notify,
}: {
  robot: Flock
  /** A language model answers, not the short commands. */
  model: boolean
  disabled: boolean
  send: (text: string, byKeyboard: boolean) => void
  notify: (text: string) => void
}) {
  // Somebody who left out all ducks but one talks to that one.
  const duck = robot.targets.length === 1 ? robot.targets[0].id : undefined
  const offered = suggested(robot.chips, duck)
  // Not by what it is doing this second, or they would change with every move.
  const moves = robot.targets.some(d => d.online && d.control.armed && !d.control.blocked)
  const own = starters(moves, model)
  const wanted = offered.length ? offered : own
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

  // Nobody knows what works until the dashboard answers.
  if (shown === own && robot.connection !== 'open') return null
  return (
    <div class={'prompts' + (shown === own ? ' own' : '')} role="group" aria-label="Suggestions">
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
      {shown !== own && (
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
