import { useEffect, useRef, useState } from 'preact/hooks'
import { api, err, nowLabel, type AgentsInfo, type DuckAudio, type VoiceOption } from './api'
import { LiveInteraction } from './LiveInteraction'
import { MediaInputs } from './MediaInputs'
import type { Flock } from './useFlock'
import type { Settings } from './api'
import { Markdown } from './Markdown'
import { MemoryCard } from './Memory'
import { Icon } from './icons'
import { Panel, Switch } from './parts'

type Act = (path: string, body?: unknown, method?: string) => Promise<boolean>
export type Card = { info: AgentsInfo; act: Act; busy: boolean }

type VoiceProps = Card & { robot: Flock }

function DuckCall({ duck, robot, act, busy, info }: VoiceProps & { duck: DuckAudio }) {
  const [key, setKey] = useState('')
  const [error, report] = useState('')
  const [pairing, wait] = useState(false)
  const base = 'agents/device/' + duck.slug
  const paired = duck.paired || !!key
  useEffect(() => {
    if (duck.connected) setKey('')
  }, [duck.connected])
  async function pair() {
    wait(true)
    report('')
    try {
      setKey((await api<{ key: string }>(base + '/pair', {})).key)
    } catch (e) {
      report(err(e))
    } finally {
      wait(false)
    }
  }
  async function unpair() {
    if (
      !confirm('End any call and disconnect ' + duck.name + '? The current pairing key will stop working.')
    )
      return
    if (await act(base, undefined, 'DELETE')) setKey('')
  }
  return (
    <div class="duck-call">
      <div class="switch">
        <b>{duck.name}</b>
        <span>
          {duck.active && !duck.connected
            ? 'Reconnecting'
            : duck.active
              ? duck.listening
                ? 'Voice + Thinker'
                : 'Microphone on'
              : duck.listening
                ? 'Thinker listening'
                : duck.recording
                  ? 'Recording a run'
                  : duck.connected
                    ? 'Connected'
                    : paired
                      ? 'Waiting for bridge'
                      : 'Unpaired'}
        </span>
      </div>
      {paired && !duck.connected && (
        <>
          <p>On {duck.name}, run the bridge and enter the pairing key when prompted.</p>
          <code>
            python3 duck_audio.py wss://{location.host}/ws/duck-audio/{duck.slug}
          </code>
          {key && (
            <label class="field">
              Pairing key · shown once
              <input readOnly value={key} onClick={e => e.currentTarget.select()} />
            </label>
          )}
        </>
      )}
      {(error || duck.error) && (
        <p role="alert" class="error">
          {error || duck.error}
        </p>
      )}
      <div class="model-actions">
        {(duck.connected || duck.active) && (
          <button
            class="secondary"
            disabled={busy || (!duck.active && (!info.voice.ready || !robot.peer.current))}
            onClick={() =>
              void act(
                base + (duck.active ? '/stop' : '/start'),
                duck.active ? {} : { peer: robot.peer.current },
              )
            }
          >
            {duck.active ? 'End call' : 'Talk through ' + duck.name}
          </button>
        )}
        {paired ? (
          <button class="text-btn" disabled={busy} onClick={() => void unpair()}>
            Unpair
          </button>
        ) : (
          <button class="secondary" disabled={busy || pairing} onClick={() => void pair()}>
            Pair {duck.name}
          </button>
        )}
      </div>
    </div>
  )
}

function VoiceCard({ info, act, busy, robot }: VoiceProps) {
  const { voice } = info
  const [draft, setDraft] = useState<{ provider: string; model: string; voice: string } | null>(null)
  const [key, setKey] = useState('')
  const provider = draft?.provider ?? voice.provider
  const option = voice.options.find(o => o.id === provider)!
  const values = draft ?? { provider, model: option.model, voice: option.voice }
  const pick = (o: VoiceOption) => setDraft({ provider: o.id, model: o.model, voice: o.voice })
  async function save() {
    if (await act('agents/voice', { ...values, api_key: key || null }, 'PUT')) {
      setDraft(null)
      setKey('')
    }
  }
  const count = voice.devices.filter(d => d.active).length
  const status = count
    ? count + (count === 1 ? ' duck on call' : ' ducks on call')
    : voice.active
      ? 'In use'
      : voice.ready
        ? 'Ready'
        : 'Needs a key'
  return (
    <Panel
      icon="mic"
      title="Voice"
      status={voice.error ? 'Check setup' : status}
      tone={voice.error ? 'warn' : voice.ready ? 'on' : ''}
    >
      <p>
        For a browser call, use the microphone next to the chat box. For a call through a physical duck,
        pair its microphone and speaker below.
      </p>
      {voice.error && <p class="error">{voice.error}</p>}
      <label class="field">
        Voice provider
        <select
          value={provider}
          disabled={busy}
          onChange={e => {
            pick(voice.options.find(o => o.id === e.currentTarget.value)!)
            setKey('')
          }}
        >
          {voice.options.map(o => (
            <option key={o.id} value={o.id}>
              {o.label}
            </option>
          ))}
        </select>
      </label>
      {option.key ? (
        <label class="field">
          {option.label} API key
          <input
            type="password"
            autoComplete="new-password"
            value={key}
            maxLength={2048}
            placeholder={option.has_key ? 'Saved. Paste a new key to replace it' : ''}
            onInput={e => setKey(e.currentTarget.value)}
          />
        </label>
      ) : (
        <p>Uses the AWS credentials set up on this host. A Bedrock API key does not work for voice.</p>
      )}
      <MediaInputs />
      <label class="field">
        Voice
        <select
          value={values.voice}
          disabled={busy}
          onChange={e => setDraft({ ...values, voice: e.currentTarget.value })}
        >
          {option.voices.map(v => (
            <option key={v} value={v}>
              {v.charAt(0).toUpperCase() + v.slice(1)}
            </option>
          ))}
        </select>
      </label>
      <label class="field">
        Voice model
        <input
          value={values.model}
          maxLength={200}
          spellcheck={false}
          autoCapitalize="off"
          onInput={e => setDraft({ ...values, model: e.currentTarget.value })}
        />
      </label>
      <div class="model-actions">
        <button class="secondary" disabled={busy || (!draft && !key)} onClick={() => void save()}>
          Save voice
        </button>
      </div>
      <p>
        Sound goes to {option.label} while the microphone is on, and is billed to your account. A call runs
        until you end it.
      </p>
      <div class="device-calls">
        <b>Duck microphones &amp; speakers</b>
        {voice.devices.length ? (
          <p>
            Copy the{' '}
            <a href="/api/agents/device/bridge" download>
              audio bridge
            </a>{' '}
            to each duck. It needs Python 3.11+, websockets 15 or 16 and alsa-utils. Each call uses the
            saved voice and shares transcripts with chat. Calls continue while this tab stays connected.
            Anyone near the duck can use the same tools as browser voice, including movement when enabled.
          </p>
        ) : (
          <p>
            Simulated ducks use the browser. Add a physical duck to pair its microphone and speaker with the{' '}
            <a href="/api/agents/device/bridge" download>
              audio bridge
            </a>
            .
          </p>
        )}
        {voice.devices.map(duck => (
          <DuckCall key={duck.slug} {...{ duck, info, act, busy, robot }} />
        ))}
      </div>
    </Panel>
  )
}

function TelegramCard({ info, act, busy, report }: Card & { report: (e: unknown) => void }) {
  const { telegram } = info
  const [token, setToken] = useState('')
  const [link, setLink] = useState('')
  const [copied, setCopied] = useState(false)
  const [entry, setEntry] = useState<{ id: string; name: string; owner: boolean } | null>(null)
  const count = telegram.people.length
  const add = (id = '', name = '') => setEntry({ id, name, owner: !telegram.people.some(p => p.owner) })
  const joined = useRef(count)
  useEffect(() => {
    if (count > joined.current) setLink('')
    joined.current = count
  }, [count])
  useEffect(() => {
    if (!link) return
    const id = window.setTimeout(() => setLink(''), 600_000)
    return () => clearTimeout(id)
  }, [link])
  async function invite() {
    setCopied(false)
    try {
      setLink((await api<{ url: string }>('agents/telegram/link', {})).url)
    } catch (e) {
      report(e)
    }
  }
  const status = !telegram.on
    ? 'Off'
    : telegram.error
      ? 'Check setup'
      : telegram.state === 'on'
        ? count === 1
          ? '1 person'
          : count + ' people'
        : 'Connecting'
  return (
    <Panel
      icon="send"
      title="Telegram"
      status={status}
      tone={!telegram.on ? '' : telegram.error ? 'warn' : 'on'}
    >
      <p>Message the duck from your phone. It answers with the same memory as this chat.</p>
      {telegram.error && <p class="error">{telegram.error}</p>}
      {!telegram.has_token ? (
        <>
          <ol>
            <li>
              Open{' '}
              <a href="https://t.me/BotFather" target="_blank" rel="noreferrer">
                @BotFather
              </a>{' '}
              in Telegram and send <code>/newbot</code>.
            </li>
            <li>Pick a name, then paste the token it gives you here.</li>
          </ol>
          <label class="field">
            Bot token
            <input
              type="password"
              autoComplete="new-password"
              value={token}
              maxLength={200}
              onInput={e => setToken(e.currentTarget.value)}
            />
          </label>
          <button
            class="secondary"
            disabled={busy || !token.trim()}
            onClick={() =>
              void act('agents/telegram', { on: true, token }, 'PUT').then(done => done && setToken(''))
            }
          >
            Connect bot
          </button>
        </>
      ) : (
        <>
          <Switch
            label={telegram.username ? '@' + telegram.username : 'Telegram bot'}
            on={telegram.on}
            disabled={busy}
            change={on => void act('agents/telegram', { on }, 'PUT')}
          />
          {telegram.people.map(p => (
            <div class="line" key={p.id}>
              <span>
                {p.name}
                {p.owner && ' (you)'}
                {p.name !== String(p.id) && <small> · {p.id}</small>}
              </span>
              <button
                class="text-btn"
                aria-label={'Remove ' + p.name}
                disabled={busy}
                onClick={() => void act('agents/telegram/people/' + p.id, undefined, 'DELETE')}
              >
                Remove
              </button>
            </div>
          ))}
          {!count && telegram.state === 'on' && <p>Nobody is connected yet. The bot ignores strangers.</p>}
          {!entry && telegram.strangers.length > 0 && (
            <>
              <p>Wrote to the bot, but may not yet:</p>
              {telegram.strangers.map(p => (
                <div class="line" key={p.id}>
                  <span>
                    {p.name}
                    <small> · {p.id}</small>
                  </span>
                  <button
                    class="text-btn"
                    aria-label={'Allow ' + p.name}
                    disabled={busy}
                    onClick={() => add(String(p.id), p.name)}
                  >
                    Allow
                  </button>
                </div>
              ))}
            </>
          )}
          {entry ? (
            <form
              onSubmit={e => {
                e.preventDefault()
                const { id, name, owner } = entry
                void act('agents/telegram/people', { id: Number(id), name, owner }).then(
                  done => done && setEntry(null),
                )
              }}
            >
              <label class="field">
                Telegram user ID
                <input
                  inputMode="numeric"
                  autoComplete="off"
                  pattern="[0-9]{1,15}"
                  title="The number that Telegram gives a person, such as 123456789"
                  required
                  value={entry.id}
                  onInput={e => setEntry({ ...entry, id: e.currentTarget.value.trim() })}
                />
                <small>
                  A number, not the @name. If you do not know it, write anything to{' '}
                  {telegram.username ? '@' + telegram.username : 'the bot'}. It shows up here.
                </small>
              </label>
              <label class="field">
                Name (optional)
                <input
                  autoComplete="off"
                  maxLength={32}
                  value={entry.name}
                  onInput={e => setEntry({ ...entry, name: e.currentTarget.value })}
                />
              </label>
              <Switch
                label="This is me"
                on={entry.owner}
                disabled={busy}
                change={owner => setEntry({ ...entry, owner })}
              />
              <p>You get the Thinker’s messages and can ask what was said at home. Friends cannot.</p>
              <div class="model-actions">
                <button class="primary" disabled={busy}>
                  Allow
                </button>
                <button type="button" class="text-btn" onClick={() => setEntry(null)}>
                  Cancel
                </button>
              </div>
            </form>
          ) : link ? (
            <div class="invite">
              <p>This link adds one person. It works once, for ten minutes.</p>
              <div class="model-actions">
                <a class="primary" href={link} target="_blank" rel="noreferrer">
                  Open in Telegram
                </a>
                <button
                  class="text-btn"
                  onClick={() =>
                    void navigator.clipboard.writeText(link).then(() => setCopied(true), report)
                  }
                >
                  {copied ? 'Copied' : 'Copy link'}
                </button>
              </div>
            </div>
          ) : (
            <div class="model-actions">
              <button
                class="secondary"
                disabled={busy || telegram.state !== 'on'}
                onClick={() => void invite()}
              >
                Add a person
              </button>
              <button class="text-btn" disabled={busy} onClick={() => add()}>
                Add by user ID
              </button>
              <button
                class="text-btn"
                disabled={busy}
                onClick={() => {
                  if (confirm('Disconnect this bot and everyone who uses it?'))
                    void act('agents/telegram', { on: false, token: '' }, 'PUT')
                }}
              >
                Remove bot
              </button>
            </div>
          )}
        </>
      )}
    </Panel>
  )
}

const rhythms = [
  [0, 'Continuous · every 4 seconds'],
  [5, '5 minutes'],
  [15, '15 minutes'],
  [60, 'Hour'],
  [240, '4 hours'],
] as const

type Dashboard = { robot: Flock; cfg: Settings }

function ThinkerCard({ info, act, busy, robot, cfg }: Card & Dashboard) {
  const [open, setOpen] = useState(false)
  const { thinkers, telegram } = info
  const [selected, select] = useState(
    () => robot.ducks.find(d => thinkers[d.id]?.live)?.id ?? robot.focus?.id ?? robot.ducks[0]?.id,
  )
  const duck = robot.ducks.find(d => d.id === selected) ?? robot.ducks[0]
  const thinker = duck && thinkers[duck.id]
  const states = Object.values(thinkers)
  const running = states.filter(t => t.live || t.on).length
  const problem = states.some(t => t.error)
  if (!duck || !thinker) return null
  const sim = duck.mode === 'sim'
  const device = info.voice.devices.find(d => d.slug === duck.id)
  const { on, minutes, gestures, photos, senses, speak } = thinker
  const path = 'agents/thinker/' + duck.id
  const set = (change: object) =>
    void act(
      path,
      { on, minutes, gestures, telegram: thinker.telegram, photos, senses, speak, ...change },
      'PUT',
    )
  const label = (t: typeof thinker) =>
    !t
      ? 'Loading'
      : t.live
        ? 'Live'
        : !t.on
          ? 'Off'
          : t.error
            ? 'Check setup'
            : t.thinking
              ? 'Thinking'
              : t.listening
                ? 'Listening'
                : t.state === 'on'
                  ? 'Next ' + nowLabel(t.next)
                  : 'Starting'
  return (
    <Panel
      icon="bulb"
      title="Thinker"
      onOpen={setOpen}
      status={
        problem
          ? 'Check setup'
          : states.length === 1
            ? label(thinker)
            : running
              ? running + ' of ' + states.length + ' active'
              : 'Off'
      }
      tone={problem ? 'warn' : running ? 'on' : ''}
    >
      <div role="group" aria-label="Thinker by duck" class="thinker-ducks">
        {robot.ducks.map(d => (
          <button key={d.id} aria-pressed={d.id === duck.id} onClick={() => select(d.id)}>
            <strong>{d.name}</strong>
            <span>{label(thinkers[d.id])}</span>
          </button>
        ))}
      </div>
      {open && thinker.video && !senses && (
        <LiveInteraction duck={duck} info={info} cfg={cfg} robot={robot} />
      )}
      {info.model && !thinker.video && (
        <p>Choose GPT-6.3 Astra in Settings for live video and audio interaction.</p>
      )}
      <Switch
        label="May gesture"
        on={gestures}
        disabled={busy}
        change={value => set({ gestures: value })}
      />
      <Switch
        label="May speak out loud"
        on={speak}
        disabled={busy}
        change={value => set({ speak: value })}
      />
      {speak && !info.voice.active && !device?.active && (
        <p>
          {device?.connected
            ? duck.name + ' speaks through its own speaker, without a call. Each spoken line is billed.'
            : 'To hear ' +
              duck.name +
              ', start a call' +
              (sim ? '' : ' or connect the audio bridge') +
              ' under Voice.'}
        </p>
      )}
      <h3>{duck.name} · Background check-ins</h3>
      <p>
        {duck.name} checks its own status and camera, reads shared chat and posts observations there. Other
        ducks keep their own schedules.
      </p>
      {thinker.error && <p class="error">{thinker.error}</p>}
      {!info.model && <p>Choose a model provider in Settings first. Local commands cannot think.</p>}
      <Switch
        label="Think in the background"
        on={on}
        disabled={busy || (!info.model && !on)}
        change={value => set({ on: value, ...(!value && { senses: false }) })}
      />
      <label class="field">
        Think every
        <select
          value={minutes}
          disabled={busy}
          onChange={e => set({ minutes: Number(e.currentTarget.value), senses: false })}
        >
          {rhythms.map(([value, label]) => (
            <option key={value} value={value}>
              {label}
            </option>
          ))}
        </select>
      </label>
      <p>
        {minutes
          ? 'About ' + 1440 / minutes + ' turns a day.'
          : 'Up to 21,600 turns a day, even with the dashboard closed.'}{' '}
        Your provider bills each turn. Background checks do not use the panel microphone.
      </p>
      {!sim && (senses || (thinker.video && minutes === 0)) && (
        <div class="device-calls">
          <Switch
            label="Use duck camera and microphone"
            on={senses}
            disabled={busy || (!senses && (!device?.connected || !cfg.agent_camera || !!thinker.live))}
            change={value => set({ senses: value, on: value, minutes: 0 })}
          />
          <p>
            This switch starts or stops continuous checks. {duck.name} sends four-second clips to Astra,
            even after you close the dashboard. It does what people near it ask, with every tool of the
            chat, and can walk on its own. Movement requires enabled controls and gesture permission. Voice
            can share this microphone. Each duck incurs its own usage charges.
          </p>
          {!device?.connected && <p>Connect the audio bridge under Voice.</p>}
          {!cfg.agent_camera && <p>Allow agent camera access under Settings.</p>}
        </div>
      )}
      <Switch
        label="May message me on Telegram"
        on={thinker.telegram}
        disabled={busy}
        change={value => set({ telegram: value })}
      />
      {thinker.telegram && !telegram.people.length && <p>Connect Telegram above to receive messages.</p>}
      {thinker.telegram && !sim && (
        <Switch
          label="Attach a camera photo"
          on={photos}
          disabled={busy}
          change={value => set({ photos: value })}
        />
      )}
      {on && !senses && (
        <div class="model-actions">
          <button
            class="secondary"
            disabled={busy || !!thinker.live || thinker.thinking || thinker.state !== 'on'}
            onClick={() => void act(path + '/now', {})}
          >
            Think now
          </button>
        </div>
      )}
      {thinker.last_at > 0 && thinker.last && (
        <div>
          <small>{nowLabel(thinker.last_at)}</small>
          <Markdown text={thinker.last} />
        </div>
      )}
      {thinker.thoughts.length > 0 && (
        <>
          <h3>Earlier thoughts</h3>
          {thinker.thoughts
            .filter(t => t.text !== thinker.last)
            .reverse()
            .map(t => (
              <div key={t.id}>
                <small>{nowLabel(t.ts)}</small>
                <Markdown text={t.text} />
              </div>
            ))}
        </>
      )}
    </Panel>
  )
}

export function Agents({ robot, cfg }: Dashboard) {
  const [info, setInfo] = useState<AgentsInfo | null>(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const turn = useRef(0)
  useEffect(() => {
    let live = true
    async function refresh() {
      const mine = turn.current
      try {
        const next = await api<AgentsInfo>('agents')

        if (live && mine === turn.current) setInfo(next)
      } catch (e) {
        if (live) setError(err(e))
      }
    }
    void refresh()
    const id = window.setInterval(() => void refresh(), 2500)
    return () => {
      live = false
      clearInterval(id)
    }
  }, [])
  const act: Act = async (path, body, method) => {
    turn.current++
    setBusy(true)
    setError('')
    try {
      const next = await api<AgentsInfo | { ok: true }>(path, body, method)
      if ('voice' in next) setInfo(next)
      return true
    } catch (e) {
      setError(err(e))
      return false
    } finally {
      turn.current++
      setBusy(false)
    }
  }
  if (!info) return error ? <p class="error">{error}</p> : <p>Loading…</p>
  const card = { info, act, busy }
  return (
    <div class="agents">
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
      {info.locked ? (
        <p>The demo has chat and memory. Voice, Telegram and the Thinker run on a deployed dashboard.</p>
      ) : (
        <>
          <VoiceCard {...card} robot={robot} />
          <TelegramCard {...card} report={e => setError(err(e))} />
          <ThinkerCard {...card} robot={robot} cfg={cfg} />
        </>
      )}
      <MemoryCard {...card} />
    </div>
  )
}
