import './style.css'
import './panels.css'
import { render } from 'preact'
import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { api, can, err, outdated, type Access, type Session } from './api'
import { before, remember, renew } from './renew'
import { useFlock } from './useFlock'
import { useStop } from './useStop'
import { ignoreDoublePress } from './doublePress'
import { StopButton } from './StopButton'
import type { Hearing } from './CallBar'
import { usePinned } from './Monitor'
import { StillBar } from './Motion'
import { GameBar } from './Play'
import { Logo } from './Brand'
import { Icon } from './icons'
import { Connecting, Gate, Join, NoAnswer, Splash } from './Gate'
import { Controls, type DialogName, type Panel, type Section, type Show } from './Controls'
import { Dialog } from './Dialogs'
import { DuckButton, DuckPanel } from './DuckPanel'
import { Navigation, type Place } from './Navigation'
import { glide, Stand } from './SidePanel'
import { PageQuestion, sure, useQuestion } from './sheet'
import { firstVisit, Welcome, welcomed } from './Welcome'
import { PickedTags, useDraft } from './PickedTags'
import { useLately, Viewer, type Scene } from './Viewer'
import { Arena } from './Arena'
import { Wall } from './Wall'
import { type Frame, type Replay } from './Replay'
import { Chat } from './Chat'
import { InteractionProvider } from './LiveInteraction'
import { Life, lively } from './Life'
import { useAgents } from './useAgents'
import './navigation.css'
import './monitor.css'
import './mobile.css'

/** The browser's own bars take the colour of the page. */
function paint(theme: string) {
  document.documentElement.dataset.theme = theme
  document
    .querySelector('meta[name="theme-color"]')
    ?.setAttribute('content', getComputedStyle(document.documentElement).getPropertyValue('--stage'))
}

/** A keyboard on the screen covers part of the page and tells it nothing. This keeps the page in what is left. */
function useKeyboard() {
  useEffect(() => {
    const view = window.visualViewport
    const { style, dataset } = document.documentElement
    if (!view) return
    const fit = () => {
      // Somebody who zooms in also sees less, and wants it that way.
      const typing = view.scale < 1.02 && window.innerHeight - view.height > 120
      if (typing) {
        style.setProperty('--screen', view.height + 'px')
        style.setProperty('--screen-top', view.offsetTop + 'px')
        dataset.typing = ''
      } else {
        style.removeProperty('--screen')
        style.removeProperty('--screen-top')
        delete dataset.typing
      }
    }
    view.addEventListener('resize', fit)
    view.addEventListener('scroll', fit)
    return () => {
      view.removeEventListener('resize', fit)
      view.removeEventListener('scroll', fit)
    }
  }, [])
}

function Dashboard({ initial }: { initial: Access }) {
  const [cfg, setCfg] = useState(initial)
  const [dialog, setDialog] = useState<DialogName | null>(null)
  const [about, setAbout] = useState('')
  const [chatOpen, setChatOpen] = useState(before?.panel === 'Talk')
  const [arena, setArena] = useState(() => can(initial, 'settings') && location.hash === '#arena')
  const [panel, setPanel] = useState<Panel | null>(() => {
    const last = before?.panel
    if (last) return last === 'Talk' ? null : last
    return firstVisit() && !arena ? 'Welcome' : null
  })
  const [tall, setTall] = useState(false)
  const [jump, setJump] = useState<{ section: Section } | null>(null)
  // The duck's own panel lies over the place that was open, and gives it back.
  const under = useRef<Panel | null>(null)
  useKeyboard()
  const talk = useCallback(
    (open: boolean) =>
      glide(() => {
        setChatOpen(open)
        if (open) welcomed()
      }),
    [],
  )
  const reveal = (next: Panel | Place | null, section?: Section) => {
    welcomed()
    if (arena) teamView(false)
    if (next === 'Duck') under.current = panel === 'Welcome' ? null : panel
    glide(() => {
      setJump(section ? { section } : null)
      setPanel(next === 'Talk' ? null : next)
      if (next) setChatOpen(next === 'Talk')
      if (!next || !(panel || chatOpen)) setTall(false)
    })
    // On a touch screen the keyboard would cover the conversation that was asked for.
    if (next === 'Talk' && window.matchMedia('(pointer: fine)').matches)
      document.getElementById('ask')?.focus({ preventScroll: true })
  }
  function teamView(active: boolean) {
    setArena(active)
    setPanel(null)
    setChatOpen(false)
    history.replaceState(null, '', location.pathname + location.search + (active ? '#arena' : ''))
  }
  const { draft, write, picked, picks } = useDraft(before?.draft)
  const [fresh, setFresh] = useState<Record<string, boolean>>({})
  const [replay, setReplay] = useState<Replay | null>(null)
  const [frame, setFrame] = useState<Frame | null>(null)
  const [dark, setDark] = useState(document.documentElement.dataset.theme === 'dark')
  const [toast, setToast] = useState('')
  const [call, setCall] = useState<Hearing | null>(null)
  const timer = useRef<number | undefined>(undefined)
  const notify = useCallback((text: string, least = 3200) => {
    setToast(text)
    clearTimeout(timer.current)
    timer.current = window.setTimeout(() => setToast(''), Math.max(least, text.length * 70))
  }, [])
  const seen = useCallback((duck: string, ok: boolean) => {
    setFresh(old => (old[duck] === ok ? old : { ...old, [duck]: ok }))
  }, [])
  const show: Show = (name, duck = '') => {
    setAbout(duck)
    setDialog(name)
    if (name === 'care') robot.show(duck)
  }
  const robot = useFlock(notify, cfg.guest)
  /** What somebody chose. Until then a duck that sends a picture opens with it, and any other in 3D. */
  const [chosen, setView] = useState<Scene | null>(before?.view ?? null)
  const sees = (robot.focus ? [robot.focus] : robot.ducks).some(d => d.mode === 'robot' && d.camera)
  const first = useLately(sees, robot.focus?.id ?? 'all') ? 'camera' : 'twin'
  const view = chosen ?? first
  const camera = view === 'camera'
  const alive = lively(cfg) && !arena
  const agents = useAgents(
    lively(cfg) && robot.connection === 'open',
    10_000,
    robot.mind + robot.calls + !!dialog,
  )
  const speak = useRef(() => {})
  // An open microphone is never out of sight, also when somebody looks at another duck.
  const elsewhere = robot.calls
    .split(', ')
    .filter(name => name && !(alive && robot.targets.some(d => d.name === name)))
    .join(', ')
  const pinned = usePinned(robot, dark, notify)
  useStop(robot, pinned.floating)
  useEffect(() => {
    if (!before) return
    // A page in the background updates too. It tells whoever comes back to it.
    const tell = () => {
      if (document.hidden) return
      document.removeEventListener('visibilitychange', tell)
      notify('Your dashboard was updated. This is the new version.', 7000)
    }
    document.addEventListener('visibilitychange', tell)
    tell()
    return () => document.removeEventListener('visibilitychange', tell)
  }, [])
  useEffect(
    () => remember({ panel: chatOpen ? 'Talk' : panel, view: chosen, draft }),
    [chatOpen, panel, chosen, draft],
  )
  const asking = useQuestion()
  const { ducks, focus, targets } = robot
  // A friend moves the duck now. The owner hears about it wherever they are in the dashboard, and once for a while,
  // because somebody who drives lets go many times.
  const visitors = ducks
    .flatMap(({ name, control: { by } }) =>
      by && by !== 'Another screen' ? `${by} moves ${name} now` : [],
    )
    .join('. ')
  const heard = useRef({ said: '', at: 0 })
  useEffect(() => {
    if (!visitors || cfg.guest) return
    if (visitors !== heard.current.said || Date.now() - heard.current.at > 300_000) notify(visitors)
    heard.current = { said: visitors, at: Date.now() }
  }, [visitors])
  const wall = ducks.length > 1 && !focus
  const collecting = ducks.some(d => d.collecting)
  const failed = ducks.some(d => d.capture_error)
  const recording = failed ? 'Recording paused. Check storage.' : collecting ? 'Recording a run' : ''

  // Roaming is about where the duck is, so the map comes with it and leaves with it. Only one open duck has one.
  const roaming = panel === 'Roam' && !!focus && can(cfg, 'map')
  useLayoutEffect(() => {
    if (!roaming) return
    const before = chosen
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
  /** Shows a recording or a rehearsal in the big picture. After a rehearsal the view from before comes back. */
  const viewed = useRef<{ chosen: Scene | null } | null>(null)
  const stage = (next: Replay | null) => {
    if (next) {
      if (next.title) viewed.current ??= { chosen }
      setFrame(null)
      setView('twin')
    } else if (viewed.current) {
      const before = viewed.current.chosen
      viewed.current = null
      setView(now => (now === 'twin' ? before : now))
    }
    setReplay(next)
  }
  const close = () => reveal(panel === 'Duck' ? under.current : null)
  useLayoutEffect(() => {
    const shortcut = (e: KeyboardEvent) => {
      if (e.defaultPrevented || e.isComposing || e.keyCode === 229 || dialog) return
      if ((e.metaKey || e.ctrlKey) && !e.altKey && !e.shiftKey && e.key.toLowerCase() === 'k') {
        e.preventDefault()
        if (!e.repeat) show('jump')
        return
      }
      if (e.key !== 'Escape') return
      if (arena) return teamView(false)
      if (!chatOpen && panel) {
        close()
        document.getElementById('to-' + panel)?.focus({ preventScroll: true })
      }
    }
    window.addEventListener('keydown', shortcut)
    return () => window.removeEventListener('keydown', shortcut)
  }, [arena, chatOpen, dialog, panel])
  function scheme() {
    const key = dark ? 'light' : 'dark'
    localStorage.setItem('duck-theme', key)
    paint(key)
    setDark(!dark)
  }
  async function lock() {
    if (cfg.guest && !(await sure('Leave? You need a new invitation to come back.', 'Leave', true))) return
    try {
      await api('auth/logout', {})
      window.dispatchEvent(new Event('locked'))
    } catch (e) {
      notify(err(e))
    }
  }
  const open = chatOpen || !!panel
  return (
    <InteractionProvider
      robot={robot}
      notify={notify}
      inDialog={!!dialog || arena}
      openChat={() => {
        show(null)
        talk(true)
      }}
    >
      <div class={'cockpit' + (arena ? ' team-open' : '') + (alive ? ' lively' : '')}>
        <header class="top">
          <div class="top-side">
            <Logo />
            {!arena && (
              <DuckButton
                robot={robot}
                name={cfg.name}
                on={panel === 'Duck' && !chatOpen}
                press={() => (panel === 'Duck' && !chatOpen ? close() : reveal('Duck'))}
              />
            )}
          </div>
          {!arena && (
            <Navigation
              at={chatOpen ? 'Talk' : panel}
              go={reveal}
              close={() => (chatOpen ? talk(false) : close())}
              talk={can(cfg, 'talk')}
            />
          )}
          <div class="top-side">
            {alive && (
              <Life
                robot={robot}
                cfg={cfg}
                info={agents.info}
                act={agents.act}
                busy={agents.busy}
                call={call}
                speak={speak}
                show={show}
                notify={notify}
              />
            )}
            {elsewhere && can(cfg, 'agents') && (
              <button
                class="icon on-call"
                aria-label={'Microphone on · ' + elsewhere}
                title={'Microphone on · ' + elsewhere}
                onClick={() => show('agents', 'voice')}
              >
                <Icon name="mic" size={20} />
              </button>
            )}
            <button
              class="menu-open"
              aria-label={recording ? 'Menu · ' + recording : 'Menu'}
              title={recording || 'Everything else. ⌘ K or Ctrl K opens it too.'}
              aria-keyshortcuts="Control+k Meta+k"
              aria-haspopup="dialog"
              onClick={() => show('jump')}
            >
              <Icon name={failed ? 'alert' : 'menu'} size={20} />
              <span>Menu</span>
              {collecting && !failed && <i class="dot recording" />}
            </button>
            <StopButton />
          </div>
        </header>
        {arena ? (
          <Arena ducks={ducks} back={() => teamView(false)} />
        ) : (
          <Stand.Provider value={{ tall, stand: setTall }}>
            <main
              class={'workspace' + (open ? ' open' : '') + (tall ? ' tall' : '')}
              inert={!!asking.question}
            >
              <div class="stage">
                {wall ? (
                  <Wall robot={robot} view={view} setView={setView} setFresh={seen} />
                ) : (
                  <Viewer
                    robot={robot}
                    notify={notify}
                    show={show}
                    cfg={cfg}
                    view={view}
                    setView={setView}
                    setFresh={seen}
                    replay={replay}
                    frame={replay && frame}
                    setFrame={setFrame}
                    endReplay={() => setReplay(null)}
                    picks={can(cfg, 'talk') ? picks : undefined}
                  />
                )}
                {camera && focus && !replay && !chatOpen && (
                  <PickedTags name={focus.name} picked={picked} picks={picks} />
                )}
                {/* Roam says the same about a game, with the same way to end it. */}
                {!replay && panel !== 'Roam' && <GameBar robot={robot} notify={notify} />}
                {!replay && !chatOpen && (!panel || panel === 'Duck') && (
                  <StillBar robot={robot} notify={notify} />
                )}
                {pinned.view}
                {robot.connection === 'lost' && (
                  <p class="lost" role="status">
                    No connection. Trying again…
                  </p>
                )}
              </div>
              <Controls
                jump={jump}
                panel={chatOpen ? null : panel}
                close={close}
                cfg={cfg}
                robot={robot}
                dialog={dialog}
                setDialog={show}
                notify={notify}
                usingCamera={filmed.length > 0}
                cameraStale={filmed.some(d => !d.camera || !fresh[d.id])}
                showTwin={() => setView('twin')}
                replay={replay}
                setReplay={stage}
              />
              {!chatOpen && panel === 'Duck' && (
                <DuckPanel
                  robot={robot}
                  cfg={cfg}
                  close={close}
                  go={reveal}
                  show={show}
                  pinned={pinned}
                  replay={replay}
                  setReplay={stage}
                />
              )}
              {!chatOpen && panel === 'Welcome' && (
                <Welcome robot={robot} cfg={cfg} go={reveal} close={close} notify={notify} />
              )}
              {can(cfg, 'talk') && (
                <Chat
                  robot={robot}
                  cfg={cfg}
                  open={chatOpen}
                  setOpen={talk}
                  message={draft}
                  setMessage={write}
                  show={show}
                  notify={notify}
                  onCall={setCall}
                  agents={agents.info}
                  speak={speak}
                />
              )}
            </main>
          </Stand.Provider>
        )}
        <PageQuestion {...asking} about={robot.targets.map(d => d.id + d.control.epoch).join()} />
        {toast && (
          <div role="status" class="toast">
            {toast}
          </div>
        )}
        {dialog && (
          <Dialog
            call={call}
            navigate={(next, section) => {
              show(null)
              // Nothing behind a dialog can take the focus, so it has to be gone first.
              requestAnimationFrame(() => reveal(next, section))
            }}
            arena={() => {
              show(null)
              teamView(true)
            }}
            recording={recording}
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

const linked = (name: string) => new URLSearchParams(location.hash.slice(1)).get(name) ?? ''
const invitation = () => linked('invite')

function App() {
  const [session, setSession] = useState<Session | null>(null)
  const [cfg, setCfg] = useState<Access | null>(null)
  const [failure, setFailure] = useState('')
  const [code, setCode] = useState(invitation)
  const [note, setNote] = useState('')
  const visiting = useRef(false)
  async function refresh() {
    try {
      const status = await api<Session>('auth/status')
      document.title = status.name + ' · Quack'
      if (visiting.current && !status.authenticated)
        setNote('Your visit has ended. Ask for a new invitation to come back.')
      visiting.current = !!status.guest
      setSession(status)
      if (status.authenticated) setCfg(await api<Access>('config'))
      setFailure('')
    } catch (e) {
      setFailure(err(e))
    }
  }
  function forgetCode() {
    history.replaceState(null, '', location.pathname)
    setCode('')
  }
  useEffect(() => {
    const lock = async () => {
      setCfg(null)
      if (await outdated()) return renew()
      void refresh()
    }
    const onLock = () => void lock()
    /** The link that a dashboard on this computer prints when it starts signs in, and then leaves the address bar. */
    const enter = () => {
      const start = linked('start')
      if (!start) return void refresh()
      history.replaceState(null, '', location.pathname)
      void api('auth/start', { code: start })
        .catch(e => setNote(err(e)))
        .then(refresh)
    }
    const changed = () => {
      setCode(invitation())
      if (linked('start')) enter()
    }
    window.addEventListener('locked', onLock)
    window.addEventListener('hashchange', changed)
    enter()
    return () => {
      window.removeEventListener('locked', onLock)
      window.removeEventListener('hashchange', changed)
    }
  }, [])
  if (failure) return <NoAnswer failure={failure} retry={refresh} />
  const owner = session?.authenticated && !session.guest
  if (code && session)
    return owner ? (
      <Splash title="This one is for a friend">
        <p class="lead">You are the owner, so the invitation still works for them.</p>
        <button class="primary" onClick={forgetCode}>
          Open my dashboard
        </button>
      </Splash>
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
  return <Connecting />
}

const night = matchMedia('(prefers-color-scheme: dark)').matches
paint(localStorage.getItem('duck-theme') || (night ? 'dark' : 'light'))
ignoreDoublePress(window)
render(<App />, document.getElementById('app')!)
