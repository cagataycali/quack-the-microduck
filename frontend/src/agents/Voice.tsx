import { useEffect, useState } from 'preact/hooks'
import { api, err, type DuckAudio, type VoiceOption } from '../api'
import { Icon } from '../icons'
import { MediaInputs } from '../MediaInputs'
import { shell } from '../Settings'
import { Group, Page, Row, sure, useUnsaved } from '../sheet'
import type { Card } from '../useAgents'
import type { Flock } from '../useFlock'

const Bridge = () => (
  <a href="/api/agents/device/bridge" download>
    audio bridge
  </a>
)

function deviceState(duck: DuckAudio) {
  if (duck.active && !duck.connected) return 'On a call, reconnecting'
  if (duck.active) return duck.listening ? 'On a call, and the Thinker listens too' : 'On a call'
  if (duck.listening) return 'The Thinker listens'
  if (duck.recording) return 'Recording a run'
  if (duck.connected) return 'Connected. Ready for a call'
  return duck.paired ? 'Waiting for the duck to connect' : 'Not paired yet'
}

/** The microphone and speaker of one real duck. */
export function DuckVoice({
  info,
  act,
  busy,
  robot,
  duck,
  back,
}: Card & { robot: Flock; duck: DuckAudio; back: () => void }) {
  const [key, setKey] = useState('')
  const [error, report] = useState('')
  const [pairing, wait] = useState(false)
  const [copied, setCopied] = useState(false)
  const base = 'agents/device/' + duck.slug
  const paired = duck.paired || !!key
  const command = `python3 duck_audio.py wss://${location.host}/ws/duck-audio/${duck.slug}`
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
      !(await sure(
        `End any call and disconnect ${duck.name}? The current pairing key will stop working.`,
        'Disconnect',
        true,
      ))
    )
      return
    if (await act(base, undefined, 'DELETE')) setKey('')
  }
  const option = info.voice.options.find(o => o.id === info.voice.provider)!
  return (
    <Page title={duck.name + '’s voice'} back={back}>
      <p class="lead" role="status">
        {deviceState(duck)}
      </p>
      {(error || duck.error) && (
        <p role="alert" class="error">
          {error || duck.error}
        </p>
      )}
      {/* The key would still open the bridge after a friend has left. */}
      {!duck.connected && robot.guest && <p>The owner connects it on their own page.</p>}
      {!paired && !robot.guest && (
        <>
          <p>
            {duck.name} can listen and speak itself, without a browser. For that it runs a small program,
            the <Bridge />. It needs Python 3.11 or later, websockets 15 or 16 and alsa-utils.
          </p>
          <ol class="steps">
            <li>Copy the audio bridge to {duck.name}.</li>
            <li>Press Pair. You get a command and a key.</li>
            <li>Run the command on {duck.name} and enter the key.</li>
          </ol>
        </>
      )}
      {paired && !duck.connected && !robot.guest && (
        <>
          <p>
            Run the <Bridge /> on {duck.name}, and enter the pairing key when it asks.
          </p>
          <code class="command">{command}</code>
          <div class="model-actions">
            <button
              class="text-btn"
              onClick={() =>
                void navigator.clipboard.writeText(command).then(
                  () => setCopied(true),
                  e => report(err(e)),
                )
              }
            >
              {copied ? 'Copied' : 'Copy command'}
            </button>
          </div>
          {key && (
            <label class="field">
              Pairing key, shown once
              <input readOnly value={key} onClick={e => e.currentTarget.select()} />
            </label>
          )}
        </>
      )}
      {(duck.connected || duck.active) && (
        <p>
          Anyone near {duck.name} can use the same tools as you, including movement when the controls are
          on. Sound goes to {option.label} during the call and is billed to your account. A call runs until
          you end it or close this tab. What is said appears under Talk.
        </p>
      )}
      {(duck.connected || duck.active) && !duck.active && !info.voice.ready && (
        <p class="error">Set up the voice first, on the page before.</p>
      )}
      {paired && !robot.guest && (
        <Group>
          <Row
            icon="close"
            title="Unpair"
            about="Ends its access. The key stops working"
            plain
            danger
            disabled={busy}
            open={() => void unpair()}
          />
        </Group>
      )}
      {(duck.connected || duck.active || (!paired && !robot.guest)) && robot.may('voice') && (
        <div class="foot">
          {!paired ? (
            <button class="primary" disabled={busy || pairing} onClick={() => void pair()}>
              Pair {duck.name}
            </button>
          ) : (
            <button
              class={duck.active ? 'secondary' : 'primary'}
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
        </div>
      )}
    </Page>
  )
}

export function Voice({
  info,
  act,
  busy,
  robot,
  who,
  back,
  open,
}: Card & { robot: Flock; who: string; back: () => void; open: (slug: string) => void }) {
  const { voice } = info
  const [draft, setDraft] = useState<{ provider: string; model: string; voice: string } | null>(null)
  const [key, setKey] = useState('')
  const [saved, setSaved] = useState(false)
  const provider = draft?.provider ?? voice.provider
  const option = voice.options.find(o => o.id === provider)!
  const values = draft ?? { provider, model: option.model, voice: option.voice }
  const pick = (o: VoiceOption) => setDraft({ provider: o.id, model: o.model, voice: o.voice })
  const leave = useUnsaved(draft || key ? 'Close without saving the voice?' : '')
  async function save() {
    if (await act('agents/voice', { ...values, api_key: key || null }, 'PUT')) {
      setDraft(null)
      setKey('')
      setSaved(true)
    }
  }
  return (
    <Page title="Voice" back={() => void leave().then(ok => ok && back())}>
      <form
        onSubmit={e => {
          e.preventDefault()
          void save()
        }}
      >
        <p class="lead">
          {voice.ready
            ? `Press Speak under Talk, and say what ${who} should do.`
            : `Talk with ${who} out loud. ${
                option.key
                  ? `Paste a key from ${option.label} to start.`
                  : 'It needs AWS credentials on the server.'
              }`}
        </p>
        {voice.error && (
          <p class="error" role="alert">
            {voice.error}
          </p>
        )}
        {saved && voice.ready && !draft && !key && (
          <p class="said" role="status">
            Saved. The next call uses it.
          </p>
        )}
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
        <MediaInputs />
        <p>
          Sound goes to {option.label} while the microphone is on, and is billed to your account. A call
          runs until you end it.
        </p>
        <details>
          <summary>
            Voice model <Icon name="chevron" size={16} />
          </summary>
          <label class="field">
            Model ID
            <input
              value={values.model}
              maxLength={200}
              spellcheck={false}
              autoCapitalize="off"
              onInput={e => setDraft({ ...values, model: e.currentTarget.value })}
            />
          </label>
        </details>
        {voice.devices.length ? (
          <Group title="Without a browser, through the duck itself">
            {voice.devices.map(duck => {
              const body = robot.ducks.find(d => d.id === duck.slug)
              return (
                <Row
                  key={duck.slug}
                  color={body && shell(body)}
                  title={duck.name}
                  about={duck.error || deviceState(duck)}
                  warn={!!duck.error}
                  open={() => void leave().then(ok => ok && open(duck.slug))}
                />
              )
            })}
          </Group>
        ) : (
          <p>
            Simulated ducks use this browser. A real duck can use its own microphone and speaker, with the{' '}
            <Bridge />.
          </p>
        )}
        <div class="foot">
          <button class="primary" disabled={busy || (!draft && !key)}>
            Save voice
          </button>
        </div>
      </form>
    </Page>
  )
}
