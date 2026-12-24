import { useContext, useEffect, useLayoutEffect, useRef } from 'preact/hooks'
import { can, err, getUp, type Access, type Duck } from './api'
import { Drive } from './Drive'
import { Icon } from './icons'
import type { Place } from './Navigation'
import { useMedia } from './parts'
import type { Replay } from './Replay'
import { Roam } from './Roam'
import { SidePanel, Stand } from './SidePanel'
import { Teach } from './Teach'
import { silent } from './care/advice'
import { MotionSwitch, SwitchOn, whyStill } from './Motion'
import { canWalk, ready, still, type Args, type Flock } from './useFlock'

/** What this panel holds. Talk has the chat, and what else can stand in its place has a file of its own. */
type ControlPlace = Exclude<Place, 'Talk'>
export type Panel = ControlPlace | 'Duck' | 'Welcome'
const here = (panel: Panel | null): panel is ControlPlace =>
  !!panel && panel !== 'Duck' && panel !== 'Welcome'

export const sections = [
  ['drive', 'Drive', 'Walk', 'gamepad', 'drive pad stick speed keyboard controls sit stand camera'],
  ['expressions', 'Drive', 'Expressions', 'face', 'faces emotions'],
  [
    'pose',
    'Drive',
    'Head and body',
    'sliders',
    'look yaw pitch turn nod tilt neck beak height lean posture idle glances still',
  ],
  ['voice', 'Drive', 'Sounds', 'volume', 'audio mute volume'],
  ['light', 'Drive', 'Light', 'bulb', 'brightness led color'],
  ['moves', 'Teach', 'Moves', 'spark', 'skills policies'],
  ['combo', 'Teach', 'Combo', 'solo', 'sequence steps'],
  ['play', 'Roam', 'Games', 'ball', 'play ball laser theremin follow wander map photo picture explore'],
] as const

export type Section = (typeof sections)[number][0]

export type DialogName =
  | 'jump'
  | 'settings'
  | 'agents'
  | 'runs'
  | 'activity'
  | 'keys'
  | 'posture'
  | 'moves'
  | 'friends'
  | 'duck'
  | 'care'

export type Show = (name: DialogName | null, duck?: string) => void

/** Sends a command to the chosen ducks that can take it, and tells how it went. */
export type Command = (action: string, params?: Args, which?: (duck: Duck) => boolean) => Promise<void>

const list = (names: string[]) => names.join(', ')

const quiet = ['head', 'pose', 'mouth', 'light', 'express']

/** Why a duck does not move, and what to know about it. */
function obstacle(duck: Duck, guest: boolean): [reason: string, more: string] | null {
  const { blocked } = duck.control
  // It was here and went away, or it was never reached: then the dashboard knows what to check.
  if (!duck.online) return ['Offline', silent[blocked ?? ''] ?? blocked!]
  if (duck.readiness.enabled === false || duck.readiness.homed === false)
    return ['Not started yet', 'It stands up when it starts. Give it a flat floor and some room.']
  if (blocked) return [blocked, '']
  return still(duck) ? ['Motion is off', whyStill([duck], guest)] : null
}

function Notices({
  robot,
  cfg,
  setDialog,
  notify,
  end,
  wake,
}: {
  robot: Flock
  cfg: Access
  setDialog: Show
  notify: (text: string) => void
  end: () => void
  wake: (ducks: Duck[]) => void
}) {
  const { targets, ducks, guest } = robot
  // Then it is not the ducks that do not answer. The picture says that it tries again.
  if (robot.connection === 'lost')
    return (
      <div class="notice">
        <span>
          <b>No connection to your dashboard</b>
          <small>It tries again by itself.</small>
        </span>
      </div>
    )
  const reasons = new Map<string, { more: string; stuck: Duck[] }>()
  for (const duck of targets) {
    const found = obstacle(duck, guest)
    if (!found) continue
    const [reason, more] = found
    reasons.set(reason, { more, stuck: [...(reasons.get(reason)?.stuck ?? []), duck] })
  }
  return (
    <>
      {!targets.length && (
        <div class="notice">
          {ducks.length ? 'Tick the ducks you want to drive.' : 'Waiting for the dashboard…'}
        </div>
      )}
      {[...reasons].map(([reason, { more, stuck }]) => {
        const asleep = stuck.find(d => d.control.blocked && d.allow_motion && d.readiness.enabled === false)
        const lying = stuck.filter(
          d =>
            d.control.blocked &&
            d.mode === 'robot' &&
            d.online &&
            d.allow_motion &&
            (d.safety?.fallen !== false || d.readiness.homed === false),
        )
        return (
          <div
            class={'notice' + (stuck.some(d => d.control.blocked || !d.online) ? '' : ' calm')}
            key={reason}
          >
            <span>
              <b>
                {targets.length > 1 && list(stuck.map(d => d.name)) + ' · '}
                {reason}
              </b>
              {more && <small>{more}</small>}
            </span>
            {stuck.some(d => d.control.blocked && d.games.length) ? (
              <button class="primary small" onClick={end}>
                End game
              </button>
            ) : asleep && can(cfg, 'care') ? (
              <button class="primary small" onClick={() => setDialog('care', asleep.id)}>
                Open Care
              </button>
            ) : lying.length > 0 && can(cfg, 'care') && (!cfg.guest || cfg.guest.control) ? (
              <button class="primary small" onClick={() => wake(lying)}>
                {lying.some(d => d.safety?.fallen !== false) ? 'Get up' : 'Start'}
              </button>
            ) : (
              stuck.every(d => d.online && still(d) && !d.control.blocked) && (
                <SwitchOn robot={robot} ducks={stuck} notify={notify} />
              )
            )}
          </div>
        )
      })}
    </>
  )
}

export function Controls({
  jump,
  panel,
  close,
  robot,
  cfg,
  notify,
  dialog,
  setDialog,
  usingCamera,
  cameraStale,
  showTwin,
  replay,
  setReplay,
}: {
  jump: { section: Section } | null
  panel: Panel | null
  close: () => void
  replay: Replay | null
  setReplay: (replay: Replay | null) => void
  robot: Flock
  cfg: Access
  notify: (text: string) => void
  dialog: DialogName | null
  setDialog: Show
  usingCamera: boolean
  cameraStale: boolean
  /** Shows the 3D duck instead of the camera. */
  showTwin: () => void
}) {
  const { targets } = robot
  const touch = useMedia('(pointer: coarse)')
  const side = useMedia('(max-height: 500px) and (min-width: 501px)')
  const { tall } = useContext(Stand)
  // On a phone on its side the controls float over the picture of one duck. drive.css does it.
  const floats = touch && side && panel === 'Drive' && !!robot.focus
  const scroll = useRef<HTMLDivElement>(null)
  function jumpTo(section: Section) {
    const destination = scroll.current?.querySelector<HTMLElement>('.section.' + section)
    if (!destination) return scroll.current?.scrollTo(0, 0)
    const title = destination.querySelector('h2') ?? destination
    title.tabIndex = -1
    title.focus({ preventScroll: true })
    destination.scrollIntoView({ block: 'start' })
  }
  useLayoutEffect(() => {
    if (!panel || !scroll.current) return
    if (jump) jumpTo(jump.section)
    else scroll.current.scrollTop = 0
  }, [panel, jump])
  // Roam is about the room, also while the picture shows the camera or the duck.
  const mapping = panel === 'Roam' && !!robot.focus && can(cfg, 'map') ? 'map' : ''
  const { watch } = robot
  useEffect(() => {
    watch('roam', mapping)
    return () => watch('roam', '')
  }, [mapping, watch])
  const walkers = targets.filter(canWalk).length
  const blind = cameraStale && targets.some(d => d.control.armed)
  const stuck =
    blind || !!replay || !targets.length || (!walkers && targets.some(d => obstacle(d, !!cfg.guest)))
  /** What to know at the top: somebody else moves it, or something waits. */
  const by = targets.find(d => d.control.by)?.control.by
  const next = targets.find(d => d.control.next.length)?.control.next[0]
  const command: Command = async (action, params = {}, which = ready) => {
    try {
      const reply = await robot.send(action, params, which)
      if (!quiet.includes(action) && (action !== 'volume' || reply.includes('no volume'))) notify(reply)
    } catch (e) {
      notify(err(e))
    }
  }
  async function wake(ducks: Duck[]) {
    try {
      const said = await Promise.all(ducks.map(d => getUp(d.id, robot.peer.current)))
      notify(said.map(s => s.reason).join('. '))
    } catch (e) {
      notify(err(e))
    }
  }
  return (
    <SidePanel
      label="Control panel"
      hidden={!here(panel)}
      scroll={scroll}
      title={panel ?? ''}
      note={
        by ? (
          by + (targets.some(d => d.control.driving && !d.control.combo) ? ' drives' : ' moves it')
        ) : next ? (
          'Next: ' + next
        ) : targets.length > 1 ? (
          <>
            {panel === 'Drive' && walkers > 0 && walkers < targets.length && walkers + ' of '}
            {targets.length} ducks
          </>
        ) : (
          panel === 'Drive' &&
          !stuck &&
          (targets.some(d => d.games.length || d.control.combo)
            ? 'It also goes by itself'
            : 'Let go to stop')
        )
      }
      close={close}
      tools={<MotionSwitch robot={robot} notify={notify} />}
    >
      <div class={'notices' + (touch && stuck && panel === 'Drive' ? ' instead' : '')}>
        <Notices
          robot={robot}
          cfg={cfg}
          setDialog={setDialog}
          notify={notify}
          end={() => void command('play', { on: false }, d => d.online && d.games.length > 0)}
          wake={ducks => void wake(ducks)}
        />
        {blind && (
          <div class="notice">
            <span>
              <b>No picture from the camera</b>
              <small>In 3D you can drive with the duck in sight.</small>
            </span>
            <button class="primary small" onClick={showTwin}>
              Show 3D
            </button>
          </div>
        )}
        {/* A rehearsal says what it is in the picture, and Teach ends it. */}
        {replay && !replay.title && (
          <div class="notice">
            <span>The 3D view shows a recording</span>
            <button class="primary small" onClick={() => setReplay(null)}>
              Back to live
            </button>
          </div>
        )}
      </div>
      {/* Hidden, not gone: a combo in the making stays while somebody looks at another panel. */}
      <div hidden={panel !== 'Drive'} class={floats ? (tall ? 'floats' : 'floats over') : ''}>
        <Drive
          robot={robot}
          cfg={cfg}
          open={here(panel) && !dialog && !replay}
          keys={panel === 'Drive'}
          touch={touch}
          stuck={stuck}
          usingCamera={usingCamera}
          cameraStale={cameraStale}
          command={command}
          setDialog={setDialog}
          notify={notify}
        />
      </div>
      <div hidden={panel !== 'Teach'}>
        <Teach
          open={panel === 'Teach'}
          robot={robot}
          cfg={cfg}
          command={command}
          setDialog={setDialog}
          notify={notify}
          replay={replay}
          setReplay={setReplay}
        />
      </div>
      <div hidden={panel !== 'Roam'}>
        <Roam robot={robot} cfg={cfg} setDialog={setDialog} notify={notify} />
      </div>
    </SidePanel>
  )
}
