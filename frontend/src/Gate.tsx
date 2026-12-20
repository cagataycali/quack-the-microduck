import { useState } from 'preact/hooks'
import { startAuthentication, startRegistration } from '@simplewebauthn/browser'
import { PixelName } from './Brand'
import { Icon } from './icons'
import { api, err, type Session } from './api'
import { DuckView } from './Viewer'

export async function register(label: string) {
  const start = await api<{
    ticket: string
    options: Parameters<typeof startRegistration>[0]['optionsJSON']
  }>('auth/register/begin', {})
  const credential = await startRegistration({ optionsJSON: start.options })
  await api('auth/register/finish', { ticket: start.ticket, credential, label })
}

async function authenticate() {
  const start = await api<{
    ticket: string
    options: Parameters<typeof startAuthentication>[0]['optionsJSON']
  }>('auth/login/begin', {})
  const credential = await startAuthentication({ optionsJSON: start.options })
  await api('auth/login/finish', { ticket: start.ticket, credential })
}

export function Join({ session, code, done }: { session: Session; code: string; done: () => void }) {
  const [pending, setPending] = useState(false)
  const [failure, setFailure] = useState('')
  async function join() {
    setPending(true)
    setFailure('')
    try {
      await api('auth/join', { code })
      done()
    } catch (e) {
      setFailure(err(e))
      setPending(false)
    }
  }
  return (
    <main class="gate">
      <div class="gate-inner">
        <div class="gate-model">
          <DuckView color={session.color} name={session.name} />
        </div>
        <div class="gate-card">
          <PixelName name={session.name} />
          <h1>You are invited</h1>
          <p>
            The invitation works once, so open it in the browser you want to play in. The space bar and the
            Stop button halt the ducks. Keep them away from stairs, people and pets.
          </p>
          {failure && (
            <p class="error" role="alert">
              {failure}
            </p>
          )}
          <button class="primary" disabled={pending} onClick={() => void join()}>
            {pending ? 'Opening…' : 'Join'}
          </button>
          {failure && (
            <button class="text-btn" onClick={done}>
              Sign in as the owner
            </button>
          )}
        </div>
      </div>
    </main>
  )
}

export function Gate({
  session,
  refresh,
  note,
}: {
  session: Session
  refresh: () => void

  note?: string
}) {
  const [token, setToken] = useState('')
  const [useKey, setUseKey] = useState(session.has_keys)
  const [pending, setPending] = useState(false)
  const [failure, setFailure] = useState('')
  async function signIn() {
    setFailure('')
    setPending(true)
    try {
      if (useKey) await authenticate()
      else await api('auth/token', { token: token.trim() })
      refresh()
    } catch (e) {
      setFailure(err(e))
    } finally {
      setPending(false)
      setToken('')
    }
  }
  return (
    <main class="gate">
      <div class="gate-inner">
        <div class="gate-model">
          <DuckView color={session.color} name={session.name} />
        </div>
        <form
          class="gate-card"
          onSubmit={e => {
            e.preventDefault()
            void signIn()
          }}
        >
          <PixelName name={session.name} />
          <h1>Connect to {session.name}</h1>
          {note && <p role="status">{note}</p>}
          <p>
            {useKey
              ? 'Sign in to open the MicroDuck controls.'
              : 'Enter the owner token. You can add a passkey in Settings.'}
          </p>
          {!useKey && (
            <label class="field">
              Owner token
              <input
                type="password"
                autoComplete="current-password"
                value={token}
                onInput={e => setToken(e.currentTarget.value)}
                required
              />
            </label>
          )}
          {failure && (
            <p class="error" role="alert">
              {failure}
            </p>
          )}
          <button type="submit" class="primary" disabled={pending}>
            <Icon name={useKey ? 'key' : 'lock'} />
            {pending ? 'Verifying…' : useKey ? 'Sign in with passkey' : 'Sign in'}
          </button>
          {session.has_keys && (
            <button
              type="button"
              class="text-btn"
              disabled={pending}
              onClick={() => {
                setFailure('')
                setUseKey(!useKey)
              }}
            >
              {useKey ? 'Use owner token' : 'Use passkey'}
            </button>
          )}
        </form>
      </div>
    </main>
  )
}
