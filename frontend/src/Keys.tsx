import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, type Settings } from './api'
import { Icon } from './icons'
import { sure } from './sheet'
import './keys.css'

type Access = 'look' | 'act'
type AppKey = { id: string; name: string; access: Access; created: number; seen: number }
type NewKey = { id: string; name: string; access: Access; key: string }

const allowed: Record<Access, string> = { look: 'Look', act: 'Look and act' }

const lastUsed = (ts: number) =>
  ts
    ? 'last used ' + new Date(ts * 1000).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })
    : 'not used yet'

/** What to paste into each app, from its own documentation. docs/mcp.md says the same. Without a key it is for the demo. */
function setups(origin: string, key: string) {
  const url = origin + '/mcp'
  const bearer = 'Bearer ' + key
  const headers = key ? { headers: { Authorization: bearer } } : {}
  const env = { QUACK_URL: origin, ...(key ? { QUACK_API_KEY: key } : {}) }
  const json = (value: object) => JSON.stringify(value, null, 2)
  const local = { command: 'uvx', args: ['quack-the-microduck'], env }
  return [
    {
      app: 'Claude Code',
      where: 'Run this in a terminal.',
      text:
        `claude mcp add --transport http ${key && '--scope user '}quack ${url}` +
        (key && ` --header "Authorization: ${bearer}"`),
    },
    {
      app: 'Claude Desktop',
      where:
        'In its settings, choose Developer and Edit Config. Paste this into the file and restart the app. It needs uv on that computer.',
      text: json({ mcpServers: { quack: local } }),
    },
    ...(origin.startsWith('https:') && key
      ? [
          {
            app: 'Claude on the web',
            where:
              'Under Connectors, add a custom connector with this address. Choose “API key” as the sign-in method, sent as “Authorization: Bearer”, and paste the key alone.',
            text: url,
          },
        ]
      : []),
    {
      app: 'Codex and the ChatGPT desktop app',
      where: 'Add this to ~/.codex/config.toml. The last line gives long walks time to end.',
      text: [
        '[mcp_servers.quack]',
        `url = "${url}"`,
        ...(key ? [`http_headers = { Authorization = "${bearer}" }`] : []),
        'tool_timeout_sec = 600',
      ].join('\n'),
    },
    {
      app: 'Grok Build, until recently Cursor',
      where: 'Add this to ~/.cursor/mcp.json.',
      text: json({ mcpServers: { quack: { url, ...headers } } }),
    },
    {
      app: 'VS Code',
      where: 'For Copilot in every folder, add this to ~/.copilot/mcp-config.json.',
      text: json({ mcpServers: { quack: { type: 'http', url, ...headers, tools: ['*'] } } }),
    },
    {
      app: 'Gemini CLI',
      where: 'Run this in a terminal.',
      text:
        'gemini mcp add --scope user --transport http ' +
        (key && `--header "Authorization: ${bearer}" `) +
        `quack ${url}`,
    },
    {
      app: 'Another app, by address',
      where: 'For an app that connects to a web address (Streamable HTTP).',
      text: url + (key ? `\nAuthorization: ${bearer}` : ''),
    },
    {
      app: 'Another app, by command',
      where: 'For an app that starts a program on its own computer (stdio). It needs uv there.',
      text: json(local),
    },
  ]
}

function Copy({ text, label }: { text: string; label: string }) {
  const [said, setSaid] = useState('')
  useEffect(() => {
    const timer = setTimeout(() => setSaid(''), 3000)
    return () => clearTimeout(timer)
  }, [said])
  return (
    <button
      type="button"
      class="secondary"
      onClick={() =>
        void navigator.clipboard.writeText(text).then(
          () => setSaid('Copied'),
          () => setSaid('Select it and copy'),
        )
      }
    >
      <span aria-live="polite">{said || label}</span>
    </button>
  )
}

function Setup({ origin, token = '' }: { origin: string; token?: string }) {
  const [app, setApp] = useState('Claude Code')
  const all = setups(origin, token)
  const chosen = all.find(s => s.app === app)!
  return (
    <>
      <label class="field">
        Set up
        <select value={app} onChange={e => setApp(e.currentTarget.value)}>
          {all.map(s => (
            <option key={s.app}>{s.app}</option>
          ))}
        </select>
      </label>
      <p>{chosen.where}</p>
      <pre>{chosen.text}</pre>
      <Copy text={chosen.text} label="Copy set-up" />
    </>
  )
}

/** Settings, "Connect an AI app": keys for apps that use the ducks over MCP. See docs/mcp-spec.md. */
export function Keys({ cfg }: { cfg: Settings }) {
  const [keys, setKeys] = useState<AppKey[]>([])
  const [name, setName] = useState('')
  const [access, setAccess] = useState<Access>('look')
  const [made, setMade] = useState<NewKey | null>(null)
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const top = useRef<HTMLElement>(null)
  const fresh = useRef<HTMLHeadingElement>(null)
  const load = () =>
    api<AppKey[]>('keys')
      .then(setKeys)
      .catch(e => setError(err(e)))
  useEffect(() => {
    if (!cfg.preview) void load()
  }, [])
  useEffect(() => {
    if (made) fresh.current?.focus()
  }, [made])

  async function make(e: Event) {
    e.preventDefault()
    setPending(true)
    setError('')
    try {
      setMade(await api<NewKey>('keys', { name: name.trim() || 'AI app', access }))
      setName('')
      await load()
    } catch (e) {
      setError(err(e))
    } finally {
      setPending(false)
    }
  }
  async function remove(key: AppKey) {
    if (
      !(await sure(
        `Remove the key of ${key.name}? The app is cut off at once, and a walk it began ends.`,
        'Remove key',
        true,
      ))
    )
      return
    try {
      await api('keys/' + key.id, undefined, 'DELETE')
      if (made?.id === key.id) setMade(null)
      await load()
      top.current?.focus()
    } catch (e) {
      setError(err(e))
    }
  }

  return (
    <section class="app-keys" aria-label="Connect an AI app" ref={top} tabIndex={-1}>
      <p>
        Claude, Codex and other apps that speak MCP can use your duck, with the same tools as the chat here.
      </p>
      {cfg.preview ? (
        <>
          <p>The demo needs no key. It answers every app on this computer, and no other.</p>
          <Setup origin={cfg.origin} />
        </>
      ) : (
        <>
          {keys.length > 0 && (
            <ul>
              {keys.map(k => (
                <li key={k.id}>
                  <span>
                    {k.name}
                    <small>
                      {allowed[k.access]}, {lastUsed(k.seen)}
                    </small>
                  </span>
                  <button
                    type="button"
                    class="text-btn"
                    aria-label={`Remove the key of ${k.name}`}
                    onClick={() => void remove(k)}
                  >
                    Remove
                  </button>
                </li>
              ))}
            </ul>
          )}
          {made ? (
            <div class="app-key">
              <h3 ref={fresh} tabIndex={-1}>
                The key for {made.name}
              </h3>
              <p>Copy it now, or the set-up with the key in it. It is not shown again.</p>
              <code>{made.key}</code>
              <Copy text={made.key} label="Copy key" />
              <Setup origin={cfg.origin} token={made.key} />
              <button type="button" class="text-btn" onClick={() => setMade(null)}>
                Done
              </button>
            </div>
          ) : (
            <form onSubmit={e => void make(e)}>
              <label class="field">
                Which app
                <input
                  value={name}
                  onInput={e => setName(e.currentTarget.value)}
                  maxLength={50}
                  placeholder="Claude Code"
                  autoComplete="off"
                />
              </label>
              <fieldset>
                <legend>What it may do</legend>
                <label>
                  <input
                    type="radio"
                    name="app-access"
                    checked={access === 'look'}
                    onChange={() => setAccess('look')}
                  />
                  <span>
                    <b>Look</b>
                    See how your duck is, through its camera and on its map, and read what it remembers and
                    what was said here. It can always press Stop.
                  </span>
                </label>
                <label>
                  <input
                    type="radio"
                    name="app-access"
                    checked={access === 'act'}
                    onChange={() => setAccess('act')}
                  />
                  <span>
                    <b>Look and act</b>
                    Also walk, play, learn moves and change notes. A real duck moves only while its controls
                    are enabled here. If you keep them on, the app can move it when nobody is watching.
                  </span>
                </label>
              </fieldset>
              <p>The app sends what it reads to the company behind its model.</p>
              <div class="foot">
                <button class="primary" disabled={pending}>
                  <Icon name="key" size={16} />
                  Make a key
                </button>
              </div>
            </form>
          )}
        </>
      )}
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
    </section>
  )
}
