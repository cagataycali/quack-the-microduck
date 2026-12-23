import { useEffect, useState } from 'preact/hooks'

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

/** Whether something is true of this screen now, such as that people touch it. */
export function useMedia(query: string) {
  const [on, setOn] = useState(() => matchMedia(query).matches)
  useEffect(() => {
    const list = matchMedia(query)
    const change = () => setOn(list.matches)
    change()
    list.addEventListener('change', change)
    return () => list.removeEventListener('change', change)
  }, [query])
  return on
}
