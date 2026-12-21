import { useState } from 'preact/hooks'
import { free } from '../useFlock'
import { Reading, useJob, type Care } from './kit'

type Skill = {
  name: string
  path?: string
  overridden?: boolean
  error?: string
  duration?: number
  gain_ratio?: number
  action_scale?: number
  unwind_s?: number
  chain?: boolean
  command?: number[]
  unwind?: number[]
  entry_pose?: string
}
const fields = {
  duration: 'Duration (s)',
  gain_ratio: 'Servo gain ratio',
  action_scale: 'Action scale',
  unwind_s: 'Unwind time (s)',
}
function triple(input: string) {
  const values = input
    .trim()
    .split(/[\s,]+/)
    .map(Number)
  if (values.length !== 3 || !values.every(Number.isFinite))
    throw new Error('Enter three numbers separated by spaces.')
  return values
}
function Edit({ care, skill, again }: { care: Care; skill: Skill; again: () => Promise<void> }) {
  const { name } = skill
  const { run, note, busy } = useJob()
  const [command, choose] = useState('')
  const moves = 'The robot will return to its home pose. Hold it or clear the floor. Continue?'
  return (
    <details>
      <summary>
        {name}
        {skill.overridden ? ' · override' : ''}
      </summary>
      {skill.path && <p class="mono">{skill.path.split('/').pop()}</p>}
      <form
        onSubmit={e => {
          e.preventDefault()
          const data = new FormData(e.currentTarget)
          void run(
            'Saving',
            async () => {
              const settings: Record<string, unknown> = { name }
              for (const [key, v] of data) {
                if (!v) continue
                settings[key] =
                  key in fields
                    ? Number(v)
                    : key === 'chain'
                      ? v === 'on'
                      : key === 'entry_pose'
                        ? v
                        : triple(String(v))
              }
              try {
                await care.ask('robot.setSkill', settings)
              } finally {
                await again()
              }
              return 'Skill saved. Only manual controls can run this custom configuration.'
            },
            'Save these motion settings? ' + moves,
          )
        }}
      >
        {Object.entries(fields).map(([key, label]) => (
          <label key={key} class="field">
            {label}
            <input
              type="number"
              step="any"
              min={key === 'unwind_s' ? 0 : 0.001}
              max={key === 'duration' || key === 'unwind_s' ? undefined : 2}
              name={key}
              placeholder="Keep current"
              defaultValue={skill[key as keyof typeof fields]}
            />
          </label>
        ))}
        {(['command', 'unwind'] as const).map(key => (
          <label key={key} class="field">
            {key === 'command' ? 'Default command' : 'Unwind command'}
            <input name={key} placeholder="Three numbers" defaultValue={skill[key]?.join(' ')} />
          </label>
        ))}
        <label class="field">
          Entry pose
          <select name="entry_pose" defaultValue={skill.entry_pose ?? 'standing'}>
            <option value="standing">Standing</option>
            <option value="seated">Seated</option>
          </select>
        </label>
        <label class="field">
          Repeated requests
          <select name="chain" defaultValue={skill.chain == null ? '' : skill.chain ? 'on' : 'off'}>
            <option value="">Keep current</option>
            <option value="on">Chain</option>
            <option value="off">Ignore</option>
          </select>
        </label>
        <button class="secondary" disabled={busy}>
          Save settings
        </button>
      </form>
      {skill.overridden && (
        <button
          class="text-btn"
          disabled={busy}
          onClick={() =>
            void run(
              'Restoring',
              async () => {
                try {
                  await care.ask('robot.removeSkill', { name })
                } finally {
                  await again()
                }
                return 'Override cleared'
              },
              'Clear the override for ' +
                name +
                '? A custom skill without a built-in version will disappear. ' +
                moves,
            )
          }
        >
          Clear override
        </button>
      )}
      {!skill.error && (
        <>
          <label class="field">
            Command for one run
            <input
              placeholder="Three numbers"
              value={command}
              onInput={e => choose(e.currentTarget.value)}
            />
          </label>
          <p>The robot checks the command range. Enable controls first.</p>
          <button
            class="secondary"
            disabled={busy || !command.trim() || !free(care.duck)}
            onClick={() =>
              void run(
                'Running',
                async () =>
                  await care.robot.send(
                    'move',
                    { name, command: triple(command) },
                    d => d.id === care.duck.id && free(d),
                  ),
                'Run ' + name + ' with this command now?',
              )
            }
          >
            Run once
          </button>
        </>
      )}
      {note}
    </details>
  )
}
export function Skills({ care }: { care: Care }) {
  return (
    <>
      <h3>Configured skills</h3>
      <Reading<{ skills: Skill[]; built_in?: string[] }> care={care} call="robot.skills">
        {({ data, again }) => (
          <>
            {data.built_in?.length ? <p>Built in · {data.built_in.join(', ')}</p> : null}
            {data.skills.map(s => (
              <div key={s.name}>
                {s.error && (
                  <p class="warn">
                    {s.name} · {s.error}
                  </p>
                )}
                <Edit key={JSON.stringify(s)} skill={s} care={care} again={again} />
              </div>
            ))}
            <button class="text-btn" onClick={() => void again()}>
              Refresh skills
            </button>
          </>
        )}
      </Reading>
    </>
  )
}
type Hit = {
  id: string
  description?: string
  origin: string
  likes?: number
  downloads?: number
  preview?: string
}
export function Discovery({ care }: { care: Care }) {
  const [hits, found] = useState<Hit[] | null>(null)
  const [query, search] = useState('')
  const { run, note, busy } = useJob()
  return (
    <details>
      <summary>Search from the robot</summary>
      <p>Preview results from the robot’s catalogue. Use Replace or Find moves to check compatibility.</p>
      <form
        class="pick"
        onSubmit={e => {
          e.preventDefault()
          void run('Searching', async () => {
            found((await care.ask<{ models: Hit[] }>('policy.search', { query })).models)
          })
        }}
      >
        <input
          class="search"
          aria-label="Robot catalogue"
          type="search"
          required
          maxLength={80}
          value={query}
          onInput={e => search(e.currentTarget.value)}
        />
        <button class="secondary" disabled={busy}>
          Search
        </button>
      </form>
      {note}
      {hits?.length === 0 && <p>No matches</p>}
      {hits?.map(hit => (
        <div class="policy-row" key={hit.id}>
          <b>{hit.id}</b>
          <p>{hit.description}</p>
          <p>
            {hit.origin} · {hit.likes ?? 0} likes · {hit.downloads ?? 0} downloads
          </p>
          {hit.preview && /^https:\/\/huggingface\.co\//.test(hit.preview) && (
            <a href={hit.preview} target="_blank" rel="noreferrer">
              Preview
            </a>
          )}
        </div>
      ))}
    </details>
  )
}
