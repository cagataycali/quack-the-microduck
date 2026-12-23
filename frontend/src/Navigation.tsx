import { Icon, type IconName } from './icons'

/** What people do with a duck. Everything else in the dashboard serves one of these four. */
export type Place = 'Drive' | 'Talk' | 'Teach' | 'Roam'

export const places: [Place, IconName, string][] = [
  ['Drive', 'gamepad', 'Take it for a walk'],
  ['Talk', 'chat', 'Just say it'],
  ['Teach', 'spark', 'Show it a trick'],
  ['Roam', 'map', 'Let it find its own way'],
]

export function Navigation({
  at,
  go,
  close,
  talk,
}: {
  at: string | null
  go: (place: Place) => void
  close: () => void
  /** Whether there is a chat: not for a friend who only drives or watches. */
  talk: boolean
}) {
  return (
    <nav class="places" aria-label="Main">
      {places
        .filter(([place]) => talk || place !== 'Talk')
        .map(([place, icon, promise]) => (
          <button
            key={place}
            id={'to-' + place}
            title={promise}
            aria-pressed={at === place}
            onClick={() => (at === place ? close() : go(place))}
          >
            <Icon name={icon} size={19} />
            {place}
          </button>
        ))}
    </nav>
  )
}
