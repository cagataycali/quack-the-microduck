import type { ComponentChildren } from 'preact'
import { useCallback, useEffect, useRef, useState } from 'preact/hooks'
import { err, tell, type Duck } from '../api'
import { Icon, type IconName } from '../icons'
import { Panel } from '../parts'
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

  tags: Record<string, string>
  ask: <T>(call: string, params?: object) => Promise<T>
}
export const asking =
  (duck: string, robot: Flock): Care['ask'] =>
  (call, params) =>
    tell(duck, call, params, robot.peer.current)

export function Topic({
  icon,
  title,
  status,
  children,
}: {
  icon: IconName
  title: string
  status?: string
  children: ComponentChildren
}) {
  const [open, setOpen] = useState(false)
  return (
    <Panel icon={icon} title={title} status={status} onOpen={setOpen}>
      {open && children}
    </Panel>
  )
}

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
  const ask = useRef(care.ask)
  ask.current = care.ask
  const key = JSON.stringify(params ?? {})
  const again = useCallback(async () => {
    setError('')
    try {
      const answer = await ask.current<T>(call, JSON.parse(key))
      if (alive.current) put(() => answer)
    } catch (e) {
      if (alive.current) setError(err(e))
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
  return (
    <>
      {error ? (
        <p class="error" role="alert">
          {error}{' '}
          <button class="text-btn" onClick={() => void again()}>
            Try again
          </button>
        </p>
      ) : (
        data == null && <p role="status">Asking {care.duck.name}…</p>
      )}
      {data != null
        ? children({ data, again, put: next => put(() => next) })
        : fallback != null && children({ data: fallback, again, put: next => put(() => next) })}
    </>
  )
}

export function useJob() {
  const [busy, setBusy] = useState('')
  const [said, setSaid] = useState('')
  const [error, setError] = useState('')
  async function run(doing: string, job: () => Promise<string | void>, sure = '') {
    if (busy || (sure && !confirm(sure))) return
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
      {busy && <p>{busy}…</p>}
      {said && <p class="said">{said}</p>}
      {error && <p class="error">{error}</p>}
    </div>
  )
  return { busy: !!busy, run, note }
}

export function Nearby({ care, children }: { care: Care; children: ComponentChildren }) {
  return (
    <fieldset class="nearby" disabled={!care.radio}>
      <p class={care.radio ? '' : 'warn'}>
        <Icon name={care.link === 'wifi' ? 'wifi' : 'bluetooth'} size={14} />
        {care.link === 'wifi'
          ? 'Authenticated Wi-Fi'
          : care.radio
            ? 'Using Bluetooth. Keep the duck near the dashboard computer.'
            : care.why}
      </p>
      {children}
    </fieldset>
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
