import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { api, err, type Duck, type Policy, type Result } from './api'
import { Gallery, PolicyVideo, useCatalog, type Card } from './Gallery'
import { Icon } from './icons'
import { lasts, mishap, type Practice } from './moves'
import { Rehearsal } from './Rehearsal'
import { sure } from './sheet'
import { ready, type Flock } from './useFlock'

type Options = { seconds: string; command: string[] }
type Lesson = { id: string; sha: string; seconds?: number; command?: number[] }
type Work = 'rehearse' | 'teach'

/** One published move: watch it, teach it, then do it. */
function PolicyRow({
  policy,
  card,
  robot,
  watch,
  close,
  notify,
}: {
  policy: Policy
  card?: Partial<Card>
  robot: Flock
  /** Rehearses at once, where there is no film to see. */
  watch: boolean
  close: () => void
  notify: (text: string) => void
}) {
  const { targets } = robot
  const { id, sha, label, seconds, problem } = policy
  const author = policy.official ? 'Pollen Robotics' : policy.author
  const title = `${label} by ${author}`
  const [practice, setPractice] = useState<{ key: string; run: Practice } | null>(null)
  const [options, setOptions] = useState<Options | null>(null)
  const [working, setWorking] = useState<Work | null>(null)
  const [error, setError] = useState('')
  const [said, setSaid] = useState('')
  const extra = options ?? { seconds: '4', command: policy.command.map(String) }
  const film = card?.video || policy.video
  const learned = (d: (typeof targets)[number]) => d.moves.find(m => m.source === `${id}@${sha}`)
  const known = !options && targets.length > 0 && targets.every(learned)
  const who = targets.length > 2 ? targets.length + ' ducks' : targets.map(d => d.name).join(' and ')
  const lesson: Lesson = {
    id,
    sha,
    ...(options && {
      seconds: Math.max(0.5, Number(options.seconds) || 4),
      command: options.command.map(v => Number(v) || 0),
    }),
  }
  async function work(what: Work, job: () => Promise<void>) {
    setWorking(what)
    setError('')
    setSaid('')
    try {
      await job()
    } catch (e) {
      setError(err(e))
    } finally {
      setWorking(null)
    }
  }
  const acting = practice?.key === JSON.stringify(lesson)
  const rehearse = () =>
    work('rehearse', async () =>
      setPractice({
        key: JSON.stringify(lesson),
        run: await api<Practice>('moves/rehearse?frames=true', lesson),
      }),
    )
  useEffect(() => {
    if (watch && !film && !problem) void rehearse()
  }, [])
  const teach = () =>
    work('teach', async () => {
      let anyway = false
      const real = targets.filter(d => d.mode === 'robot')
      if (real.length) {
        const check = await api<Pick<Practice, 'ok' | 'tipped'>>('moves/rehearse', lesson)
        const seen = mishap(check.ok, check.tipped)
        const names = real.map(d => d.name).join(', ')
        if (seen) {
          if (
            !(await sure(
              `${label} ${seen} in the rehearsal. A fall can break a real duck. Put it on ${names} anyway?`,
              'Teach it anyway',
              true,
            ))
          )
            return
          anyway = !check.ok
        }
      }
      const answer = await api<{ results: Result[]; names: Record<string, string>; message: string }>(
        'moves',
        { ...lesson, anyway, ducks: targets.map(d => d.id) },
      )
      if (!Object.keys(answer.names).length) throw new Error(answer.message)
      setOptions(null)
      setSaid(answer.message)
    })
  async function perform() {
    // The page is where the duck is seen, so the dialog leaves.
    const names = Object.fromEntries(targets.map(d => [d.id, learned(d)!.name]))
    // A move of Pollen's can be on the duck without a rehearsal. The one that was just watched counts as well.
    const watched = acting ? mishap(practice.run.ok, practice.run.tipped) : ''
    const seen = (d: Duck) => mishap(learned(d)!.trusted, learned(d)!.tipped) || watched
    const risky = targets.filter(d => d.mode === 'robot' && seen(d))
    if (
      risky.length &&
      !(await sure(
        `${label} ${seen(risky[0])} in its rehearsal. Run it on ${risky.map(d => d.name).join(', ')} anyway?`,
        'Run it',
        true,
      ))
    )
      return
    close()
    try {
      for (const name of new Set(Object.values(names)))
        notify(await robot.send('move', { name }, d => ready(d) && names[d.id] === name))
    } catch (e) {
      notify(err(e))
    }
  }
  const set = (change: Partial<Options>) => setOptions({ ...extra, ...change })
  const facts: [string, string | false | undefined][] = [
    ['File', id.split('#')[1]],
    ['Version', sha.slice(0, 8)],
    ['License', card?.license],
    ['Likes', (card?.likes ?? policy.likes).toLocaleString()],
    ['Downloads', card?.downloads != null && card.downloads.toLocaleString()],
  ]
  return (
    <article class="policy-row" aria-label={title}>
      {acting ? (
        <>
          <Rehearsal key={practice.key} run={practice.run} />
          <small class={mishap(practice.run.ok, practice.run.tipped) && 'warn'} role="status">
            {practice.run.text}
          </small>
        </>
      ) : (
        <PolicyVideo
          title={title}
          card={film ? (card as Card) : undefined}
          revision={sha}
          fallback={policy.video}
        />
      )}
      <h3>{label}</h3>
      <p class="hint">{[author, seconds && lasts(seconds)].filter(Boolean).join(' · ')}</p>
      {policy.about && <p>{policy.about}</p>}
      {problem ? (
        <p class="warn">{problem}</p>
      ) : (
        <>
          {!seconds && (
            <fieldset class="policy-options">
              <legend>This move has no end of its own. Choose how long, and which way.</legend>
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
            </fieldset>
          )}
          {error && (
            <p class="error" role="alert">
              {error}
            </p>
          )}
          {(said || known) && (
            <p class="knows" role="status">
              {!said && <Icon name="check" size={16} />}
              {said || `${who} can do this.`}
            </p>
          )}
          <div class="model-actions">
            {known ? (
              <button class="primary" aria-label={'Do it now, ' + title} onClick={() => void perform()}>
                Do it now
              </button>
            ) : (
              <button
                class="primary"
                aria-label={`Teach ${who} ${title}`}
                disabled={!!working || !targets.length}
                onClick={() => void teach()}
              >
                {working === 'teach' ? 'Teaching…' : 'Teach ' + who}
              </button>
            )}
            {acting && film ? (
              <button class="secondary" aria-label={'Film of ' + title} onClick={() => setPractice(null)}>
                Film
              </button>
            ) : (
              <button
                class="secondary"
                aria-label={'Rehearse ' + title}
                disabled={!!working || acting}
                onClick={() => void rehearse()}
              >
                {working === 'rehearse' ? 'Rehearsing…' : 'Rehearse'}
              </button>
            )}
          </div>
        </>
      )}
      <details>
        <summary>
          Details
          <Icon name="chevron" size={15} />
        </summary>
        {facts.map(
          ([name, value]) =>
            value && (
              <p class="line" key={name}>
                <span>{name}</span>
                <b>{value}</b>
              </p>
            ),
        )}
        <p class="links">
          <a href={policy.url} target="_blank" rel="noreferrer">
            Hugging Face ↗
          </a>
          {card?.simulator && (
            <a href={card.simulator} target="_blank" rel="noreferrer">
              Pollen’s simulator ↗
            </a>
          )}
        </p>
      </details>
    </article>
  )
}

const tabs = ['Gallery', 'All moves', 'By Pollen'] as const

export function MoveLibrary({
  first,
  robot,
  close,
  notify,
}: {
  /** The move to begin with, or none for the whole gallery. */
  first: string
  robot: Flock
  close: () => void
  notify: (text: string) => void
}) {
  const { targets } = robot
  const feed = useCatalog()
  const [tab, setTab] = useState<(typeof tabs)[number]>('Gallery')
  const [selected, select] = useState(first)
  const head = useRef<HTMLDivElement>(null)
  const galleryPosition = useRef<{ scroll: number; focus: HTMLElement | null }>({ scroll: 0, focus: null })
  const [query, setQuery] = useState('')
  const [found, setFound] = useState<Policy[] | null>(null)
  const [more, setMore] = useState(false)
  const [asked, setAsked] = useState('')
  const [error, setError] = useState('')
  const [again, setAgain] = useState(0)
  const turn = useRef(0)
  const browsing = tab === 'Gallery' && !selected
  function rememberGallery() {
    if (!browsing) return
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
    if (browsing) {
      const { scroll, focus } = galleryPosition.current
      body.scrollTop = scroll
      focus?.focus({ preventScroll: true })
    } else {
      body.scrollTop = 0
      if (selected) body.querySelector<HTMLButtonElement>('.back-to')?.focus({ preventScroll: true })
    }
  }, [tab, selected])
  useEffect(() => {
    const mine = ++turn.current
    setFound(null)
    setError('')
    if (browsing) return
    const search =
      tab === 'By Pollen'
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
          })
          .catch(e => mine === turn.current && setError(err(e))),
      tab === 'All moves' && query ? 350 : 0,
    )
    return () => clearTimeout(id)
  }, [query, tab, selected, again])

  const [paging, setPaging] = useState(false)
  async function showMore() {
    const mine = turn.current
    setPaging(true)
    try {
      const r = await api<{ moves: Policy[]; more: boolean }>(
        'moves?' + new URLSearchParams({ q: asked, skip: String(found?.length ?? 0) }),
      )
      if (mine !== turn.current) return
      setFound(old => [...(old ?? []), ...r.moves])
      setMore(r.more)
    } catch (e) {
      if (mine === turn.current) notify(err(e))
    } finally {
      setPaging(false)
    }
  }

  return (
    <div class="library">
      {selected ? (
        <button class="text-btn back-to" onClick={() => select('')}>
          <Icon name="chevron" size={16} rotate={90} />
          Back to the gallery
        </button>
      ) : (
        <p>
          {targets.length
            ? `Watch a move, then teach it to ${targets.map(d => d.name).join(', ')}.`
            : 'Choose a duck first, then teach it a move.'}
        </p>
      )}
      <div class="catalog-tabs" ref={head} role="group" aria-label="Where to look" hidden={!!selected}>
        {tabs.map(t => (
          <button
            key={t}
            aria-pressed={tab === t}
            onClick={() => {
              rememberGallery()
              setTab(t)
            }}
          >
            {t}
          </button>
        ))}
      </div>
      <Gallery
        hidden={!browsing}
        feed={feed}
        select={id => {
          rememberGallery()
          select(id)
        }}
        searchAll={words => {
          rememberGallery()
          setQuery(words)
          setTab('All moves')
        }}
      />
      {tab === 'All moves' && (
        <input
          class="search"
          type="search"
          value={query}
          maxLength={193}
          aria-label="Search moves"
          placeholder="Search everything on Hugging Face"
          onInput={e => setQuery(e.currentTarget.value)}
        />
      )}
      {error && (
        <div class="catalog-empty">
          <p role="alert">{error}</p>
          <button class="secondary" onClick={() => setAgain(again + 1)}>
            Try again
          </button>
        </div>
      )}
      {!browsing && !found && !error && (
        <p class="catalog-empty" role="status">
          Searching…
        </p>
      )}
      {!browsing && found && !found.length && <p class="catalog-empty">No published move matches that.</p>}
      {!browsing &&
        found?.map(policy => {
          const repo = policy.id.split('#')[0]
          const card = { ...feed.catalog?.policies.find(c => c.id === repo), ...feed.clips[repo] }
          return (
            <PolicyRow
              key={policy.id}
              policy={policy}
              card={card}
              robot={robot}
              watch={!!selected && found.length === 1}
              close={close}
              notify={notify}
            />
          )
        })}
      {!browsing && found && more && (
        <button class="secondary show-more" disabled={paging} onClick={() => void showMore()}>
          {paging ? 'Loading…' : 'Show more'}
        </button>
      )}
    </div>
  )
}
