import { useEffect, useRef, useState } from 'preact/hooks'
import { Icon, Face, type IconName } from './icons'
import { LiveFeed } from './LiveFeed'
import { err, type Access, type Body, type Duck } from './api'
import { playing } from './mood'
import type { createView, ViewProps } from './scene'
import { ReplayBar, type Frame, type Replay } from './Replay'
import { DepthView, MapView, Sights } from './Senses'
import type { Flock } from './useFlock'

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
            {status === 'loading' ? 'Loading model…' : '3D view unavailable. Check WebGL and reload.'}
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
  ['twin', 'Digital twin', 'cube'],
  ['camera', 'Camera', 'camera'],
  ['map', 'Map', 'map'],
  ['depth', 'Depth', 'depth'],
]

export function StageMenu({
  games,
  view,
  setView,
  senses = false,
}: {
  view: Scene
  setView: (view: Scene) => void
  senses?: boolean
  games?: () => void
}) {
  return (
    <div class="stage-menu">
      {scenes.slice(0, senses ? 4 : 2).map(([key, label, icon]) => (
        <button key={key} aria-pressed={view === key} onClick={() => setView(key)}>
          <Icon name={icon} size={16} />
          {label}
        </button>
      ))}
      {games && (
        <button class="games-open" aria-haspopup="dialog" onClick={games}>
          <Icon name="ball" size={16} />
          Games
        </button>
      )}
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

export function Viewer({
  games,
  robot,
  cfg,
  view,
  setView,
  setFresh,
  notify,
  replay,
  frame,
  setFrame,
  endReplay,
}: {
  robot: Flock
  games: () => void
  replay: Replay | null
  frame: Frame | null
  setFrame: (frame: Frame) => void
  endReplay: () => void
  cfg: Access
  view: Scene
  setView: (view: Scene) => void
  setFresh: (duck: string, ok: boolean) => void
  notify: (text: string) => void
}) {
  const s = robot.focus
  const { watch } = robot
  const camera = view === 'camera'
  const sense = view === 'map' || view === 'depth' ? view : ''
  useEffect(() => {
    watch('stage', sense)
    return () => watch('stage', '')
  }, [sense, watch])
  const sim = (s ?? cfg).mode === 'sim'
  const name = s?.name ?? cfg.name
  const live = !sim && !!s?.camera
  const mini = !!sense || (camera && !sim)
  const act = s && !s.games.length && playing(s)

  return (
    <div class={'viewer ' + (camera ? 'camera-mode ' : '') + (sense ? 'sense-mode' : '')}>
      <StageMenu
        games={replay ? undefined : games}
        view={view}
        senses={!cfg.guest}
        setView={next => {
          if (next !== 'twin') endReplay()
          setView(next)
        }}
      />
      {s && view === 'map' && (
        <MapView
          duck={s}
          grid={robot.grids[s.id]}
          notify={notify}
          go={
            cfg.guest
              ? undefined
              : (x, y) =>
                  robot
                    .send('combo', { steps: [`go to ${x.toFixed(2)} ${y.toFixed(2)}`] }, d => d.id === s.id)
                    .then(notify, e => notify(err(e)))
          }
          wander={
            cfg.guest
              ? undefined
              : on =>
                  robot
                    .send('play', { name: 'solo', on, alone: true }, d => d.id === s.id)
                    .then(notify, e => notify(err(e)))
          }
        />
      )}
      {s && view === 'depth' && <DepthView duck={s} />}
      <div class={'twin ' + (mini ? 'inset ' : '') + (sense && live ? 'covered' : '')}>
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
          <button class="swap-view" onClick={() => setView('twin')} aria-label="Enlarge digital twin">
            <Icon name="cube" size={16} />
          </button>
        )}
      </div>
      {camera && sim && s && <Sights duck={s} robot={robot} notify={notify} />}
      {camera && sim && <span class="camera-note">Simulated camera</span>}
      {live && (
        <LiveFeed
          duck={s.id}
          name={name}
          record={cfg.guest ? undefined : notify}
          mini={!camera}
          onFresh={setFresh}
          select={() => setView('camera')}
        >
          {size => camera && <Sights duck={s} robot={robot} size={size} notify={notify} />}
        </LiveFeed>
      )}
      {camera &&
        !sim &&
        (live ? (
          <a
            class="square capture"
            aria-label="Save snapshot"
            href={'/api/camera/snapshot?duck=' + s.id}
            download={s.id + '.jpg'}
          >
            <Icon name="capture" />
          </a>
        ) : (
          <div class="viewer-status">
            <Icon name="camera" size={36} />
            No fresh camera frames
          </div>
        ))}
      {replay && <ReplayBar replay={replay} show={setFrame} close={endReplay} />}
      {!replay && ((!s?.online && !camera) || act) && (
        <span class="scene-status">
          {!s ? 'Connecting…' : !s.online ? 'Offline · reference pose' : act}
        </span>
      )}
    </div>
  )
}
