import { useEffect, useState } from 'preact/hooks'
import { api, err, nowLabel, type Friend } from './api'
import { Icon } from './icons'
import { Qr } from './Qr'
import { Choice, Group, Page, sure, Toggle } from './sheet'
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

export function Friends({ robot }: { robot: Flock }) {
  const { ducks, targets } = robot
  const [friends, setFriends] = useState<Friend[] | null>(null)
  const [name, setName] = useState('')
  const [chosen, setChosen] = useState(() => targets.map(d => d.id))
  const [control, setControl] = useState(true)
  const [supervised, setSupervised] = useState(true)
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
  async function run(body?: object, key?: number) {
    setBusy(true)
    setError('')
    try {
      const path = key ? 'guests/' + key : 'guests'
      const answer = await api<{ friends: Friend[]; url?: string }>(path, body, key ? 'DELETE' : 'POST')
      setFriends(answer.friends)
      if (answer.url) {
        setLink({ url: answer.url, name: name.trim() })
        setCopied(false)
        setName('')
      }
    } catch (e) {
      setError(err(e))
    } finally {
      setBusy(false)
    }
  }
  const called = (ids: string[]) =>
    list(ids.map(id => ducks.find(d => d.id === id)?.name ?? id)) || 'no duck'
  const length = lengths.find(([value]) => value === hours)![1]
  const may = `${name.trim() || 'Your friend'} can ${control ? 'drive' : 'watch'} ${called(chosen)} for ${length}${control && supervised ? ', while your dashboard is open' : ''}. No chat, no new moves, no settings.`
  const failed = error && (
    <p class="error" role="alert">
      {error}
    </p>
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
        if (name.trim()) return void run({ name, ducks: chosen, control, supervised, hours })
        setError('Give your friend a name first.')
        e.currentTarget.querySelector<HTMLInputElement>('input[placeholder]')?.focus()
      }}
    >
      {!!friends?.length && (
        <Group title="Invited">
          {friends.map(friend => (
            <div class="item" key={friend.id}>
              <Icon name="user" size={20} />
              <span>
                <b>{friend.name}</b>
                <small>
                  {friend.control ? 'Drives ' : 'Watches '}
                  {called(friend.ducks)}
                  {' · '}
                  {friend.online
                    ? 'here now'
                    : friend.joined
                      ? 'last here ' + when(friend.seen)
                      : 'has not opened the link'}
                </small>
                <small>
                  {friend.joined ? 'Until ' : 'Link works until '}
                  {when(friend.expires)}
                </small>
              </span>
              <button
                type="button"
                class="text-btn"
                aria-label={`End ${friend.name}’s ${friend.joined ? 'visit' : 'invitation'}`}
                disabled={busy}
                onClick={async () => {
                  if (
                    await sure(
                      friend.joined
                        ? `End ${friend.name}’s visit? They are out at once and need a new invitation.`
                        : `End ${friend.name}’s invitation? The link stops working.`,
                      friend.joined ? 'End visit' : 'End invitation',
                      true,
                    )
                  )
                    void run(undefined, friend.id)
                }}
              >
                End
              </button>
            </div>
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
      <Choice
        label="They may"
        options={[
          ['control', 'Drive'],
          ['watch', 'Only watch'],
        ]}
        value={control ? 'control' : 'watch'}
        change={value => setControl(value === 'control')}
      />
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
      {control && (
        <Group>
          <Toggle
            title="Only while I have the dashboard open"
            about="Nobody drives while you are away"
            on={supervised}
            change={setSupervised}
          />
        </Group>
      )}
      <p class="lead">{chosen.length ? may : 'Tick at least one duck.'}</p>
      {failed}
      <div class="foot">
        <button class="primary" disabled={busy || !chosen.length}>
          Create invitation
        </button>
      </div>
    </form>
  )
}
