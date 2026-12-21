import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, titleCase } from './api'
import { Icon } from './icons'
import './gallery.css'

type Video = { video: string; poster: string; authorVideo: boolean; webm?: string; sha?: string }
type Card = Video & {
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
const calm = () => window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false

export function PolicyVideo({
  card,
  fallback,
  title,
  revision,
  hidden,
}: {
  hidden?: boolean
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
  if (!clip) return null
  const source =
    (card?.video && !card.authorVideo ? 'Pollen preview' : 'Author video') +
    (revision && card?.sha && revision !== card.sha ? ' · ' + card.sha.slice(0, 7) : '')
  if (failed === clip)
    return (
      <div class="catalog-actions" role="status">
        <span class="hint">Video unavailable here.</span>
        <a href={clip} target="_blank" rel="noreferrer">
          Open video ↗
        </a>
        <button
          class="text-btn"
          onClick={() => {
            tryWebm(false)
            fail('')
          }}
        >
          Retry
        </button>
      </div>
    )
  return (
    <div class="clip-player" ref={box}>
      <video
        ref={player}
        controls
        playsInline
        muted
        loop
        preload={near ? 'auto' : 'none'}
        poster={card?.poster || undefined}
        aria-label={title + ' · ' + source}
        key={clip}
        src={near ? (alternate && card?.webm ? card.webm : clip) : undefined}
        onLoadedData={e => {
          if (seen.current && !hidden && !calm()) void e.currentTarget.play().catch(() => {})
        }}
        onError={() => near && (card?.webm && !alternate ? tryWebm(true) : fail(clip))}
      />
      <div>
        <a href={clip} target="_blank" rel="noreferrer">
          {source} ↗
        </a>
      </div>
    </div>
  )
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
export function Gallery({
  select,
  hidden,
  feed,
}: {
  select: (id: string, play?: boolean) => void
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
      <p role="alert">
        {error}{' '}
        <button class="text-btn" onClick={reload}>
          Retry
        </button>
      </p>
    )
  if (!catalog) return <p role="status">Opening Pollen’s gallery…</p>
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
  const navigate = (next: number, button: HTMLButtonElement) => {
    setPage(next)
    button.closest('.dialog-body')?.scrollTo(0, 0)
  }
  return (
    <section class="gallery" hidden={hidden} aria-label="Pollen gallery">
      <div class="catalog-filters">
        <input
          class="search"
          aria-label="Search gallery"
          type="search"
          placeholder="Find a move"
          title="Search by move, author or event"
          value={query}
          onInput={e => {
            setQuery(e.currentTarget.value)
            setPage(0)
          }}
        />
        <button class="secondary filter-toggle" aria-expanded={expanded} onClick={() => expand(!expanded)}>
          <Icon name="sliders" size={16} />
          Filters
          {(gear || event || order !== 'featured') &&
            ' · ' + [gear, event, order !== 'featured'].filter(Boolean).length}
        </button>
        <select
          aria-label="Event"
          value={event}
          onChange={e => {
            setEvent(e.currentTarget.value)
            setPage(0)
          }}
        >
          <option value="">All events</option>
          {events.map(name => (
            <option key={name} value={name}>
              {label(name)}
            </option>
          ))}
        </select>
        <select
          aria-label="Hardware"
          value={gear}
          onChange={e => {
            setGear(e.currentTarget.value)
            setPage(0)
          }}
        >
          <option value="">All hardware</option>
          <option value="stock">Standard</option>
          <option value="rollers">Rollers</option>
          <option value="mods">Modified</option>
        </select>
        <select
          aria-label="Sort policies"
          value={order}
          onChange={e => {
            setOrder(e.currentTarget.value)
            setPage(0)
          }}
        >
          <option value="featured">Pollen order</option>
          <option value="likes">Most liked</option>
          <option value="downloads">Downloads</option>
          <option value="recent">Newest</option>
        </select>
      </div>
      <div class="catalog-tools">
        <label class="clip-filter">
          <input
            type="checkbox"
            checked={videos}
            onChange={e => {
              filterVideos(e.currentTarget.checked)
              setPage(0)
            }}
          />
          With video · {cards.filter(c => c.video).length}
        </label>
        <label class="clip-filter">
          <input
            type="checkbox"
            checked={onlySaved}
            onChange={e => {
              filterSaved(e.currentTarget.checked)
              setPage(0)
            }}
          />
          Saved · {savedCount}
        </label>
        {(query || videos || onlySaved || gear || event || order !== 'featured') && (
          <button class="text-btn" onClick={clearFilters}>
            Clear filters
          </button>
        )}
        <a href="https://pollen-robotics.com/microduck/policies/" target="_blank" rel="noreferrer">
          Pollen Robotics ↗
        </a>
      </div>
      {catalog.stale && <p role="status">Showing the last available gallery.</p>}
      {temporary && <p role="status">Saved moves will be forgotten when you close Find moves.</p>}
      <div class="catalog-count">
        <span aria-live="polite">
          {matches.length
            ? start + 1 + '–' + Math.min(start + count, matches.length) + ' of ' + matches.length
            : 'No matches'}
        </span>
        {matches.length > count && (
          <div class="catalog-pages">
            <button
              class="text-btn"
              disabled={!current}
              onClick={e => navigate(current - 1, e.currentTarget)}
            >
              <Icon name="chevron" rotate={90} size={14} />
              Previous
            </button>
            <button
              class="text-btn"
              disabled={start + count >= matches.length}
              onClick={e => navigate(current + 1, e.currentTarget)}
            >
              Next
              <Icon name="chevron" rotate={-90} size={14} />
            </button>
          </div>
        )}
      </div>
      {!matches.length && (
        <p class="catalog-empty">
          {onlySaved && !savedCount
            ? 'Use the bookmark on a move to save it in this browser.'
            : 'Try a different search or clear your filters.'}
        </p>
      )}
      <div class="catalog-grid">
        {matches.slice(start, start + count).map(c => {
          const [owner, name] = c.id.split('/')
          return (
            <article key={c.id} class="move-card" aria-label={c.id}>
              <div class="move-heading">
                <div>
                  <b>{label(name.replace(/^microduck[-_]/i, ''))}</b>
                  <a href={'https://huggingface.co/' + c.id} target="_blank" rel="noreferrer">
                    {owner} ↗
                  </a>
                </div>
                <button
                  class="icon bookmark"
                  aria-label={'Save ' + c.id}
                  aria-pressed={saved.includes(c.id)}
                  title={saved.includes(c.id) ? 'Remove from saved' : 'Save in this browser'}
                  onClick={() => bookmark(c.id)}
                >
                  <Icon name="bookmark" />
                </button>
              </div>
              {c.video ? (
                <PolicyVideo card={c} title={c.id} hidden={hidden} />
              ) : (
                <button
                  class="preview-3d"
                  aria-label={'Preview in 3D · ' + c.id}
                  onClick={() => select(c.id, true)}
                >
                  <Icon name="cube" size={17} /> Preview in 3D
                </button>
              )}
              <div class="move-tags">
                {c.event && <span>{label(c.event)}</span>}
                {c.rollers && <span>Rollers</span>}
                {c.mods && <span>Modified hardware</span>}
                {c.license && <span>{c.license}</span>}
              </div>
              {c.description && <p>{c.description}</p>}
              <div class="catalog-tags">
                {c.likes.toLocaleString()} {c.likes === 1 ? 'like' : 'likes'} ·{' '}
                {c.downloads.toLocaleString()} {c.downloads === 1 ? 'download' : 'downloads'}
              </div>
              <div class="catalog-actions">
                <button class="secondary small" aria-label={'Inspect ' + c.id} onClick={() => select(c.id)}>
                  Inspect
                </button>
                <a target="_blank" rel="noreferrer" href={c.simulator}>
                  Simulator ↗
                </a>
              </div>
            </article>
          )
        })}
      </div>
    </section>
  )
}
