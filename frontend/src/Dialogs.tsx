import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { Markdown } from './Markdown'
import { Icon } from './icons'
import { onStop, StopButton } from './StopButton'
import type { Hearing } from './CallBar'
import { api, can, err, fmt, nowLabel, titleCase, type Access, type Settings, type Row } from './api'
import { Runs } from './Runs'
import { Agents } from './Agents'
import { Care } from './Care'
import type { DialogName, Panel, Section, Show } from './Controls'
import type { Place } from './Navigation'
import { QuickSearch } from './QuickSearch'
import { DuckForm } from './Ducks'
import { Friends } from './Friends'
import { MoveLibrary } from './Library'
import { mismatch, Preferences } from './Settings'
import { Asking, FrameContext, sure, useQuestion, type Frame } from './sheet'
import { canEnable, elsewhere, ready, type Flock } from './useFlock'
import './dialogs.css'

function Activity({ robot }: { robot: Flock }) {
  const [rows, setRows] = useState<Row[]>([])
  const [only, setOnly] = useState('')
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    const refresh = () =>
      void api<{ rows: Row[] }>('log')
        .then(result => {
          if (active) {
            setRows(result.rows.reverse())
            setError('')
          }
        })
        .catch(e => setError(err(e)))
    refresh()
    const id = window.setInterval(refresh, 3500)
    return () => {
      active = false
      clearInterval(id)
    }
  }, [robot.logVersion])
  const shown = rows.filter(r => !only || r.channel === only)
  return (
    <div class="activity">
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
      <select class="search" aria-label="Show" value={only} onChange={e => setOnly(e.currentTarget.value)}>
        <option value="">Everything</option>
        <option value="chat">Dashboard</option>
        <option value="voice">Voice</option>
        <option value="telegram">Telegram</option>
        <option value="mcp">AI apps</option>
        <option value="thinker">Thinker</option>
      </select>
      {!shown.length && !error && (
        <p class="empty">
          {only ? 'Nothing here recently.' : 'Control actions, agent replies and tool calls appear here.'}
        </p>
      )}
      {shown.map(r => (
        <div class="entry" key={r.id}>
          <span class={'event-icon ' + r.kind}>
            <Icon
              name={
                r.kind === 'thought'
                  ? 'bulb'
                  : r.actor === 'agent'
                    ? 'spark'
                    : r.kind === 'warning'
                      ? 'alert'
                      : r.kind === 'user'
                        ? 'chat'
                        : 'gamepad'
              }
              size={17}
            />
          </span>
          <div>
            <div class="event-meta">
              {titleCase(r.actor)} · {r.kind}
              {r.channel !== 'chat' && r.channel !== r.actor && ' · ' + r.channel}
              {robot.ducks.length > 1 && r.duck && ' · ' + r.duck}
              <time>{nowLabel(r.ts)}</time>
            </div>
            {['user', 'reply', 'thought', 'tool'].includes(r.kind) ? <Markdown text={r.text} /> : r.text}
          </div>
        </div>
      ))}
    </div>
  )
}

const titles: Record<DialogName, string> = {
  jump: 'Menu',
  settings: 'Settings',
  agents: 'Agents',
  activity: 'Activity log',
  runs: 'Runs',
  keys: 'Keyboard shortcuts',
  arm: 'Enable the controls?',
  posture: 'Play “Devastated”?',
  moves: 'Find moves',
  friends: 'Friends',
  duck: 'Add a duck',
  care: 'Care',
}

const shortcuts = [
  ['Move forward / back', 'W  S  or  ↑  ↓'],
  ['Step left / right', 'A  D'],
  ['Turn left / right', 'Q  E  or  ←  →'],
  ['Game controller', 'Sticks move · B stops'],
  ['Open the menu', '⌘ K / Ctrl K'],
  ['Write to your duck', '/'],
  ['Stop every duck', 'Space'],
  ['Close the panel', 'Esc'],
]

function Shortcuts() {
  return (
    <>
      {shortcuts.map(([label, key]) => (
        <div class="line" key={key}>
          <span>{label}</span>
          <kbd>{key}</kbd>
        </div>
      ))}
      <p>
        The keys drive while Drive is open, the sticks of a game controller in Teach and Roam too. Typing or
        closing the panel lets go. When you move around with Tab, Space presses the focused button.
      </p>
      <p>
        Stop ends walking, trips, games and combos, and pauses these controls. It does not cut servo power,
        and a move that already runs plays to its end.
      </p>
    </>
  )
}

/** The last question before a real duck moves. */
function Motion({
  name,
  robot,
  guest,
  close,
  notify,
}: {
  name: 'arm' | 'posture'
  robot: Flock
  guest: boolean
  close: () => void
  notify: (text: string) => void
}) {
  const [keep, setKeep] = useState(true)
  const theirs = guest ? [] : robot.targets.filter(elsewhere)
  // What somebody else holds: a friend takes it from the owner, or the owner from a friend.
  const held = robot.targets.filter(d => d.control.busy && canEnable(guest)(d))
  const waking = robot.targets.filter(
    d => d.mode === 'robot' && (canEnable(guest)(d) || theirs.includes(d)),
  )
  async function confirmMotion() {
    try {
      notify(
        await (name === 'arm'
          ? robot.enable(keep)
          : robot.send(
              'express',
              { name: 'devastated' },
              d => ready(d) && d.expressions.includes('devastated'),
            )),
      )
    } catch (e) {
      notify(err(e))
    }
    close()
  }
  return (
    <>
      {name === 'arm' ? (
        <>
          {waking.map(duck => (
            <div class="line" key={duck.id}>
              <span>{duck.name}</span>
              <b>Battery {fmt(duck.health.battery?.percent, '%')}</b>
            </div>
          ))}
          {waking.some(mismatch) && (
            <p class="error">
              Robot and dashboard protocol versions differ. Verify compatibility before continuing.
            </p>
          )}
          <p class="lead">
            Check that {waking.length > 1 ? 'each duck' : (waking[0]?.name ?? 'the duck')} is on a clear,
            level floor and in sight. Keep people and pets away.
            {waking.length > 1 && ' They will all move at the same time, so leave room between them.'}
          </p>
          {theirs.length > 0 && (
            <p>
              {theirs.map(d => d.name).join(', ')} {theirs.length > 1 ? 'stop' : 'stops'} first, and your
              other screen lets go.
            </p>
          )}
          {held.length > 0 && (
            <p>
              {guest ? 'The owner' : held[0].control.holder} has the controls now.{' '}
              {held.map(d => d.name).join(', ')} {held.length > 1 ? 'stop' : 'stops'} first
              {guest ? ', and the owner can take it back at any time.' : '.'}
            </p>
          )}
          {!guest && (
            <label class="check">
              <input type="checkbox" checked={keep} onChange={e => setKeep(e.currentTarget.checked)} />
              Keep controls on until I press Release
            </label>
          )}
          <p>
            {keep && !guest
              ? 'You and the agent keep control through Stop, a closed tab, brief signal loss or a fall. Commands wait while the duck is unsafe or out of touch, then work again.'
              : 'Stop, a closed tab, a fall or a lost link turns controls off until you enable them again.'}{' '}
            Stop ends walking, trips, games and combos. It does not cut servo power, and a move that already
            runs plays to its end.
          </p>
        </>
      ) : (
        <p class="lead">
          This expression also makes {robot.targets.map(d => d.name).join(', ')} sit down. Check the space
          around the robot first.
        </p>
      )}
      <div class="foot">
        <button class="secondary" onClick={close}>
          Cancel
        </button>
        <button class="primary" onClick={() => void confirmMotion()}>
          {name !== 'arm'
            ? 'Play expression'
            : theirs.length || (guest && held.length)
              ? 'Take over'
              : held.length
                ? 'Take back'
                : 'Enable controls'}
        </button>
      </div>
    </>
  )
}

/** The pages that a friend opens only when the owner switched them on. */
const needs = {
  settings: 'settings',
  duck: 'settings',
  agents: 'agents',
  runs: 'runs',
  activity: 'log',
  moves: 'teach',
  care: 'care',
} as const

type Visit = { name: DialogName; about: string }

export function Dialog({
  navigate,
  name,
  about,
  close,
  robot,
  cfg,
  update,
  notify,
  toggleTheme,
  dark,
  show,
  lock,
  arena,
  recording,
  call,
}: {
  toggleTheme: () => void
  dark: boolean
  show: Show
  lock: () => void
  arena: () => void
  recording: string
  /** A call in this browser. Its bar is under the dialog, so the sign for the microphone is in here. */
  call: Hearing | null
  name: DialogName
  navigate: (next: Panel | Place, section?: Section) => void
  about: string
  close: () => void
  robot: Flock
  cfg: Access
  update: (v: Settings) => void
  notify: (text: string) => void
}) {
  const box = useRef<HTMLDialogElement>(null)
  const body = useRef<HTMLDivElement>(null)
  const heading = useRef<HTMLHeadingElement>(null)
  const asking = useQuestion()
  const { question, answer } = asking
  // The dialogs this one was opened from, and what the page inside it says about itself.
  const [trail, setTrail] = useState<Visit[]>([])
  const [head, setHead] = useState<{ title: string; back: () => void } | null>(null)
  const unsaved = useRef('')
  const [frame] = useState<Frame>(() => ({
    head: setHead,
    guard: text => (unsaved.current = text),
    leave: async () => {
      if (unsaved.current && !(await sure(unsaved.current, 'Discard', true))) return false
      unsaved.current = ''
      return true
    },
  }))
  const guest = !!cfg.guest
  // A button may still lead to a page that the owner switched off for this friend.
  const locked = name in needs && !can(cfg, needs[name as keyof typeof needs])
  const duck = robot.ducks.find(d => d.id === about)
  const title =
    head?.title ??
    (name === 'care'
      ? 'Care for ' + (duck?.name ?? 'the duck')
      : name === 'duck' && duck
        ? duck.name + ' settings'
        : titles[name])

  // Every page comes back the way it was left, with the focus on what opened the next one.
  const place = [name, about, head?.title].join(' ')
  const places = useRef([{ place, top: 0, pressed: '' }])
  const label = (el: Element) => (el.querySelector('b') ?? el).textContent ?? ''
  function press(e: Event) {
    const button = (e.target as Element).closest('button')
    const here = places.current[places.current.length - 1]
    if (button && body.current?.contains(button))
      Object.assign(here, { top: body.current.scrollTop, pressed: label(button) })
  }
  useLayoutEffect(() => {
    const at = places.current.findIndex(p => p.place === place)
    if (at === places.current.length - 1) return
    const was = places.current[at]
    if (was) places.current.length = at + 1
    else places.current.push({ place, top: 0, pressed: '' })
    body.current!.scrollTop = was?.top ?? 0
    const opener =
      was?.pressed && [...body.current!.querySelectorAll('button')].find(b => label(b) === was.pressed)
    ;(opener || heading.current!).focus({ preventScroll: true })
  }, [place])

  async function dismiss() {
    if (question) answer(false)
    else if (await frame.leave()) close()
  }
  async function go(next: DialogName, id = '') {
    if (!(await frame.leave())) return
    const before = trail.findIndex(v => v.name === next && v.about === id)
    setTrail(before < 0 ? [...trail, { name, about }] : trail.slice(0, before))
    show(next, id)
  }
  function back() {
    if (question) return answer(false)
    if (head) return head.back()
    void frame.leave().then(ok => ok && done())
  }
  /** Back to where this was opened from, or out. */
  function done() {
    unsaved.current = ''
    const last = trail[trail.length - 1]
    if (!last) return close()
    setTrail(trail.slice(0, -1))
    show(last.name, last.about)
  }
  useLayoutEffect(() => {
    const node = box.current!
    const before = document.activeElement as HTMLElement | null
    node.showModal()
    // The first button in the header is no place to start: a press on it does something.
    if (document.activeElement?.closest('.dialog-head')) heading.current?.focus()
    return () => {
      node.close()
      if (before?.isConnected) before.focus({ preventScroll: true })
    }
  }, [])
  // On some phones the keyboard covers the bottom of the page, and the main button with it.
  useEffect(() => {
    const view = window.visualViewport
    if (!view) return
    const fit = () => {
      const covered = view.scale === 1 && window.innerHeight - view.height > 80
      box.current?.style.setProperty('--room', covered ? view.height + 'px' : '100dvh')
    }
    view.addEventListener('resize', fit)
    return () => view.removeEventListener('resize', fit)
  }, [])
  // Letting go outside after marking text inside is not a press on the outside.
  const outside = useRef(false)

  return (
    <FrameContext.Provider value={frame}>
      <dialog
        ref={box}
        class={'sheet at-' + name}
        aria-labelledby="dialog-heading"
        onCancel={e => {
          e.preventDefault()
          if (question || head || trail.length) back()
          else void dismiss()
        }}
        onPointerDown={e => {
          const beside = e.target === box.current
          outside.current = beside && !onStop(e)
          if (beside && !outside.current) void robot.stop([], 'button')
        }}
        onClickCapture={press}
        onClick={e => {
          if (e.target === box.current && outside.current) void dismiss()
        }}
      >
        <div class="dialog-inner">
          <div class="dialog-head">
            {(head || trail.length > 0) && (
              <button class="icon back" aria-label="Back" onClick={back}>
                <Icon name="chevron" rotate={90} size={22} />
              </button>
            )}
            <h2 id="dialog-heading" ref={heading} tabIndex={-1}>
              {title}
            </h2>
            {call && (
              <button
                class="hearing"
                aria-label="End call"
                title="The microphone is on. End the call"
                onClick={call.end}
              >
                <Icon name="mic" size={18} />
                <span>End</span>
              </button>
            )}
            <StopButton />
            <button class="icon" aria-label="Close" onClick={() => void dismiss()}>
              <Icon name="close" />
            </button>
          </div>
          <div class="dialog-body" ref={body} inert={!!question}>
            {locked && <p>The owner did not switch this on for you.</p>}
            {name === 'settings' && !locked && cfg.agent && (
              <Preferences
                first={about}
                done={done}
                robot={robot}
                cfg={cfg}
                update={update}
                toggleTheme={toggleTheme}
                dark={dark}
                go={(next, id) => void go(next, id)}
                lock={lock}
              />
            )}
            {name === 'agents' && !locked && cfg.agent && (
              <Agents
                first={about}
                done={done}
                go={(next, id) => void go(next, id)}
                robot={robot}
                cfg={cfg}
              />
            )}
            {name === 'runs' && !locked && <Runs robot={robot} notify={notify} />}
            {name === 'activity' && !locked && <Activity robot={robot} />}
            {name === 'jump' && (
              <QuickSearch
                robot={robot}
                show={show}
                navigate={navigate}
                cfg={cfg}
                dark={dark}
                toggleTheme={toggleTheme}
                arena={arena}
                recording={recording}
                lock={lock}
              />
            )}
            {name === 'moves' && !locked && <MoveLibrary robot={robot} close={close} notify={notify} />}
            {name === 'friends' && !guest && <Friends robot={robot} />}
            {name === 'care' && !locked && (
              <Care key={about} duck={duck} robot={robot} edit={() => void go('duck', about)} />
            )}
            {name === 'duck' && !locked && (
              <DuckForm
                key={about}
                robot={robot}
                id={about}
                preview={cfg.preview}
                done={done}
                notify={notify}
                care={id => void go('care', id)}
              />
            )}
            {name === 'keys' && <Shortcuts />}
            {(name === 'arm' || name === 'posture') && (
              <Motion name={name} robot={robot} guest={guest} close={close} notify={notify} />
            )}
          </div>
          <Asking {...asking} />
        </div>
      </dialog>
    </FrameContext.Provider>
  )
}
