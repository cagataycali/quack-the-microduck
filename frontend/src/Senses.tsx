import { useEffect, useRef, useState } from 'preact/hooks'
import { err, tell, type Duck, type Grid } from './api'
import { free, type Flock } from './useFlock'

const lost: Record<string, string> = {
  boot: 'It has not recognised the room yet',
  carried: 'Someone carried it',
  bumped: 'It was bumped',
  sat: 'It just stood up',
  fell: 'It fell',
  contradiction: 'The room looks different',
}

function frame({ cells, width, height }: Grid) {
  let [left, right, low, high] = [width, -1, height, -1]
  for (let at = 0; at < cells.length; at++) {
    if (cells[at] === '?') continue
    const x = at % width
    const y = (at - x) / width
    left = Math.min(left, x)
    right = Math.max(right, x)
    low = Math.min(low, y)
    high = Math.max(high, y)
  }
  if (right < 0) return { left: 0, low: 0, wide: width, tall: height }
  return { left: left - 3, low: low - 3, wide: right - left + 7, tall: high - low + 7 }
}

export function MapView({
  duck,
  grid,
  notify,
  go,
  wander,
}: {
  duck: Duck
  grid: Grid | undefined
  notify: (text: string) => void
  go?: (x: number, y: number) => void
  wander?: (on: boolean) => void
}) {
  const canvas = useRef<HTMLCanvasElement>(null)
  const drawing = useRef<SVGSVGElement>(null)
  const { seen, trouble } = duck.map ?? { seen: null, trouble: null }
  const [busy, setBusy] = useState(false)
  const area = grid && frame(grid)
  useEffect(() => {
    const ctx = canvas.current?.getContext('2d')
    if (!ctx || !grid || !area) return
    ctx.canvas.width = area.wide
    ctx.canvas.height = area.tall
    const style = getComputedStyle(ctx.canvas)
    const fill: Record<string, string> = {
      '.': style.getPropertyValue('--mint'),
      '#': style.getPropertyValue('--ink'),
    }
    for (let at = 0; at < grid.cells.length; at++) {
      const color = fill[grid.cells[at]]
      if (!color) continue
      const x = at % grid.width
      const y = (at - x) / grid.width
      ctx.fillStyle = color
      ctx.fillRect(x - area.left, area.tall - 1 - (y - area.low), 1, 1)
    }
  }, [grid, document.documentElement.dataset.theme])
  async function forget() {
    if (!confirm(`Forget the map? ${duck.name} starts a new one where it stands.`)) return
    setBusy(true)
    try {
      await tell(duck.id, 'map.wipe')
      notify('The map starts again')
    } catch (e) {
      notify(err(e))
    } finally {
      setBusy(false)
    }
  }
  const stops = seen?.keyframes ?? grid?.keyframes.length ?? 0
  const pose = trouble ? null : (seen?.pose ?? (seen?.lost ? null : grid?.pose))
  const status = trouble
    ? trouble
    : !seen || !grid
      ? 'Waiting for the map'
      : seen.lost
        ? 'Lost. ' + (lost[seen.lost] ?? 'Let it look around')
        : seen.collecting
          ? 'Looking around'
          : stops === 1
            ? '1 stop'
            : stops + ' stops'
  const spot = (x: number, y: number) =>
    [
      (x - grid!.origin[0]) / grid!.res_m - area!.left,
      area!.tall - ((y - grid!.origin[1]) / grid!.res_m - area!.low),
    ] as const
  const metre = grid ? 1 / grid.res_m : 0
  const places = duck.map?.places ?? []
  const route = duck.map?.route ?? []
  const things = duck.map?.sightings ?? []
  function pick(event: MouseEvent) {
    const svg = drawing.current
    const matrix = svg?.getScreenCTM()
    if (!go || !svg || !matrix || !grid || !area) return
    const at = new DOMPoint(event.clientX, event.clientY).matrixTransform(matrix.inverse())
    const x = grid.origin[0] + (at.x + area.left) * grid.res_m
    const y = grid.origin[1] + (area.tall - at.y + area.low) * grid.res_m
    if (confirm(`Send ${duck.name} to x ${x.toFixed(2)} m, y ${y.toFixed(2)} m?`)) go(x, y)
  }
  return (
    <div class="sense map-view">
      {grid && area && (
        <div class="sense-picture">
          <canvas ref={canvas} role="img" aria-label={`Map with ${stops} stops`} />
          <svg
            ref={drawing}
            viewBox={`0 0 ${area.wide} ${area.tall}`}
            aria-hidden="true"
            class={go ? 'map-go' : undefined}
            onClick={pick}
          >
            {grid.keyframes.map((stop, i) => {
              const [x, y] = spot(stop.x, stop.y)
              return <circle class="map-stop" key={i} cx={x} cy={y} r={metre * 0.035} />
            })}
            {route.length > 1 && (
              <polyline class="map-route" points={route.map(([x, y]) => spot(x, y).join(',')).join(' ')} />
            )}
            {things.map((thing, i) => {
              const [x, y] = spot(thing.x, thing.y)
              const r = metre * 0.06
              return (
                <g class="map-seen" key={i}>
                  <path d={`M${x} ${y - r}l${r * 0.9} ${r * 1.5}h${-r * 1.8}Z`} />
                  <text x={x + metre * 0.08} y={y + metre * 0.14} font-size={metre * 0.13}>
                    {thing.label}
                  </text>
                </g>
              )
            })}
            {places.map(place => {
              const [x, y] = spot(place.x, place.y)
              return (
                <g class="map-place" key={place.name}>
                  <circle cx={x} cy={y} r={metre * 0.05} />
                  <text x={x + metre * 0.08} y={y - metre * 0.06} font-size={metre * 0.16}>
                    {place.name}
                  </text>
                </g>
              )
            })}
            {pose && (
              <g
                class="map-duck"
                transform={`translate(${spot(pose.x, pose.y).join(' ')}) rotate(${(-pose.yaw * 180) / Math.PI}) scale(${metre})`}
              >
                <path d="M.15 0-.09.1-.05 0-.09-.1Z" />
              </g>
            )}
            <path class="map-scale" d={`M1 ${area.tall - 1}h${metre}`} />
          </svg>
        </div>
      )}
      <p class="sense-note">
        <span role="status">{status}</span>
        {grid && !trouble && <span>The line is 1 m long</span>}
        {grid && !trouble && go && <span>Click the map to send {duck.name} there</span>}
        {duck.map?.info && (
          <span>
            {['loops', 'relocalizations', 'island_keyframes', 'saved_at']
              .filter(k => duck.map?.info?.[k] != null)
              .map(k =>
                // saved_at is in Unix seconds: show it as a clock time.
                k === 'saved_at'
                  ? 'saved at ' +
                    new Date(Number(duck.map?.info?.[k]) * 1000).toLocaleTimeString([], {
                      hour: '2-digit',
                      minute: '2-digit',
                    })
                  : k.replaceAll('_', ' ') + ' ' + String(duck.map?.info?.[k]),
              )
              .join(' · ')}
          </span>
        )}
        {(duck.map?.age ?? 0) >= 5 && <span>{Math.round(duck.map!.age!)}s ago</span>}
        {wander &&
          (duck.games.includes('solo') ? (
            <button class="text-btn" onClick={() => wander(false)}>
              Stop wandering
            </button>
          ) : (
            <button
              class="text-btn"
              disabled={!duck.online}
              onClick={() =>
                confirm(
                  `${duck.name} will roam and map the room without you until you stop it. Is the floor clear, with no stairs or edges?`,
                ) && wander(true)
              }
            >
              Wander
            </button>
          ))}
        {stops > 0 && (
          <button class="text-btn" disabled={busy} onClick={() => void forget()}>
            Forget map
          </button>
        )}
      </p>
    </div>
  )
}

function shade(mm: number) {
  const near = 1 - Math.min(1, Math.max(0, (mm - 80) / 2400)) ** 0.6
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
    <div class="sense">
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
          {duck.depth?.info && (
            <span>
              {['hz', 'seq', 't_ns']
                .filter(k => duck.depth?.info?.[k] != null)
                .map(k => k + ' ' + String(duck.depth?.info?.[k]))
                .join(' · ')}{' '}
            </span>
          )}
          {duck.depth?.age != null && <span>{duck.depth.age}s ago · </span>}
          {trouble ||
            (!seen
              ? 'Waiting for the depth sensor'
              : reach.length
                ? `Nearest ${(Math.min(...reach) / 10).toFixed(0)} cm`
                : 'Nothing in reach')}
        </span>
        {seen && <span>Centimetres, as the duck sees it</span>}
      </p>
    </div>
  )
}

export function Sights({
  duck,
  robot,
  size,
  notify,
}: {
  duck: Duck
  robot: Flock

  size?: [number, number]
  notify: (text: string) => void
}) {
  const [w, h] = size ?? [100, 100]
  const able = free(duck)
  const { ball, laser } = duck.play
  function look(e: MouseEvent) {
    const svg = e.currentTarget as SVGSVGElement
    const at = new DOMPoint(e.clientX, e.clientY).matrixTransform(svg.getScreenCTM()!.inverse())
    const [x, y] = [(at.x / w) * 2 - 1, (at.y / h) * 2 - 1]
    if (Math.abs(x) > 1 || Math.abs(y) > 1) return
    const aspect = size ? w / h : svg.clientWidth / svg.clientHeight
    void robot.send('aim', { x, y, aspect }, free).catch(error => notify(err(error)))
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
          : duck.sees.length
            ? 'It sees ' + duck.sees.map(s => s.label).join(', ')
            : 'Nothing recognised'
      }
    >
      {size && (
        <>
          {duck.sees.map(({ label, box: [x0, y0, x1, y1], score }, i) => (
            <g key={i}>
              <rect class="sight" x={x0 * w} y={y0 * h} width={(x1 - x0) * w} height={(y1 - y0) * h} />
              <text x={x0 * w + 4} y={Math.max(16, y0 * h - 6)} font-size={w / 40}>
                {label} {(score * 100).toFixed(0)}%
              </text>
            </g>
          ))}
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
