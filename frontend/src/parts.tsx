import type { ComponentChildren } from 'preact'
import { Icon, type IconName } from './icons'

export function Panel({
  icon,
  title,
  status = '',
  tone = '',
  onOpen,
  children,
}: {
  icon: IconName
  title: string
  status?: string
  tone?: '' | 'on' | 'warn'
  onOpen?: (open: boolean) => void
  children: ComponentChildren
}) {
  return (
    <details class="agent-card" name="cards" onToggle={e => onOpen?.(e.currentTarget.open)}>
      <summary>
        <span class="event-icon">
          <Icon name={icon} size={17} />
        </span>
        <b>{title}</b>
        <span class={'agent-status ' + tone}>{status}</span>
        <Icon name="chevron" size={15} />
      </summary>
      <div class="agent-body">{children}</div>
    </details>
  )
}

export function Switch({
  label,
  on,
  disabled,
  change,
}: {
  label: string
  on: boolean
  disabled?: boolean
  change: (on: boolean) => void
}) {
  return (
    <label class="switch">
      {label}
      <input
        type="checkbox"
        role="switch"
        checked={on}
        disabled={disabled}
        onChange={e => {
          e.currentTarget.checked = on
          change(!on)
        }}
      />
    </label>
  )
}
