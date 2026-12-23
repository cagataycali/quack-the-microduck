import { render } from 'preact'
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { api, err, type Access, type Session } from './api'
import { useFlock } from './useFlock'
import { StopButton } from './StopButton'
import { Monitor } from './Monitor'
import { GameBar } from './Play'
import { Logo } from './Brand'
import { Battery, Icon } from './icons'
import { Gate, Join } from './Gate'
import { Controls, type DialogName, type Panel, type Section, type Show } from './Controls'
import { Dialog } from './Dialogs'
import { FlockBar } from './FlockBar'
import { Navigation, type Place } from './Navigation'
import { Viewer, type Scene } from './Viewer'
import { Arena } from './Arena'
import { Wall } from './Wall'
import { type Frame, type Replay } from './Replay'
import { Chat } from './Chat'
import { InteractionProvider } from './LiveInteraction'
import './style.css'
import './panels.css'
import './mobile.css'
import './monitor.css'
import './navigation.css'

function Dashboard({ initial }: { initial: Access }) {
  const [cfg, setCfg] = useState(initial)
  const [dialog, setDialog] = useState<DialogName | null>(null)
  const [about, setAbout] = useState('')
  const [chatOpen, setChatOpen] = useState(false)
  const [panel, setPanel] = useState<Panel | null>(null)
  const [jump, setJump] = useState<{ section: Section } | null>(null)
  const reveal = (next: Panel | Place | null, section?: Section) => {
    setJump(section ? { section } : null)
    setPanel(next === 'Talk' ? null : next)
    if (next) setChatOpen(next === 'Talk')
    if (next === 'Talk') document.getElementById('ask')?.focus()
  }
  const [arena, setArena] = useState(() => !initial.guest && location.hash === '#arena')
  function teamView(active: boolean) {
    setArena(active)
    reveal(null)
    setChatOpen(false)
    history.replaceState(null, '', location.pathname + location.search + (active ? '#arena' : ''))
    window.scrollTo(0, 0)
  }
  const [view, setView] = useState<Scene>('twin')
  const camera = view === 'camera'
  const [fresh, setFresh] = useState<Record<string, boolean>>({})
  const [replay, setReplay] = useState<Replay | null>(null)
  const [frame, setFrame] = useState<Frame | null>(null)
  const [dark, setDark] = useState(document.documentElement.dataset.theme === 'dark')
  const [toast, setToast] = useState('')
  const timer = useRef<number | undefined>(undefined)
  const notify = useCallback((text: string) => {
    setToast(text)
    clearTimeout(timer.current)
    timer.current = window.setTimeout(() => setToast(''), 3200)
  }, [])
  const seen = useCallback((duck: string, ok: boolean) => {
    setFresh(old => (old[duck] === ok ? old : { ...old, [duck]: ok }))
  }, [])
  const show: Show = (name, duck = '') => {
    setAbout(duck)
    setDialog(name)
    if (name === 'care') robot.show(duck)
  }
  const robot = useFlock(notify)
  const { ducks, focus, targets } = robot
  const wall = ducks.length > 1 && !focus
  const collecting = ducks.some(d => d.collecting)
  const failed = ducks.some(d => d.capture_error)
  const online = ducks.filter(d => d.online).length
  const simulated = wall && ducks.every(d => d.mode === 'sim')
  const status =
    robot.connection === 'lost'
      ? 'Reconnecting'
      : wall
        ? `${online} of ${ducks.length} online`
        : (focus ?? cfg).mode === 'sim'
          ? 'Simulation'
          : focus?.online
            ? 'Live'
            : 'Offline'

  const compactStatus =
    wall && robot.connection === 'open'
      ? (simulated ? 'Sim ' : '') + online + '/' + ducks.length
      : status === 'Simulation'
        ? 'Sim'
        : status === 'Reconnecting'
          ? 'Retrying'
          : status

  // Roaming is about where the duck is, so the map comes with it and leaves with it. Only one open duck has one.
  const roaming = panel === 'Roam' && !!focus && !cfg.guest
  useLayoutEffect(() => {
    if (!roaming) return
    const before = view
    setReplay(null)
    setView('map')
    return () => setView(now => (now === 'map' ? before : now))
  }, [roaming])

  const filmed = camera ? targets.filter(d => d.mode === 'robot') : []
  const shown = focus?.id
  useEffect(() => {
    setFrame(null)
    setReplay(null)
  }, [shown])
  useLayoutEffect(() => {
    const shortcut = (e: KeyboardEvent) => {
      if (e.defaultPrevented || e.isComposing || e.keyCode === 229 || dialog) return
      if (arena) {
        if (e.key === 'Escape') teamView(false)
        return
      }
      if ((e.metaKey || e.ctrlKey) && !e.altKey && !e.shiftKey && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        if (!e.repeat) show('jump')
        return
      }
      if (e.key === 'Escape' && !chatOpen && panel) {
        reveal(null)
        document
          .getElementById(panel === 'Telemetry' ? 'telemetry-values' : 'to-' + panel)
          ?.focus({ preventScroll: true })
      }
    }
    window.addEventListener('keydown', shortcut)
    return () => window.removeEventListener('keydown', shortcut)
  }, [arena, chatOpen, dialog, panel])
  function scheme() {
    const key = dark ? 'light' : 'dark'
    localStorage.setItem('duck-theme', key)
    document.documentElement.dataset.theme = key
    setDark(!dark)
  }
  async function lock() {
    if (cfg.guest && !confirm('Leave? You need a new invitation to come back.')) return
    try {
      await api('auth/logout', {})
      window.dispatchEvent(new Event('locked'))
    } catch (e) {
      notify(err(e))
    }
  }
  return (
    <InteractionProvider
      robot={robot}
      notify={notify}
      inDialog={!!dialog || arena}
      openChat={() => {
        show(null)
        setChatOpen(true)
      }}
    >
      <div class={arena ? 'cockpit team-open' : 'cockpit'}>
        <header class="top">
          <div class="top-side">
            <div class="brand">
              <Logo />
            </div>
            <div class="summary">
              <span
                class={
                  'mode ' +
                  (status === 'Live' ||
                  (wall && !simulated && online === ducks.length && robot.connection === 'open')
                    ? 'live'
                    : '')
                }
                title={focus?.error || status}
              >
                <i class="dot" />
                <span class="status-full">
                  {simulated && robot.connection === 'open' && 'Simulation · '}
                  {status}
                </span>
                <span class="status-short">{compactStatus}</span>
              </span>
              {!wall && <Battery value={focus?.online ? focus.health.battery?.percent : undefined} />}
            </div>
          </div>
          {!arena && (
            <Navigation
              at={chatOpen ? 'Talk' : panel}
              go={reveal}
              close={() => (chatOpen ? setChatOpen(false) : reveal(null))}
              guest={!!cfg.guest}
            />
          )}
          <div class="top-side">
            {!arena && (
              <button
                class="jump-open"
                aria-label="Jump to"
                title="Jump to a duck, control or tool"
                aria-keyshortcuts="Control+k Meta+k"
                aria-haspopup="dialog"
                onClick={() => show('jump')}
              >
                <Icon name="search" size={17} />
                <span>Jump to</span>
                <kbd
                  aria-hidden="true"
                  data-key={/Mac|iPhone|iPad/.test(navigator.platform) ? '⌘ K' : 'Ctrl K'}
                />
              </button>
            )}
            <div class="top-actions">
              {cfg.guest ? (
                collecting && (
                  <span role="status" class="mode" title="Run recording in progress">
                    REC
                  </span>
                )
              ) : (
                <button
                  class="icon dataset"
                  aria-label="Runs"
                  title={
                    failed ? 'Recording paused. Check storage.' : collecting ? 'Recording a run' : 'Runs'
                  }
                  onClick={() => show('runs')}
                >
                  <Icon name={failed ? 'alert' : 'dataset'} size={20} />
                  <span>Runs</span>
                  {(collecting || failed) && (
                    <i class="dot" aria-label={failed ? 'Recording paused' : 'Recording a run'} />
                  )}
                </button>
              )}
              {!cfg.guest && (
                <>
                  <button
                    class={robot.calls ? 'icon on-call' : 'icon'}
                    aria-label={robot.calls ? 'Agents · Microphone on · ' + robot.calls : 'Agents'}
                    title={robot.calls ? 'Duck audio · ' + robot.calls : 'Agents'}
                    onClick={() => show('agents')}
                  >
                    <Icon name={robot.calls ? 'mic' : 'agents'} size={20} />
                  </button>
                  <button
                    class="icon"
                    aria-label="Settings"
                    title="Settings"
                    onClick={() => show('settings')}
                  >
                    <Icon name="settings" size={20} />
                  </button>
                </>
              )}
              {!cfg.preview && (
                <button
                  class={'icon ' + (cfg.guest ? '' : 'roomy')}
                  aria-label={cfg.guest ? 'Leave' : 'Lock dashboard'}
                  title={cfg.guest ? 'Leave' : 'Lock dashboard'}
                  onClick={() => void lock()}
                >
                  <Icon name="lock" size={19} />
                </button>
              )}
            </div>
            <StopButton />
          </div>
        </header>
        {arena ? (
          <Arena ducks={ducks} back={() => teamView(false)} />
        ) : (
          <>
            <FlockBar arena={() => teamView(true)} robot={robot} cfg={cfg} setDialog={show} />
            <main class="workspace">
              <Monitor robot={robot} dark={dark} reveal={reveal} panel={panel} notify={notify} />
              <div class="stage">
                {wall ? (
                  <Wall robot={robot} view={view} setView={setView} setFresh={seen} />
                ) : (
                  <Viewer
                    robot={robot}
                    notify={notify}
                    cfg={cfg}
                    view={view}
                    setView={setView}
                    setFresh={seen}
                    replay={replay}
                    frame={replay && frame}
                    setFrame={setFrame}
                    endReplay={() => setReplay(null)}
                  />
                )}
                {/* Roam says the same about a game, with the same way to end it. */}
                {!replay && panel !== 'Roam' && <GameBar robot={robot} notify={notify} />}
                {!cfg.guest && (
                  <Chat robot={robot} cfg={cfg} open={chatOpen} setOpen={setChatOpen} notify={notify} />
                )}
                {chatOpen && (
                  <button aria-label="Dismiss chat" class="scrim" onClick={() => setChatOpen(false)} />
                )}
              </div>
              <Controls
                jump={jump}
                panel={panel}
                reveal={reveal}
                cfg={cfg}
                robot={robot}
                dialog={dialog}
                setDialog={show}
                notify={notify}
                chatOpen={chatOpen}
                usingCamera={filmed.length > 0}
                cameraStale={filmed.some(d => !d.camera || !fresh[d.id])}
                replay={replay}
                setReplay={next => {
                  setFrame(null)
                  setView('twin')
                  setReplay(next)
                }}
              />
            </main>
          </>
        )}
        {toast && (
          <div role="status" class="toast">
            {toast}
          </div>
        )}
        {dialog && (
          <Dialog
            navigate={(next, section) => {
              show(null)
              // Nothing behind a dialog can take the focus, so it has to be gone first.
              requestAnimationFrame(() => reveal(next, section))
            }}
            name={dialog}
            about={about}
            close={() => show(null)}
            show={show}
            lock={lock}
            robot={robot}
            cfg={cfg}
            update={setCfg}
            notify={notify}
            toggleTheme={scheme}
            dark={dark}
          />
        )}
      </div>
    </InteractionProvider>
  )
}

const invitation = () => new URLSearchParams(location.hash.slice(1)).get('invite') ?? ''

function App() {
  const [session, setSession] = useState<Session | null>(null)
  const [cfg, setCfg] = useState<Access | null>(null)
  const [failure, setFailure] = useState('')
  const [code, setCode] = useState(invitation)
  const [note, setNote] = useState('')
  const visiting = useRef(false)
  async function refresh() {
    setFailure('')
    try {
      const status = await api<Session>('auth/status')
      document.title = status.name + ' · MicroDuck'
      if (visiting.current && !status.authenticated)
        setNote('Your visit has ended. Ask for a new invitation to come back.')
      visiting.current = !!status.guest
      setSession(status)
      if (status.authenticated) setCfg(await api<Access>('config'))
    } catch (e) {
      setFailure(err(e))
    }
  }
  function forgetCode() {
    history.replaceState(null, '', location.pathname)
    setCode('')
  }
  useEffect(() => {
    const lock = () => {
      setCfg(null)
      void refresh()
    }
    const changed = () => setCode(invitation())
    window.addEventListener('locked', lock)
    window.addEventListener('hashchange', changed)
    void refresh()
    return () => {
      window.removeEventListener('locked', lock)
      window.removeEventListener('hashchange', changed)
    }
  }, [])
  if (failure)
    return (
      <main class="splash">
        <Logo />
        <p>{failure}</p>
        <button class="primary" onClick={refresh}>
          Reconnect
        </button>
      </main>
    )
  const owner = session?.authenticated && !session.guest
  if (code && session)
    return owner ? (
      <main class="splash">
        <Logo />
        <p>This invitation is for a friend. You are the owner, so it still works for them.</p>
        <button class="primary" onClick={forgetCode}>
          Open my dashboard
        </button>
      </main>
    ) : (
      <Join
        session={session}
        code={code}
        done={() => {
          forgetCode()
          setCfg(null)
          void refresh()
        }}
      />
    )
  if (cfg) return <Dashboard initial={cfg} />
  if (session && !session.authenticated) return <Gate session={session} refresh={refresh} note={note} />
  return (
    <main class="splash">
      <Logo />
      <p>Connecting…</p>
    </main>
  )
}

document.documentElement.dataset.theme = localStorage.getItem('duck-theme') || 'light'
render(<App />, document.getElementById('app')!)
