import { useRef } from 'preact/hooks'
import type { Look } from './AprilTags'
import { err, type Duck } from './api'
import { awayIn, type Measured } from './Depth'
import { nearness } from './distance'
import { boxesOf } from './LookFor'
import { follow, type Kept } from './steady'
import { free, type Flock } from './useFlock'

function shade(mm: number) {
  const near = nearness(mm)
  const share = near > 0.55 ? 76 + (near - 0.55) * 53 : near * 100
  return {
    background: `color-mix(in srgb, #00532f ${share.toFixed(0)}%, #e6f4ea)`,
    color: near > 0.55 ? '#fff' : '#10241a',
  }
}

export function DepthView({ duck }: { duck: Duck }) {
  const { seen, trouble } = duck.depth ?? { seen: null, trouble: null }
  const reach = (seen?.mm ?? []).filter(v => v != null)
  return (
    <div class="sense depth-view">
      {seen && (
        <div
          class="sense-picture depth"
          role="img"
          aria-label={
            reach.length
              ? `Nearest thing ${(Math.min(...reach) / 10).toFixed(0)} centimetres away`
              : 'Nothing in reach'
          }
          style={{ gridTemplateColumns: `repeat(${seen.cols}, 1fr)` }}
        >
          {seen.mm.map((mm, i) => (
            <span key={i} style={mm == null ? undefined : shade(mm)}>
              {mm == null ? '–' : (mm / 10).toFixed(0)}
            </span>
          ))}
        </div>
      )}
      <p class="sense-note">
        <span role="status">
          {trouble ||
            (!seen
              ? 'Waiting for the distance sensor…'
              : reach.length
                ? `The nearest thing is ${(Math.min(...reach) / 10).toFixed(0)} cm away`
                : 'Nothing in reach')}
        </span>
        {seen && <span>In centimetres, as the duck looks at it</span>}
      </p>
      {seen && duck.depth?.info && (
        <details class="sense-details">
          <summary>Details</summary>
          {(
            [
              ['hz', 'Pictures a second'],
              ['seq', 'Number'],
              ['t_ns', "The sensor's clock, in ns"],
            ] as const
          )
            .filter(([key]) => duck.depth?.info?.[key] != null)
            .map(([key, label]) => (
              <span key={key}>
                {label} {String(duck.depth?.info?.[key])}
              </span>
            ))}
          {duck.depth.age != null && <span>{duck.depth.age} s old</span>}
        </details>
      )}
    </div>
  )
}

/** Looks at a place in the camera picture. */
export const looker =
  (robot: Flock, notify: (text: string) => void): Look =>
  (x, y, aspect) =>
    void robot.send('aim', { x, y, aspect }, free).catch(error => notify(err(error)))

export function Sights({
  duck,
  robot,
  size,
  things = true,
  measured = null,
  notify,
}: {
  duck: Duck
  robot: Flock

  size?: [number, number]
  /** Off leaves only the marks of a game. */
  things?: boolean
  /** With this, each thing says how far away it is. */
  measured?: Measured | null
  notify: (text: string) => void
}) {
  const [w, h] = size ?? [100, 100]
  const able = free(duck)
  const { ball, laser } = duck.play
  const kept = useRef<Kept[]>([])
  const boxes = boxesOf(duck)
  kept.current = follow(kept.current, boxes, performance.now())
  function look(e: MouseEvent) {
    const svg = e.currentTarget as SVGSVGElement
    const at = new DOMPoint(e.clientX, e.clientY).matrixTransform(svg.getScreenCTM()!.inverse())
    const [x, y] = [(at.x / w) * 2 - 1, (at.y / h) * 2 - 1]
    if (Math.abs(x) > 1 || Math.abs(y) > 1) return
    const aspect = size ? w / h : svg.clientWidth / svg.clientHeight
    looker(robot, notify)(x, y, aspect)
  }
  return (
    <svg
      class={'sights ' + (able ? 'able' : '')}
      viewBox={`0 0 ${w} ${h}`}
      preserveAspectRatio={size ? 'xMidYMid meet' : 'none'}
      onClick={able ? look : undefined}
      role="img"
      aria-label={
        !size
          ? 'Practice camera'
          : boxes.length
            ? 'It sees ' + boxes.map(s => s.label).join(', ')
            : 'Nothing recognised'
      }
    >
      {size && (
        <>
          {(things ? kept.current : []).map(({ key, label, late, box: [x0, y0, x1, y1] }) => {
            const [wide, tall] = [(x1 - x0) * w, (y1 - y0) * h]
            return (
              <g
                key={key}
                class={'thing ' + (late ? 'late' : '')}
                style={{ transform: `translate(${x0 * w}px, ${y0 * h}px)` }}
              >
                <rect
                  class="sight"
                  width={wide}
                  height={tall}
                  style={{ width: wide + 'px', height: tall + 'px' }}
                />
                <text x={4} y={y0 * h < w / 40 + 6 ? w / 40 + 2 : -6} font-size={w / 40}>
                  {label + awayIn(measured, [x0, y0, x1, y1])}
                </text>
              </g>
            )
          })}
          {ball?.at && (
            <circle class="sight ball" cx={ball.at[0] * w} cy={ball.at[1] * h} r={(ball.r ?? 0.03) * w} />
          )}
          {laser?.at && (
            <circle class="sight dot" cx={laser.at[0] * w} cy={laser.at[1] * h} r={w * 0.015} />
          )}
        </>
      )}
    </svg>
  )
}
