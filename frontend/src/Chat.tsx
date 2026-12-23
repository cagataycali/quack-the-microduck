import { useEffect, useLayoutEffect, useRef, useState } from 'preact/hooks'
import { api, ask, err, titleCase, nowLabel, type Settings, type Row, type Part } from './api'
import { Markdown } from './Markdown'
import { Parts } from './Conversation'
import { Suggestions } from './Suggestions'
import { LiveBar } from './LiveInteraction'
import { Call } from './voice'
import { Icon, Face } from './icons'
import type { Flock } from './useFlock'
import { editing } from './useDrive'

type Spoken = { id: string; role: 'user' | 'reply'; text: string; final: boolean }

export function Chat({
  robot,
  cfg,
  open,
  setOpen,
  notify,
}: {
  notify: (text: string) => void
  robot: Flock
  cfg: Settings
  open: boolean
  setOpen: (value: boolean) => void
}) {
  const [rows, setRows] = useState<Row[]>([])
  const [more, setMore] = useState(false)
  const cursor = useRef(0)
  const [loading, setLoading] = useState(false)
  const pendingUser = useRef<{ row: Row; after: number } | null>(null)
  const [message, setMessage] = useState('')
  const [stream, setStream] = useState<Part[]>([])
  const [following, setFollowing] = useState(true)
  const [busy, setBusy] = useState(false)
  const [failure, setFailure] = useState('')
  const [picture, setPicture] = useState(false)
  const entry = useRef<HTMLTextAreaElement>(null)
  useLayoutEffect(() => {
    const box = entry.current
    if (box) {
      box.style.height = 'auto'
      box.style.height = box.scrollHeight + 'px'
    }
  }, [message])
  const thread = useRef<HTMLDivElement>(null)
  const call = useRef<Call | null>(null)
  const [voice, setVoice] = useState<'off' | 'connecting' | 'live'>('off')
  const [spoken, setSpoken] = useState<Spoken[]>([])
  const provider = cfg.agent.options.find(o => o.id === cfg.agent.provider)!.label
  const cloud = cfg.agent.provider !== 'local'
  const active = useRef(false)
  const canAttach = cloud && robot.targets.some(d => d.camera)
  const off = robot.connection !== 'open'
  const who = robot.focus?.name ?? (robot.ducks.length > 1 ? 'the flock' : cfg.name)
  const attached = open && canAttach && picture
  useLayoutEffect(() => {
    if (!open || !canAttach) setPicture(false)
  }, [open, canAttach])

  useEffect(() => {
    let current = true
    if (!open && !busy) {
      cursor.current = 0
      return
    }
    const after = cursor.current
    void api<{ rows: Row[] }>('chat/history?after=' + after)
      .then(({ rows: saved }) => {
        if (!current) return
        const pending = pendingUser.current
        if (!pending) cursor.current = saved.at(-1)?.id ?? after
        const reset = !after || saved.length === 40
        if (reset) setMore(saved.length === 40)
        setRows(old => {
          const earlier = reset ? [] : old.filter(r => r.id <= after)
          if (!pending) return [...earlier, ...saved]
          const incoming = saved.filter(
            r => r.id <= pending.after || r.channel !== 'chat' || r.kind === 'user',
          )
          if (
            !incoming.some(
              r =>
                r.id > pending.after &&
                r.channel === 'chat' &&
                r.kind === 'user' &&
                r.text === pending.row.text,
            )
          )
            incoming.push(pending.row)
          return [...earlier, ...incoming]
        })
        setSpoken(lines => lines.filter(line => !line.final))
      })
      .catch(e => {
        if (current) setFailure(err(e))
      })
    return () => {
      current = false
    }
  }, [open, robot.connection, robot.chat, busy])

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
  useLayoutEffect(() => {
    const box = thread.current
    if (!box) {
      setFollowing(true)
      return
    }
    const pin = () => {
      if (following) box.scrollTop = box.scrollHeight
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
    if (box && following) box.scrollTop = box.scrollHeight
  }, [open, following, rows, stream, busy, failure, spoken, voice, robot.working])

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
    if (call.current) return call.current.end()
    setOpen(true)
    setFailure('')
    setSpoken([])
    setVoice('connecting')
    call.current = new Call(
      robot.peer.current,
      event => {
        if (event.type === 'ready') setVoice('live')
        if (event.type === 'tool') {
          robot.bump()
        }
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
        if (reason) notify(reason)
      },
    )
  }

  async function submit(value: string) {
    if (!value.trim() || active.current) return
    active.current = true
    setBusy(true)
    setOpen(true)
    setMessage('')
    setFailure('')
    setStream([])
    const stamp = Date.now()
    const user: Row = {
      id: stamp,
      actor: 'operator',
      kind: 'user',
      text: value,
      ts: stamp / 1000,
      channel: 'chat',
      duck: '',
    }
    pendingUser.current = { row: user, after: robot.chat }
    setRows(old => [...old, user])
    setPicture(false)
    setFollowing(true)
    let parts: Part[] = []
    let pending = 0
    try {
      await ask(user.text, robot.peer.current, attached, event => {
        if (event.type === 'frames') {
          user.parts = [event]
          setRows(old => old.map(r => (r.id === stamp ? { ...r, parts: [event] } : r)))
          return
        }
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
            setStream(parts)
          })
      })
      const full = parts.map(part => (part.type === 'text' ? part.text : '')).join('')
      setRows(old => [...old, { ...user, id: stamp + 1, actor: 'agent', kind: 'reply', text: full, parts }])
    } catch (e) {
      setFailure(err(e))
    } finally {
      cancelAnimationFrame(pending)
      pendingUser.current = null
      active.current = false
      setStream([])
      setBusy(false)
      robot.bump()
    }
  }
  return (
    <div class={'agent ' + (open ? 'open' : '')}>
      {open && (
        <div class="thread">
          <div class="thread-head">
            <Face name="duck" size={30} />
            <strong>Shared chat</strong>
            <span class="micro">{provider}</span>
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
                Latest
              </button>
            )}
            <button aria-label="Close conversation" class="icon" onClick={() => setOpen(false)}>
              <Icon name="close" />
            </button>
          </div>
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
            {!rows.length && !busy && voice === 'off' && (
              <p class="empty">
                {cloud
                  ? 'Ask about your ducks, or for a little show. Say a name or “everyone” to pick who does it.'
                  : 'Try “Look left, then chirp” or “Find moves hop”. Local commands work without cloud credentials.'}
              </p>
            )}
            {rows.map(r => (
              <div class={'message-row ' + r.channel + (r.kind === 'user' ? ' incoming' : '')} key={r.id}>
                <div class="entry-label">
                  <span>{titleCase(r.channel)}</span>
                  {r.kind === 'user'
                    ? r.channel === 'telegram'
                      ? r.actor
                      : r.channel === 'voice' && r.duck
                        ? 'Heard by ' + r.duck
                        : 'You'
                    : r.duck || (r.kind === 'interrupted' ? r.text : '')}
                  <time dateTime={new Date(r.ts * 1000).toISOString()}>{nowLabel(r.ts)}</time>
                </div>
                {r.kind === 'user' ? (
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
            ))}
            {spoken
              .filter(l => l.text || !l.final)
              .map(l => (
                <div key={l.role + l.id} class={'bubble ' + l.role}>
                  <small>Voice</small>
                  <Markdown text={l.text || '…'} streaming={!l.final} />
                </div>
              ))}
            {busy && <Parts parts={stream} streaming />}
            {(robot.working || (busy && stream.at(-1)?.type !== 'text')) && (
              <div class="thinking" role="status">
                <span class="pulse" />
                {robot.working || 'Chat'} · Thinking…
              </div>
            )}
            {failure && (
              <p class="error" role="alert">
                {failure}
              </p>
            )}
          </div>
        </div>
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
          disabled={busy || off}
          notify={notify}
          send={(text, byKeyboard) => {
            void submit(text)
            // The chips rest while the answer comes, which would leave the keyboard nowhere.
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
        <button
          type="button"
          class="chat-toggle"
          aria-label={open ? 'Hide chat' : 'Show chat'}
          title="Conversation"
          onClick={() => setOpen(!open)}
        >
          <Icon name={open ? 'chevron' : 'chat'} size={22} />
        </button>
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
          placeholder={
            voice === 'live' ? 'Listening…' : voice === 'connecting' ? 'Connecting…' : 'Ask ' + who + '…'
          }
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
            disabled={busy}
            onClick={() => {
              setOpen(true)
              setPicture(!picture)
            }}
          >
            <Icon name="capture" />
          </button>
        )}
        {!cfg.preview && (
          <button
            type="button"
            class={'icon mic ' + voice}
            aria-pressed={voice !== 'off'}
            aria-label={voice === 'off' ? 'Voice call' : 'End voice call'}
            title={voice === 'off' ? 'Talk to ' + who + ' out loud' : 'End voice call'}
            disabled={off && voice === 'off'}
            onClick={talk}
          >
            <Icon name="mic" size={20} />
          </button>
        )}
        <button
          class="send"
          type="submit"
          disabled={busy || off || !message.trim()}
          title="Send"
          aria-label="Send"
        >
          <Icon name="up" size={20} />
        </button>
      </form>
    </div>
  )
}
