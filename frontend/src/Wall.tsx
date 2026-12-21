import { useEffect, useRef, useState } from 'preact/hooks'
import { Battery, Icon } from './icons'
import { LiveFeed } from './LiveFeed'
import { mood, playing } from './mood'
import { gameDetails } from './Play'
import type { createPortraits, Portrait } from './scene'
import type { Flock } from './useFlock'
import { gameTargets, StageMenu, type Scene } from './Viewer'

export function Wall({
  games,
  robot,
  view,
  setView,
  setFresh,
}: {
  games: () => void
  robot: Flock
  view: Scene
  setView: (view: Scene) => void
  setFresh: (duck: string, ok: boolean) => void
}) {
  const { ducks, targets } = robot
  const camera = view === 'camera'
  const mixed = ducks.some(d => d.mode !== ducks[0].mode)
  const portraits = useRef(new Map<string, HTMLCanvasElement>())
  const current = useRef(ducks)
  current.current = ducks
  const [failed, setFailed] = useState(false)
  useEffect(() => {
    let active = true
    let view: Awaited<ReturnType<typeof createPortraits>> | undefined
    const list = () =>
      new Map<string, Portrait>(
        current.current.flatMap(d => {
          const canvas = portraits.current.get(d.id)
          const { ball, dot } = gameTargets(d)
          const state = {
            color: d.color,
            joints: d.joints,
            body: d.sim_body,
            pose: ball || dot ? d.sim_pose : null,
            ball,
            dot,
          }
          return canvas ? [[d.id, { canvas, state }] as const] : []
        }),
      )
    void import('./scene')
      .then(({ createPortraits }) => createPortraits(list))
      .then(made => {
        if (active) view = made
        else made.dispose()
      })
      .catch(() => active && setFailed(true))
    return () => {
      active = false
      view?.dispose()
    }
  }, [])
  return (
    <div class="viewer wall">
      <StageMenu games={games} view={camera ? 'camera' : 'twin'} setView={setView} />
      <div class="wall-grid">
        {ducks.map(duck => {
          const { id, name } = duck
          const chosen = targets.some(d => d.id === id)
          const now = mood(duck)
          const game = !now.warn && duck.games.length ? gameDetails(duck)[0] : null
          const { holder } = duck.control
          return (
            <article class={'duck-card ' + (chosen ? 'chosen' : '')} key={id} aria-label={name}>
              <div class="card-view">
                {camera && duck.camera ? (
                  <LiveFeed duck={id} name={name} onFresh={setFresh} />
                ) : (
                  <canvas
                    role="img"
                    aria-label={name + ' 3D model'}
                    ref={node => {
                      if (node) portraits.current.set(id, node)
                      else portraits.current.delete(id)
                    }}
                  />
                )}
                {failed && !(camera && duck.camera) && (
                  <span class="viewer-status">3D view unavailable</span>
                )}
                {(mixed || !duck.online || (camera && !duck.camera)) && (
                  <span class={'card-source' + (duck.online && duck.mode === 'robot' ? ' physical' : '')}>
                    <i class="dot" />
                    {!duck.online
                      ? 'Offline'
                      : camera && !duck.camera
                        ? 'Twin'
                        : duck.mode === 'sim'
                          ? 'Simulation'
                          : 'Live'}
                  </span>
                )}
                <button
                  class="card-open"
                  aria-label={'Open ' + name}
                  title={'Open ' + name}
                  onClick={() => robot.show(id)}
                >
                  <Icon name="expand" size={15} />
                </button>
              </div>
              <div class="card-row">
                <label class="check">
                  <input type="checkbox" checked={chosen} onChange={() => robot.toggle(id)} />
                  <b>{name}</b>
                </label>
                <button
                  class="text-btn"
                  aria-label={'Stop ' + name}
                  onClick={() => void robot.stop([id], 'feed')}
                >
                  <span class="stop-mark" /> Stop
                </button>
              </div>
              <div class="card-row card-facts">
                <span class={now.warn ? 'warn' : ''}>
                  {now.warn ? now.text : game?.title || playing(duck) || now.text}
                  {holder && ' · ' + (duck.control.guest ? holder : 'another tab')}
                </span>
                <Battery value={duck.online ? duck.health.battery?.percent : undefined} />
                {game?.detail && <span class="card-game">{game.detail}</span>}
              </div>
            </article>
          )
        })}
      </div>
    </div>
  )
}
