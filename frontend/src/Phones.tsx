import { useEffect, useState } from 'preact/hooks'
import { api, err, type KeyInfo, type PhoneInfo } from './api'
import { register } from './Gate'
import { Icon } from './icons'
import { Qr } from './Qr'
import { sure } from './sheet'

const when = (ts: number) =>
  new Date(ts * 1000).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })
const left = (ms: number) => {
  const seconds = Math.max(0, Math.round(ms / 1000))
  return Math.floor(seconds / 60) + ':' + String(seconds % 60).padStart(2, '0')
}

export function Passkeys() {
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
  async function revoke({ id, label }: KeyInfo) {
    if (
      !(await sure(
        `Remove ${label} and sign out every session? Keep your owner token for recovery.`,
        'Remove passkey',
        true,
      ))
    )
      return
    try {
      await api('auth/credentials/' + id, undefined, 'DELETE')
      window.dispatchEvent(new Event('locked'))
    } catch (e) {
      setError(err(e))
    }
  }
  return (
    <form
      class="access"
      onSubmit={e => {
        e.preventDefault()
        void add()
      }}
    >
      <p>Sign in with your face, your finger or a security key instead of the owner token.</p>
      {keys.map(k => (
        <div class="item" key={k.id}>
          <Icon name="key" size={20} />
          <span>
            <b>{k.label}</b>
            <small>Added {when(k.created)}</small>
          </span>
          <button
            type="button"
            class="text-btn"
            aria-label={'Remove ' + k.label}
            onClick={() => void revoke(k)}
          >
            Remove
          </button>
        </div>
      ))}
      <label class="field">
        Name of this device
        <input
          value={label}
          onInput={e => setLabel(e.currentTarget.value)}
          maxLength={50}
          placeholder="My phone"
        />
      </label>
      {error && (
        <p role="alert" class="error">
          {error}
        </p>
      )}
      <div class="foot">
        <button class="primary" disabled={pending}>
          {pending ? 'Waiting for your device…' : 'Add a passkey'}
        </button>
      </div>
    </form>
  )
}

type Pairing = { link: string; until: number; name: string; known: string[] }

export function Phones() {
  const [phones, setPhones] = useState<PhoneInfo[]>([])
  const [name, setName] = useState('')
  const [pairing, setPairing] = useState<Pairing | null>(null)
  const [now, setNow] = useState(0)
  const [note, setNote] = useState('')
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
    const clock = setInterval(() => setNow(Date.now()), 1000)
    const timer = setInterval(() => {
      if (Date.now() > pairing.until) {
        setPairing(null)
        setNote('That code ran out. Make a new one when the phone is at hand.')
        return
      }
      api<PhoneInfo[]>('phones')
        .then(now => {
          if (now.some(p => !pairing.known.includes(p.id))) {
            setPhones(now)
            setPairing(null)
            setNote(pairing.name + ' is paired.')
          }
        })
        .catch(() => {})
    }, 2000)
    return () => {
      clearInterval(clock)
      clearInterval(timer)
    }
  }, [pairing])
  async function pair() {
    setPending(true)
    setError('')
    setNote('')
    const called = name.trim() || 'Phone'
    try {
      // Asked now, because the list may still be on its way, and then every phone would look new.
      const known = (await api<PhoneInfo[]>('phones')).map(p => p.id)
      const answer = await api<{ link: string; expires_in: number }>(
        'phones/pairing',
        { name: called },
        'POST',
      )
      setNow(Date.now())
      setPairing({ link: answer.link, until: Date.now() + answer.expires_in * 1000, name: called, known })
      setCopied(false)
      setName('')
    } catch (e) {
      setError(err(e))
    } finally {
      setPending(false)
    }
  }
  async function remove(phone: PhoneInfo) {
    if (!(await sure(`Remove ${phone.name}? Its key stops working at once.`, 'Remove phone', true))) return
    setNote('')
    try {
      await api('phones/' + phone.id, undefined, 'DELETE')
      await load()
    } catch (e) {
      setError(err(e))
    }
  }
  const failed = error && (
    <p role="alert" class="error">
      {error}
    </p>
  )
  if (pairing)
    return (
      <div class="access">
        <div class="invite" role="status">
          <Qr text={pairing.link} label="Pairing QR code" />
          <h3>Scan this with the Quack app on {pairing.name}</h3>
          <p>It works once. The phone then keeps a key of its own, which you can remove here.</p>
        </div>
        <p class="countdown">Good for {left(pairing.until - now)}</p>
        {failed}
        <div class="foot">
          <button class="secondary" onClick={() => setPairing(null)}>
            Cancel
          </button>
          <button
            class="primary"
            onClick={() =>
              void navigator.clipboard.writeText(pairing.link).then(
                () => setCopied(true),
                e => setError(err(e)),
              )
            }
          >
            {copied ? 'Copied' : 'Copy link'}
          </button>
        </div>
      </div>
    )
  return (
    <form
      class="access"
      onSubmit={e => {
        e.preventDefault()
        void pair()
      }}
    >
      <p>
        The Quack app on a paired phone can do everything you can here, except pair phones and manage
        passkeys.
      </p>
      {note && (
        <p class="said" role="status">
          {note}
        </p>
      )}
      {phones.map(p => (
        <div class="item" key={p.id}>
          <Icon name="phone" size={20} />
          <span>
            <b>{p.name}</b>
            <small>Last used {when(p.seen)}</small>
          </span>
          <button
            type="button"
            class="text-btn"
            aria-label={'Remove ' + p.name}
            onClick={() => void remove(p)}
          >
            Remove
          </button>
        </div>
      ))}
      <label class="field">
        Name of the phone
        <input
          value={name}
          onInput={e => setName(e.currentTarget.value)}
          maxLength={50}
          placeholder="Kitchen phone"
        />
      </label>
      {failed}
      <div class="foot">
        <button class="primary" disabled={pending}>
          Pair a phone
        </button>
      </div>
    </form>
  )
}
