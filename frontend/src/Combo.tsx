import { useState } from 'preact/hooks'
import type { Duck, Move } from './api'
import { Icon } from './icons'
import { stepName } from './moves'

const basics = {
  Walk: ['walk forward 1', 'walk back 1', 'walk left 1', 'walk right 1', 'turn left', 'turn right'],
  Look: ['look left', 'look right', 'look up', 'look down', 'look ahead'],
  Pose: ['sit', 'stand', 'wait 1'],
}
const few = 12

/** Steps in the order in which somebody pressed them. */
export function ComboBuilder({
  sounds,
  expressions,
  moves,
  agent,
  disabled,
  running,
  play,
  end,
  first,
}: {
  sounds: string[]
  expressions: string[]
  moves: Move[]

  agent: boolean
  disabled: boolean
  running: Duck['control']['combo']
  play: (steps: string[]) => void
  end: () => void
  /** Lets a simulated duck do it before a real one. */
  first: { label: string; run: (steps: string[]) => void } | null
}) {
  const [steps, setSteps] = useState<string[]>([])
  const [kind, setKind] = useState('')
  const [all, setAll] = useState(false)
  const groups: [string, string[]][] = Object.entries({
    Moves: moves.map(m => m.name),
    Faces: expressions,
    Sounds: sounds,
    ...basics,
  }).filter(([, names]) => names.length > 0)
  const [shown, names] = groups.find(([name]) => name === kind) ?? groups[0]
  const named = (step: string) => stepName(step, moves)
  return (
    <section class="section combo">
      <div class="section-head">
        <h2>Make your own</h2>
        {running ? (
          <button class="secondary" onClick={end}>
            End
          </button>
        ) : (
          steps.length > 0 && (
            <button class="text-btn" onClick={() => setSteps([])}>
              Clear
            </button>
          )
        )}
      </div>
      {running ? (
        <ol class="chips" aria-label="Running combo">
          {running.steps.map((step, i) => (
            <li
              key={i}
              class={'chip ' + (i === running.at ? 'now' : i < running.at ? 'past' : '')}
              aria-current={i === running.at ? 'step' : undefined}
            >
              {named(step)}
            </li>
          ))}
        </ol>
      ) : steps.length ? (
        <>
          <ol class="chips" aria-label="Steps" aria-live="polite">
            {steps.map((step, i) => (
              <li key={i}>
                <button
                  class="chip"
                  data-at={i + 1}
                  title="Remove this step"
                  aria-label={`Remove ${named(step)}, step ${i + 1}`}
                  onClick={() => setSteps(steps.filter((_, at) => at !== i))}
                >
                  {named(step)}
                  <Icon name="close" size={12} />
                </button>
              </li>
            ))}
          </ol>
          <div class="combo-acts">
            <button class="primary" aria-label="Play combo" disabled={disabled} onClick={() => play(steps)}>
              Play
            </button>
            {first && (
              <button class="text-btn" onClick={() => first.run(steps)}>
                {first.label}
              </button>
            )}
          </div>
        </>
      ) : (
        <p class="hint">
          Press what comes first, then what comes next.
          {agent && ' You can also ask for a combo in Talk.'}
        </p>
      )}
      {!running && (
        <>
          <div class="kinds" role="group" aria-label="What to add">
            {groups.map(([name]) => (
              <button
                key={name}
                aria-pressed={name === shown}
                onClick={() => {
                  setKind(name)
                  setAll(false)
                }}
              >
                {name}
              </button>
            ))}
          </div>
          <div class="offers" role="group" aria-label={shown}>
            {names.slice(0, all ? undefined : few).map(step => (
              <button
                key={step}
                aria-label={'Add ' + named(step)}
                onClick={() => setSteps([...steps, step])}
              >
                {named(step)}
              </button>
            ))}
            {names.length > few && (
              <button class="rest" aria-expanded={all} onClick={() => setAll(!all)}>
                {all ? 'Show less' : `All ${names.length}`}
              </button>
            )}
          </div>
        </>
      )}
    </section>
  )
}
