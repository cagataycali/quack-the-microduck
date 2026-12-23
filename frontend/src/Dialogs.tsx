import { useEffect, useRef, useState } from 'preact/hooks'
import { encode } from 'uqr'
import { Markdown } from './Markdown'
import { Icon } from './icons'
import { StopButton } from './StopButton'
import {
  api,
  err,
  fmt,
  nowLabel,
  titleCase,
  type Access,
  type Duck,
  type Settings,
  type Row,
  type KeyInfo,
  type PhoneInfo,
} from './api'
import { register } from './Gate'
import { Runs } from './Runs'
import { Agents } from './Agents'
import { Care } from './Care'
import { AgentModel, draftFor, type Draft } from './AgentModel'
import type { DialogName, Panel, Section, Show } from './Controls'
import type { Place } from './Navigation'
import { QuickSearch } from './QuickSearch'
import { DuckForm } from './Ducks'
import { Friends } from './Friends'
import { Keys } from './Keys'
import { MoveLibrary } from './Library'
import { canEnable, ready, type Flock } from './useFlock'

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
      <select aria-label="Show" value={only} onChange={e => setOnly(e.currentTarget.value)}>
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

function Passkeys() {
  const [keys, setKeys] = useState<KeyInfo[]>([])
  const [label, setLabel] = useState('')
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const load = () =>
    api<KeyInfo[]>('auth/credentials')
      .then(setKeys)
      .catch(e => setError(err(e)))
  useEffect(() => {
    void load()
  }, [])
  async function add() {
    setPending(true)
    setError('')
    try {
      await register(label.trim() || 'My device')
      await load()
      setLabel('')
    } catch (e) {
      setError(err(e))
    } finally {
      setPending(false)
    }
  }
  async function revoke(id: string) {
    if (!confirm('Remove this passkey and sign out every session? Keep your owner token for recovery.'))
      return
    try {
      await api('auth/credentials/' + id, undefined, 'DELETE')
      window.dispatchEvent(new Event('locked'))
    } catch (e) {
      setError(err(e))
    }
  }
  return (
    <div class="access">
      <h3>Passkeys</h3>
      {keys.map(k => (
        <div class="line" key={k.id}>
          <span>{k.label}</span>
          <button class="text-btn" onClick={() => void revoke(k.id)}>
            Remove
          </button>
        </div>
      ))}
      <div class="access-row">
        <input
          value={label}
          onInput={e => setLabel(e.currentTarget.value)}
          maxLength={50}
          aria-label="Device name"
          placeholder="Device name"
        />
        <button class="secondary" disabled={pending} onClick={() => void add()}>
          <Icon name="key" size={16} />
          Add passkey
        </button>
      </div>
      {error && (
        <p role="alert" class="error">
          {error}
        </p>
      )}
    </div>
  )
}

// A QR code drawn as one SVG path, so the pairing link never passes through innerHTML.
function QrCode({ text }: { text: string }) {
  const { data, size } = encode(text, { ecc: 'M', border: 2 })
  const cells = data.flatMap((row, y) => row.flatMap((on, x) => (on ? [`M${x} ${y}h1v1h-1z`] : [])))
  return (
    <svg
      class="pair-qr"
      viewBox={`0 0 ${size} ${size}`}
      role="img"
      aria-label="Pairing QR code"
      shape-rendering="crispEdges"
    >
      <rect width={size} height={size} fill="#fff" />
      <path d={cells.join('')} fill="#000" />
    </svg>
  )
}

const lastUsed = (ts: number) =>
  'last used ' + new Date(ts * 1000).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })

function Phones() {
  const [phones, setPhones] = useState<PhoneInfo[]>([])
  const [name, setName] = useState('')
  const [pairing, setPairing] = useState<{ link: string; until: number; name: string } | null>(null)
  const [copied, setCopied] = useState(false)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const load = () =>
    api<PhoneInfo[]>('phones')
      .then(setPhones)
      .catch(e => setError(err(e)))
  useEffect(() => {
    void load()
  }, [])
  // While a code is showing, watch for the phone to claim it, and take the code down when it runs out.
  useEffect(() => {
    if (!pairing) return
    const known = new Set(phones.map(p => p.id))
    const timer = setInterval(() => {
      if (Date.now() > pairing.until) {
        setPairing(null)
        return
      }
      api<PhoneInfo[]>('phones')
        .then(now => {
          if (now.some(p => !known.has(p.id))) {
            setPhones(now)
            setPairing(null)
          }
        })
        .catch(() => {})
    }, 2000)
    return () => clearInterval(timer)
  }, [pairing])
  async function pair() {
    setPending(true)
    setError('')
    const called = name.trim() || 'Phone'
    try {
      const answer = await api<{ link: string; expires_in: number }>(
        'phones/pairing',
        { name: called },
        'POST',
      )
      setPairing({ link: answer.link, until: Date.now() + answer.expires_in * 1000, name: called })
      setCopied(false)
      setName('')
    } catch (e) {
      setError(err(e))
    } finally {
      setPending(false)
    }
  }
  async function remove(phone: PhoneInfo) {
    if (!confirm(`Remove ${phone.name}? Its key stops working at once.`)) return
    try {
      await api('phones/' + phone.id, undefined, 'DELETE')
      await load()
    } catch (e) {
      setError(err(e))
    }
  }
  return (
    <div class="access">
      <h3>Phones</h3>
      {phones.map(p => (
        <div class="line" key={p.id}>
          <span>
            {p.name} <small>{lastUsed(p.seen)}</small>
          </span>
          <button class="text-btn" onClick={() => void remove(p)}>
            Remove
          </button>
        </div>
      ))}
      {pairing ? (
        <div role="status">
          <p>
            Scan this with the app on {pairing.name} within five minutes. It works once, and the phone keeps
            its own key, which you can remove here.
          </p>
          <QrCode text={pairing.link} />
          <div class="model-actions">
            <button
              class="secondary"
              onClick={() =>
                void navigator.clipboard.writeText(pairing.link).then(
                  () => setCopied(true),
                  e => setError(err(e)),
                )
              }
            >
              {copied ? 'Copied' : 'Copy link'}
            </button>
            <button class="text-btn" onClick={() => setPairing(null)}>
              Cancel
            </button>
          </div>
        </div>
      ) : (
        <div class="access-row">
          <input
            value={name}
            onInput={e => setName(e.currentTarget.value)}
            maxLength={50}
            aria-label="Phone name"
            placeholder="Phone name"
          />
          <button class="secondary" disabled={pending} onClick={() => void pair()}>
            <Icon name="phone" size={16} />
            Pair a phone
          </button>
        </div>
      )}
      {error && (
        <p role="alert" class="error">
          {error}
        </p>
      )}
    </div>
  )
}

function Preferences({
  robot,
  cfg,
  update,
  close,
  toggleTheme,
  dark,
  show,
  lock,
}: {
  toggleTheme: () => void
  dark: boolean
  show: Show
  lock: () => void
  robot: Flock
  cfg: Settings
  update: (v: Settings) => void
  close: () => void
}) {
  const [personality, setPersonality] = useState(cfg.personality)
  const [gestures, setGestures] = useState(cfg.agent_gestures)
  const [moves, setMoves] = useState(cfg.agent_moves)
  const [camera, setCamera] = useState(cfg.agent_camera)
  const [draft, setDraft] = useState<Draft | null>(null)
  const agent = draft ?? draftFor(cfg, cfg.agent.provider)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const real = robot.ducks.some(d => d.mode === 'robot')
  async function save() {
    setBusy(true)
    try {
      const preferences = {
        personality,
        agent_gestures: gestures,
        agent_moves: moves,
        agent_camera: camera,
        agent: draft,
      }
      update(await api<Settings>('config', preferences, 'PUT'))
      close()
    } catch (e) {
      setError(err(e))
    } finally {
      setBusy(false)
    }
  }
  return (
    <div class="preferences">
      <h3>Ducks</h3>
      {robot.ducks.map(duck => (
        <div class="line" key={duck.id}>
          <span>{duck.name}</span>
          <b>
            {duck.mode === 'sim'
              ? 'Simulated'
              : [
                  duck.online ? 'Online' : 'Offline',
                  duck.version.daemon_version,
                  !duck.allow_motion && 'monitoring only',
                ]
                  .filter(Boolean)
                  .join(' · ')}
          </b>
          <button class="text-btn" aria-label={'Edit ' + duck.name} onClick={() => show('duck', duck.id)}>
            Edit
          </button>
        </div>
      ))}
      <button class="text-btn" onClick={() => show('duck')}>
        <Icon name="plus" size={15} />
        Add a duck
      </button>
      {robot.ducks.some(mismatch) && (
        <p class="error">Protocol versions differ. Check the installed firmware before enabling motion.</p>
      )}
      <h3>Dashboard</h3>
      <div class="line">
        <span>Address</span>
        <b>{cfg.origin.split('://')[1]}</b>
      </div>
      <div class="line">
        <span>Theme</span>
        <button class="text-btn" onClick={toggleTheme}>
          <Icon name={dark ? 'sun' : 'moon'} size={16} />
          {dark ? 'Use light theme' : 'Use dark theme'}
        </button>
      </div>
      <div class="line">
        <span>Activity</span>
        <button class="text-btn" onClick={() => show('activity')}>
          <Icon name="clock" size={16} />
          Show log
        </button>
      </div>
      {!cfg.preview && (
        <div class="line">
          <span>Session</span>
          <button class="text-btn" onClick={lock}>
            <Icon name="lock" size={16} />
            Lock now
          </button>
        </div>
      )}
      <h3>Agent</h3>
      <AgentModel cfg={cfg} draft={agent} change={setDraft} />
      {agent.provider !== 'local' && (
        <label class="field">
          Personality
          <textarea
            rows={3}
            placeholder="How should your ducks speak?"
            value={personality}
            onInput={e => setPersonality(e.currentTarget.value)}
          />
        </label>
      )}
      {real && (
        <>
          <p>On real ducks, and only while you have the controls enabled:</p>
          <label class="check">
            <input
              type="checkbox"
              checked={gestures}
              onChange={e => setGestures(e.currentTarget.checked)}
            />
            Let the agents look around, play expressions and make sounds
          </label>
          <label class="check">
            <input
              type="checkbox"
              checked={moves}
              disabled={!gestures}
              onChange={e => setMoves(e.currentTarget.checked)}
            />
            Let the agents walk, sit, and learn and run moves
          </label>
        </>
      )}
      {real && agent.provider !== 'local' && (
        <label class="check">
          <input type="checkbox" checked={camera} onChange={e => setCamera(e.currentTarget.checked)} />
          Let the agents look through the camera by themselves
        </label>
      )}
      {!cfg.preview && <Passkeys />}
      {!cfg.preview && <Phones />}
      <Keys cfg={cfg} />
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
      <div class="dialog-actions">
        <button class="secondary" onClick={close}>
          Cancel
        </button>
        <button class="primary" onClick={() => void save()} disabled={busy}>
          Save settings
        </button>
      </div>
    </div>
  )
}

const mismatch = (d: Duck) => d.online && d.version.api_version !== d.client_version

const titles: Record<DialogName, string> = {
  jump: 'Jump to',
  settings: 'Settings',
  agents: 'Agents',
  activity: 'Activity log',
  runs: 'Runs',
  keys: 'Keyboard shortcuts',
  arm: 'Enable physical controls?',
  posture: 'Play “Devastated”?',
  moves: 'Find moves',
  friends: 'Invite a friend',
  duck: 'Add a duck',
  care: 'Care',
}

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
}: {
  toggleTheme: () => void
  dark: boolean
  show: Show
  lock: () => void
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
  const [unsavedReview, setUnsavedReview] = useState(false)
  const [keep, setKeep] = useState(true)
  function canLeave() {
    return !unsavedReview || confirm('Discard your unsaved review?')
  }
  function dismiss() {
    if (canLeave()) close()
  }
  const guest = !!cfg.guest
  useEffect(() => {
    const node = box.current!
    node.showModal()
    return () => node.close()
  }, [])
  async function confirmMotion() {
    try {
      notify(
        await (name === 'arm'
          ? robot.send('arm', { keep: keep && !guest }, canEnable(guest))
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
  const waking = robot.targets.filter(d => d.mode === 'robot' && canEnable(guest)(d))
  const names = robot.targets.map(d => d.name).join(', ')
  return (
    <dialog
      ref={box}
      aria-labelledby="dialog-heading"
      onCancel={e => {
        e.preventDefault()
        dismiss()
      }}
      onClick={e => {
        if (e.target === box.current) dismiss()
      }}
    >
      <div class="dialog-inner">
        <div class="dialog-head">
          <h2 id="dialog-heading">
            {name === 'care'
              ? 'Care for ' + (robot.ducks.find(d => d.id === about)?.name ?? 'the duck')
              : about
                ? 'Duck settings'
                : titles[name]}
          </h2>
          <StopButton />
          <button class="icon" aria-label="Close" onClick={dismiss}>
            <Icon name="close" />
          </button>
        </div>
        <div class="dialog-body">
          {name === 'settings' && !cfg.guest && (
            <Preferences
              robot={robot}
              cfg={cfg}
              close={close}
              update={update}
              toggleTheme={toggleTheme}
              dark={dark}
              show={show}
              lock={lock}
            />
          )}
          {name === 'agents' && !cfg.guest && <Agents robot={robot} cfg={cfg} />}
          {name === 'runs' && !guest && (
            <Runs notify={notify} canLeave={canLeave} onDirty={setUnsavedReview} />
          )}
          {name === 'activity' && <Activity robot={robot} />}
          {name === 'jump' && (
            <QuickSearch
              robot={robot}
              show={show}
              navigate={navigate}
              guest={guest}
              preview={cfg.preview}
              dark={dark}
              toggleTheme={toggleTheme}
            />
          )}
          {name === 'moves' && <MoveLibrary robot={robot} close={close} notify={notify} />}
          {name === 'friends' && <Friends robot={robot} />}
          {name === 'care' && <Care duck={robot.ducks.find(d => d.id === about)} robot={robot} />}
          {name === 'duck' && (
            <DuckForm
              key={about}
              robot={robot}
              id={about}
              preview={cfg.preview}
              close={close}
              notify={notify}
              edit={id => show('duck', id)}
            />
          )}
          {name === 'keys' && (
            <>
              {[
                ['Move forward / back', 'W  S'],
                ['Step left / right', 'A  D'],
                ['Turn left / right', 'Q  E'],
                ['Game controller', 'Sticks move · B stops'],
                ['Jump to', '⌘ K / Ctrl K'],
                ['Focus chat', '/'],
                ['Stop every duck', 'Space'],
                ['Close the chat or panel', 'Esc'],
              ].map(([label, key]) => (
                <div class="line" key={key}>
                  <span>{label}</span>
                  <kbd>{key}</kbd>
                </div>
              ))}
              <p>
                The keys and sticks drive while Drive, Teach or Roam is open. Typing or closing the panel
                lets go. When you move around by keyboard, Space presses the focused button.
              </p>
              <p>
                Stop ends walking, trips, games and combos, and pauses these controls. It does not cut servo
                power, and a move that already runs plays to its end.
              </p>
            </>
          )}
          {(name === 'arm' || name === 'posture') && (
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
                  <p>
                    Check that {waking.length > 1 ? 'each duck' : (waking[0]?.name ?? 'the duck')} is on a
                    clear, level floor and in sight. Keep people and pets away.
                    {waking.length > 1 &&
                      ' They will all move at the same time, so leave room between them.'}
                  </p>
                  {!guest && (
                    <label class="check">
                      <input
                        type="checkbox"
                        checked={keep}
                        onChange={e => setKeep(e.currentTarget.checked)}
                      />
                      Keep controls on until I press Release
                    </label>
                  )}
                  <p>
                    {keep && !guest
                      ? 'You and the agent keep control through Stop, a closed tab, brief signal loss or a fall. Commands wait while the duck is unsafe or out of touch, then work again.'
                      : 'Stop, a closed tab, a fall or a lost link turns controls off until you enable them again.'}{' '}
                    Stop ends walking, trips, games and combos. It does not cut servo power, and a move that
                    already runs plays to its end.
                  </p>
                </>
              ) : (
                <p>This expression also makes {names} sit down. Check the space around the robot first.</p>
              )}
              <div class="dialog-actions">
                <button class="secondary" onClick={close}>
                  Cancel
                </button>
                <button class="primary" onClick={() => void confirmMotion()}>
                  {name === 'arm' ? 'Enable controls' : 'Play expression'}
                </button>
              </div>
            </>
          )}
        </div>
      </div>
    </dialog>
  )
}
