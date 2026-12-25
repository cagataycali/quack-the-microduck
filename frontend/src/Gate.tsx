import type { ComponentChildren } from 'preact'
import { useEffect, useState } from 'preact/hooks'
import { startAuthentication, startRegistration } from '@simplewebauthn/browser'
import { Logo } from './Brand'
import { Icon } from './icons'
import { api, err, type Session } from './api'
import { DuckView } from './Viewer'
import './gate.css'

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

/** Before the dashboard: the duck, and the one thing to do. */
function Door({
  session,
  title,
  children,
  submit,
}: {
  session: Session
  title: string
  children: ComponentChildren
  submit: () => Promise<void>
}) {
  return (
    <main class="gate">
      <div class="gate-model">
        <DuckView color={session.color} name={session.name} />
      </div>
      <form
        class="gate-words"
        onSubmit={e => {
          e.preventDefault()
          void submit()
        }}
      >
        <Logo />
        <h1>{title}</h1>
        {children}
      </form>
    </main>
  )
}

/** Nothing to show yet, or no more: what is going on, and what helps. */
export function Splash({ title, children }: { title?: string; children?: ComponentChildren }) {
  return (
    <main class="splash">
      <Logo />
      {title && <h1>{title}</h1>}
      {children}
    </main>
  )
}

/** Most of the time this is gone before anybody can read it. */
export function Connecting() {
  const [slow, setSlow] = useState(false)
  useEffect(() => {
    const timer = setTimeout(() => setSlow(true), 3000)
    return () => clearTimeout(timer)
  }, [])
  return (
    <Splash>
      <p class="lead" role="status">
        {slow ? 'Still connecting. The computer that runs Quack is slow to answer.' : 'Connecting…'}
      </p>
    </Splash>
  )
}

/** Tries again by itself, so that somebody who waits gets in. */
export function NoAnswer({ failure, retry }: { failure: string; retry: () => Promise<void> }) {
  const [trying, setTrying] = useState(false)
  async function again() {
    setTrying(true)
    await retry()
    setTrying(false)
  }
  useEffect(() => {
    const timer = setInterval(() => void retry(), 5000)
    return () => clearInterval(timer)
  }, [])
  return (
    <Splash title="Quack does not answer">
      <p class="lead">
        Check that the computer it runs on is switched on, and that you are online. This page keeps trying.
      </p>
      <button class="primary" disabled={trying} onClick={() => void again()}>
        {trying ? 'Trying…' : 'Try again'}
      </button>
      <details>
        <summary>
          Details <Icon name="chevron" size={16} />
        </summary>
        <p>{failure}</p>
      </details>
    </Splash>
  )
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
    <Door session={session} title="You are invited" submit={join}>
      <p class="lead">Drive the duck, teach it moves and play with it.</p>
      <ul>
        <li>The Stop button and the space bar halt it.</li>
        <li>Keep it away from stairs, people and pets.</li>
        <li>The invitation works once, and only in this browser.</li>
      </ul>
      {failure && (
        <p class="error" role="alert">
          {failure}
        </p>
      )}
      <button class="primary" disabled={pending}>
        {pending ? 'Opening…' : 'Join'}
      </button>
      {failure && (
        <button type="button" class="text-btn" onClick={done}>
          Sign in as the owner
        </button>
      )}
    </Door>
  )
}

export function Gate({ session, refresh, note }: { session: Session; refresh: () => void; note?: string }) {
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
      // What a browser says about a passkey that was not used is written for programmers.
      setFailure(
        e instanceof Error && e.name === 'NotAllowedError'
          ? 'No passkey was used. Try again, or sign in with the owner token.'
          : err(e),
      )
    } finally {
      setPending(false)
      setToken('')
    }
  }
  return (
    <Door session={session} title={'Connect to ' + session.name} submit={signIn}>
      {note && (
        <p class="notice" role="status">
          {note}
        </p>
      )}
      {useKey ? (
        <p class="lead">Use the passkey that you saved for this dashboard.</p>
      ) : (
        <>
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
          <details>
            <summary>
              Where do I find it? <Icon name="chevron" size={16} />
            </summary>
            {['127.0.0.1', 'localhost'].includes(location.hostname) ? (
              <p>
                You do not need it. The terminal in which you started Quack shows a link that signs you in.
              </p>
            ) : (
              <p>
                On the computer that runs Quack, in the file <code>.env</code>, after{' '}
                <code>DUCK_OWNER_TOKEN</code>. Once you are in, add a passkey in Settings and you will not
                need it again.
              </p>
            )}
          </details>
        </>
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
    </Door>
  )
}
