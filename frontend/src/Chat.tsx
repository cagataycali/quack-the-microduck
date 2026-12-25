import { useEffect, useLayoutEffect, useMemo, useRef, useState } from 'preact/hooks'
import type { RefObject } from 'preact'
import {
  api,
  ask,
  can,
  clever,
  err,
  nowLabel,
  Unsent,
  type Access,
  type AgentsInfo,
  type Part,
  type Row,
  type ThinkerTurn,
} from './api'
import { CallBar, DuckCalls, type Hearing } from './CallBar'
import type { Show } from './Controls'
import { Fix, Greeting, Waiting } from './Greeting'
import { musing, talkState } from './agents/states'
import { marks, remedy, thinking } from './story'
import { useTurns } from './useAgents'
import { weave, type Entry } from './thoughts'
import { Markdown } from './Markdown'
import { Frames, Parts } from './Conversation'
import { Suggestions } from './Suggestions'
import { LiveBar } from './LiveInteraction'
import { Call, type Phase } from './voice'
import { Icon } from './icons'
import { PanelHead } from './SidePanel'
import type { Flock } from './useFlock'
import { editing } from './useDrive'
import './talk.css'

/** A second press on Send would land on Speak, which takes its place, and start a call that costs money. */
const APART = 700

/** A chip or Enter that was hit twice is one request. */
const TWICE = 1500

/** What somebody asked here and what comes back. It stands below the saved rows until they hold it. */
type Ask = {
  row: Row
  /** The newest saved row when it was sent. */
  after: number
  parts: Part[]
  over: boolean
  /** The saved row of the answer. */
  reply?: number
}

const saved = ({ row, after }: Ask, rows: Row[]) =>
  rows.some(
    r =>
      r.id > after &&
      r.channel === 'chat' &&
      r.kind === 'user' &&
      r.actor === row.actor &&
      r.text === row.text,
  )
const settled = (a: Ask, rows: Row[]) =>
  a.over && (a.reply ? rows.some(r => r.id >= a.reply!) : saved(a, rows))

/** Turns in which a Thinker only watched. They are one line, and each stands in it with what it saw and thought. */
function Musing({ name, turns }: { name: string; turns: ThinkerTurn[] }) {
  const thoughts = turns.map(turn => ({
    turn,
    ts: turn.ts,
    plan: turn.plan,
    reasoning: turn.parts.flatMap(p => (p.type === 'reasoning' ? [p.text] : [])).join('\n\n'),
  }))
  return (
    <section class="tool musing" aria-label={name + ', to itself'} aria-live="off">
      <details
        onToggle={e => {
          // It mostly opens below the edge.
          if (e.currentTarget.open) e.currentTarget.scrollIntoView({ block: 'start' })
        }}
      >
        <summary>
          <Icon name="bulb" size={16} />
          <strong>
            {name}, to itself: <span>{musing(thoughts.at(-1)!)}</span>
          </strong>
          <Icon name="chevron" size={14} />
        </summary>
        <div class="tool-body">
          {thoughts.map(({ turn, plan, reasoning }) => (
            <div key={turn.id}>
              <small>{nowLabel(turn.ts)}</small>
              {turn.parts.map((p, i) => p.type === 'frames' && <Frames images={p.images} key={i} />)}
              {reasoning && <Markdown text={reasoning} />}
              {plan && <p>{plan}</p>}
            </div>
          ))}
        </div>
      </details>
    </section>
  )
}

type Spoken = { id: string; role: 'user' | 'reply'; text: string; final: boolean }

export function Chat({
  robot,
  cfg,
  open,
  setOpen,
  message,
  setMessage,
  show,
  notify,
  onCall,
  agents,
  speak,
}: {
  show: Show
  notify: (text: string) => void
  robot: Flock
  /** A friend writes in the same conversation, without the owner's settings. */
  cfg: Access
  open: boolean
  setOpen: (value: boolean) => void
  /** What is being written. The camera view writes picked tags into it. */
  message: string
  setMessage: (change: string | ((old: string) => string)) => void
  /** Tells the page that the microphone is on, so that every dialog can show it. */
  onCall: (call: Hearing | null) => void
  agents: AgentsInfo | null
  /** Begins a call, for the switch in the header. */
  speak: RefObject<() => void>
}) {
  const [rows, setRows] = useState<Row[]>([])
  const [more, setMore] = useState(false)
  const cursor = useRef(0)
  const [loading, setLoading] = useState(false)
  /** Several may run at once, so that a new wish can change what the duck is still at. */
  const [asks, setAsks] = useState<Ask[]>([])
  const [following, setFollowing] = useState(true)
  const running = asks.filter(a => !a.over)
  const busy = running.length > 0
  const [failure, setFailure] = useState('')
  const [picture, setPicture] = useState(false)
  const entry = useRef<HTMLTextAreaElement>(null)
  useLayoutEffect(() => {
    const box = entry.current
    if (box) {
      box.style.height = 'auto'
      // Under the sheet of another place it is hidden and has no height to measure.
      if (box.scrollHeight) box.style.height = box.scrollHeight + 'px'
    }
  }, [message, open])
  const thread = useRef<HTMLDivElement>(null)
  const call = useRef<Call | null>(null)
  const [voice, setVoice] = useState<Phase | 'off'>('off')
  const level = useRef(() => call.current?.level() ?? 0).current
  const on = voice !== 'off'
  useLayoutEffect(() => onCall(on ? { end: () => call.current?.end() } : null), [on])
  const sent = useRef({ text: '', at: -TWICE })
  const [spoken, setSpoken] = useState<Spoken[]>([])
  /** Where the model is set, for who can open that page. */
  const agent = (can(cfg, 'settings') && cfg.agent) || null
  const provider = cfg.guest?.provider ?? agent!.options.find(o => o.id === agent!.provider)!.label
  const me = cfg.guest?.name ?? 'operator'
  const cloud = clever(cfg)
  const shown = useRef(open)
  shown.current = open
  const canAttach = cloud && robot.targets.some(d => d.camera)
  const off = robot.connection !== 'open'
  const only = robot.targets.length === 1 ? robot.targets[0] : null
  const who = only?.name ?? (robot.ducks.length > 1 ? 'your ducks' : cfg.name)
  const alone = Object.entries(agents?.thinkers ?? {}).flatMap(([id, t]) => {
    const duck = robot.ducks.find(d => d.id === id && (t.on || t.live))
    return duck ? { name: duck.name, t } : []
  })
  // Also after it was switched off, because what it did does not go away with that.
  const minds = robot.ducks.filter(({ id }) => {
    const t = agents?.thinkers[id]
    return t && (t.on || t.live || t.mind.length)
  })
  const turns = useTurns(
    minds.map(d => d.id),
    open && robot.connection === 'open',
    robot.mind,
  )
  const attached = open && canAttach && picture
  useLayoutEffect(() => {
    if (!open || !canAttach) setPicture(false)
  }, [open, canAttach])

  useEffect(() => {
    let current = true
    if (!open && !asks.length) {
      cursor.current = 0
      return
    }
    const after = cursor.current
    void api<{ rows: Row[] }>('chat/history?after=' + after)
      .then(({ rows: fresh }) => {
        if (!current) return
        cursor.current = fresh.at(-1)?.id ?? after
        const reset = !after || fresh.length === 40
        if (reset) setMore(fresh.length === 40)
        setRows(old => (reset ? fresh : [...old.filter(r => r.id <= after), ...fresh]))
        setSpoken(lines => lines.filter(line => !line.final))
      })
      .catch(e => {
        if (current) setFailure(err(e))
      })
    return () => {
      current = false
    }
  }, [open, robot.connection, robot.chat, asks.length, running.length])
  // Before the page is drawn, or an answer would stand there twice.
  useLayoutEffect(() => {
    if (asks.some(a => settled(a, rows))) setAsks(old => old.filter(a => !settled(a, rows)))
  }, [asks, rows])

  useEffect(() => {
    if (rows.length > 80 && following && !loading && !busy) {
      setMore(true)
      setRows(old => old.slice(-40))
    }
  }, [rows, loading, busy, following])

  async function older() {
    const box = thread.current
    if (!box || loading || !rows.length) return
    setLoading(true)
    try {
      const earlier = await api<{ rows: Row[] }>('chat/history?before=' + rows[0].id)
      const top = box.scrollTop,
        height = box.scrollHeight
      setFollowing(false)
      setRows(old => [...earlier.rows, ...old])
      setMore(earlier.rows.length === 40)
      requestAnimationFrame(() => {
        box.scrollTop = top + box.scrollHeight - height
      })
    } catch (e) {
      setFailure(err(e))
    } finally {
      setLoading(false)
    }
  }
  useEffect(() => {
    const hidden = () => {
      if (document.hidden) call.current?.end('Voice ended when the tab was hidden.')
    }
    document.addEventListener('visibilitychange', hidden)
    return () => {
      document.removeEventListener('visibilitychange', hidden)
      call.current?.end()
    }
  }, [])
  const entries = useMemo(
    (): Entry[] => [
      ...weave(
        rows,
        minds.map(d => ({ name: d.name, turns: turns[d.id] ?? [] })),
        more ? rows[0]?.ts : 0,
      ),
      // What was just asked stands last, whatever the clock of this device says.
      ...asks.filter(a => !saved(a, rows)).map(a => ({ key: 'ask' + a.row.id, row: a.row })),
    ],
    [rows, asks, turns, more, minds.map(d => d.name).join()],
  )
  // A greeting is read from its start, a talk from its end.
  const blank = useRef(true)
  blank.current = !entries.length && !asks.length && !spoken.length && !failure
  useLayoutEffect(() => {
    const box = thread.current
    if (!box) {
      setFollowing(true)
      return
    }
    const pin = () => {
      if (following) box.scrollTop = blank.current ? 0 : box.scrollHeight
    }
    const resize = new ResizeObserver(pin)
    resize.observe(box)
    window.addEventListener('resize', pin)
    return () => {
      window.removeEventListener('resize', pin)
      resize.disconnect()
    }
  }, [open, following])
  useLayoutEffect(() => {
    const box = thread.current
    if (box && following) box.scrollTop = blank.current ? 0 : box.scrollHeight
  }, [open, following, entries, failure, spoken, voice, robot.working, agents])

  useEffect(() => {
    function shortcut(e: KeyboardEvent) {
      if (
        e.key === '/' &&
        !e.isComposing &&
        !e.defaultPrevented &&
        !e.metaKey &&
        !e.ctrlKey &&
        !editing(e) &&
        !document.querySelector('dialog[open]')
      ) {
        e.preventDefault()
        entry.current?.focus()
      }
      if (e.key === 'Escape' && !document.querySelector('dialog[open]')) {
        entry.current?.blur()
        setOpen(false)
      }
    }
    window.addEventListener('keydown', shortcut)
    return () => window.removeEventListener('keydown', shortcut)
  }, [setOpen])

  function talk() {
    if (call.current || performance.now() - sent.current.at < APART) return
    setOpen(true)
    shown.current = true
    setFailure('')
    setSpoken([])
    setVoice('connecting')
    call.current = new Call(
      robot.peer.current,
      event => {
        if (event.type === 'phase') setVoice(event.phase)
        if (event.type === 'tool') robot.bump()
        if (event.type === 'transcript')
          setSpoken(lines => {
            const at = lines.findIndex(l => l.id === event.id && l.role === event.role)
            const before = lines[at]?.text ?? ''
            const text = event.final ? event.text || before : before + event.text
            const line = { id: event.id, role: event.role, text, final: event.final }
            return at < 0 ? [...lines, line] : lines.map((old, i) => (i === at ? line : old))
          })
      },
      reason => {
        call.current = null
        setVoice('off')
        // It stays in the conversation, or it would be gone before anybody has read what to do.
        if (reason && shown.current) setFailure(reason)
        else if (reason) notify(reason)
      },
    )
  }

  speak.current = talk

  async function submit(value: string) {
    if (!value.trim()) return
    const now = performance.now()
    if (value === sent.current.text && now - sent.current.at < TWICE) return
    sent.current = { text: value, at: now }
    setOpen(true)
    // A chip leaves alone what somebody is still writing.
    if (value === message) setMessage('')
    setFailure('')
    const stamp = Date.now()
    const row: Row = {
      id: stamp,
      actor: me,
      kind: 'user',
      text: value,
      ts: stamp / 1000,
      channel: 'chat',
      duck: '',
    }
    const change = (values: Partial<Ask>) =>
      setAsks(old => old.map(a => (a.row.id === stamp ? { ...a, ...values } : a)))
    const drop = () => setAsks(old => old.filter(a => a.row.id !== stamp))
    setAsks(old => [...old, { row, after: robot.chat, parts: [], over: false }])
    setPicture(false)
    setFollowing(true)
    let parts: Part[] = []
    let pending = 0
    let reply: number | undefined
    try {
      await ask(value, robot.peer.current, attached, event => {
        if (event.type === 'frames') return change({ row: { ...row, parts: [event] } })
        if (event.type === 'done') reply = event.id
        if (event.type === 'text') {
          const last = parts.at(-1)
          parts =
            last?.type === 'text'
              ? [...parts.slice(0, -1), { type: 'text', text: last.text + event.text }]
              : [...parts, event]
        } else if (event.type === 'tool_start' || event.type === 'tool') {
          const at = event.id ? parts.findIndex(p => p.type === 'tool_start' && p.id === event.id) : -1
          parts = at < 0 ? [...parts, event] : parts.map((p, i) => (i === at ? event : p))
        }
        if (!pending)
          pending = requestAnimationFrame(() => {
            pending = 0
            change({ parts })
          })
      })
      cancelAnimationFrame(pending)
      change({ parts, reply, over: true })
    } catch (e) {
      cancelAnimationFrame(pending)
      drop()
      setFailure(err(e))
      // Nobody should have to write it again.
      if (e instanceof Unsent) setMessage(written => written || value)
    } finally {
      robot.bump()
    }
  }
  const last = rows.at(-1)
  const empty = blank.current
  // A duck that answers but did not do it: say why, and offer the way.
  const stuck = rows.slice(-3).some(r => r.parts?.some(p => p.type === 'tool' && !p.ok))
  // The short commands did not understand it.
  const lost =
    !cloud &&
    !asks.length &&
    last?.kind === 'reply' &&
    last.channel === 'chat' &&
    !last.parts?.some(p => p.type === 'tool')
  const marked = marks(
    entries.map(e => e.row),
    undefined,
    me,
  )
  const waits = running.some(a => a.parts.at(-1)?.type !== 'text')
  const others = thinking(robot.working, who, busy)
  const fix = agent && remedy(failure)
  const mic = can(cfg, 'voice') && !cfg.preview && voice === 'off' && !busy && !attached && !message.trim()
  const hears = agents?.voice.options.find(o => o.id === agents.voice.provider)?.label
  const note = off ? (
    'No connection'
  ) : cfg.guest ? (
    'Shared with the owner'
  ) : alone.length ? (
    alone.length === 1 ? (
      <span title={alone[0].t.error}>{talkState(alone[0].name, alone[0].t)}</span>
    ) : (
      alone.length + ' ducks act by themselves'
    )
  ) : (
    <span class="answers">{cloud ? provider : 'Short commands'}</span>
  )
  return (
    <section class={'agent' + (open ? ' panel' : '')} aria-label="Talk">
      {open && (
        <>
          <PanelHead title="Talk" note={note} close={() => setOpen(false)}>
            {!following && (
              <button
                class="latest"
                aria-label="Jump to latest message"
                onClick={() => {
                  setFollowing(true)
                  entry.current?.focus({ preventScroll: true })
                }}
              >
                <Icon name="up" size={15} rotate={180} />
                <span>Latest</span>
              </button>
            )}
            {can(cfg, 'agents') && (
              <button
                class={'agents-open' + (alone.length ? ' alive' : '')}
                title="Thinker, voice, Telegram and memory"
                onClick={() => show('agents')}
              >
                <Icon name="agents" size={19} />
                Agents
              </button>
            )}
          </PanelHead>
          <div
            class="messages"
            ref={thread}
            onScroll={e => {
              const el = e.currentTarget
              setFollowing(el.scrollHeight - el.clientHeight - el.scrollTop < 42)
            }}
            role="log"
            aria-label="Conversation"
          >
            {more && (
              <button class="text-btn earlier" onClick={older} disabled={loading}>
                {loading ? 'Loading…' : 'Earlier messages'}
              </button>
            )}
            {empty && <Greeting robot={robot} cfg={cfg} show={show} calling={voice !== 'off'} />}
            {entries.map(({ key, row: r, turn, quiet }, i) => {
              const { time, from } = marked[i]
              const mine = r.kind === 'user'
              return (
                <div
                  class={'message-row ' + r.channel + (mine ? ' incoming' : '')}
                  key={key}
                  aria-live={(turn && !turn.row) || quiet ? 'off' : undefined}
                  title={nowLabel(r.ts)}
                >
                  {time && (
                    <time class="pause" dateTime={new Date(r.ts * 1000).toISOString()}>
                      {time}
                    </time>
                  )}
                  {from ? (
                    <div class="entry-label">{from}</div>
                  ) : (
                    <span class="unseen">{mine ? 'You said:' : (r.duck || who) + ':'}</span>
                  )}
                  {r.kind === 'interrupted' && r.text && <p class="aside">{r.text}</p>}
                  {quiet ? (
                    <Musing name={r.duck} turns={quiet} />
                  ) : turn ? (
                    <>
                      <Parts parts={turn.parts} streaming={!turn.over} />
                      {turn.plan && <p class="aside plan">To itself: {turn.plan}</p>}
                    </>
                  ) : mine ? (
                    <>
                      <div class="bubble user">
                        <Markdown text={r.text} />
                      </div>
                      {r.parts && <Parts parts={r.parts} />}
                    </>
                  ) : (
                    <Parts
                      parts={r.parts || []}
                      fallback={r.kind === 'interrupted' || r.kind === 'tool' ? undefined : r.text}
                    />
                  )}
                </div>
              )
            })}
            {spoken
              .filter(l => l.text || !l.final)
              .map(l => (
                <div key={l.role + l.id} class={'bubble ' + l.role}>
                  <Markdown text={l.text || '…'} streaming={!l.final} />
                </div>
              ))}
            {asks.map(a => (
              <Parts key={a.row.id} parts={a.parts} streaming={!a.over} />
            ))}
            {(others || waits) && (
              <div class="thinking" role="status">
                <span class="dots" aria-hidden="true">
                  <i />
                  <i />
                  <i />
                </span>
                {[waits && who + ' is thinking', others].filter(Boolean).join('. ')}
              </div>
            )}
            {failure && (
              <div class="notice" role="alert">
                <span>{failure}</span>
                {fix && (
                  <Fix
                    label={fix.label}
                    press={() => {
                      setFailure('')
                      show(fix.name, fix.page)
                    }}
                  />
                )}
              </div>
            )}
            {lost && agent && !agent.locked && (
              <div class="offer">
                <span>With a model, {who} understands anything you say.</span>
                <Fix label="Connect a model" press={() => show('settings', 'agent')} />
              </div>
            )}
            {lost && agent?.locked && (
              <p class="aside">
                This demo knows short commands. In your own dashboard, a model understands anything you say.
              </p>
            )}
            {(empty || stuck) && !busy && <Waiting robot={robot} notify={notify} />}
          </div>
        </>
      )}
      {voice !== 'off' && (
        <CallBar
          phase={voice}
          level={level}
          hears={hears ?? 'The voice service'}
          end={() => call.current?.end()}
        />
      )}
      {can(cfg, 'agents') && can(cfg, 'voice') && !cfg.preview && (
        <DuckCalls robot={robot} notify={notify} />
      )}
      <LiveBar />
      {attached ? (
        <div class="attachment" role="status">
          <Icon name="capture" size={18} />
          The current camera picture will go to {provider} with your next message.
          <button class="icon" aria-label="Remove camera frame" onClick={() => setPicture(false)}>
            <Icon name="close" />
          </button>
        </div>
      ) : (
        <Suggestions
          robot={robot}
          model={cloud}
          disabled={off}
          notify={notify}
          send={(text, byKeyboard) => {
            void submit(text)
            // Other chips may come while it works, which would leave the keyboard nowhere.
            if (byKeyboard) entry.current?.focus()
          }}
        />
      )}
      <form
        class="composer"
        onSubmit={e => {
          e.preventDefault()
          void submit(message)
        }}
      >
        <textarea
          id="ask"
          ref={entry}
          rows={1}
          onKeyDown={e => {
            if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
              e.preventDefault()
              void submit(message)
            }
          }}
          value={message}
          onFocus={() => setOpen(true)}
          onInput={e => setMessage(e.currentTarget.value)}
          placeholder={voice === 'off' ? 'Ask ' + who + '…' : 'Or write…'}
          aria-label={'Ask ' + who}
          autoComplete="off"
          disabled={off}
        />
        {canAttach && (
          <button
            type="button"
            aria-pressed={attached}
            aria-label="Include current camera frame"
            title={'Send one frame to ' + provider}
            class="icon attach"
            onClick={() => {
              setOpen(true)
              setPicture(!picture)
            }}
          >
            <Icon name="capture" />
          </button>
        )}
        {mic ? (
          <button
            type="button"
            class="speak"
            title={'Talk to ' + who + ' out loud'}
            disabled={off}
            onClick={talk}
          >
            <Icon name="mic" size={20} />
            Speak
          </button>
        ) : (
          <button
            class="send"
            type="submit"
            disabled={off || !message.trim()}
            title="Send"
            aria-label="Send"
          >
            <Icon name="up" size={20} />
          </button>
        )}
      </form>
    </section>
  )
}
