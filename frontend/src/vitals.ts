import type { Duck } from './api'

// Where the firmware counts a motor as hot (HOT_C in its vetbook.rs), ten degrees before the motor shuts down.
const HOT = 60

export type Vital = { label: string; value: string; warn: boolean }

/** How the body is doing, in the few numbers worth seeing all the time. What the duck does not say is left out. */
export function vitals({ health, loop }: Pick<Duck, 'health' | 'loop'>): Vital[] {
  const { motors, cpu_temp_c, cpu_throttle } = health
  const all: [string, number | null | undefined, string, boolean][] = [
    ['Motors', motors?.max_c, '°C', (motors?.max_c ?? 0) >= HOT],
    ['Board', cpu_temp_c, '°C', !!cpu_throttle?.level],
    ['Loop', loop?.hz, 'Hz', false],
  ]
  return all.flatMap(([label, value, unit, warn]) =>
    value == null ? [] : [{ label, value: `${Math.round(value)} ${unit}`, warn }],
  )
}
