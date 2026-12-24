import type { ComponentChildren } from 'preact'
import { useCallback, useEffect, useRef, useState } from 'preact/hooks'
import { err, tell, type Duck } from '../api'
import { Icon } from '../icons'
import { sure } from '../sheet'
import type { Flock } from '../useFlock'

export type Care = {
  duck: Duck
  robot: Flock

  receiver: string
  link: string
  host: string
  locked: boolean
  refresh: () => void
  radio: boolean
  why: string
  /** The program that keeps its Wi-Fi networks answers. */
  networks: boolean

  tags: Record<string, string>
  /** An update runs on the duck. Nothing may switch it off now. */
  updating: boolean
  /** The part that was just told to change, until it answers. */
  changing: string
  change: (component: string) => void
  ask: <T>(call: string, params?: object) => Promise<T>
}
export const asking =
  (duck: string, robot: Flock): Care['ask'] =>
  (call, params) =>
    tell(duck, call, params, robot.peer.current)

export type Read<T> = { data: T; again: () => Promise<void>; put: (data: T) => void }

export function Reading<T>({
  care,
  call,
  params,
  fallback,
  interval,
  children,
}: {
  care: Care
  call: string
  params?: object
  fallback?: T
  interval?: number
  children: (read: Read<T>) => ComponentChildren
}) {
  const [data, put] = useState<T | null>(null)
  const [error, setError] = useState('')
  const alive = useRef(true)
  // Only the newest answer counts: an older one that comes late would undo a change on the screen.
  const turn = useRef(0)
  const ask = useRef(care.ask)
  ask.current = care.ask
  const key = JSON.stringify(params ?? {})
  const again = useCallback(async () => {
    const mine = ++turn.current
    setError('')
    try {
      const answer = await ask.current<T>(call, JSON.parse(key))
      if (alive.current && mine === turn.current) put(() => answer)
    } catch (e) {
      if (alive.current && mine === turn.current) setError(err(e))
    }
  }, [call, key])
  useEffect(() => {
    alive.current = true
    let timer = 0,
      stopped = false
    async function refresh() {
      await again()
      if (interval && !stopped) timer = window.setTimeout(refresh, interval)
    }
    void refresh()
    return () => {
      stopped = true
      clearTimeout(timer)
      alive.current = false
    }
  }, [again, interval])
  const change = (next: T) => {
    turn.current++
    put(() => next)
  }
  return (
    <>
      {error ? (
        <p class="error" role="alert">
          {!care.duck.online && `${care.duck.name} is offline and cannot be asked. `}
          {error}{' '}
          <button class="text-btn" onClick={() => void again()}>
            Try again
          </button>
        </p>
      ) : (
        data == null && <p role="status">Asking {care.duck.name}…</p>
      )}
      {data != null
        ? children({ data, again, put: change })
        : fallback != null && children({ data: fallback, again, put: change })}
    </>
  )
}

/** What to ask first, the word on the button that goes on, and whether it destroys something. */
export type Ask = [text: string, yes: string, danger?: boolean]

export function useJob() {
  const [busy, setBusy] = useState('')
  const [said, setSaid] = useState('')
  const [error, setError] = useState('')
  async function run(doing: string, job: () => Promise<string | void>, question?: Ask) {
    if (busy || (question && !(await sure(...question)))) return
    setBusy(doing)
    setSaid('')
    setError('')
    try {
      setSaid((await job()) || '')
    } catch (e) {
      setError(err(e))
    } finally {
      setBusy('')
    }
  }
  const note = (
    <div aria-live="polite">
      {busy && <p class="doing">{busy}…</p>}
      {said && <p class="said">{said}</p>}
      {error && <p class="error">{error}</p>}
    </div>
  )
  return { busy: !!busy, run, note }
}

/** What needs the management link: over Wi-Fi, or over Bluetooth when that is out of reach. */
export function Nearby({ care, children }: { care: Care; children: ComponentChildren }) {
  return (
    <>
      {care.link !== 'wifi' && care.radio && (
        <p class="fine">Using Bluetooth. Keep the duck near the dashboard’s computer.</p>
      )}
      {!care.radio && (
        <div class="tip soon">
          <span>
            <b>This cannot be changed right now</b>
            <small>{care.why}.</small>
          </span>
          <button type="button" class="text-btn" onClick={care.refresh}>
            Check again
          </button>
        </div>
      )}
      <fieldset class="nearby" disabled={!care.radio}>
        {children}
      </fieldset>
    </>
  )
}

/** Numbers and rare things, behind one press. */
export function Details({ title = 'Details', children }: { title?: string; children: ComponentChildren }) {
  // Asked for only once it is opened, and kept from then on with what was typed in it.
  const [seen, see] = useState(false)
  return (
    <details onToggle={e => e.currentTarget.open && see(true)}>
      <summary>
        {title} <Icon name="chevron" size={16} />
      </summary>
      {seen && children}
    </details>
  )
}

export function Line({ label, children }: { label: string; children: ComponentChildren }) {
  return (
    <div class="line">
      <span>{label}</span>
      <b>{children ?? '—'}</b>
    </div>
  )
}

export function span(seconds: number | null | undefined) {
  if (seconds == null || !Number.isFinite(seconds)) return '—'
  const [minutes, hours, days] = [seconds / 60, seconds / 3600, seconds / 86400]
  return days >= 2
    ? `${days.toFixed(0)} days`
    : hours >= 1.5
      ? `${hours.toFixed(hours < 10 ? 1 : 0)} h`
      : minutes >= 1.5
        ? `${minutes.toFixed(0)} min`
        : `${seconds.toFixed(0)} s`
}
export const day = (ts: number) =>
  new Date(ts * 1000).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' })
export const size = (bytes: number) =>
  bytes > 1e6 ? (bytes / 1e6).toFixed(bytes > 1e7 ? 0 : 1) + ' MB' : (bytes / 1e3).toFixed(0) + ' kB'

export function Log({ label, children }: { label: string; children: string }) {
  const box = useRef<HTMLPreElement>(null)
  useEffect(() => box.current?.scrollIntoView({ block: 'nearest' }), [children])
  return (
    <pre class="log" tabIndex={0} aria-label={label} ref={box}>
      {children}
    </pre>
  )
}

export type Started = { started?: boolean }
export const away = 'Connection lost before confirmation. Check the current state before trying again.'
