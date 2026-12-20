import { useState } from 'preact/hooks'
import { titleCase, type Duck, type Move } from './api'
import { Icon } from './icons'

const basics = {
  Walk: ['walk forward 1', 'walk back 1', 'walk left 1', 'walk right 1', 'turn left', 'turn right'],
  Look: ['look left', 'look right', 'look up', 'look down', 'look ahead'],
  Posture: ['sit', 'stand', 'wait 1'],
}

export function ComboBuilder({
  sounds,
  expressions,
  moves,
  agent,
  disabled,
  running,
  play,
}: {
  sounds: string[]
  expressions: string[]
  moves: Move[]

  agent: boolean
  disabled: boolean
  running: Duck['control']['combo']
  play: (steps: string[]) => void
}) {
  const [steps, setSteps] = useState<string[]>([])
  const groups = {
    Moves: moves.map(m => m.name),
    Expressions: expressions,
    Sounds: sounds,
    ...basics,
  }
  const named = (step: string) => moves.find(m => m.name === step)?.label ?? titleCase(step)
  return (
    <section class="section combo">
      <div class="section-head">
        <h2>Combo</h2>
        {steps.length > 0 && !running && (
          <button class="text-btn" onClick={() => setSteps([])}>
            Clear
          </button>
        )}
      </div>
      {running ? (
        <ol class="chips" aria-label="Running combo">
          {running.steps.map((step, i) => (
            <li key={i} class={'chip ' + (i === running.at ? 'now' : i < running.at ? 'past' : '')}>
              {titleCase(step)}
            </li>
          ))}
        </ol>
      ) : steps.length ? (
        <ol class="chips" aria-label="Steps">
          {steps.map((step, i) => (
            <li key={i}>
              <button
                class="chip"
                aria-label={`Remove ${named(step)}, step ${i + 1}`}
                onClick={() => setSteps(steps.filter((_, at) => at !== i))}
              >
                {named(step)}
                <Icon name="close" size={11} />
              </button>
            </li>
          ))}
        </ol>
      ) : (
        <p class="hint">
          Chain steps into one performance.{agent && ' You can also ask the agent for one.'}
        </p>
      )}
      <div class="sound-row">
        <label class="sound-choice">
          <Icon name="plus" size={16} />
          <span>Add a step</span>
          <Icon name="chevron" size={15} />
          <select
            aria-label="Add a step"
            value=""
            disabled={!!running}
            onChange={e => {
              const step = e.currentTarget.value
              if (step) setSteps([...steps, step])
              e.currentTarget.value = ''
            }}
          >
            <option value="">Add a step</option>
            {Object.entries(groups).map(
              ([group, names]) =>
                names.length > 0 && (
                  <optgroup label={group} key={group}>
                    {names.map(step => (
                      <option key={step} value={step}>
                        {named(step)}
                      </option>
                    ))}
                  </optgroup>
                ),
            )}
          </select>
        </label>
        <button
          class="play-btn"
          aria-label="Play combo"
          disabled={disabled || !!running || !steps.length}
          onClick={() => play(steps)}
        >
          <span class="play-icon" />
          Play
        </button>
      </div>
    </section>
  )
}
