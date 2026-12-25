import { useEffect, useRef, useState } from 'preact/hooks'
import type { Show } from './Controls'
import { Icon, Face, type IconName } from './icons'
import type { Picks, Reading } from './AprilTags'
import { DepthLayer, useField } from './Depth'
import { LiveFeed } from './LiveFeed'
import { FindButton, LookFor } from './LookFor'
import { MapView } from './MapView'
import { Vitals } from './Monitor'
import { can, type Access, type Body, type Duck } from './api'
import { playing } from './mood'
import type { createView, ViewProps } from './scene'
import { ReplayBar, type Frame, type Replay } from './Replay'
import { DepthView, looker, Sights } from './Senses'
import { free, type Flock } from './useFlock'
import './viewer.css'

type View = Awaited<ReturnType<typeof createView>>
export function DuckView(props: ViewProps & { name: string; toolbar?: boolean }) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const controls = useRef<View | null>(null)
  const current = useRef(props)
  current.current = props
  const [status, setStatus] = useState('loading')
  useEffect(() => {
    if (!canvas.current) return
    let active = true
    const element = canvas.current
    void import('./scene')
      .then(({ createView }) => createView(element, () => current.current))
      .then(view => {
        if (!active) {
          view.dispose()
          return
        }
        controls.current = view
        setStatus('ready')
      })
      .catch(() => {
        if (active) setStatus('fallback')
      })
    return () => {
      active = false
      controls.current?.dispose()
      controls.current = null
    }
  }, [])

  return (
    <>
      <canvas
        class="model"
        ref={canvas}
        aria-label={props.camera ? 'Practice course from ' + props.name : props.name + ' 3D model'}
        role="img"
        onDblClick={() => controls.current?.reset()}
      />
      {status !== 'ready' && (
        <div class="viewer-status">
          <Face name="curious" size={72} />
          <span>
            {status === 'loading'
              ? 'Loading the 3D duck…'
              : 'This browser cannot show 3D. The camera and the controls work without it.'}
          </span>
        </div>
      )}
      {status === 'ready' && props.toolbar && !props.camera && (
        <>
          <div class="zoom">
            <button aria-label="Zoom in" title="Zoom in" onClick={() => controls.current?.zoom(1.16)}>
              <Icon name="plus" />
            </button>
            <button aria-label="Zoom out" title="Zoom out" onClick={() => controls.current?.zoom(1 / 1.16)}>
              <Icon name="minus" />
            </button>
            <button aria-label="Reset view" title="Reset view" onClick={() => controls.current?.reset()}>
              <Icon name="reset" />
            </button>
          </div>
          <span class="orbit-hint">
            <Icon name="orbit" size={16} />
            Drag to rotate
          </span>
        </>
      )}
    </>
  )
}

export type Scene = 'twin' | 'camera' | 'map' | 'depth'
const scenes: [Scene, string, IconName][] = [
  ['twin', '3D', 'cube'],
  ['camera', 'Camera', 'camera'],
  ['map', 'Map', 'map'],
]

export function StageMenu({
  view,
  setView,
  map = false,
}: {
  view: Scene
  setView: (view: Scene) => void
  map?: boolean
}) {
  // How far things are is another way to see with the camera, for who wants to know. Its button is there.
  const at = view === 'depth' ? 'camera' : view
  return (
    <div class="stage-menu">
      {scenes.slice(0, map ? 3 : 2).map(([key, label, icon]) => (
        <button key={key} aria-pressed={at === key} onClick={() => setView(key)}>
          <Icon name={icon} size={16} />
          {label}
        </button>
      ))}
    </div>
  )
}

const attitude = ({ body, pitch = 0 }: Frame): Body =>
  body ?? [null, Math.cos(pitch / 2), 0, Math.sin(pitch / 2), 0]

export function gameTargets(duck?: Duck | null): Pick<ViewProps, 'ball' | 'dot'> {
  const room = duck?.sim_room
  return {
    ball: !duck?.games.includes('ball') ? null : room ? [room[0], room[1]] : duck.play.ball?.target,
    dot: !duck?.games.includes('laser') ? null : room ? [room[2], room[3]] : duck.play.laser?.target,
  }
}

/** Also true for a moment after `now`, for the same duck: a short gap in its Wi-Fi must not take its view apart. */
export function useLately(now: boolean, id: string) {
  const [last, keep] = useState('')
  useEffect(() => {
    if (now) return keep(id)
    const timer = window.setTimeout(() => keep(''), 6000)
    return () => window.clearTimeout(timer)
  }, [now, id])
  return now || (!!id && last === id)
}

/** What is drawn on a real duck's camera picture, beside its tags. */
function Seeing({
  things,
  depth,
  tags,
  ...at
}: {
  duck: Duck
  robot: Flock
  size: [number, number]
  tags: Reading | null
  things: boolean
  depth: boolean
  notify: (text: string) => void
}) {
  const measured = useField(at.duck, depth, at.size)
  return (
    <>
      {measured && <DepthLayer measured={measured} size={at.size} tags={tags} />}
      <Sights {...at} things={things} measured={measured} />
    </>
  )
}

export function Viewer({
  robot,
  cfg,
  view,
  setView,
  setFresh,
  notify,
  show,
  replay,
  frame,
  setFrame,
  endReplay,
  picks,
}: {
  robot: Flock
  show: Show
  replay: Replay | null
  frame: Frame | null
  setFrame: (frame: Frame) => void
  endReplay: () => void
  /** Lets somebody press a tag in the camera picture to write about it. */
  picks?: Picks
  cfg: Access
  view: Scene
  setView: (view: Scene) => void
  setFresh: (duck: string, ok: boolean) => void
  notify: (text: string) => void
}) {
  const s = robot.focus
  const { watch } = robot
  const camera = view === 'camera'
  const [things, setThings] = useState(() => localStorage.getItem('duck-objects') !== 'false')
  const [far, setFar] = useState(() => localStorage.getItem('duck-lidar') === 'true')
  const [finding, find] = useState(false)
  const measures = can(cfg, 'map')
  /** Only on this screen: the duck and its agents go on recognising things. */
  function frames(on: boolean) {
    localStorage.setItem('duck-objects', String(on))
    setThings(on)
  }
  const sense = view === 'map' || view === 'depth' ? view : camera && far && measures ? 'depth' : ''
  useEffect(() => {
    watch('stage', sense)
    return () => watch('stage', '')
  }, [sense, watch])
  const sim = (s ?? cfg).mode === 'sim'
  const name = s?.name ?? cfg.name
  const filmed = useLately(!sim && !!s?.camera, s?.id ?? '')
  const live = !!s && filmed
  const mini = (!!sense && !camera) || (camera && !sim)
  const act = s && !s.games.length && playing(s)
  const depth = measures && (
    <button
      aria-pressed={view === 'depth'}
      title="How far away things are"
      onClick={() => setView(view === 'depth' ? 'camera' : 'depth')}
    >
      Depth
    </button>
  )

  return (
    <div class={'viewer ' + (camera ? 'camera-mode ' : '') + (sense && !camera ? 'sense-mode' : '')}>
      <StageMenu
        view={view}
        map={can(cfg, 'map')}
        setView={next => {
          if (next !== 'twin') endReplay()
          setView(next)
        }}
      />
      {s?.online && !replay && <Vitals duck={s} />}
      {s && view === 'map' && <MapView duck={s} robot={robot} notify={notify} cfg={cfg} show={show} />}
      {s && view === 'depth' && <DepthView duck={s} />}
      <div
        class={
          'twin ' +
          (mini ? 'inset ' : '') +
          ((sense && !camera ? live : camera && !sim && !live) ? 'covered' : '')
        }
      >
        <DuckView
          name={name}
          color={s?.color ?? 'cream'}
          joints={frame ? frame.joints : s?.joints}
          camera={camera && sim}
          body={frame ? attitude(frame) : s?.sim_body}
          pose={frame ? frame.pose : s?.sim_pose}
          toolbar={!mini}
          {...(frame ? {} : gameTargets(s))}
        />
        {mini && (
          <button class="swap-view" onClick={() => setView('twin')} aria-label="Enlarge 3D">
            <Icon name="cube" size={16} />
          </button>
        )}
      </div>
      {camera && sim && s && <Sights duck={s} robot={robot} notify={notify} />}
      {camera && s && (sim || live) && (
        <span class={'camera-note' + (sim ? '' : ' beside')}>
          {sim && <b>Simulated camera</b>}
          {free(s) && <span>Press a spot and it looks there</span>}
        </span>
      )}
      {(view === 'depth' || (camera && sim)) && depth && <div class="camera-tools">{depth}</div>}
      {live && (
        <LiveFeed
          duck={s.id}
          name={name}
          record={can(cfg, 'runs') ? notify : undefined}
          mini={!camera}
          picks={picks}
          look={free(s) ? looker(robot, notify) : undefined}
          onFresh={setFresh}
          select={() => setView('camera')}
          distances={far && measures}
          layers={
            <>
              <button
                aria-pressed={things}
                title="Frames what it recognises"
                onClick={() => frames(!things)}
              >
                Objects
              </button>
              {measures && (
                <button
                  aria-pressed={far}
                  title="How far away things are"
                  onClick={() => {
                    localStorage.setItem('duck-lidar', String(!far))
                    setFar(!far)
                  }}
                >
                  Depth
                </button>
              )}
              {s.found && <FindButton found={s.found} open={finding} toggle={() => find(!finding)} />}
            </>
          }
          drawer={
            <>
              {far && measures && !s.depth?.seen && (
                <p class="tag-note" role="status">
                  {s.depth?.trouble || 'Measuring…'}
                </p>
              )}
              {finding && s.found && (
                <LookFor
                  key={s.id}
                  duck={s}
                  found={s.found}
                  close={() => find(false)}
                  started={() => frames(true)}
                  notify={notify}
                />
              )}
            </>
          }
          more={
            measures && (
              <button class="text-btn" onClick={() => setView('depth')}>
                All 64 distances
              </button>
            )
          }
          tools={
            <>
              <a
                aria-label="Save snapshot"
                title="Save a photo"
                href={'/api/camera/snapshot?duck=' + s.id}
                download={s.id + '.jpg'}
                onClick={e => {
                  const now = new Date()
                  const when = new Date(+now - now.getTimezoneOffset() * 60000).toISOString().slice(0, 19)
                  e.currentTarget.download = `${s.name} ${when.replace('T', ' ').replaceAll(':', '.')}.jpg`
                  notify('The photo goes to your downloads')
                }}
              >
                <Icon name="capture" />
              </a>
            </>
          }
        >
          {(size, tags) =>
            camera && (
              <Seeing
                key={s.id}
                duck={s}
                robot={robot}
                size={size}
                tags={tags}
                things={things}
                depth={far && measures}
                notify={notify}
              />
            )
          }
        </LiveFeed>
      )}
      {camera && !sim && !live && (
        <div class="viewer-status">
          <Icon name="camera" size={36} />
          <span>
            <b>
              {s?.online
                ? `No picture from ${name} yet`
                : robot.connection === 'lost'
                  ? 'No connection to your dashboard'
                  : `${name} is offline`}
            </b>
            {robot.connection === 'lost'
              ? 'It tries again by itself.'
              : s?.online
                ? 'The camera starts a few seconds after the duck. If it stays dark, bring the duck closer to your Wi-Fi.'
                : 'Switch it on and keep it near the dashboard computer.'}
          </span>
          <div class="ways-out">
            <button class="secondary" onClick={() => setView('twin')}>
              Show 3D
            </button>
            {can(cfg, 'map') && s?.online && (
              <button class="secondary" title="How far away things are" onClick={() => setView('depth')}>
                Depth
              </button>
            )}
          </div>
        </div>
      )}
      {replay && <ReplayBar replay={replay} show={setFrame} close={endReplay} />}
      {!replay && ((!s?.online && !camera) || act) && (
        <span class="scene-status">
          {!s ? 'Connecting…' : !s.online ? 'Offline. This picture is not live.' : act}
        </span>
      )}
    </div>
  )
}
