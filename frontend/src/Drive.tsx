import type { ComponentChildren } from 'preact'
import { useLayoutEffect, useState } from 'preact/hooks'
import { err, titleCase, type Access, type Duck } from './api'
import { Light, Pose, Sounds, type Act } from './Body'
import type { Command, DialogName, Show } from './Controls'
import { Face, Icon } from './icons'
import { HoldKey, Stick, useOneFinger } from './Stick'
import { directions, useDrive, type Hold } from './useDrive'
import { canWalk, free, ready, type Flock } from './useFlock'
import './drive.css'

export const favorites = ['curious', 'excited', 'laugh', 'yes', 'no', 'sad']
const shares = [0.5, 0.75, 1]
const labels = ['Gentle', 'Normal', 'Fast']

/** Walking, faces, the head and body, sounds and the light. It stays loaded for the gamepad, which drives in Teach and Roam too. */
export function Drive({
  robot,
  cfg,
  open,
  keys,
  touch,
  stuck,
  usingCamera,
  cameraStale,
  command,
  setDialog,
  notify,
}: {
  robot: Flock
  cfg: Access
  /** Nothing is in the way of driving: the panel is open, with no dialog and no recording. */
  open: boolean
  /** Its buttons are on the screen. Elsewhere the arrow keys scroll, and a letter must not make a duck walk. */
  keys: boolean
  /** People touch this screen, so there is a stick instead of keys. */
  touch: boolean
  /** No duck can walk, and what stands above says why and what to do. */
  stuck: boolean
  usingCamera: boolean
  cameraStale: boolean
  command: Command
  setDialog: Show
  notify: (text: string) => void
}) {
  const [speed, setSpeed] = useState(1)
  const [all, setAll] = useState(false)
  const preset = shares.map(share => Math.round(share * cfg.reach.speed * 100) / 100)
  const { targets, focus } = robot
  const able = targets.filter(ready)
  const shown = focus ?? able[0] ?? null
  const armed = targets.some(d => d.control.armed)
  const driveDisabled = !targets.some(canWalk) || cameraStale || !open
  const hold = useDrive(robot, !driveDisabled, keys, preset[speed], usingCamera)
  useLayoutEffect(() => {
    if (cameraStale && hold.active.length && armed) hold.release()
  }, [cameraStale, hold.active.length, armed, hold.release])
  const available = [...new Set(targets.flatMap(d => d.expressions))]
  const faces = available.length
    ? [
        ...favorites.filter(key => available.includes(key)),
        ...available.filter(key => !favorites.includes(key)),
      ]
    : favorites
  const shows = (name: string) => (d: Duck) => ready(d) && d.expressions.includes(name)
  const canSit = (d: Duck) => d.seat === false && d.locomotion !== 'roller'
  const down = targets.some(canSit) || !targets.some(d => d.seat === true)
  function express(name: string) {
    if (cfg.with_posture.includes(name)) setDialog('posture')
    else void command('express', { name }, shows(name))
  }
  const act: Act = (action, params) =>
    command(action, params, ['head', 'pose', 'mouth'].includes(action) ? free : ready)

  const pace = (
    <label class="pad-button speed" title="How fast these buttons and the keys walk it">
      <Icon name="speed" size={20} />
      <span>{labels[speed]}</span>
      <select aria-label="Drive speed" value={speed} onChange={e => setSpeed(+e.currentTarget.value)}>
        {preset.map((v, i) => (
          <option value={i} key={i}>
            {labels[i]} · {v.toFixed(2)} m/s
          </option>
        ))}
      </select>
    </label>
  )
  // Only a duck that sits needs this to walk, so then it is what to press.
  const seat = targets.some(d => d.seat != null) && (
    <button
      class={'pad-button seat' + (down ? '' : ' next')}
      disabled={!able.length || (down && !targets.some(canSit))}
      onClick={() =>
        void command(
          'seat',
          { name: down ? 'sit' : 'stand' },
          d => ready(d) && (down ? canSit(d) : d.seat === true),
        )
      }
    >
      <Icon name="sit" size={20} />
      <span>{down ? 'Sit down' : 'Stand up'}</span>
    </button>
  )
  return (
    <>
      {!(touch && stuck) && (
        <section class="section drive">
          {touch ? (
            <TouchPad hold={hold} disabled={driveDisabled} says={down ? '' : 'Sitting'}>
              {pace}
              {seat}
            </TouchPad>
          ) : (
            <>
              <div class="pad" role="group" aria-label="Hold to drive">
                {directions.map(([key]) => (
                  <HoldKey key={key} name={key} hold={hold} disabled={driveDisabled}>
                    <kbd>{key.toUpperCase()}</kbd>
                  </HoldKey>
                ))}
              </div>
              <div class="pad-foot">
                {pace}
                {seat}
              </div>
              <button class="text-btn pad-keys" onClick={() => setDialog('keys')}>
                <Icon name="keyboard" size={16} />
                Hold a button or its letter
              </button>
            </>
          )}
          {targets.some(d => d.locomotion === 'roller') && (
            <p class="warn">Switch to walk mode to sit or wander.</p>
          )}
        </section>
      )}
      <section class="section expressions">
        <div class="section-head">
          <h2>Expressions</h2>
          {faces.length > 6 && (
            <button class="text-btn" aria-expanded={all} onClick={() => setAll(!all)}>
              {all ? 'Show less' : 'All ' + available.length}
              <Icon name="chevron" rotate={all ? 180 : 0} size={14} />
            </button>
          )}
        </div>
        <div class="expression-grid">
          {faces.slice(0, all ? undefined : 6).map(name => (
            <button
              key={name}
              class={targets.some(d => d.control.effect === name) ? 'playing' : ''}
              disabled={!targets.some(shows(name))}
              onClick={() => express(name)}
            >
              <Face name={name} />
              {titleCase(name)}
            </button>
          ))}
        </div>
      </section>
      <Pose
        duck={shown}
        reach={cfg.reach}
        disabled={!targets.some(free)}
        walking={targets.some(d => d.control.driving)}
        act={act}
        fail={e => notify(err(e))}
      />
      <Sounds
        robot={robot}
        cfg={cfg}
        duck={shown}
        locked={!able.some(d => !d.control.effect)}
        act={act}
        fail={e => notify(err(e))}
      />
      <Light duck={shown} colors={cfg.lights} act={act} />
    </>
  )
}

/** The stick, with what else a thumb needs in its corners. */
function TouchPad({
  hold,
  disabled,
  says,
  children,
}: {
  hold: Hold
  disabled: boolean
  says: string
  children: ComponentChildren
}) {
  const first = useOneFinger(hold)
  return (
    <div class="touch-pad">
      <div class="driven" onPointerDownCapture={first}>
        <Stick hold={hold} disabled={disabled} says={says} />
        <HoldKey name="a" hold={hold} disabled={disabled}>
          <span>Step left</span>
        </HoldKey>
        <HoldKey name="d" hold={hold} disabled={disabled}>
          <span>Step right</span>
        </HoldKey>
      </div>
      {children}
    </div>
  )
}
