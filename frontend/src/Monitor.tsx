import { createPortal } from 'preact/compat'
import { useEffect, useRef, useState } from 'preact/hooks'
import { fmt, type Duck } from './api'
import type { Panel } from './Controls'
import { Battery, Icon } from './icons'
import { gameNews } from './Play'
import { hearing } from './hearing'
import { mood } from './mood'
import { StopButton } from './StopButton'
import type { Flock } from './useFlock'

type PictureInPicture = {
  requestWindow: (options: { width: number; height: number }) => Promise<Window>
}

export function Readings({ duck }: { duck: Duck }) {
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

export function Monitor({
  robot,
  dark,
  panel,
  reveal,
  notify,
}: {
  robot: Flock
  dark: boolean
  panel: Panel | null
  reveal: (panel: Panel | null) => void
  notify: (text: string) => void
}) {
  const { ducks, focus } = robot
  const watching = focus ? [focus] : ducks
  const [floating, setFloating] = useState<Window | null>(null)
  const [inline, setInline] = useState(false)
  const button = useRef<HTMLButtonElement>(null)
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
      button.current?.focus()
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
      if (!button.current) return win.close()
      win.document.title = 'Duck telemetry'
      win.document.head.append(style)
      setFloating(win)
    } catch {
      setInline(true)
      notify('The browser couldn’t open a separate window. Telemetry is pinned here.')
    }
  }

  const title = active ? 'Close picture-in-picture' : 'Open telemetry in picture-in-picture'
  const monitor = active && (
    <section class="pip" aria-label="Duck telemetry">
      <header>
        <b>Telemetry</b>
        {floating && <StopButton />}
        <button class="icon" aria-label="Close telemetry window" onClick={toggle}>
          <Icon name="close" />
        </button>
      </header>
      <div class="pip-list">
        {watching.map(duck => (
          <article key={duck.id}>
            <header>
              <b>{duck.name}</b>
              <small>{!duck.online ? 'Offline' : duck.mode === 'sim' ? 'Simulation' : 'Live'}</small>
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
  return (
    <div class={'monitor' + (!focus ? ' flock-monitor' : '')} role="region" aria-label="Telemetry summary">
      <span hidden id="telemetry-action">
        {panel === 'Telemetry' ? 'Hide telemetry' : 'Show telemetry'}
      </span>
      <button
        class="readings"
        aria-labelledby="telemetry-action telemetry-values"
        id="telemetry-values"
        aria-controls="robot-panel"
        aria-expanded={panel === 'Telemetry'}
        title="Telemetry and recordings"
        onClick={() => reveal(panel === 'Telemetry' ? null : 'Telemetry')}
      >
        {focus ? (
          <Readings duck={focus} />
        ) : (
          <span>
            <Icon name="grid" size={16} />
            {robot.targets.length}/{ducks.length} selected
            <Icon name="chevron" size={14} rotate={panel === 'Telemetry' ? 180 : 0} />
          </span>
        )}
      </button>
      <button
        class="pip-toggle"
        ref={button}
        title={title}
        aria-label={'PiP · ' + title}
        aria-pressed={active}
        onClick={toggle}
      >
        <Icon name="pip" size={18} /> PiP
      </button>
      {floating ? createPortal(monitor, floating.document.body) : monitor}
    </div>
  )
}
