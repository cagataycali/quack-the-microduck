import { useEffect, useMemo, useRef, useState } from 'preact/hooks'
import { Icon } from './icons'
import { metres } from './map'
import type { Named } from './mention'
import { apart } from './steady'
import './apriltags.css'

export type Point = [number, number]
type Tag = {
  id: number
  corners_px: Point[]
  center_px: Point
  /** The tips of the arrows X, Y and Z. Older runs and cameras without a calibrated lens have none. */
  axes_px?: Point[] | null
  /** What the tag stands for, and how far it is from the camera. Only for tags of the printed set. */
  name?: string | null
  distance_m?: number | null
  /** When it was measured, and whether that was in an earlier picture than the one on screen. */
  at?: number
  late?: boolean
}
export type Reading = {
  size: Point
  tags: Tag[]
  issue: 'incomplete' | 'duplicate' | 'layout' | null
  lens_corrected: boolean
  lane: {
    bar_px: Point[]
    center_px: Point
    bar_camera_mm: [number, number, number] | null
    fit_mm: number
    held_out_mm: number
    image_to_lane: number[][]
    camera_matrix: number[][] | null
    distortion: number[] | null
  } | null
}

function Arrow({ from, to, name, font }: { from: Point; to: Point; name: string; font: number }) {
  const long = apart(from, to)
  if (long < 1) return null
  const [x, y] = [(to[0] - from[0]) / long, (to[1] - from[1]) / long]
  const head = Math.min(long / 2, font / 2)
  const wing = (side: number) =>
    `${to[0] - head * (x + side * y * 0.6)},${to[1] - head * (y - side * x * 0.6)}`
  const path = `M${from}L${to}M${wing(1)}L${to}L${wing(-1)}`
  return (
    <g class={'axis-' + name.toLowerCase()} aria-hidden="true">
      <path class="casing" d={path} />
      <path d={path} />
      <text x={to[0] + x * font * 0.6} y={to[1] + y * font * 0.6 + font * 0.28} font-size={font * 0.8}>
        {name}
      </text>
    </g>
  )
}

/** Where the number and name of each tag go: below it, and further down when another one is there already. */
function labels(tags: Tag[], font: number, w: number, h: number, distances: boolean) {
  const taken: { x: number; y: number; half: number }[] = []
  return tags.map(({ id, name, corners_px, center_px, distance_m }) => {
    const called = name ? `${id} ${name}` : String(id)
    const text = called + (distances && distance_m ? ' · ' + metres(distance_m) : '')
    const ys = corners_px.map(p => p[1])
    const half = text.length * font * 0.29
    const x = Math.max(half, Math.min(w - half, center_px[0]))
    let y = Math.max(...ys) + font * 1.1
    if (y > h - 2) y = Math.max(font, Math.min(...ys) - font * 0.4)
    while (taken.some(l => Math.abs(l.y - y) < font && Math.abs(l.x - x) < l.half + half)) y += font * 1.1
    taken.push({ x, y, half })
    return { called, text, x, y, half, below: y > center_px[1] }
  })
}

/** How large a tag's name is, in pixels of the picture. On a small screen it is still to be read. */
const lettering = ([w, h]: Point, scale: number) => Math.max(Math.min(w, h) / 32, 10 / scale)

/** What the tags with their arrows and names cover, as left, top, right and bottom. */
export function covered({ tags, size }: Reading, scale: number) {
  const font = lettering(size, scale)
  const [w, h] = size
  return labels(tags, font, w, h, true).map(({ x, y, half }, i) => {
    const [xs, ys] = [0, 1].map(k => [...tags[i].corners_px, ...(tags[i].axes_px ?? [])].map(p => p[k]))
    return [
      Math.min(x - half, ...xs),
      Math.min(y - font, ...ys),
      Math.max(x + half, ...xs),
      Math.max(y + font * 0.3, ...ys),
    ]
  })
}

/** What pressing a tag does. */
export type Picks = { has: (tag: Named) => boolean; toggle: (tag: Named) => void }

/** Turns the head to a place in the picture: from -1 to 1, left to right and top to bottom, with the picture's shape. */
export type Look = (x: number, y: number, aspect: number) => void

/** How many pixels of the screen one of the picture has. */
export function useScale() {
  const ref = useRef<SVGSVGElement>(null)
  const [scale, set] = useState(1)
  useEffect(() => {
    const svg = ref.current!
    const seen = new ResizeObserver(() => set(svg.getScreenCTM()?.a || 1))
    seen.observe(svg)
    return () => seen.disconnect()
  }, [])
  return { ref, scale }
}

/** A press on something drawn, by hand or with the keyboard. */
const press = (act: () => void) => ({
  role: 'button' as const,
  // In a drawing the browser knows it only in small letters.
  tabindex: 0,
  onClick: act,
  onKeyDown: (e: KeyboardEvent) => {
    if (e.key !== 'Enter' && e.key !== ' ') return
    e.preventDefault()
    act()
  },
})

export function TagOverlay({
  reading,
  picks,
  look,
  distances = false,
}: {
  reading: Reading
  picks?: Picks
  look?: Look
  distances?: boolean
}) {
  const {
    tags,
    size: [w, h],
    lane,
  } = reading
  const { ref, scale } = useScale()
  const font = lettering([w, h], scale)
  const places = labels(tags, font, w, h, distances)
  // The button is for a finger too, however small the picture is on the screen.
  const [wide, high] = [58 / scale, 28 / scale]
  return (
    // A pixel's coordinates are those of its middle.
    <svg ref={ref} class="tag-overlay" viewBox={`-0.5 -0.5 ${w} ${h}`} aria-hidden={!picks && !look}>
      {lane && (
        <g class="tag-bar">
          <polygon points={lane.bar_px.join(' ')} />
          <circle cx={lane.center_px[0]} cy={lane.center_px[1]} r={font / 5} />
        </g>
      )}
      {tags.map((tag, i) => {
        const { id, corners_px, center_px, axes_px, distance_m, late } = tag
        const { called, text, x, y, below } = places[i]
        const top = Math.max(0, Math.min(h - high, below ? y + font * 0.4 : y - font - high))
        const left = Math.max(0, Math.min(w - wide, center_px[0] - wide / 2))
        const picked = !!picks?.has(tag)
        return (
          <g
            key={id + '-' + tags.slice(0, i).filter(tag => tag.id === id).length}
            class={'tag-mark ' + (late ? 'late ' : '') + (picked ? 'picked' : '')}
          >
            <g
              {...(picks && {
                ...press(() => picks.toggle(tag)),
                'aria-pressed': picked,
                'aria-label': called + (distance_m ? ` · ${metres(distance_m)} away` : ''),
              })}
            >
              {(picks || look) && <polygon class="press" points={corners_px.join(' ')} />}
              <polygon class="casing" points={corners_px.join(' ')} />
              <polygon points={corners_px.join(' ')} />
              <text class="tag-id" x={x} y={y} font-size={font}>
                {text}
              </text>
            </g>
            {axes_px?.map((tip, k) => (
              <Arrow key={k} from={center_px} to={tip} name={'XYZ'[k]} font={font} />
            ))}
            {look && (
              <g
                class="tag-look"
                {...press(() =>
                  look((2 * center_px[0] + 1) / w - 1, (2 * center_px[1] + 1) / h - 1, w / h),
                )}
                aria-label={'Look at ' + called}
              >
                {/* It reaches to the tag, so that the button is still there when the pointer arrives. */}
                <rect
                  class="reach"
                  x={left}
                  width={wide}
                  y={below ? Math.min(top, y - font) : top}
                  height={below ? top + high - Math.min(top, y - font) : Math.max(high, y - top)}
                />
                <rect class="face" x={left} y={top} width={wide} height={high} rx={high / 2} />
                <text x={left + wide / 2} y={top + high * 0.68} font-size={14 / scale}>
                  Look
                </text>
              </g>
            )}
          </g>
        )
      })}
    </svg>
  )
}

export function tagStatus(r: Reading) {
  if (!r.tags.length) return 'No tags in view'
  if (r.issue === 'duplicate') return 'Duplicate lane ID'
  if (r.issue === 'layout') return 'Check lane layout'
  const ids = r.tags.map(t => t.id)
  const count = new Set(ids.filter(id => id >= 194 && id <= 197)).size
  return 'Lane ' + count + '/4' + (ids.includes(198) ? ' · Basket' : '')
}

export function TagData({ reading, age }: { reading: Reading; age?: number }) {
  const { tags, lane, lens_corrected, size } = reading
  const point = (p: Point) => p.map(Math.round).join(', ')
  return (
    <>
      {age != null && <p>Frame age at display · ≤{age} ms</p>}
      {lane ? (
        <>
          <b>Printed bar · {point(lane.center_px)} px</b>
          <p>Estimated from the lane. The sock and clip can be elsewhere.</p>
          {lane.bar_camera_mm && (
            <p>
              From camera, right / down / forward
              <br />
              <b>{lane.bar_camera_mm.map(Math.round).join(' / ')} mm</b>
            </p>
          )}
          <p>
            Max fit error {lane.fit_mm.toFixed(2)} mm
            <br />
            Max error predicting each tag {lane.held_out_mm.toFixed(2)} mm
          </p>
        </>
      ) : (
        <p>Show all four floor tags, 194–197, once each on a flat lane. The basket sign stands apart.</p>
      )}
      <p>
        {size.join(' × ')} px · {lens_corrected ? 'Lens corrected' : 'No lens correction, so no arrows'}
      </p>
      {!!tags.length && (
        <table>
          <thead>
            <tr>
              <th>ID</th>
              <th>Name</th>
              <th>Away</th>
              <th>Centre (px)</th>
            </tr>
          </thead>
          <tbody>
            {tags.map(({ id, name, distance_m, center_px }, i) => (
              <tr key={i}>
                <td>{id}</td>
                <td>{name ?? '—'}</td>
                <td>{distance_m ? distance_m.toFixed(2) + ' m' : '—'}</td>
                <td>{point(center_px)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </>
  )
}

type Sample = { t: number; image: number | null; apriltags?: Reading | null }

/** The first samples of a picture can be older than its reading. It is the same picture, so it has the same tags. */
export function tagsAt(frames: Sample[], at: Sample) {
  if (at.image === null) return null
  return at.apriltags ?? frames.find(f => f.image === at.image && f.apriltags)?.apriltags ?? null
}

export function TagReview({
  frames,
  at,
  jump,
}: {
  frames: Sample[]
  at: Sample
  jump: (t: number) => void
}) {
  const coverage = useMemo(() => {
    // Samples can refer to the same JPEG, including before its reading was available.
    const images = new Set<number>()
    const analyzed = new Set<number>()
    const fits = new Set<number>()
    let first: number | undefined
    for (const frame of frames) {
      if (frame.image === null) continue
      images.add(frame.image)
      if (!frame.apriltags) continue
      analyzed.add(frame.image)
      if (frame.apriltags.lane) {
        fits.add(frame.image)
        first ??= frame.t
      }
    }
    return { total: images.size, analyzed: analyzed.size, fits: fits.size, first }
  }, [frames])
  if (!coverage.analyzed) return null
  const reading = tagsAt(frames, at)
  const { first } = coverage
  return (
    <details class="tag-review">
      <summary>
        AprilTags · {reading ? tagStatus(reading) : 'No reading here'} <Icon name="chevron" size={15} />
      </summary>
      <div class="tag-summary">
        <span>
          {coverage.analyzed} of {coverage.total} images checked · Lane fit in {coverage.fits}
        </span>
        {first !== undefined && (
          <button class="text-btn" onClick={() => jump(first)}>
            First lane fit · {first.toFixed(2)} s
          </button>
        )}
      </div>
      {reading && (
        <div class="tag-data">
          <TagData reading={reading} />
        </div>
      )}
    </details>
  )
}
