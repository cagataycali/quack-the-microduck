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
  keywords?: string
}

export function QuickSearch({
  robot,
  guest,
  preview,
  show,
  navigate,
  dark,
  toggleTheme,
}: {
  robot: Flock
  guest: boolean
  preview: boolean
  show: Show
  navigate: (next: Panel | Place, section?: Section) => void
  dark: boolean
  toggleTheme: () => void
}) {
  const [query, setQuery] = useState('')
  const [index, setIndex] = useState(0)
  const input = useRef<HTMLInputElement>(null)
  const results = useRef<HTMLDivElement>(null)
  const { ducks, focus } = robot
  const destinations: Destination[] = []
  const add = (group: string, title: string, icon: IconName, open: () => void, keywords = '') =>
    destinations.push({ group, title, icon, open, keywords })
  const view = (id: string) => {
    show(null)
    robot.show(id)
    window.scrollTo(0, 0)
  }
  if (!guest) {
    add('Shortcuts', 'Talk', 'chat', () => navigate('Talk'), 'chat ask agent message conversation')
    add('Shortcuts', 'Find moves', 'search', () => show('moves'), 'library policies videos hugging face')
  }
  add(
    'Shortcuts',
    'Telemetry',
    'pulse',
    () => navigate('Telemetry'),
    'battery signals measurements temperature speed recording joints',
  )
  if (focus && !guest)
    add(
      'Shortcuts',
      'Care for ' + focus.name,
      'heart',
      () => show('care', focus.id),
      'health wifi photos updates',
    )
  if (!guest) {
    add('Dashboard', 'Agents', 'agents', () => show('agents'), 'voice thinker telegram memory microphone')
    add(
      'Dashboard',
      'Runs',
      'dataset',
      () => show('runs'),
      'dataset recordings export sync hugging face replay history',
    )
    add('Dashboard', 'Activity log', 'clock', () => show('activity'), 'events history')
    add('Dashboard', 'Settings', 'settings', () => show('settings'), 'model provider reasoning passkeys')
  }
  add('Dashboard', 'Keyboard shortcuts', 'keyboard', () => show('keys'), 'keys help')
  add(
    'Dashboard',
    dark ? 'Light theme' : 'Dark theme',
    dark ? 'sun' : 'moon',
    () => {
      toggleTheme()
      show(null)
    },
    'appearance',
  )
  if (ducks.length > 1) {
    add('Ducks', 'All ducks', 'grid', () => view(''), 'flock')
    for (const duck of ducks) add('Ducks', duck.name, 'cube', () => view(duck.id), mood(duck).text)
  }
  if (!guest) {
    if (focus)
      add('Ducks', focus.name + ' settings', 'sliders', () => show('duck', focus.id), 'rename network')
    add('Ducks', 'Add a duck', 'plus', () => show('duck'), 'pair connect')
    if (!preview) add('Ducks', 'Invite a friend', 'friends', () => show('friends'), 'guests share')
  }
  for (const [section, panel, title, icon, keywords] of sections)
    add(panel, title, icon, () => navigate(panel, section), keywords)
  const words = query.toLowerCase().trim().split(/\s+/)
  const matches = destinations.filter(row => {
    const text = [row.title, row.group, row.keywords].join(' ').toLowerCase()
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
          placeholder="Find a duck or tool"
          autoFocus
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
              <span>{row.title}</span>
              <Icon name="up" rotate={90} size={15} />
            </div>
          </div>
        ))}
      </div>
      {!matches.length && <p role="status">No matches. Try a duck’s name or a tool like “Moves”.</p>}
      <footer>
        <span>↑ ↓ &nbsp; Navigate</span>
        <span>Enter &nbsp; Open</span>
        <span>Esc &nbsp; Close</span>
      </footer>
    </div>
  )
}
