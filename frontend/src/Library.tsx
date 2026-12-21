import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'preact/hooks'
import { api, err, type Policy, type Result } from './api'
import { DuckView } from './Viewer'
import { ReplayBar, type Frame } from './Replay'
import { Gallery, PolicyVideo, useCatalog } from './Gallery'
import { Icon } from './icons'
import { ready, type Flock } from './useFlock'

type Practice = { hz: number; frames: number[][]; text: string; ok: boolean; name: string; seconds: number }

function Rehearsal({ run, close }: { run: Practice; close: () => void }) {
  const replay = useMemo(() => {
    const frames: Frame[] = run.frames.map((values, i) => ({
      t: i / run.hz,
      body: [values[2], values[3], values[4], values[5], values[6]],
      pose: [values[0], values[1], 0],
      joints: values.slice(7),
      policy: run.name,
      effect: null,
    }))
    return { take: { id: run.name, ts: 0, seconds: run.seconds }, frames }
  }, [run])
  const [at, show] = useState(replay.frames[0])
  const ref = useRef<HTMLDivElement>(null)
  useEffect(() => {
    ref.current?.scrollIntoView({ block: 'nearest' })
  }, [])
  return (
    <div class="rehearsal" ref={ref}>
      <div class="practice-stage">
        <DuckView color="cream" name="Simulated duck" pose={at.pose} joints={at.joints} body={at.body} />
      </div>
      <div class="practice-verdict" role="status">
        <b>Simulation</b>
        <span class={run.ok ? '' : 'warn'}>{run.text}</span>
      </div>
      <ReplayBar replay={replay} show={show} close={close} />
    </div>
  )
}

type Options = { seconds: string; command: string[] }
type Lesson = { id: string; sha: string; seconds?: number; command?: number[] }

export function MoveLibrary({
  robot,
  close,
  notify,
}: {
  robot: Flock
  close: () => void
  notify: (text: string) => void
}) {
  const { targets } = robot
  const feed = useCatalog()
  const preview = useRef('')
  const [tab, setTab] = useState('Gallery')
  const [selected, select] = useState('')
  const head = useRef<HTMLDivElement>(null)
  const galleryPosition = useRef<{ scroll: number; focus: HTMLElement | null }>({ scroll: 0, focus: null })
  const [query, setQuery] = useState('')
  const [results, setFound] = useState<Policy[] | null>(null)
  const [more, setMore] = useState(false)
  const [asked, setAsked] = useState('')
  const found = tab === 'Gallery' && !selected ? null : results
  const [practice, setPractice] = useState<{ key: string; run: Practice } | null>(null)
  const [options, setOptions] = useState<Record<string, Options>>({})
  const [working, setWorking] = useState<{
    id: string
    action: 'simulate' | 'run' | 'add' | 'remove'
  } | null>(null)
  const [error, setError] = useState('')
  const [said, setSaid] = useState('')
  const turn = useRef(0)
  function rememberGallery() {
    if (tab !== 'Gallery' || selected) return
    galleryPosition.current = {
      scroll: head.current?.closest('.dialog-body')?.scrollTop ?? 0,
      focus:
        document.activeElement instanceof HTMLElement && document.activeElement.closest('.gallery')
          ? document.activeElement
          : null,
    }
  }
  useLayoutEffect(() => {
    const body = head.current?.closest('.dialog-body')
    if (!body) return
    if (tab === 'Gallery' && !selected) {
      const { scroll, focus } = galleryPosition.current
      body.scrollTop = scroll
      focus?.focus({ preventScroll: true })
    } else {
      body.scrollTop = 0
      if (selected)
        body.querySelector<HTMLButtonElement>('.catalog-detail button')?.focus({ preventScroll: true })
    }
  }, [tab, selected])
  useEffect(() => {
    const mine = ++turn.current
    setFound(null)
    setError('')
    if (tab === 'Gallery' && !selected) return
    const search =
      tab === 'Official'
        ? 'pollen-robotics/microduck-policies'
        : tab === 'Gallery'
          ? selected
          : query.trim()
    const id = window.setTimeout(
      () =>
        void api<{ moves: Policy[]; more: boolean }>('moves?q=' + encodeURIComponent(search))
          .then(r => {
            if (mine !== turn.current) return
            setFound(r.moves)
            setMore(r.more)
            setAsked(search)
            if (preview.current && selected === preview.current) {
              preview.current = ''
              if (r.moves.length === 1 && !r.moves[0].problem) void rehearse(r.moves[0])
            }
            setError('')
          })
          .catch(e => mine === turn.current && setError(err(e))),
      tab === 'Hub search' && query ? 350 : 0,
    )
    return () => clearTimeout(id)
  }, [query, tab, selected])

  const [paging, setPaging] = useState(false)
  async function showMore() {
    const mine = turn.current
    setPaging(true)
    try {
      const r = await api<{ moves: Policy[]; more: boolean }>(
        'moves?' + new URLSearchParams({ q: asked, skip: String(results?.length ?? 0) }),
      )
      if (mine !== turn.current) return
      setFound(old => [...(old ?? []), ...r.moves])
      setMore(r.more)
    } catch (e) {
      if (mine === turn.current) setError(err(e))
    } finally {
      setPaging(false)
    }
  }

  const who = targets.map(d => d.name).join(', ')

  const learned = (d: (typeof targets)[number], { id, sha }: Policy) =>
    d.moves.find(m => m.source === `${id}@${sha}`)
  const known = (policy: Policy) => targets.length > 0 && targets.every(d => learned(d, policy))

  function lessonFor(policy: Policy): Lesson {
    const chosen = options[policy.id]
    return {
      id: policy.id,
      sha: policy.sha,
      ...(chosen && {
        seconds: Math.max(0.5, Number(chosen.seconds) || 4),
        command: chosen.command.map(v => Number(v) || 0),
      }),
    }
  }

  async function rehearse(policy: Policy) {
    const lesson = lessonFor(policy)
    setWorking({ id: policy.id, action: 'simulate' })
    setError('')
    setSaid('')
    try {
      const run = await api<Practice>('moves/rehearse?frames=true', lesson)
      setPractice({ key: JSON.stringify(lesson), run })
    } catch (e) {
      setError(err(e))
      notify(err(e))
    } finally {
      setWorking(null)
    }
  }

  async function learn(policy: Policy) {
    const lesson = lessonFor(policy)
    let anyway = false
    const real = targets.filter(d => d.mode === 'robot')
    if (real.length) {
      const check = await api<{ ok: boolean }>('moves/rehearse', lesson)
      const names = real.map(d => d.name).join(', ')
      if (!check.ok) {
        if (!confirm(`${policy.label} fell over in the rehearsal. Put it on ${names} anyway?`)) return null
        anyway = true
      }
    }
    const answer = await api<{ results: Result[]; names: Record<string, string>; message: string }>(
      'moves',
      {
        ...lesson,
        anyway,
        ducks: targets.map(d => d.id),
      },
    )
    if (!Object.keys(answer.names).length) throw new Error(answer.message)
    setSaid(answer.message)
    return answer.names
  }

  async function use(policy: Policy, run: boolean) {
    setWorking({ id: policy.id, action: run ? 'run' : 'add' })
    setError('')
    setSaid('')
    try {
      const names =
        known(policy) && !options[policy.id]
          ? Object.fromEntries(targets.map(d => [d.id, learned(d, policy)!.name]))
          : await learn(policy)
      if (!names || !run) return
      close()

      for (const name of new Set(Object.values(names)))
        notify(await robot.send('move', { name }, d => ready(d) && names[d.id] === name))
    } catch (e) {
      setError(err(e))
      if (run) notify(err(e))
    } finally {
      setWorking(null)
    }
  }

  async function forget(duck: string, name: string) {
    setWorking({ id: duck + name, action: 'remove' })
    setError('')
    try {
      setSaid((await api<{ message: string }>(`moves/${duck}/${name}`, undefined, 'DELETE')).message)
    } catch (e) {
      setError(err(e))
    } finally {
      setWorking(null)
    }
  }

  return (
    <div class="library">
      <p>
        Simulate a move before adding it. {who ? `New moves go to ${who}.` : 'Select a duck to add moves.'}
      </p>
      <div class="catalog-tabs" ref={head}>
        {['Gallery', 'Hub search', 'Official'].map(t => (
          <button
            key={t}
            aria-pressed={tab === t}
            onClick={() => {
              rememberGallery()
              preview.current = ''
              setPractice(null)
              setTab(t)
              select('')
              setSaid('')
            }}
          >
            {t}
          </button>
        ))}
      </div>
      <Gallery
        hidden={tab !== 'Gallery' || !!selected}
        feed={feed}
        select={(id, play) => {
          rememberGallery()
          setSaid('')
          preview.current = play ? id : ''
          setPractice(null)
          select(id)
        }}
      />
      {tab === 'Gallery' && selected && (
        <div class="catalog-detail">
          <button
            class="text-btn"
            onClick={() => {
              preview.current = ''
              select('')
              setSaid('')
              setPractice(null)
            }}
          >
            ← Back to gallery
          </button>
          <b>{selected}</b>
        </div>
      )}
      {tab === 'Hub search' && (
        <input
          class="search"
          type="search"
          value={query}
          maxLength={193}
          aria-label="Search moves"
          placeholder="Search moves or enter owner/repository"
          onInput={e => setQuery(e.currentTarget.value)}
        />
      )}
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
      {said && (
        <p class="said" role="status">
          {said}
        </p>
      )}
      {!found && !error && (tab !== 'Gallery' || selected) && <p>Searching…</p>}
      {found && !found.length && <p>No published move matches that.</p>}
      {found?.map(policy => {
        const { id, label, seconds, problem } = policy
        const repo = id.split('#')[0]
        const clip = feed.clips[repo] ?? feed.catalog?.policies.find(c => c.id === repo)
        const author = policy.official ? 'Pollen Robotics' : policy.author
        const title = `${label} by ${author}`
        const has = known(policy) && !options[id]
        const action = working?.id === id ? working.action : undefined
        const runText = action === 'run' ? 'Starting…' : 'Run now'
        const simulateText = action === 'simulate' ? 'Simulating…' : 'Simulate'
        const addText = action === 'add' ? 'Adding…' : has ? 'Added' : 'Add only'
        const extra = options[id] ?? { seconds: '4', command: policy.command.map(String) }
        const set = (change: Partial<Options>) =>
          setOptions(old => ({ ...old, [id]: { ...extra, ...change } }))
        return (
          <article class="policy-row" key={id} aria-label={title}>
            <div class="policy-head">
              <b>{label}</b>
              <a href={policy.url} target="_blank" rel="noreferrer">
                {author}
              </a>
              <span>{seconds ? seconds.toFixed(1) + ' s' : !problem && 'Runs until told to stop'}</span>
            </div>
            {tab !== 'Hub search' && (
              <div class="catalog-tags">
                {[
                  id.split('#')[1],
                  policy.slot && 'Slot · ' + policy.slot,
                  policy.mode,
                  policy.sha.slice(0, 8),
                ]
                  .filter(Boolean)
                  .join(' · ')}
              </div>
            )}
            <PolicyVideo title={title} card={clip} revision={policy.sha} fallback={policy.video} />
            {policy.about && <p>{policy.about}</p>}
            {problem ? (
              <p class="warn">{problem}</p>
            ) : (
              <>
                {!seconds && (
                  <div class="policy-options">
                    <label>
                      Seconds
                      <input
                        type="number"
                        min={0.5}
                        step={0.5}
                        value={extra.seconds}
                        onInput={e => set({ seconds: e.currentTarget.value })}
                      />
                    </label>
                    {['Forward', 'Left', 'Turn'].map((axis, i) => (
                      <label key={axis}>
                        {axis}
                        <input
                          type="number"
                          step={0.1}
                          value={extra.command[i]}
                          onInput={e => {
                            const { value } = e.currentTarget
                            set({ command: extra.command.map((v, at) => (at === i ? value : v)) })
                          }}
                        />
                      </label>
                    ))}
                  </div>
                )}
                <div class="model-actions">
                  <button
                    class="primary small"
                    aria-label={`${runText} ${title}`}
                    disabled={!!working || !targets.length}
                    onClick={() => void use(policy, true)}
                  >
                    {runText}
                  </button>
                  <button
                    class="text-btn"
                    aria-label={`${simulateText} ${title}`}
                    disabled={!!working}
                    onClick={() => void rehearse(policy)}
                  >
                    {simulateText}
                  </button>
                  <button
                    class="text-btn"
                    aria-label={`${addText} ${title}`}
                    disabled={!!working || !targets.length || has}
                    onClick={() => void use(policy, false)}
                  >
                    {addText}
                  </button>
                </div>
                {practice?.key === JSON.stringify(lessonFor(policy)) && (
                  <Rehearsal key={practice.key} run={practice.run} close={() => setPractice(null)} />
                )}
              </>
            )}
          </article>
        )
      })}
      {found && more && (
        <button class="secondary show-more" disabled={paging} onClick={() => void showMore()}>
          {paging ? 'Loading…' : 'Show more'}
        </button>
      )}
      {targets
        .filter(d => d.moves.length)
        .map(duck => (
          <details key={duck.id}>
            <summary>
              What {duck.name} knows
              <Icon name="chevron" size={15} />
            </summary>
            {duck.moves.map(move => (
              <div class="line" key={move.name}>
                <span>{move.label}</span>
                <button
                  class="text-btn"
                  aria-label={`Remove ${move.label} from ${duck.name}`}
                  disabled={!!working}
                  onClick={() => void forget(duck.id, move.name)}
                >
                  Remove
                </button>
              </div>
            ))}
          </details>
        ))}
    </div>
  )
}
