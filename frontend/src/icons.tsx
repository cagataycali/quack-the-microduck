const paths = {
  menu: 'M4 7h16M4 12h16M4 17h16',
  ball: 'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0ZM12 7.5l4.4 3.3-1.7 5H9.3l-1.7-5ZM12 7.5V4L9 2.6m3 1.4 3-1.4m1.4 8.2 3.4-1.1.3-3.6m-.3 3.6 2.1 2.7m-7.2 3.4 2 2.9 3.3-.6m-3.3.6-1.5 2.7m-5.9-5.6-2 2.9-3.3-.6m3.3.6 1.5 2.7m-1.2-10.6-3.4-1.1-.3-3.6m.3 3.6-2.1 2.7',
  laser:
    'M12 2v4m0 12v4M2 12h4m12 0h4M20 12a8 8 0 1 1-16 0 8 8 0 0 1 16 0Zm-6 0a2 2 0 1 1-4 0 2 2 0 0 1 4 0Z',
  solo: 'M21 17a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM3 6a3 3 0 1 1 6 0 3 3 0 0 1-6 0Zm6 0h7a3 3 0 1 1 0 6H7a3 3 0 1 0 0 6h6',
  pip: 'M4 4h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2ZM12 11h7v6h-7z',
  dataset: 'M4 6c0-4 16-4 16 0s-16 4-16 0Zm0 0v12c0 4 16 4 16 0V6M4 12c0 4 16 4 16 0',
  gamepad:
    'M7.6 5h8.8c2 0 3.2 1 3.7 3.2l1.7 8.1a2.55 2.55 0 0 1-4.2 2.5L14.5 16h-5l-3.1 2.8a2.55 2.55 0 0 1-4.2-2.5l1.7-8.1C4.4 6 5.6 5 7.6 5ZM6.5 10.5h4m-2-2v4m6-1h.1m2.3-2.3h.1',
  pulse: 'M2 12h5l3-8 4 16 3-8h5',
  sliders:
    'M3 7h3m5 0h10M3 17h10m5 0h3M11 7a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0ZM18 17a2.5 2.5 0 1 1-5 0 2.5 2.5 0 1 1 5 0Z',
  settings:
    'M9 4l.6-2h4.8l.6 2 2.1 1.2 2.1-.45 2.4 4.15-1.6 1.5v3.2l1.6 1.5-2.4 4.15-2.1-.45L15 20l-.6 2H9.6L9 20l-2.1-1.2-2.1.45-2.4-4.15L4 13.6v-3.2L2.4 8.9l2.4-4.15 2.1.45L9 4Zm6.5 8a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0Z',
  moon: 'M20.9 14.3A9.2 9.2 0 0 1 9.7 3.1 9.2 9.2 0 1 0 20.9 14.3Z',
  sun: 'M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0ZM12 2v2m0 16v2M2 12h2m16 0h2M5 5l1.4 1.4m11.2 11.2L19 19M5 19l1.4-1.4M17.6 6.4 19 5',
  lock: 'M6 10h12a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2ZM7 10V7a5 5 0 1 1 10 0v3m-5 5v2',
  key: 'M14.5 14.5a6.2 6.2 0 1 0-5-5L2 17v5h5v-3h3v-3h3l1.5-1.5ZM17 7h.1',
  cube: 'M12 2 21 7v10l-9 5-9-5V7l9-5ZM3 7l9 5 9-5m-9 5v10M7.5 4.5l9 5',
  camera: 'M4 5h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Zm12 5 6-3v10l-6-3',
  capture:
    'M3 7h4l2-3h6l2 3h4a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1Zm13 6a4 4 0 1 1-8 0 4 4 0 1 1 8 0Z',
  pause: 'M8 5v14m8-14v14',
  up: 'M12 20V4m-7 7 7-7 7 7',
  turn: 'M4 4v7h7M4 11a8 8 0 1 1 2.2 7.5',
  reset: 'M12 2v5m0 10v5M2 12h5m10 0h5m-2 0a8 8 0 1 1-16 0 8 8 0 1 1 16 0ZM12 12h.01',
  plus: 'M4 12h16M12 4v16',
  minus: 'M4 12h16',
  expand: 'M3 9V3h6m6 0h6v6m0 6v6h-6m-6 0H3v-6',
  collapse: 'M9 3v6H3m18 0h-6V3m0 18v-6h6M3 15h6v6',
  clock: 'M3 4v5h5M3.3 9A9 9 0 1 1 3 15m9-8v5l3 2',
  close: 'M5 5l14 14M5 19 19 5',
  chevron: 'm6 9 6 6 6-6',
  keyboard:
    'M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Zm2 4h.1m3.9 0h.1m3.9 0h.1m3.9 0h.1M6 12h.1m3.9 0h.1m3.9 0h.1m3.9 0h.1M9 15h6',
  thermometer: 'M9 14V5a3 3 0 0 1 6 0v9a4.6 4.6 0 1 1-6 0Zm3-5v9m6-12h2m-2 4h1',
  chip: 'M6 5h12a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1Zm3 4h6v6H9zM9 2v3m6-3v3M9 19v3m6-3v3M2 9h3m-3 6h3m14-6h3m-3 6h3',
  face: 'M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0Zm-12-2v1m6-1v1m-6 3q3 3.5 6 0',
  audio: 'M3 10v4m4-7v10m5-14v18m5-14v10m4-7v4',
  volume: 'M3 9h4l5-4v14l-5-4H3zM16 8q4 4 0 8m3-11q6 7 0 14',
  mute: 'M3 9h4l5-4v14l-5-4H3zM17 10l5 5m-5 0 5-5',
  orbit:
    'M20 10c1.3 1 2 2.2 2 3.4 0 3.7-5.3 6.6-11 6.6M4 17c-1.3-1-2-2.3-2-3.6C2 9.9 6.7 7 13 7m-3-3 3 3-3 3M14 17l-3 3 3 3',
  spark: 'M10 3c0 6-2 9-8 9 6 0 8 3 8 9 0-6 2-9 8-9-6 0-8-3-8-9ZM19 2v6m-3-3h6',
  check: 'm4 12 5 5L20 6',
  alert: 'M12 7v6m0 4h.1M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0Z',
  speed: 'M5.6 18.4a9 9 0 1 1 12.8 0M12 13l4-4.5',
  sit: 'M6 6h10l-3 5h-3l-3 5h9m-9 3h11m-8-8 5 5M6 6V3h10v3',
  eye: 'M2 12S6 5 12 5s10 7 10 7-4 7-10 7S2 12 2 12Zm13 0a3 3 0 1 1-6 0 3 3 0 1 1 6 0Z',
  chat: 'M4 4h16a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H9l-6 4V5a1 1 0 0 1 1-1Zm3 6h10M7 14h6',
  mic: 'M12 3a3 3 0 0 1 3 3v6a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3ZM5 11v1a7 7 0 0 0 14 0v-1m-7 8v3',
  send: 'M21 3 3 10l7 3 3 7 8-17ZM10 13l5-5',
  bulb: 'M9 18h6m-5 3h4M12 3a6 6 0 0 0-3.5 10.9c.5.4.8 1 .8 1.6h5.4c0-.6.3-1.2.8-1.6A6 6 0 0 0 12 3Z',
  note: 'M6 3h9l4 4v13a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Zm3 8h6m-6 4h6',
  agents: 'M6 8h12a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2Zm6-5v5m-3 5v2m6-2v2',
  download: 'M12 3v12m-5-5 5 5 5-5M4 16v4h16v-4',
  friends:
    'M12.5 8a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0ZM2.5 20c0-4 2.7-6.5 6.5-6.5s6.5 2.5 6.5 6.5M16 4.8a3.5 3.5 0 0 1 0 6.4m2 2.8c2.2.9 3.5 3 3.5 6',
  search: 'M17 10.5a6.5 6.5 0 1 1-13 0 6.5 6.5 0 1 1 13 0ZM15.5 15.5 21 21',
  pin: 'M12 21.5S5 15.4 5 10a7 7 0 0 1 14 0c0 5.4-7 11.5-7 11.5Zm0-9a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5Z',
  map: 'M3 6l6-3 6 3 6-3v15l-6 3-6-3-6 3V6Zm6-3v15m6-12v15',
  depth: 'M3 3v18h18M7 16V9m5 7V5m5 11v-4',
  heart:
    'M12 20.5C6 16.5 3 13 3 9.2 3 6.5 5 4.5 7.5 4.5c2 0 3.6 1.1 4.5 3 .9-1.9 2.5-3 4.5-3C19 4.5 21 6.5 21 9.2c0 3.8-3 7.3-9 11.3Z',
  power: 'M12 3v9M6.6 6.6a8 8 0 1 0 10.8 0',
  bluetooth: 'M6 7l12 10-6 5V2l6 5L6 17',
  phone: 'M8 2h8a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2Zm3 16h2',
  wifi: 'M2 9q10-9 20 0M5.5 13q6.5-5.5 13 0M9 16.8q3-2.5 6 0M12 20h.01',
  bookmark: 'M5 4a1 1 0 0 1 1-1h12a1 1 0 0 1 1 1v17l-7-5-7 5z',
  book: 'M5 3h12a2 2 0 0 1 2 2v16H7a2 2 0 0 1-2-2V3Zm0 14.5h14M9 7.5h6',
  tag: 'M3 3h9l9 9-9 9-9-9V3Zm4.5 4.5h.01',
  user: 'M16 8a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM4 21c0-4.5 3.5-7 8-7s8 2.5 8 7',
  grid: 'M3 3h7v7H3zM14 3h7v7h-7zM3 14h7v7H3zM14 14h7v7h-7z',
}
export type IconName = keyof typeof paths
export function Icon({
  name,
  size = 18,
  rotate = 0,
  flip = false,
}: {
  name: IconName
  size?: number
  rotate?: number
  flip?: boolean
}) {
  return (
    <svg
      aria-hidden="true"
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.8"
      stroke-linecap="round"
      stroke-linejoin="round"
      style={{ transform: 'rotate(' + rotate + 'deg) scaleX(' + (flip ? -1 : 1) + ')' }}
    >
      <path d={paths[name]} />
    </svg>
  )
}

export function Battery({ value }: { value: number | undefined }) {
  return (
    <span class="battery">
      <svg width="25" height="16" viewBox="0 0 25 16" fill="none" role="img" aria-label="Battery">
        <rect x="1" y="2.5" width="20.5" height="11" rx="2.5" stroke="currentColor" stroke-width="1.5" />
        <path d="M23.5 6v4" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" />
        <rect
          x="3"
          y="4.5"
          height="7"
          rx="1"
          width={16.5 * Math.max(0, Math.min(1, (value || 0) / 100))}
          fill={value && value < 20 ? 'var(--amber)' : 'var(--green)'}
        />
      </svg>
      {value == null ? '—' : Math.round(value) + '%'}
    </span>
  )
}

export function Face({ name, size = 36 }: { name: string; size?: number }) {
  const tilt =
    name === 'curious' || name === 'defiant' ? -13 : ['sad', 'devastated', 'mock'].includes(name) ? 11 : 0
  const open = ['excited', 'laugh', 'mock', 'angry', 'devastated'].includes(name)
  const eye = ['laugh', 'yes', 'yes_fast', 'excited'].includes(name)
    ? 'happy'
    : ['no', 'impatient', 'mmh'].includes(name)
      ? 'closed'
      : ['sad', 'devastated'].includes(name)
        ? 'sad'
        : ['angry', 'defiant'].includes(name)
          ? 'angry'
          : 'normal'
  return (
    <svg class="face" width={size} height={size * 0.83} viewBox="0 0 42 35" aria-hidden="true">
      <g
        transform={'rotate(' + tilt + ' 21 18)'}
        stroke="var(--face-ink)"
        stroke-width="1.65"
        stroke-linejoin="round"
        stroke-linecap="round"
      >
        <path fill="var(--face-shell)" d="M5 20v-2C5 9 10 5 19 5h4c9 0 14 4 14 13v2Z" />
        <path fill="#404348" d="M10 20c0-8 4-12 11-12s11 4 11 12Z" />
        <circle cx="21" cy="14.4" r="5.4" fill="#ffb31c" stroke="none" />
        {eye === 'happy' ? (
          <path d="M18 15q3-6 6 0" fill="none" />
        ) : eye === 'closed' ? (
          <path d="M18 14.5h6" />
        ) : eye === 'sad' ? (
          <path d="M18 13q3 5 6 0" fill="none" />
        ) : eye === 'angry' ? (
          <path d="m18 12 5 3-5 2" fill="none" />
        ) : (
          <>
            <circle cx={name === 'curious' ? 22.4 : 21} cy="14.4" r="3.4" stroke="none" fill="#121518" />
            <circle cx="22.5" cy="13" r="1.15" stroke="none" fill="#fff" />
          </>
        )}
        {open && <path fill="#4b2b1a" d="M6 20h30l-2 7H8z" />}
        <path fill="#ffa51b" d="M4 20H38v3H4z" />
        <path fill="#ff9624" d={open ? 'M6 27h30l-3 3H9z' : 'M5 23h32l-3 4H8Z'} />
      </g>
      {name === 'curious' && (
        <path
          stroke="currentColor"
          stroke-width="1.9"
          fill="none"
          stroke-linecap="round"
          d="M34 5q1-4 4-2t-1 5v1m0 3h.01"
        />
      )}
      {['excited', 'yes_fast', 'impatient'].includes(name) && (
        <path
          stroke="#ec9800"
          fill="none"
          stroke-width="2"
          stroke-linecap="round"
          d="M4 10 1 8m6-1L5 3m33 7 3-2m-6-1 2-4"
        />
      )}
      {['sad', 'devastated'].includes(name) && <path fill="#57afea" d="M36 17c-8 8 1 9 1 4z" />}
      {name === 'no' && (
        <path
          stroke="currentColor"
          fill="none"
          stroke-width="1.6"
          stroke-linecap="round"
          d="M3 11q-4 6-1 9m37-9q4 6 1 9"
        />
      )}
    </svg>
  )
}
