import { nowLabel, type Access } from './api'
import { Icon } from './icons'
import { mood } from './mood'
import type { Flock } from './useFlock'
import type { Panel, Show } from './Controls'

const until = (ts: number) =>
  new Date(ts * 1000).toLocaleDateString([], { weekday: 'short' }) + ' ' + nowLabel(ts)

export function FlockBar({
  arena,
  robot,
  cfg,
  setDialog,
  panel,
  reveal,
}: {
  arena: () => void
  robot: Flock
  cfg: Access
  setDialog: Show
  panel: Panel | null
  reveal: (panel: Panel | null) => void
}) {
  const { ducks, focus } = robot
  return (
    <nav class="flock" aria-label="Ducks">
      {ducks.length > 1 && (
        <label class="duck-switcher">
          <Icon name={focus ? 'cube' : 'grid'} size={16} />
          <b>{focus?.name ?? 'All ducks'}</b>
          <Icon name="chevron" size={14} />
          <select
            aria-label="Switch duck"
            value={focus?.id ?? ''}
            onChange={e => {
              robot.show(e.currentTarget.value)
              window.scrollTo(0, 0)
            }}
          >
            <option value="">All ducks</option>
            {ducks.map(duck => (
              <option key={duck.id} value={duck.id}>
                {duck.name}
              </option>
            ))}
          </select>
        </label>
      )}
      <div class="flock-list">
        {ducks.length > 1 && (
          <button aria-pressed={!focus} onClick={() => robot.show('')}>
            <Icon name="grid" size={15} />
            All ducks
          </button>
        )}
        {ducks.map(duck => {
          const now = mood(duck)
          return (
            <button
              key={duck.id}
              aria-pressed={focus?.id === duck.id}
              title={now.text}
              onClick={() => robot.show(duck.id)}
            >
              <i class={'dot ' + (now.warn ? '' : 'well')} />
              <span>{duck.name}</span>
            </button>
          )
        })}
      </div>
      {!cfg.guest && (
        <button
          class="arena-open"
          aria-label="Team arena"
          onClick={arena}
          title="Simulate four ducks together"
        >
          <Icon name="orbit" size={17} /> <span>Arena</span>
        </button>
      )}
      {cfg.guest ? (
        <span class="flock-note">
          {cfg.guest.name} · until {until(cfg.guest.expires)}
        </span>
      ) : (
        <div class="flock-actions">
          {focus && (
            <button onClick={() => setDialog('care', focus.id)} aria-label={'Care for ' + focus.name}>
              <Icon name="heart" size={16} />
              <span>Care</span>
            </button>
          )}
          {focus && (
            <button
              class="icon"
              aria-label={focus.name + ' settings'}
              title={focus.name + ' settings'}
              onClick={() => setDialog('duck', focus.id)}
            >
              <Icon name="sliders" size={17} />
            </button>
          )}
          <button onClick={() => setDialog('duck')} aria-label="Add a duck">
            <Icon name="plus" size={15} />
            <span>Add a duck</span>
          </button>
          {!cfg.preview && (
            <button onClick={() => setDialog('friends')} aria-label="Invite a friend">
              <Icon name="friends" size={17} />
              <span>Invite a friend</span>
            </button>
          )}
        </div>
      )}
      <button
        id="controls-toggle"
        aria-controls="robot-panel"
        aria-expanded={!!panel}
        aria-label={panel ? 'Hide controls' : 'Show controls'}
        onClick={() => reveal(panel ? null : 'Controls')}
      >
        <Icon name="gamepad" size={18} />
        Controls
        <Icon name="chevron" size={14} rotate={panel ? 180 : 0} />
      </button>
    </nav>
  )
}
