import { useEffect, useRef, useState } from 'preact/hooks'
import type { Duck } from './api'
import { away, field, inBox, measure, ninths, settle, type Seen, nearness } from './distance'
import { covered, useScale, type Reading } from './AprilTags'

/** What the distance sensor says about a picture of this shape, without its trembling. */
export function useField(duck: Duck, on: boolean, [w, h]: [number, number]) {
  const kept = useRef<{ duck: string; raw: Seen; seen: Seen } | null>(null)
  const raw = on ? duck.depth?.seen : null
  if (!raw) kept.current = null
  else if (kept.current?.raw !== raw) {
    const old = kept.current?.duck === duck.id ? kept.current.seen : null
    kept.current = { duck: duck.id, raw, seen: settle(old, raw) }
  }
  const seen = kept.current?.seen
  const depth = seen ? field(seen, w / h) : null
  return seen && depth ? { seen, depth } : null
}
export type Measured = NonNullable<ReturnType<typeof useField>>

/** The distance of a thing in the picture, to go behind its name. */
export function awayIn(measured: Measured | null, box: number[]) {
  const mm = measured && inBox(measured.depth, box)
  return mm ? ' · ' + away(mm) : ''
}

/** Where the small 3D duck covers a corner of the picture, as left, top, right and bottom of the picture. */
function corner(svg: SVGSVGElement | null) {
  const inset = svg?.closest('.viewer')?.querySelector('.inset')?.getBoundingClientRect()
  const screen = inset?.width && svg!.getScreenCTM()?.inverse()
  if (!inset || !screen) return []
  const [a, b] = [new DOMPoint(inset.left, inset.top), new DOMPoint(inset.right, inset.bottom)].map(at =>
    at.matrixTransform(screen),
  )
  return [[a.x, a.y, b.x, b.y]]
}

// The wash is drawn this small and stretched, which also makes it soft.
const WIDE = 96

/** How far away things are, on the camera picture: a number for each part, the nearest one marked, and a light blue that
 *  grows stronger the nearer it is. Under the pointer it says the distance of that very spot. */
export function DepthLayer({
  measured,
  size: [w, h],
  tags = null,
}: {
  measured: Measured
  size: [number, number]
  /** They say their distance themselves, so there is no other number on them. */
  tags?: Reading | null
}) {
  const { seen, depth } = measured
  const canvas = useRef<HTMLCanvasElement>(null)
  const { ref, scale } = useScale()
  const [pointer, point] = useState<[number, number] | null>(null)
  const tall = Math.round((WIDE * h) / w)
  useEffect(() => {
    const ctx = canvas.current!.getContext('2d')!
    const wash = ctx.createImageData(WIDE, tall)
    for (let row = 0; row < tall; row++)
      for (let col = 0; col < WIDE; col++) {
        const at = measure(depth, ((col + 0.5) / WIDE) * depth.aspect, (row + 0.5) / tall)
        if (at) wash.data.set([24, 78, 255, 72 * nearness(at.mm) * at.sure], (row * WIDE + col) * 4)
      }
    ctx.putImageData(wash, 0, 0)
  }, [seen, tall])
  useEffect(() => {
    const svg = ref.current!
    const picture = svg.parentElement!
    function move(e: PointerEvent) {
      if (e.pointerType !== 'mouse') return
      const at = new DOMPoint(e.clientX, e.clientY).matrixTransform(svg.getScreenCTM()!.inverse())
      const over = e.target instanceof Element && !e.target.closest('button, input, a, .tag-panel')
      point(over && at.x >= 0 && at.y >= 0 && at.x <= w && at.y <= h ? [at.x, at.y] : null)
    }
    const leave = () => point(null)
    picture.addEventListener('pointermove', move)
    picture.addEventListener('pointerleave', leave)
    return () => {
      picture.removeEventListener('pointermove', move)
      picture.removeEventListener('pointerleave', leave)
    }
  }, [w, h])
  const font = Math.max(w / 44, 12 / scale)
  const parts = ninths(seen, depth).map(part => ({ ...part, x: part.x * h, y: part.y * h }))
  const first = parts.reduce((a, b) => (b.mm < a.mm ? b : a))
  const taken = [...(tags ? covered(tags, scale) : []), ...corner(ref.current)]
  const open = (x: number, y: number) =>
    !taken.some(
      ([left, top, right, bottom]) =>
        x > left - font * 1.9 && x < right + font * 1.9 && y > top - font * 0.8 && y < bottom + font * 0.8,
    )
  // The nearest one always has its number, if need be a little beside the spot.
  const steps = [0, 1.8, 3.6].flatMap(far => [0, 1, -1, 2, -2].map(side => [side * 1.8, far]))
  const beside = steps
    .flatMap(([x, y]) => [
      [x, -y],
      [x, y],
    ])
    .sort((a, b) => Math.hypot(...a) - Math.hypot(...b))
    .map(([x, y]) => [first.x + x * font, first.y + y * font])
    .find(([x, y]) => open(x, y) && x > font * 2 && x < w - font * 2 && y > font && y < h - font)
  if (beside) [first.x, first.y] = beside
  const here = pointer && measure(depth, (pointer[0] / w) * depth.aspect, pointer[1] / h)
  function mark(mm: number, x: number, y: number, kind: string) {
    const text = away(mm)
    const wide = font * (text.length * 0.58 + 0.9)
    return (
      <g class={kind} style={{ transform: `translate(${x}px, ${y}px)` }}>
        <rect x={-wide / 2} y={-font * 0.82} width={wide} height={font * 1.64} rx={font * 0.82} />
        <text y={font * 0.35} font-size={font}>
          {text}
        </text>
      </g>
    )
  }
  return (
    <>
      <canvas ref={canvas} class="depth-wash" width={WIDE} height={tall} aria-hidden="true" />
      <svg
        ref={ref}
        class="depth-marks"
        viewBox={`0 0 ${w} ${h}`}
        preserveAspectRatio="xMidYMid meet"
        role="img"
        aria-label={`The nearest thing in the picture is ${away(first.mm)} away`}
      >
        {parts.map(
          part =>
            (part === first || open(part.x, part.y)) && (
              <g key={part.key}>{mark(part.mm, part.x, part.y, part === first ? 'nearest' : '')}</g>
            ),
        )}
        {here && here.sure > 0.25 && mark(here.mm, pointer[0], pointer[1] - 34 / scale, 'here')}
      </svg>
    </>
  )
}
