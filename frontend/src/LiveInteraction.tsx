import { createContext, type ComponentChildren } from 'preact'
import { useContext, useEffect, useRef, useState } from 'preact/hooks'
import { titleCase, type AgentsInfo, type Duck, type Settings } from './api'
import { Interaction, type Reaction } from './interaction'
import { LiveFeed } from './LiveFeed'
import { DuckView } from './Viewer'
import { free, type Flock } from './useFlock'
import { StopContext } from './StopButton'
import { MediaInputs } from './MediaInputs'
import './interaction.css'

const fresh = () => {}

function unavailable(info: AgentsInfo, duck: Duck, cfg: Settings) {
  const thinker = info.thinkers[duck.id]
  if (!thinker) return 'Loading this duck’s settings.'
  if (thinker.senses)
    return 'It already watches and listens by itself. Turn off Use duck camera and microphone first.'
  if (thinker.live) return 'This duck is live in another tab.'
  if (thinker.thinking) return 'It is thinking right now. Wait a moment.'
  if (!thinker.gestures) return 'First turn on May gesture.'
  if (duck.mode !== 'sim') {
    if (!cfg.agent_camera || !cfg.agent_gestures)
      return 'First allow agents to use the camera and to gesture, in Settings.'
    if (!duck.camera) return 'Waiting for the duck camera.'
  }
  if (!free(duck) || duck.control.driving || duck.control.busy)
    return 'It is busy, or its controls are off.'
  if (!duck.expressions.some(x => !cfg.with_posture.includes(x)))
    return 'This duck has no available expressions.'
  return ''
}

type Reading = { status: string; error: string; level: number; response: Reaction | null }
const empty: Reading = { status: '', error: '', level: 0, response: null }

function useSession(robot: Flock, notify: (message: string) => void) {
  const videos = useRef(new Map<string, HTMLVideoElement>())
  const sessions = useRef(new Map<string, Interaction>())
  const [readings, set] = useState<Record<string, Reading>>({})
  const [selected, select] = useState('')
  function patch(id: string, values: Partial<Reading>) {
    set(prev => ({ ...prev, [id]: { ...(prev[id] || empty), ...values } }))
  }
  useEffect(() => {
    const close = () => {
      for (const call of sessions.current.values()) call.close()
    }
    const hidden = () => {
      if (document.hidden) close()
    }
    document.addEventListener('visibilitychange', hidden)
    window.addEventListener('pagehide', close)
    return () => {
      document.removeEventListener('visibilitychange', hidden)
      window.removeEventListener('pagehide', close)
      close()
    }
  }, [])
  useEffect(() => {
    for (const [id, call] of sessions.current) {
      if (robot.connection !== 'open' || !robot.ducks.find(d => d.id === id)?.control.armed)
        call.close('Controls changed or expired.')
    }
  }, [robot.ducks, robot.connection])
  function start(target: Duck, seconds: number) {
    const id = target.id
    if (sessions.current.has(id)) return
    select(id)
    patch(id, { ...empty, status: 'Connecting' })
    const call = new Interaction(
      target.mode === 'sim' ? (videos.current.get(id) ?? null) : null,
      (status, response) => patch(id, { status, ...(response && { response }) }),
      level => patch(id, { level }),
      reason => {
        if (reason) notify(target.name + ' · ' + reason)
        patch(id, { status: '', error: reason, level: 0 })
        sessions.current.delete(id)
      },
    )
    sessions.current.set(id, call)
    void call.start({ peer: robot.peer.current, duck: id, epoch: target.control.epoch, seconds })
  }
  function end(id: string, stop = false) {
    sessions.current.get(id)?.close()
    if (stop) void robot.stop([id], 'live')
  }
  return {
    videos,
    sessions,
    readings,
    selected,
    select,
    active: robot.ducks.filter(d => readings[d.id]?.status),
    start,
    end,
  }
}

type Session = ReturnType<typeof useSession> & { openChat: () => void; inDialog: boolean }
const Live = createContext<Session | null>(null)

export function InteractionProvider({
  robot,
  notify,
  openChat,
  inDialog,
  children,
}: {
  robot: Flock
  notify: (message: string) => void
  openChat: () => void
  inDialog: boolean
  children: ComponentChildren
}) {
  const state = useSession(robot, notify)
  return (
    <Live.Provider value={{ ...state, openChat, inDialog }}>
      {robot.ducks
        .filter(d => d.mode === 'sim')
        .map(d => (
          <video
            key={d.id}
            hidden
            autoplay
            muted
            playsInline
            ref={el => {
              if (el) state.videos.current.set(d.id, el)
              else state.videos.current.delete(d.id)
            }}
          />
        ))}
      <StopContext.Provider value={robot}>{children}</StopContext.Provider>
    </Live.Provider>
  )
}

function PanelVideo({ id }: { id: string }) {
  const ref = useRef<HTMLVideoElement>(null)
  const stream = useContext(Live)!.sessions.current.get(id)?.preview
  useEffect(() => {
    const video = ref.current!
    video.srcObject = stream ?? null
    return () => {
      video.srcObject = null
    }
  }, [stream])
  return <video autoplay muted playsInline ref={ref} aria-label="Panel camera" />
}

export function LiveBar() {
  const { active, selected, select, readings, end, openChat, inDialog } = useContext(Live)!
  const duck = active.find(d => d.id === selected) ?? active[0]
  if (!duck || inDialog) return null
  const { status, level } = readings[duck.id]
  const id = duck.id
  return (
    <section class="live-bar" aria-label="Live Thinker">
      {duck.mode === 'sim' ? (
        <PanelVideo id={id} />
      ) : (
        <LiveFeed duck={duck.id} name={duck.name} onFresh={fresh} mini />
      )}
      {active.length > 1 && (
        <select
          class="live-picker"
          aria-label="Live duck"
          value={id}
          onChange={e => select(e.currentTarget.value)}
        >
          {active.map(d => (
            <option key={d.id} value={d.id}>
              {d.name}
            </option>
          ))}
        </select>
      )}
      <button type="button" class="live-open" onClick={openChat}>
        <strong>{duck.name} is live</strong>
        <span>{status}</span>
      </button>
      <meter aria-label="Microphone level" min={0} max={1} value={level} />
      <button type="button" class="secondary" onClick={() => end(id)}>
        End session
      </button>
      <button type="button" class="stop-live" onClick={() => end(id, true)}>
        Stop duck
      </button>
    </section>
  )
}

export function LiveInteraction({
  info,
  robot,
  cfg,
  duck,
}: {
  info: AgentsInfo
  robot: Flock
  cfg: Settings
  duck: Duck
}) {
  const live = useContext(Live)!
  const id = duck.id
  const { end, openChat } = live
  const { status, error, response, level } = live.readings[id] ?? empty
  const [seconds, setSeconds] = useState(4)
  const active = !!status
  // Opening a 3D view can stop a weak machine for seconds, and that would end another duck's session. So one view
  // opens with the first session and stays for every duck.
  const opened = useRef(false)
  opened.current ||= active
  const panel = duck.mode === 'sim'
  const reason = unavailable(info, duck, cfg)
  return (
    <section class="interaction" aria-label="Live interaction">
      {!active && (
        <>
          <p class="lead">Wave or say hello. {duck.name} answers with one expression and a few words.</p>
          <label class="field">
            How often
            <select value={seconds} onChange={e => setSeconds(Number(e.currentTarget.value))}>
              {[4, 6, 15, 30, 60].map(n => (
                <option key={n} value={n}>
                  {n === 4 ? 'Continuous, every 4 seconds' : `Every ${n} seconds`}
                </option>
              ))}
            </select>
          </label>
          <MediaInputs camera={panel} />
          <p>
            {panel
              ? 'A simulated duck sees and hears through this browser.'
              : `${duck.name} sees through its own camera, and hears through its own microphone when that is connected. Without it, this browser’s microphone is used.`}
          </p>
          <p>
            <b>It costs money while it runs.</b> Up to {60 / seconds} times a minute, four seconds of
            picture and sound go to OpenAI, to GPT-6.3 Astra
            {cfg.agent.options.find(o => o.id === 'openai')?.generation.tier === 'fast' &&
              ' with Fast processing requested'}
            . Each time can make several billable requests. It goes on when you close this page, and ends
            when you hide the tab.
          </p>
        </>
      )}
      <div class="interaction-views" hidden={!active}>
        <div>
          {panel ? (
            <PanelVideo id={id} />
          ) : (
            active && <LiveFeed duck={id} name={duck.name} onFresh={fresh} />
          )}
          <span>{panel ? 'You' : 'What it sees'}</span>
        </div>
        <div>
          {opened.current && (
            <DuckView
              name={duck.name}
              color={duck.color}
              joints={duck.joints}
              body={duck.sim_body}
              pose={duck.sim_pose}
            />
          )}
          <span>{duck.name}</span>
        </div>
      </div>
      {active && (
        <div class="interaction-status">
          <span class="pulse" />
          <span role="status">{status}</span>
          <meter aria-label="Microphone level" min={0} max={1} value={level} />
        </div>
      )}
      {response && (
        <div class="interaction-reply" aria-live="polite">
          <b>{titleCase(response.expression)}</b>
          <p>{response.message}</p>
          <small>
            Answer {response.turn}, from {response.frames} pictures and sound
            {response.tier && ' · ' + response.tier}
          </small>
        </div>
      )}
      {error && (
        <p role="alert" class="error">
          {error}
        </p>
      )}
      {active && (
        <button
          class="primary to-chat"
          onClick={() => {
            live.select(id)
            openChat()
          }}
        >
          Open Talk
        </button>
      )}
      {active ? (
        <div class="interaction-choices">
          <button class="secondary" onClick={() => end(id)}>
            End session
          </button>
          <button class="stop-live" onClick={() => end(id, true)}>
            Stop duck
          </button>
        </div>
      ) : (
        <>
          {reason && <p class="interaction-hint">{reason}</p>}
          <button class="primary" disabled={!!reason} onClick={() => live.start(duck, seconds)}>
            Start live interaction
          </button>
        </>
      )}
    </section>
  )
}
