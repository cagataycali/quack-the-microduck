import { createPortal } from 'preact/compat'
import { useEffect, useState } from 'preact/hooks'
import { fmt, type Duck } from './api'
import { Battery, Icon } from './icons'
import { gameNews } from './Play'
import { hearing, neighbours } from './hearing'
import { mood } from './mood'
import { StopButton } from './StopButton'
import type { Flock } from './useFlock'
import { vitals } from './vitals'

type PictureInPicture = {
  requestWindow: (options: { width: number; height: number }) => Promise<Window>
}

export const kind = (duck: Duck) => (duck.mode === 'sim' ? 'Simulated duck' : 'Real duck')

function Readings({ duck }: { duck: Duck }) {
  const now = mood(duck)
  const s = duck.online ? duck : null
  const applied = s?.move?.applied
  return (
    <>
      <span class={'policy ' + (now.warn ? 'warn' : '')} title={now.text}>
        <i class="dot" />
        {now.text}
      </span>
      <span title="Control loop">
        <Icon name="pulse" size={16} />
        {fmt(s?.loop?.hz, ' Hz', 1)}
      </span>
      <span title="Board temperature">
        <Icon name="thermometer" size={16} />
        {fmt(s?.health.cpu_temp_c, ' °C')}
      </span>
      <span title="Applied speed">
        <Icon name="up" size={15} rotate={45} />
        {fmt(applied && Math.hypot(applied[0], applied[1]), ' m/s', 2)}
      </span>
    </>
  )
}

/** How the body is doing, on the picture. The battery is in the header, at any time. */
export function Vitals({ duck }: { duck: Duck }) {
  const known = vitals(duck)
  return (
    known.length > 0 && (
      <ul class="vitals" aria-label={'Vitals of ' + duck.name}>
        {known.map(({ label, value, warn }) => (
          <li key={label} class={warn ? 'warn' : ''}>
            {warn && <Icon name="alert" size={13} />}
            {label} <b>{value}</b>
          </li>
        ))}
      </ul>
    )
  )
}

/** Keeps the readings in view while somebody does something else: in a window of their own, or pinned to the picture. */
export function usePinned(robot: Flock, dark: boolean, notify: (text: string) => void) {
  const { ducks, focus } = robot
  const watching = focus ? [focus] : ducks
  const [floating, setFloating] = useState<Window | null>(null)
  const [inline, setInline] = useState(false)
  const active = !!floating || inline
  useEffect(() => {
    if (!floating) return
    const finish = () => setFloating(null)
    floating.addEventListener('pagehide', finish)
    return () => {
      floating.removeEventListener('pagehide', finish)
      floating.close()
    }
  }, [floating])
  useEffect(() => {
    if (floating && !floating.closed)
      floating.document.documentElement.dataset.theme = dark ? 'dark' : 'light'
  }, [floating, dark])

  async function toggle() {
    if (active) {
      setFloating(null)
      setInline(false)
      ;(document.querySelector<HTMLElement>('.pip-toggle') ?? document.getElementById('to-Duck'))?.focus()
      return
    }
    const pip = (window as Window & { documentPictureInPicture?: PictureInPicture })
      .documentPictureInPicture
    if (!pip) return setInline(true)
    try {
      const style = document.createElement('style')
      style.textContent = Array.from(document.styleSheets)
        .filter(sheet => !sheet.href || new URL(sheet.href).origin === location.origin)
        .flatMap(sheet => Array.from(sheet.cssRules, rule => rule.cssText))
        .join('\n')
      const win = await pip.requestWindow({ width: 320, height: Math.min(520, 62 + watching.length * 148) })
      win.document.title = 'Readings'
      win.document.head.append(style)
      setFloating(win)
    } catch {
      setInline(true)
      notify('The browser couldn’t open a separate window. The readings are pinned here.')
    }
  }

  const view = active && (
    <section class="pip" aria-label="Readings">
      <header>
        <b>Readings</b>
        {floating && <StopButton />}
        <button class="icon" aria-label="Close the readings" onClick={toggle}>
          <Icon name="close" />
        </button>
      </header>
      <div class="pip-list">
        {watching.map(duck => (
          <article key={duck.id}>
            <header>
              <b>{duck.name}</b>
              <small>{duck.online ? kind(duck) : 'Offline'}</small>
              <Battery value={duck.online ? duck.health.battery?.percent : undefined} />
            </header>
            <div class="readings">
              <Readings duck={duck} />
            </div>
            {duck.games.length > 0 && <p class="pip-game">{gameNews(duck).join(' · ')}</p>}
            {hearing(duck, ducks) && <p class="pip-near">{hearing(duck, ducks)}</p>}
          </article>
        ))}
      </div>
    </section>
  )
  return {
    floating,
    active,
    toggle,
    view: floating && view ? createPortal(view, floating.document.body) : view,
  }
}
export type Pinned = ReturnType<typeof usePinned>

function DuckReadings({ duck, selected, flock }: { duck: Duck; selected: boolean; flock: Duck[] }) {
  const [open, setOpen] = useState(false)
  return (
    <details class="duck-readings" onToggle={e => setOpen(e.currentTarget.open)}>
      <summary>
        <span class="reading-name">
          {selected && (
            <span role="img" aria-label="Selected" title="Selected">
              <Icon name="check" size={14} />
            </span>
          )}
          <b>{duck.name}</b>
          <small>{duck.online ? kind(duck) : 'Offline'}</small>
          <Battery value={duck.online ? duck.health.battery?.percent : undefined} />
          <Icon name="chevron" size={15} />
        </span>
        <span class="readings">
          <Readings duck={duck} />
        </span>
      </summary>
      {open &&
        (duck.online ? (
          <Telemetry s={duck} flock={flock} />
        ) : (
          <p class="error">{duck.error || 'Waiting for a connection.'}</p>
        ))}
    </details>
  )
}

export function FlockTelemetry({ robot }: { robot: Flock }) {
  const { ducks, targets } = robot
  return (
    <section class="section flock-telemetry">
      {ducks.map(duck => (
        <DuckReadings key={duck.id} duck={duck} selected={targets.includes(duck)} flock={ducks} />
      ))}
    </section>
  )
}

export function Telemetry({ s, flock }: { s: Duck; flock: Duck[] }) {
  const info = s?.health
  const heard = neighbours(s, flock)
  const [showLoads, setShowLoads] = useState(false)
  const hasLoads = !!(s?.velocities || s?.currents_ma)
  const loads = hasLoads && showLoads
  const degrees = (v: number | undefined) => fmt(v == null ? null : (v * 180) / Math.PI, '°', 1)
  const binary = (v: boolean | null | undefined, yes: string, no: string) =>
    v == null ? '—' : v ? yes : no
  const readiness = [
    ['Board health', binary(s?.health.healthy, 'Healthy', 'Check robot')],
    ['Homing', binary(s?.readiness.homed, 'Homed', 'Pending')],
    ['Policy control', binary(s?.readiness.enabled, 'Enabled', 'Disabled')],
    ['Sit policy', binary(s?.readiness.sitting, 'Seated', 'Inactive')],
    ['Camera', binary(s?.camera, 'Fresh', 'Unavailable')],
  ]
  const joints = ['Hip yaw', 'Hip roll', 'Hip pitch', 'Knee', 'Ankle']
  const groups = [
    ['Left leg', joints, 0],
    ['Head', ['Neck pitch', 'Pitch', 'Yaw', 'Roll', 'Beak'], 5],
    ['Right leg', joints, 10],
  ] as const
  const meters = [
    ['Battery', fmt(info?.battery?.percent, '%'), fmt(info?.battery?.volts, ' V', 2)],
    ['Control loop', fmt(s?.loop?.hz, ' Hz', 1), fmt(s?.loop?.missed, ' missed')],
    ['Board', fmt(info?.cpu_temp_c, ' °C', 1), 'CPU temperature'],
    ['Motors', fmt(info?.motors?.max_c, ' °C', 1), info?.motors?.hottest || 'Highest temperature'],
  ]
  return (
    <div class="telemetry">
      <section class="section">
        <div class="section-head">
          <h2>System</h2>
          <span class="micro">{s.mode === 'sim' ? 'Simulated' : s.online ? 'Live' : 'Offline'}</span>
        </div>
        <div class="meters">
          {meters.map(([label, value, sub]) => (
            <div class="meter" key={label}>
              <span>{label}</span>
              <b>{value}</b>
              <small>{sub}</small>
            </div>
          ))}
        </div>
      </section>
      {s.mode === 'robot' && (
        <section class="section">
          <h2>Robot status</h2>
          {readiness.map(([label, value]) => (
            <div class="line" key={label}>
              <span>{label}</span>
              <b>{value}</b>
            </div>
          ))}
          {info?.reason && <p class="error">{info.reason}</p>}
        </section>
      )}
      {heard.length > 0 && (
        <section class="section">
          <div class="section-head">
            <h2>Ducks nearby</h2>
            <span class="micro">Bluetooth</span>
          </div>
          {heard.map(duck => (
            <div class="line" key={duck.id}>
              <span>
                {duck.name}
                {duck.singing && <small> · singing</small>}
              </span>
              <b title={duck.rssi == null ? undefined : duck.rssi + ' dBm'}>{duck.near}</b>
            </div>
          ))}
        </section>
      )}
      <section class="section">
        <h2>Locomotion</h2>
        <div class="line">
          <span>Policy</span>
          <b>{s?.policy || '—'}</b>
        </div>
        <div class="line">
          <span>Intent limits</span>
          <b>{s?.move?.limited_by?.join(', ') || (s?.move ? 'None' : '—')}</b>
        </div>
        {s?.move?.source && (
          <div class="line">
            <span>Last drive source</span>
            <b>{s.move.source}</b>
          </div>
        )}
        <div class="axis-row muted">
          <span>Velocity</span>
          <span>Requested</span>
          <span>Applied</span>
        </div>
        {['X · m/s', 'Y · m/s', 'Yaw · rad/s'].map((axis, i) => (
          <div class="axis-row" key={axis}>
            <span>{axis}</span>
            <b>{fmt(s?.move?.requested[i], '', 2)}</b>
            <b>{fmt(s?.move?.applied[i], '', 2)}</b>
          </div>
        ))}
      </section>
      <section class="section">
        <div class="section-head">
          <h2>{loads ? 'Velocity & load' : 'Joint angles'}</h2>
          {hasLoads ? (
            <button class="text-btn" onClick={() => setShowLoads(!loads)}>
              {loads ? 'Show angles' : 'Velocity & load'}
            </button>
          ) : (
            <span class="micro">15 axes</span>
          )}
        </div>
        <div class="axis-row muted">
          <span>Joint</span>
          <span>{loads ? 'rad/s' : 'Target'}</span>
          <span>{loads ? 'Current' : 'Measured'}</span>
        </div>
        {groups.map(([name, items, start]) => (
          <details key={name} open={start === 5}>
            <summary>
              {name}
              <Icon name="chevron" size={15} />
            </summary>
            {items.map((label, i) => {
              const index = start + i
              return (
                <div key={label} class="joint">
                  <span>{label}</span>
                  <b>{loads ? fmt(s?.velocities?.[index], '', 2) : degrees(s?.targets?.[index])}</b>
                  <b>{loads ? fmt(s?.currents_ma?.[index], ' mA') : degrees(s?.joints?.[index])}</b>
                </div>
              )
            })}
          </details>
        ))}
      </section>
    </div>
  )
}
