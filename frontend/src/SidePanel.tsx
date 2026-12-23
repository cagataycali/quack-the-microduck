import { createContext, type ComponentChildren, type Ref, type TargetedPointerEvent } from 'preact'
import { flushSync } from 'preact/compat'
import { useContext, useRef } from 'preact/hooks'
import { Icon } from './icons'

/** Here the panel is a sheet over the picture. Anywhere wider it has a column beside it. The CSS says the same. */
const narrow = '(max-width: 880px) and (orientation: portrait), (max-width: 500px)'
const matches = (query: string) => window.matchMedia(query).matches

/** How the sheet stands: low, with the duck above it, or tall. */
export const Stand = createContext<{ tall: boolean; stand: (tall: boolean) => void }>({
  tall: false,
  stand: () => {},
})

/** What may end up somewhere else when a panel opens, closes or changes its height. */
const movers = ['.twin:not(.inset)', '.stage-menu', '.composer', '.panel:not([hidden])']
const places = () => movers.map(name => document.querySelector(name))

let gliding = false

/** Makes a change to the layout, and lets what it moved glide from where it was. */
export function glide(change: () => void) {
  if (gliding) return change()
  gliding = true
  const before = places().map(el => el?.getBoundingClientRect())
  flushSync(change)
  gliding = false
  if (matches('(prefers-reduced-motion: reduce)')) return
  places().forEach((el, i) => {
    const was = before[i]
    const now = el?.getBoundingClientRect()
    if (!el || !now?.width) return
    let from = ''
    if (i === 3) {
      const sheet = matches(narrow)
      if (was) from = sheet && was.top !== now.top ? `translateY(${was.top - now.top}px)` : ''
      else from = sheet ? 'translateY(100%)' : 'translateX(28px)'
    } else if (was?.width) {
      const x = was.left + was.width / 2 - now.left - now.width / 2
      const y = was.top + was.height / 2 - now.top - now.height / 2
      // The 3D camera fits the duck into the height, or into the width where that is short.
      const fit = (box: DOMRect) => Math.min(box.height, box.width * 1.33)
      const scale = i === 0 ? fit(was) / fit(now) : 1
      if (Math.abs(x) + Math.abs(y) > 1 || Math.abs(scale - 1) > 0.01)
        from = `translate(${x}px, ${y}px) scale(${scale})`
    }
    // Added to a transform that an element has of its own, such as the one that centres it.
    if (from)
      el.animate([{ transform: from }, { transform: 'none' }], {
        duration: 260,
        easing: 'cubic-bezier(0.22, 0.8, 0.3, 1)',
        composite: 'add',
      })
  })
}

/** The head that every panel has: its name, what belongs to it, and the same way to close it. */
export function PanelHead({
  title,
  note,
  close,
  children,
}: {
  title: string
  note?: ComponentChildren
  close: () => void
  children?: ComponentChildren
}) {
  const { tall, stand } = useContext(Stand)
  const grip = useRef<{ y: number; height: number; panel: HTMLElement } | null>(null)
  function grab(e: TargetedPointerEvent<HTMLElement>) {
    if (e.button || !matches(narrow) || (e.target as Element).closest('button, label')) return
    const panel = e.currentTarget.closest<HTMLElement>('.panel')!
    e.currentTarget.setPointerCapture(e.pointerId)
    grip.current = { y: e.clientY, height: panel.offsetHeight, panel }
  }
  function pull(e: PointerEvent) {
    if (!grip.current) return
    const { y, height, panel } = grip.current
    panel.style.height = Math.max(60, height + y - e.clientY) + 'px'
  }
  function drop(e: PointerEvent) {
    if (!grip.current) return
    const { y, height, panel } = grip.current
    grip.current = null
    const up = e.type === 'pointercancel' ? 0 : y - e.clientY
    const down = -up
    glide(() => {
      panel.style.height = ''
      if (up > 40) stand(true)
      // Far down closes it, from wherever it stood.
      else if (down > (tall ? height * 0.6 : 60)) close()
      else if (down > 40) stand(false)
    })
  }
  return (
    <header
      class="panel-head"
      onPointerDown={grab}
      onPointerMove={pull}
      onPointerUp={drop}
      onPointerCancel={drop}
    >
      <h2>{title}</h2>
      {note && <small>{note}</small>}
      <div class="panel-tools">
        {children}
        <button
          class="icon panel-size"
          aria-label={tall ? 'Make panel smaller' : 'Make panel larger'}
          title={tall ? 'Smaller' : 'Larger'}
          onClick={() => glide(() => stand(!tall))}
        >
          <Icon name="chevron" rotate={tall ? 0 : 180} size={20} />
        </button>
        <button class="icon" aria-label="Close panel" title="Close" onClick={close}>
          <Icon name="close" />
        </button>
      </div>
    </header>
  )
}

/** What a place opens in. Its content scrolls below the head. */
export function SidePanel({
  label,
  hidden,
  scroll,
  children,
  ...head
}: {
  label: string
  hidden?: boolean
  scroll?: Ref<HTMLDivElement>
  children: ComponentChildren
  title: string
  note?: ComponentChildren
  close: () => void
  tools?: ComponentChildren
}) {
  const { tools, ...rest } = head
  return (
    <aside class="panel" aria-label={label} hidden={hidden}>
      <PanelHead {...rest}>{tools}</PanelHead>
      <div class="panel-scroll" ref={scroll}>
        {children}
      </div>
    </aside>
  )
}
