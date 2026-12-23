import { useEffect, useState } from 'preact/hooks'
import { api, err, nowLabel, type Feature, type Friend } from './api'
import { Icon } from './icons'
import { Qr } from './Qr'
import { Choice, Group, Page, Row, sure, Toggle } from './sheet'
import type { Flock } from './useFlock'

const lengths = [
  [1, '1 hour'],
  [24, '1 day'],
  [168, '1 week'],
  [720, '30 days'],
] as const

const when = (ts: number) =>
  new Date(ts * 1000).toLocaleDateString([], { weekday: 'short', month: 'short', day: 'numeric' }) +
  ', ' +
  nowLabel(ts)
const list = (names: string[]) => new Intl.ListFormat('en', { type: 'conjunction' }).format(names)

/** What a friend can use. Everything is on until the owner switches it off. */
type Rights = { control: boolean; supervised: boolean; features: Feature[] }
const switches: [Feature, string, string][] = [
  ['talk', 'Talk', 'Your conversation, your agent and what it remembers'],
  ['voice', 'Voice calls', 'Speak with your agent'],
  ['teach', 'Teach', 'Find new moves, add and forget them'],
  ['map', 'Map', 'Your home as the duck drew it, and trips'],
  ['photos', 'Photos and volume', 'Take photos and change how loud it is'],
  ['care', 'Care', 'Health, power, Wi-Fi, updates and its photos'],
  ['runs', 'Runs', 'Everything that was recorded'],
  ['agents', 'Agents', 'Voice, Thinker and memory'],
  ['settings', 'Settings', 'Your AI model, what agents may do, and ducks'],
  ['log', 'Activity log', 'Who did what, with messages from Telegram'],
]
const all: Rights = { control: true, supervised: true, features: switches.map(([key]) => key) }
const whole = ({ control, features }: Rights) => control && features.length === switches.length

/** The switches for one friend, before the invitation and while they are here. */
function Switches({ rights, change }: { rights: Rights; change: (rights: Rights) => void }) {
  const { control, supervised, features } = rights
  // Switched off, the parts come into sight, and stay there while somebody goes through them.
  const [single, setSingle] = useState(!whole(rights))
  const on = (key: Feature) => features.includes(key)
  return (
    <>
      <Group title="What they can use">
        <Toggle
          title="Everything"
          about="Your whole dashboard, as you see it"
          on={!single}
          change={yes => {
            setSingle(!yes)
            if (yes) change({ ...all, supervised })
          }}
        />
        {single && (
          <>
            <Toggle
              title="Drive"
              about="Walk, look, expressions, sounds, light and games"
              on={control}
              change={control => change({ ...rights, control })}
            />
            {switches
              .filter(([key]) => key !== 'voice' || on('talk'))
              .map(([key, title, about]) => (
                <Toggle
                  key={key}
                  title={title}
                  about={about}
                  on={on(key)}
                  change={yes =>
                    change({
                      ...rights,
                      features: yes
                        ? [...features, key]
                        : features.filter(f => f !== key && (key !== 'talk' || f !== 'voice')),
                    })
                  }
                />
              ))}
          </>
        )}
      </Group>
      <Group>
        <Toggle
          title="Only while I have the dashboard open"
          about="Without you, they can only look"
          on={supervised}
          change={supervised => change({ ...rights, supervised })}
        />
      </Group>
      <p class="hint">
        {on('talk') &&
          'They read your whole conversation, and what they write or say uses your AI account. '}
        Passkeys, phones, AI apps, people on Telegram and invitations stay yours, so nobody stays in after
        their visit.
      </p>
    </>
  )
}

export function Friends({ robot }: { robot: Flock }) {
  const { ducks, targets } = robot
  const [friends, setFriends] = useState<Friend[] | null>(null)
  const [name, setName] = useState('')
  const [chosen, setChosen] = useState(() => targets.map(d => d.id))
  const [rights, setRights] = useState(all)
  /** The friend whose switches are open, with what was changed on them. */
  const [editing, edit] = useState<(Rights & { id: number }) | null>(null)
  const [hours, setHours] = useState(24)
  const [link, setLink] = useState<{ url: string; name: string } | null>(null)
  const [copied, setCopied] = useState(false)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  useEffect(() => {
    // An answer from before a change would bring back the friend whose visit just ended.
    if (busy) return
    let live = true
    const refresh = () =>
      void api<{ friends: Friend[] }>('guests').then(
        r => live && setFriends(r.friends),
        e => live && setError(err(e)),
      )
    refresh()
    const id = window.setInterval(refresh, 4000)
    return () => {
      live = false
      clearInterval(id)
    }
  }, [busy])
  async function run(path: string, body?: object, method?: string) {
    setBusy(true)
    setError('')
    try {
      const answer = await api<{ friends: Friend[]; url?: string }>('guests' + path, body, method)
      setFriends(answer.friends)
      if (answer.url) {
        setLink({ url: answer.url, name: name.trim() })
        setCopied(false)
        setName('')
      }
      return true
    } catch (e) {
      setError(err(e))
      return false
    } finally {
      setBusy(false)
    }
  }
  const called = (ids: string[]) =>
    list(ids.map(id => ducks.find(d => d.id === id)?.name ?? id)) || 'no duck'
  const length = lengths.find(([value]) => value === hours)![1]
  const uses = ({ control, features }: Rights) =>
    whole({ control, supervised: true, features })
      ? 'Everything'
      : list([
          control ? 'Drive' : 'Watch',
          ...switches.flatMap(([key, title]) => (features.includes(key) ? title : [])),
        ])
  const failed = error && (
    <p class="error" role="alert">
      {error}
    </p>
  )
  const open = friends?.find(f => f.id === editing?.id)
  if (editing && open)
    return (
      <Page title={open.name} back={() => edit(null)}>
        <Switches rights={editing} change={rights => edit({ ...editing, ...rights })} />
        <Group>
          <Row
            plain
            danger
            title={open.joined ? 'End visit' : 'End invitation'}
            about={open.joined ? 'They are out at once' : 'The link stops working'}
            disabled={busy}
            open={async () => {
              if (
                await sure(
                  open.joined
                    ? `End ${open.name}’s visit? They are out at once and need a new invitation.`
                    : `End ${open.name}’s invitation? The link stops working.`,
                  open.joined ? 'End visit' : 'End invitation',
                  true,
                )
              )
                void run('/' + open.id, undefined, 'DELETE').then(() => edit(null))
            }}
          />
        </Group>
        {failed}
        <div class="foot">
          <button
            class="primary"
            disabled={busy}
            onClick={() => {
              const { control, supervised, features } = editing
              void run('/' + open.id, { control, supervised, features }, 'PUT').then(ok => ok && edit(null))
            }}
          >
            Save
          </button>
        </div>
      </Page>
    )
  if (link)
    return (
      <Page title={'Invite ' + link.name} back={() => setLink(null)}>
        <div class="invite" role="status">
          <Qr text={link.url} label={'QR code of the invitation for ' + link.name} />
          <h3>Let {link.name} scan this, or send the link</h3>
          <p>
            It opens once, within a day. From then on it works for {length} in that browser. You can end it
            here at any time.
          </p>
        </div>
        <input class="search" readOnly value={link.url} aria-label="Invitation link" />
        {failed}
        <div class="foot">
          {'share' in navigator && (
            <button
              class="secondary"
              onClick={() =>
                void navigator
                  .share({ title: 'Drive my ducks', text: 'Come and play with my ducks', url: link.url })
                  .catch(() => {})
              }
            >
              Share
            </button>
          )}
          <button
            class="primary"
            onClick={() =>
              void navigator.clipboard.writeText(link.url).then(
                () => setCopied(true),
                e => setError(err(e)),
              )
            }
          >
            {copied ? 'Copied' : 'Copy link'}
          </button>
        </div>
      </Page>
    )
  return (
    <form
      inert={busy}
      class="friends"
      onSubmit={e => {
        e.preventDefault()
        if (name.trim()) return void run('', { name, ducks: chosen, hours, ...rights })
        setError('Give your friend a name first.')
        e.currentTarget.querySelector<HTMLInputElement>('input[placeholder]')?.focus()
      }}
    >
      {!!friends?.length && (
        <Group title="Invited">
          {friends.map(friend => (
            <Row
              key={friend.id}
              icon="user"
              title={friend.name}
              about={`${uses(friend)} · ${called(friend.ducks)} · ${friend.joined ? 'until' : 'link works until'} ${when(friend.expires)}`}
              value={
                friend.online ? 'Here now' : friend.joined ? 'Seen ' + when(friend.seen) : 'Not opened yet'
              }
              open={() => edit(friend)}
            />
          ))}
        </Group>
      )}
      <h3>Invite a friend</h3>
      <label class="field">
        Name
        <input
          value={name}
          maxLength={40}
          autoComplete="off"
          placeholder="Ada"
          onInput={e => setName(e.currentTarget.value)}
        />
      </label>
      <Choice label="For" options={lengths} value={hours} change={setHours} />
      {ducks.length > 1 && (
        <fieldset class="ticks">
          <legend>Ducks</legend>
          {ducks.map(({ id, name }) => (
            <label class="check" key={id}>
              <input
                type="checkbox"
                checked={chosen.includes(id)}
                onChange={() =>
                  setChosen(chosen.includes(id) ? chosen.filter(x => x !== id) : [...chosen, id])
                }
              />
              {name}
            </label>
          ))}
        </fieldset>
      )}
      <Switches rights={rights} change={setRights} />
      {!chosen.length && <p class="error">Tick at least one duck.</p>}
      {failed}
      <div class="foot">
        <button class="primary" disabled={busy || !chosen.length}>
          Create invitation
        </button>
      </div>
    </form>
  )
}
