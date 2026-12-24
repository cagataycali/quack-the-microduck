import type { Duck } from './api'
import { metres } from './map'
import { nearness } from './Senses'

const away = (mm: number) => metres(mm / 1000)

/** The nearest thing, in a few words. */
export function nearest(depth: Duck['depth']) {
  const { seen, trouble } = depth ?? { seen: null, trouble: null }
  if (trouble) return trouble
  if (!seen) return 'Measuring…'
  const reach = seen.mm.filter(mm => mm != null)
  return reach.length ? `Nearest ${away(Math.min(...reach))}` : 'Nothing in reach'
}

/** What the distance sensor hits, drawn where it is in the camera picture: the nearer, the larger and brighter. */
export function LidarDots({ duck, size: [w, h] }: { duck: Duck; size: [number, number] }) {
  const seen = duck.depth?.seen
  if (!seen?.at) return null
  const hits = seen.mm.flatMap((mm, i) => {
    const at = seen.at?.[i]
    return mm == null || !at ? [] : [{ i, mm, x: at[0] * w, y: at[1] * h }]
  })
  if (!hits.length) return null
  const first = hits.reduce((a, b) => (b.mm < a.mm ? b : a))
  return (
    <svg
      class="lidar"
      viewBox={`0 0 ${w} ${h}`}
      preserveAspectRatio="xMidYMid meet"
      role="img"
      aria-label={`Lidar: the nearest thing in the picture is ${away(first.mm)} away`}
    >
      {hits.map(({ i, mm, x, y }) => {
        const near = nearness(mm)
        return (
          <circle
            key={i}
            r={w * (0.005 + 0.012 * near)}
            style={{ transform: `translate(${x}px, ${y}px)`, fillOpacity: 0.35 + 0.6 * near }}
          />
        )
      })}
      <text
        x={Math.min(w * 0.92, Math.max(w * 0.08, first.x))}
        y={first.y < h * 0.12 ? first.y + w * 0.05 : first.y - w * 0.025}
        font-size={w / 36}
      >
        {away(first.mm)}
      </text>
    </svg>
  )
}

export function LidarRow({
  duck,
  on,
  change,
  numbers,
}: {
  duck: Duck
  on: boolean
  change: (on: boolean) => void
  numbers: () => void
}) {
  return (
    <div class="tag-row lidar-row">
      <button aria-pressed={on} title="How far away things are" onClick={() => change(!on)}>
        Lidar
      </button>
      {on && (
        <>
          <span role="status">{nearest(duck.depth)}</span>
          <button title="All distances as numbers" onClick={numbers}>
            Numbers
          </button>
        </>
      )}
    </div>
  )
}
