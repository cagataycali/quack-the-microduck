import { can, type Access } from './api'
import { useLayoutEffect, useRef, useState } from 'preact/hooks'
import { sections, type Panel, type Section, type Show } from './Controls'
import { Icon, type IconName } from './icons'
import type { Place } from './Navigation'
import type { Flock } from './useFlock'
import { mood } from './mood'

type Destination = {
  title: string
  group: string
  icon: IconName
  open: () => void
  note?: string
  keywords?: string
}

/** The way to everything that is not one of the four places. Nobody has to know the words: it is a list first. */
export function QuickSearch({
  robot,
  cfg,
  show,
  navigate,
  dark,
  toggleTheme,
  arena,
  recording,
  lock,
}: {
  robot: Flock
  cfg: Access
  show: Show
  navigate: (next: Panel | Place, section?: Section) => void
  dark: boolean
  toggleTheme: () => void
  arena: () => void
  recording: string
  lock: () => void
}) {
  const [query, setQuery] = useState('')
  const [index, setIndex] = useState(0)
  const input = useRef<HTMLInputElement>(null)
  const results = useRef<HTMLDivElement>(null)
  const { ducks, focus } = robot
  const { guest, preview } = cfg
  const destinations: Destination[] = []
  const add = (group: string, title: string, icon: IconName, open: () => void, note = '', keywords = '') =>
    destinations.push({ group, title, icon, open, note, keywords })
  const view = (id: string) => {
    show(null)
    robot.show(id)
  }
  const all = 'Dashboard'
  // What people open most comes first.
  if (can(cfg, 'teach'))
    add(
      all,
      'Find moves',
      'spark',
      () => show('moves'),
      'Something new to teach',
      'library policies videos hugging face teach',
    )
  if (can(cfg, 'agents'))
    add(
      all,
      'Agents',
      'agents',
      () => show('agents'),
      'The Thinker, voice, Telegram and memory',
      'microphone',
    )
  if (can(cfg, 'settings'))
    add(all, 'Settings', 'settings', () => show('settings'), '', 'model provider reasoning passkeys phones')
  if (!guest && !preview)
    add(all, 'Invite a friend', 'friends', () => show('friends'), '', 'guests share invitation friends')
  if (can(cfg, 'runs'))
    add(
      all,
      'Runs',
      'dataset',
      () => show('runs'),
      recording || 'What was recorded, to review and share',
      'dataset recordings export sync hugging face replay history',
    )
  if (can(cfg, 'settings')) add(all, 'Team arena', 'orbit', arena, 'Simulate four ducks together')
  if (focus) {
    const { name, id } = focus
    if (can(cfg, 'care'))
      add(
        name,
        'Care for ' + name,
        'heart',
        () => show('care', id),
        '',
        'health wifi photos pictures updates power battery',
      )
    if (can(cfg, 'settings'))
      add(name, name + ' settings', 'sliders', () => show('duck', id), '', 'rename colour network address')
    add(
      name,
      'About ' + name,
      'pulse',
      () => navigate('Duck'),
      'Battery, details and other ducks',
      'telemetry signals measurements temperature speed recording joints readings',
    )
  }
  if (ducks.length > 1) {
    add('Ducks', 'All ducks', 'grid', () => view(''), '', 'flock')
    for (const duck of ducks) add('Ducks', duck.name, 'cube', () => view(duck.id), mood(duck).text)
  }
  if (can(cfg, 'settings'))
    add(ducks.length > 1 ? 'Ducks' : 'More', 'Add a duck', 'plus', () => show('duck'), '', 'pair connect')
  if (can(cfg, 'log')) add('More', 'Activity log', 'clock', () => show('activity'), '', 'events history')
  add('More', 'Keyboard shortcuts', 'keyboard', () => show('keys'), '', 'keys help')
  add('More', 'Welcome', 'bulb', () => navigate('Welcome'), 'Meet your duck again', 'help start tour hello')
  add(
    'More',
    dark ? 'Light theme' : 'Dark theme',
    dark ? 'sun' : 'moon',
    () => {
      toggleTheme()
      show(null)
    },
    '',
    'appearance',
  )
  if (!preview)
    add('More', guest ? 'Leave' : 'Lock dashboard', 'lock', lock, '', 'sign out log out session')
  // These have their own way in, so they only answer somebody who looks for them.
  if (query.trim()) {
    if (can(cfg, 'talk'))
      add('Places', 'Talk', 'chat', () => navigate('Talk'), '', 'chat ask agent message conversation')
    for (const [section, panel, title, icon, keywords] of sections)
      add(panel, title, icon, () => navigate(panel, section), '', keywords)
  }
  const words = query.toLowerCase().trim().split(/\s+/)
  const matches = destinations.filter(row => {
    const text = [row.title, row.group, row.note, row.keywords].join(' ').toLowerCase()
    return words.every(word => text.includes(word))
  })
  const current = Math.min(index, matches.length - 1)
  useLayoutEffect(() => {
    results.current?.querySelector('[aria-selected="true"]')?.scrollIntoView({ block: 'nearest' })
  }, [current, query])
  return (
    <div class="quick-search">
      <label>
        <Icon name="search" size={20} />
        <input
          ref={input}
          role="combobox"
          aria-label="Search dashboard"
          aria-controls="destinations"
          aria-expanded={matches.length > 0}
          aria-autocomplete="list"
          aria-activedescendant={current >= 0 ? 'destination-' + current : undefined}
          placeholder="Search"
          // On a touch screen the keyboard would cover the list.
          autoFocus={window.matchMedia('(pointer: fine)').matches}
          autoComplete="off"
          spellcheck={false}
          value={query}
          onInput={e => {
            setQuery(e.currentTarget.value)
            setIndex(0)
            if (results.current) results.current.scrollTop = 0
          }}
          onKeyDown={e => {
            if (e.isComposing || e.keyCode === 229 || e.altKey || e.metaKey || e.ctrlKey) return
            if (e.key === 'Enter') {
              e.preventDefault()
              if (!e.repeat) matches[current]?.open()
            }
            if (matches.length && (e.key === 'ArrowDown' || e.key === 'ArrowUp')) {
              e.preventDefault()
              setIndex((current + (e.key === 'ArrowDown' ? 1 : -1) + matches.length) % matches.length)
            }
          }}
        />
        {query && (
          <button
            class="icon"
            aria-label="Clear search"
            onClick={() => {
              setQuery('')
              setIndex(0)
              input.current?.focus()
            }}
          >
            <Icon name="close" size={16} />
          </button>
        )}
      </label>
      <div id="destinations" role="listbox" aria-label="Destinations" ref={results}>
        {matches.map((row, i) => (
          <div
            role="presentation"
            key={row.group + i}
            data-group={row.group !== matches[i - 1]?.group ? row.group : undefined}
          >
            <div role="option" id={'destination-' + i} aria-selected={i === current} onClick={row.open}>
              <Icon name={row.icon} size={17} />
              <span>
                {row.title}
                {row.note && <small>{row.note}</small>}
              </span>
              <Icon name="up" rotate={90} size={15} />
            </div>
          </div>
        ))}
      </div>
      {!matches.length && <p role="status">No matches. Try a duck’s name, or a word like “battery”.</p>}
      <footer>
        <span>↑ ↓ &nbsp; Navigate</span>
        <span>Enter &nbsp; Open</span>
        <span>Esc &nbsp; Close</span>
      </footer>
    </div>
  )
}
