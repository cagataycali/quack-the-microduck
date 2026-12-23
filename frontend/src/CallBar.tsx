import { useEffect, useRef } from 'preact/hooks'
import { api, err } from './api'
import type { Phase } from './voice'
import type { Flock } from './useFlock'

/** This browser's microphone is on. */
export type Hearing = { end: () => void }

const says: Record<Phase, string> = {
  connecting: 'Connecting…',
  listening: 'Listening',
  thinking: 'Thinking…',
  speaking: 'Speaking',
}

/** Moves with the voice that is heard now. */
function Wave({ level }: { level: () => number }) {
  const bars = useRef<HTMLSpanElement>(null)
  useEffect(() => {
    if (matchMedia('(prefers-reduced-motion: reduce)').matches) return
    let shown = 0
    let id = requestAnimationFrame(function draw() {
      shown += (level() - shown) * 0.3
      bars.current?.style.setProperty('--level', shown.toFixed(3))
      id = requestAnimationFrame(draw)
    })
    return () => cancelAnimationFrame(id)
  }, [])
  return (
    <span class="wave" ref={bars} aria-hidden="true">
      <i />
      <i />
      <i />
      <i />
      <i />
    </span>
  )
}

/** A call in this browser: whose turn it is, who hears, and the way out. */
export function CallBar({
  phase,
  level,
  hears,
  end,
}: {
  phase: Phase
  level: () => number
  hears: string
  end: () => void
}) {
  return (
    <section class={'call ' + phase} aria-label="Voice call">
      <Wave level={level} />
      <span class="call-text">
        <strong role="status">{says[phase]}</strong>
        <small>
          {phase === 'connecting'
            ? 'Allow the microphone if the browser asks.'
            : phase === 'speaking'
              ? 'Talk over it to interrupt.'
              : hears + ' hears this microphone.'}
        </small>
      </span>
      <button type="button" class="secondary" aria-label="End call" onClick={end}>
        End
      </button>
    </section>
  )
}

const nothing = () => 0

/** Calls through the microphones of real ducks. They go on wherever this page is. */
export function DuckCalls({ robot, notify }: { robot: Flock; notify: (text: string) => void }) {
  const names = robot.calls.split(', ').filter(Boolean)
  return (
    <>
      {robot.ducks
        .filter(d => names.includes(d.name))
        .map(d => (
          <section class="call listening" key={d.id} aria-label={'Call through ' + d.name}>
            <Wave level={nothing} />
            <span class="call-text">
              <strong>{d.name} is on a call</strong>
              <small>Its own microphone is on. Anybody near it can talk to it.</small>
            </span>
            <button
              type="button"
              class="secondary"
              aria-label={'End call through ' + d.name}
              onClick={() => void api('agents/device/' + d.id + '/stop', {}).catch(e => notify(err(e)))}
            >
              End
            </button>
          </section>
        ))}
    </>
  )
}
