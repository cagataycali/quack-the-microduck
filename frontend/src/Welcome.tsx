import { useState } from 'preact/hooks'
import { err, type Access, can } from './api'
import type { Show } from './Controls'
import { favorites } from './Drive'
import { Icon } from './icons'
import { places, type Place } from './Navigation'
import { SidePanel } from './SidePanel'
import { canEnable, free, type Flock } from './useFlock'

const remembered = 'duck-welcomed'
export const firstVisit = () => !localStorage.getItem(remembered)
export const welcomed = () => localStorage.setItem(remembered, 'yes')

const says: Record<Place, string> = {
  Drive: 'Hold the controls and see what it sees.',
  Talk: 'Write what it should do, in your own words.',
  Teach: 'Find moves that people trained and shared.',
  Roam: 'Let it map your home, wander and play.',
}

/** Offered once. It ends with the duck doing something, and with the four places to go on. */
export function Welcome({
  robot,
  cfg,
  go,
  close,
  show,
}: {
  robot: Flock
  cfg: Access
  go: (place: Place) => void
  close: () => void
  show: Show
}) {
  const [met, setMet] = useState(false)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState('')
  const duck = robot.focus ?? robot.targets.find(free) ?? robot.targets[0]
  const guest = !!cfg.guest
  const name = duck?.name ?? cfg.name
  // Its own expressions, and none that would make it sit down.
  const known = duck?.expressions.filter(face => !cfg.with_posture.includes(face)) ?? []
  const face = favorites.find(name => known.includes(name)) ?? known[0]
  const asks = !!duck && duck.mode === 'robot' && canEnable(guest)(duck)
  const able = !!duck && !!face && free(duck)
  async function hello() {
    setBusy(true)
    setFailure('')
    try {
      await robot.send('express', { name: face }, d => d.id === duck!.id && free(d))
      setMet(true)
    } catch (e) {
      setFailure(err(e))
    } finally {
      setBusy(false)
    }
  }
  if (met)
    return (
      <SidePanel label="Welcome" title="Nice to meet you" close={close}>
        <div class="welcome">
          <p class="lead">Four things to do with {name}. Start anywhere.</p>
          <div class="rows">
            {places
              .filter(([place]) => can(cfg, 'talk') || place !== 'Talk')
              .map(([place, icon]) => (
                <button class="row" key={place} onClick={() => go(place)}>
                  <span class="row-icon">
                    <Icon name={icon} size={20} />
                  </span>
                  <span class="row-text">
                    <b>{place}</b>
                    <small>{says[place]}</small>
                  </span>
                  <Icon name="chevron" size={16} rotate={-90} />
                </button>
              ))}
          </div>
          <p class="hint">
            Stop, at the top, ends walking, trips and games. You find this welcome again in the menu.
          </p>
        </div>
      </SidePanel>
    )
  return (
    <SidePanel label="Welcome" title={'Meet ' + name} close={close}>
      <div class="welcome">
        <p class="lead">
          {duck?.mode === 'robot'
            ? 'A small walking robot. Say hello and watch it answer.'
            : 'A small walking robot. This one is simulated, so nothing can break. Say hello and watch it answer.'}
        </p>
        {asks && (
          <p class="hint">
            {name} is a real duck. It moves only after you enable the controls, with a clear floor around
            it.
          </p>
        )}
        {!asks && !able && !busy && (
          <p class="hint" role="status">
            {!duck
              ? 'Connecting…'
              : !duck.online
                ? name + ' is offline. You can look around until it is back.'
                : duck.control.paused
                  ? 'Stop was pressed. Open Drive to go on.'
                  : (duck.control.blocked ?? name + ' is busy. Try again in a moment.')}
          </p>
        )}
        {failure && (
          <p class="error" role="alert">
            {failure}
          </p>
        )}
        <div class="welcome-actions">
          {asks ? (
            <button class="primary" onClick={() => show('arm')}>
              Enable controls
            </button>
          ) : (
            <button class="primary" disabled={!able || busy} onClick={() => void hello()}>
              Say hello
            </button>
          )}
          <button class="text-btn" onClick={close}>
            Skip
          </button>
        </div>
      </div>
    </SidePanel>
  )
}
