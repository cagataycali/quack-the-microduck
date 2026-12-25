import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, titleCase } from './api'
import { Icon } from './icons'
import './gallery.css'

type Video = { video: string; poster: string; authorVideo: boolean; webm?: string; sha?: string }
export type Card = Video & {
  id: string
  description: string
  event: string
  rollers: boolean
  mods: boolean
  license: string
  likes: number
  downloads: number
  modified: string
  simulator: string
}
type Catalog = { policies: Card[]; generated: string; stale: boolean }
const count = 12
const bookmarks = 'duck.gallery.saved'

function readSaved(): string[] {
  try {
    const ids = JSON.parse(localStorage.getItem(bookmarks) || '[]')
    if (Array.isArray(ids)) return ids.filter(id => typeof id === 'string')
  } catch {}
  return []
}

const label = (event: string) => titleCase(event.replaceAll('-', ' '))

// Videos load once they come near the screen, then play muted and looped while in view.
export const calm = () => window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false

/** The film of a move. A `still` one has no buttons: it is the picture on something to press. */
export function PolicyVideo({
  card,
  fallback,
  title,
  revision,
  hidden,
  still,
}: {
  hidden?: boolean
  still?: boolean
  card?: Video
  fallback?: string
  title: string
  revision?: string
}) {
  const [alternate, tryWebm] = useState(false)
  const [failed, fail] = useState('')
  const [near, setNear] = useState(false)
  const box = useRef<HTMLDivElement>(null)
  const player = useRef<HTMLVideoElement>(null)
  const seen = useRef(false)
  const clip = card?.video || fallback
  useEffect(() => {
    const element = box.current
    if (!element || typeof IntersectionObserver === 'undefined') return setNear(true)
    const watcher = new IntersectionObserver(
      ([entry]) => {
        seen.current = entry.isIntersecting
        if (entry.isIntersecting) setNear(true)
        const video = player.current
        if (!video) return
        if (entry.isIntersecting && !hidden && !calm()) void video.play().catch(() => {})
        else video.pause()
      },
      { rootMargin: '240px 0px' },
    )
    watcher.observe(element)
    return () => watcher.disconnect()
  }, [clip, failed, hidden])
  useEffect(() => {
    if (hidden) player.current?.pause()
  }, [hidden])
  if (!clip)
    return still ? (
      <span class="no-film">
        <Icon name="cube" size={22} />
        Watch it in 3D
      </span>
    ) : null
  const source = card?.video && !card.authorVideo ? 'Film by Pollen Robotics' : 'Film by its author'
  // Not a word more than we know: the film may show an older version than the one to learn.
  const older = revision && card?.sha && revision !== card.sha ? ', of an earlier version' : ''
  if (failed === clip)
    return still ? (
      <span class="no-film">Video unavailable here.</span>
    ) : (
      <p class="no-film" role="status">
        Video unavailable here.
        <button
          class="text-btn"
          onClick={() => {
            tryWebm(false)
            fail('')
          }}
        >
          Try again
        </button>
      </p>
    )
  return (
    <div class="clip-player" ref={box}>
      <video
        ref={player}
        controls={!still}
        playsInline
        muted
        loop
        preload={near ? 'auto' : 'none'}
        poster={card?.poster || undefined}
        aria-label={title + ', ' + source.toLowerCase()}
        key={clip}
        src={near ? (alternate && card?.webm ? card.webm : clip) : undefined}
        onLoadedData={e => {
          if (seen.current && !hidden && !calm()) void e.currentTarget.play().catch(() => {})
        }}
        onError={() => near && (card?.webm && !alternate ? tryWebm(true) : fail(clip))}
      />
      {!still && <small>{source + older}</small>}
    </div>
  )
}
export type Films = Record<string, Video>
/** The films of published moves, asked for once somebody looks. Without them there is just no picture. */
export function useFilms(wanted: boolean) {
  const [films, setFilms] = useState<Films>({})
  const asked = useRef(false)
  useEffect(() => {
    if (!wanted || asked.current) return
    asked.current = true
    void api<Films>('moves/previews')
      .then(setFilms)
      .catch(() => (asked.current = false))
  }, [wanted])
  return films
}
export function useCatalog() {
  const [clips, update] = useState<Record<string, Video>>({})
  const [catalog, setCatalog] = useState<Catalog | null>(null)
  const [error, setError] = useState('')
  const [retry, setRetry] = useState(0)
  useEffect(() => {
    let live = true
    setError('')
    void api<Record<string, Video>>('moves/previews')
      .then(data => {
        if (live) update(data)
      })
      .catch(() => {})
    void api<Catalog>('moves/gallery')
      .then(data => {
        if (live) setCatalog(data)
      })
      .catch(e => {
        if (live) setError(err(e))
      })
    return () => {
      live = false
    }
  }, [retry])

  return { catalog, clips, error, reload: () => setRetry(retry + 1) }
}
/** The name of a published move as a person would say it. */
export const title = (id: string) => label(id.split('/')[1].replace(/^microduck[-_]/i, ''))

/** Three moves to make somebody curious: the favourites of the gallery that these ducks do not know yet and need
 *  nothing extra for, with others every day. */
export function useFresh(wanted: boolean, known: Set<string | undefined>) {
  const [cards, setCards] = useState<Card[]>([])
  const asked = useRef(false)
  useEffect(() => {
    if (!wanted || asked.current) return
    asked.current = true
    void api<Catalog>('moves/gallery')
      .then(({ policies }) => setCards(policies.filter(c => c.poster && !c.rollers && !c.mods)))
      .catch(() => (asked.current = false))
  }, [wanted])
  const left = cards.filter(c => !known.has(c.id)).slice(0, 24)
  const at = (Math.floor(Date.now() / 86_400_000) * 3) % (left.length || 1)
  return [...left.slice(at), ...left.slice(0, at)].slice(0, 3)
}

export function Gallery({
  select,
  searchAll,
  hidden,
  feed,
}: {
  select: (id: string) => void
  searchAll: (query: string) => void
  hidden: boolean
  feed: ReturnType<typeof useCatalog>
}) {
  const { catalog, error, reload } = feed
  const [videos, filterVideos] = useState(false)
  const [query, setQuery] = useState('')
  const [event, setEvent] = useState('')
  const [order, setOrder] = useState('featured')
  const [gear, setGear] = useState('')
  const [page, setPage] = useState(0)
  const [saved, setSaved] = useState(readSaved)
  const [onlySaved, filterSaved] = useState(false)
  const [temporary, setTemporary] = useState(false)
  const [expanded, expand] = useState(false)
  function bookmark(id: string) {
    const next = saved.includes(id) ? saved.filter(s => s !== id) : [...saved, id]
    setSaved(next)
    try {
      localStorage.setItem(bookmarks, JSON.stringify(next))
      setTemporary(false)
    } catch {
      setTemporary(true)
    }
  }
  function clearFilters() {
    setQuery('')
    setEvent('')
    setGear('')
    filterVideos(false)
    filterSaved(false)
    setOrder('featured')
    setPage(0)
  }
  if (hidden && (error || !catalog)) return null
  if (error)
    return (
      <div class="catalog-empty" role="alert">
        <p>{error.replace(/\.$/, '')}. What your ducks have learned works without the gallery.</p>
        <button class="secondary" onClick={reload}>
          Try again
        </button>
      </div>
    )
  if (!catalog)
    return (
      <p class="catalog-empty" role="status">
        Opening the gallery…
      </p>
    )
  const cards = catalog.policies.map(c => ({ ...c, ...feed.clips[c.id] }))
  const events = [...new Set(cards.map(c => c.event).filter(Boolean))].sort()
  const words = query
    .trim()
    .toLowerCase()
    .split(/[\s/_-]+/)
    .filter(Boolean)
  const savedCount = cards.filter(c => saved.includes(c.id)).length
  const matches = cards.filter(
    c =>
      (!videos || !!c.video) &&
      (!onlySaved || saved.includes(c.id)) &&
      (!event || c.event === event) &&
      (!gear || (gear === 'stock' ? !c.rollers && !c.mods : gear === 'rollers' ? c.rollers : c.mods)) &&
      words.every(w => [c.id, c.event, c.description, c.license].join(' ').toLowerCase().includes(w)),
  )
  if (order === 'likes') matches.sort((a, b) => b.likes - a.likes)
  if (order === 'downloads') matches.sort((a, b) => b.downloads - a.downloads)
  if (order === 'recent') matches.sort((a, b) => b.modified.localeCompare(a.modified))
  const current = Math.min(page, Math.max(0, Math.ceil(matches.length / count) - 1))
  const start = current * count
  const chosen = [gear, event, order !== 'featured', videos].filter(Boolean).length
  const navigate = (next: number, button: HTMLButtonElement) => {
    setPage(next)
    button.closest('.dialog-body')?.scrollTo(0, 0)
  }
  const pick = (name: string, value: string, set: (value: string) => void, all: [string, string][]) => (
    <label>
      {name}
      <select
        aria-label={name}
        value={value}
        onChange={e => {
          set(e.currentTarget.value)
          setPage(0)
        }}
      >
        {all.map(([key, text]) => (
          <option key={key} value={key}>
            {text}
          </option>
        ))}
      </select>
    </label>
  )
  return (
    <section class="gallery" hidden={hidden} aria-label="Gallery">
      <div class="catalog-filters">
        <input
          class="search"
          aria-label="Search gallery"
          type="search"
          placeholder="Find a move"
          value={query}
          onInput={e => {
            setQuery(e.currentTarget.value)
            setPage(0)
          }}
        />
        <button class="secondary" aria-expanded={expanded} onClick={() => expand(!expanded)}>
          <Icon name="sliders" size={16} />
          Filters{chosen > 0 && ' · ' + chosen}
        </button>
      </div>
      {expanded && (
        <div class="catalog-choices">
          {pick('Kind', event, setEvent, [
            ['', 'All kinds'],
            ...events.map((e): [string, string] => [e, label(e)]),
          ])}
          {pick('Made for', gear, setGear, [
            ['', 'All ducks'],
            ['stock', 'A standard duck'],
            ['rollers', 'A duck on rollers'],
            ['mods', 'A modified duck'],
          ])}
          {pick('First', order, setOrder, [
            ['featured', 'As in the gallery'],
            ['likes', 'Most liked'],
            ['downloads', 'Most downloaded'],
            ['recent', 'Newest'],
          ])}
          <label class="clip-filter">
            <input
              type="checkbox"
              checked={videos}
              onChange={e => {
                filterVideos(e.currentTarget.checked)
                setPage(0)
              }}
            />
            With a film ({cards.filter(c => c.video).length})
          </label>
        </div>
      )}
      {catalog.stale && <p role="status">The gallery cannot be reached. This is how it was last time.</p>}
      {temporary && <p role="status">Saved moves will be forgotten when you close Find moves.</p>}
      <div class="catalog-count">
        <span aria-live="polite">
          {matches.length
            ? start + 1 + '–' + Math.min(start + count, matches.length) + ' of ' + matches.length
            : 'No matches'}
        </span>
        {(savedCount > 0 || onlySaved) && (
          <button
            class="text-btn"
            aria-pressed={onlySaved}
            onClick={() => {
              filterSaved(!onlySaved)
              setPage(0)
            }}
          >
            <Icon name="bookmark" size={15} />
            Saved ({savedCount})
          </button>
        )}
        {(query || onlySaved || chosen > 0) && (
          <button class="text-btn" onClick={clearFilters}>
            Show all
          </button>
        )}
        {matches.length > count && (
          <div class="catalog-pages">
            <button
              class="icon"
              aria-label="Previous"
              title="Previous"
              disabled={!current}
              onClick={e => navigate(current - 1, e.currentTarget)}
            >
              <Icon name="chevron" rotate={90} size={18} />
            </button>
            <button
              class="icon"
              aria-label="Next"
              title="Next"
              disabled={start + count >= matches.length}
              onClick={e => navigate(current + 1, e.currentTarget)}
            >
              <Icon name="chevron" rotate={-90} size={18} />
            </button>
          </div>
        )}
      </div>
      {!matches.length && (
        <div class="catalog-empty">
          <p>
            {onlySaved && !savedCount
              ? 'Use the bookmark on a move to save it in this browser.'
              : 'The gallery has no such move.'}
          </p>
          {query.trim() && !onlySaved && (
            <button class="secondary" onClick={() => searchAll(query.trim())}>
              Search all published moves
            </button>
          )}
        </div>
      )}
      <div class="catalog-grid">
        {matches.slice(start, start + count).map(c => {
          const [owner] = c.id.split('/')
          return (
            <article key={c.id} class="move-card" aria-label={c.id}>
              <button class="open-move" onClick={() => select(c.id)}>
                <PolicyVideo card={c} title={title(c.id)} hidden={hidden} still />
                <b>{title(c.id)}</b>
                <small>
                  {[owner, c.event && label(c.event)].filter(Boolean).join(' · ')}
                  {(c.rollers || c.mods) && (
                    <em>{c.rollers ? 'Only for a duck on rollers' : 'Only for a modified duck'}</em>
                  )}
                </small>
                {c.description && <span>{c.description}</span>}
              </button>
              <button
                class="icon bookmark"
                aria-label={'Save ' + c.id}
                aria-pressed={saved.includes(c.id)}
                title={saved.includes(c.id) ? 'Remove from saved' : 'Save in this browser'}
                onClick={() => bookmark(c.id)}
              >
                <Icon name="bookmark" size={18} />
              </button>
            </article>
          )
        })}
      </div>
      <p class="hint">
        The gallery is made by{' '}
        <a href="https://pollen-robotics.com/microduck/policies/" target="_blank" rel="noreferrer">
          Pollen Robotics ↗
        </a>
      </p>
    </section>
  )
}
