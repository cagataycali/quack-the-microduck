import { useEffect, useRef, useState } from 'preact/hooks'
import { api } from '../api'
import { Icon } from '../icons'
import { Qr } from '../Qr'
import { Group, Page, Row, sure, Toggle } from '../sheet'
import type { Card } from '../useAgents'

type Entry = { id: string; name: string; owner: boolean }

/** Somebody by their user ID, or somebody who wrote without being allowed. */
function Person({
  first,
  bot,
  act,
  busy,
  done,
}: Pick<Card, 'act' | 'busy'> & { first: Entry; bot: string; done: () => void }) {
  const [entry, setEntry] = useState(first)
  return (
    <Page title={first.name ? 'Allow ' + first.name : 'Add by user ID'} back={done}>
      <form
        onSubmit={e => {
          e.preventDefault()
          const { id, name, owner } = entry
          void act('agents/telegram/people', { id: Number(id), name, owner }).then(ok => ok && done())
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
            A number, not the @name. If you do not know it, write anything to {bot}. Your name then shows up
            on the page before.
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
        <Group>
          <Toggle
            title="This is me"
            about="You get the Thinker’s messages and can ask what was said at home. Friends cannot."
            on={entry.owner}
            disabled={busy}
            change={owner => setEntry({ ...entry, owner })}
          />
        </Group>
        <div class="foot">
          <button class="primary" disabled={busy}>
            Allow
          </button>
        </div>
      </form>
    </Page>
  )
}

export function Telegram({
  info,
  act,
  busy,
  report,
  who,
  back,
}: Card & { report: (e: unknown) => void; who: string; back: () => void }) {
  const { telegram } = info
  const [token, setToken] = useState('')
  const [link, setLink] = useState('')
  const [copied, setCopied] = useState(false)
  const [entry, setEntry] = useState<Entry | null>(null)
  const count = telegram.people.length
  const owned = telegram.people.some(p => p.owner)
  const bot = telegram.username ? '@' + telegram.username : 'the bot'
  const add = (id = '', name = '') => setEntry({ id, name, owner: !owned })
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
  if (entry) return <Person first={entry} bot={bot} act={act} busy={busy} done={() => setEntry(null)} />
  // A phone cannot scan its own screen.
  const here = !count && matchMedia('(pointer: coarse)').matches
  if (link)
    return (
      <Page title={count ? 'Add a person' : 'Add yourself'} back={() => setLink('')}>
        <div class="invite">
          {!here && <Qr text={link} label="QR code that opens the bot in Telegram" />}
          <h3>{here ? 'Open the bot in Telegram' : `Scan this with ${count ? 'their' : 'your'} phone`}</h3>
          <p>Then press Start there. The link adds one person. It works once, for ten minutes.</p>
        </div>
        <div class="foot">
          <button
            class="secondary"
            onClick={() => void navigator.clipboard.writeText(link).then(() => setCopied(true), report)}
          >
            {copied ? 'Copied' : 'Copy link'}
          </button>
          <a class="primary" href={link} target="_blank" rel="noreferrer">
            Open in Telegram
          </a>
        </div>
      </Page>
    )
  if (!telegram.has_token)
    return (
      <Page title="Telegram" back={back}>
        <form
          onSubmit={e => {
            e.preventDefault()
            void act('agents/telegram', { on: true, token }, 'PUT').then(done => done && setToken(''))
          }}
        >
          <p class="lead">
            Write to {who} from your phone, wherever you are. It answers there and remembers what you said
            here.
          </p>
          {telegram.error && (
            <p class="error" role="alert">
              {telegram.error}
            </p>
          )}
          <ol class="steps">
            <li>
              Open{' '}
              <a href="https://t.me/BotFather" target="_blank" rel="noreferrer">
                @BotFather
              </a>{' '}
              in Telegram and send <code>/newbot</code>.
            </li>
            <li>Pick a name for your duck’s bot.</li>
            <li>Paste the token it gives you here.</li>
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
          <div class="foot">
            <button class="primary" disabled={busy || !token.trim()}>
              Connect bot
            </button>
          </div>
        </form>
      </Page>
    )
  const ready = telegram.state === 'on'
  return (
    <Page title="Telegram" back={back}>
      {telegram.error && (
        <p class="error" role="alert">
          {telegram.error}
        </p>
      )}
      <Group>
        <Toggle
          title={telegram.username ? '@' + telegram.username : 'Telegram bot'}
          about={
            !telegram.on
              ? 'Off. Nobody gets an answer'
              : ready
                ? 'Answers the people below, and nobody else'
                : 'Connecting…'
          }
          on={telegram.on}
          disabled={busy}
          change={on => void act('agents/telegram', { on }, 'PUT')}
        />
      </Group>
      {!count && ready && (
        <div class="offer">
          <span>Nobody can write to {who} yet. Start with yourself.</span>
          <button class="primary small" disabled={busy} onClick={() => void invite()}>
            Add yourself
          </button>
        </div>
      )}
      {telegram.strangers.length > 0 && (
        <Group title="Wrote to the bot and may not yet">
          {telegram.strangers.map(p => (
            <div class="item" key={p.id}>
              <Icon name="alert" size={20} />
              <span>
                <b>{p.name}</b>
                <small>{p.id}</small>
              </span>
              <button
                class="secondary"
                aria-label={'Allow ' + p.name}
                disabled={busy}
                onClick={() => add(String(p.id), p.name)}
              >
                Allow
              </button>
            </div>
          ))}
        </Group>
      )}
      {count > 0 && (
        <Group title="May write to your ducks">
          {telegram.people.map(p => (
            <div class="item" key={p.id}>
              <Icon name="user" size={20} />
              <span>
                <b>
                  {p.name}
                  {p.owner && ' (you)'}
                </b>
                {p.name !== String(p.id) && <small>{p.id}</small>}
              </span>
              <button
                class="text-btn"
                aria-label={'Remove ' + p.name}
                disabled={busy}
                onClick={async () => {
                  const question = p.owner
                    ? `Remove yourself? You get no more messages from the Thinker, and no friend takes your place.`
                    : `Remove ${p.name}? They get no more answers.`
                  if (await sure(question, 'Remove', true))
                    void act('agents/telegram/people/' + p.id, undefined, 'DELETE')
                }}
              >
                Remove
              </button>
            </div>
          ))}
        </Group>
      )}
      <Group>
        {count > 0 && (
          <Row
            icon="plus"
            title="Add a person"
            about="With a link or a code to scan, which works once"
            disabled={busy || !ready}
            open={() => void invite()}
          />
        )}
        <Row
          icon="user"
          title="Add by user ID"
          about="When you know the number that Telegram gave them"
          disabled={busy}
          open={() => add()}
        />
        <Row
          icon="close"
          title="Remove bot"
          about="Disconnects it and everyone who uses it"
          plain
          danger
          disabled={busy}
          open={async () => {
            if (await sure('Disconnect this bot and everyone who uses it?', 'Disconnect', true))
              void act('agents/telegram', { on: false, token: '' }, 'PUT')
          }}
        />
      </Group>
    </Page>
  )
}
