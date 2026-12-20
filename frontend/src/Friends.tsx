import { useEffect, useState } from 'preact/hooks'
import { api, err, nowLabel, type Friend } from './api'
import type { Flock } from './useFlock'

const lengths = [
  [1, '1 hour'],
  [24, '1 day'],
  [168, '1 week'],
  [720, '30 days'],
] as const

const when = (ts: number) =>
  new Date(ts * 1000).toLocaleDateString([], { month: 'short', day: 'numeric' }) + ', ' + nowLabel(ts)

export function Friends({ robot }: { robot: Flock }) {
  const { ducks, targets } = robot
  const [friends, setFriends] = useState<Friend[]>([])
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
    const refresh = () =>
      void api<{ friends: Friend[] }>('guests').then(
        r => setFriends(r.friends),
        e => setError(err(e)),
      )
    refresh()
    const id = window.setInterval(refresh, 4000)
    return () => clearInterval(id)
  }, [])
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
    ids.map(id => ducks.find(d => d.id === id)?.name ?? id).join(', ') || 'no duck'
  return (
    <div class="friends">
      {error && (
        <p class="error" role="alert">
          {error}
        </p>
      )}
      {link ? (
        <div role="status">
          <p>Send this link to {link.name}. It opens once, within a day, and then stays in that browser.</p>
          <input class="search" readOnly value={link.url} aria-label="Invitation link" />
          <div class="model-actions">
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
            <button class="text-btn" onClick={() => setLink(null)}>
              Invite someone else
            </button>
          </div>
        </div>
      ) : (
        <form
          onSubmit={e => {
            e.preventDefault()
            void run({ name, ducks: chosen, control, supervised, hours })
          }}
        >
          <p>A friend drives the ducks you pick. They cannot chat, add moves or change settings.</p>
          <label class="field">
            Name
            <input
              value={name}
              maxLength={40}
              required
              placeholder="Ada"
              onInput={e => setName(e.currentTarget.value)}
            />
          </label>
          <fieldset>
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
          <label class="field">
            They may
            <select
              value={control ? 'control' : 'watch'}
              onChange={e => setControl(e.currentTarget.value === 'control')}
            >
              <option value="control">Control them</option>
              <option value="watch">Only watch</option>
            </select>
          </label>
          <label class="field">
            For
            <select value={hours} onChange={e => setHours(+e.currentTarget.value)}>
              {lengths.map(([value, label]) => (
                <option key={value} value={value}>
                  {label}
                </option>
              ))}
            </select>
          </label>
          {control && (
            <label class="check">
              <input
                type="checkbox"
                checked={supervised}
                onChange={e => setSupervised(e.currentTarget.checked)}
              />
              Only while I have the dashboard open
            </label>
          )}
          <button class="primary" disabled={busy || !name.trim() || !chosen.length}>
            Create invitation
          </button>
        </form>
      )}
      {friends.length > 0 && <h3>Invited</h3>}
      {friends.map(friend => (
        <div class="line friend" key={friend.id}>
          <span>
            <b>{friend.name}</b> · {called(friend.ducks)}
            {!friend.control && ' · only watches'}
            <small>
              {friend.online
                ? 'Here now'
                : friend.joined
                  ? 'Last here ' + when(friend.seen)
                  : 'Has not opened the link'}{' '}
              · {friend.joined ? 'ends' : 'link ends'} {when(friend.expires)}
            </small>
          </span>
          <button
            class="text-btn"
            aria-label={'Remove ' + friend.name}
            disabled={busy}
            onClick={() => void run(undefined, friend.id)}
          >
            Remove
          </button>
        </div>
      ))}
    </div>
  )
}
