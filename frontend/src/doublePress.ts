const pressable = 'button,a,input,select,summary,label,[role="button"],[role="option"]'
/** What ends something may be pressed at any moment, and nothing in the header of the page moves a duck. */
const free = '.stop,.stop-live,.panel-tools .switch,.end-game,.top *'

/**
 * The second press of a double-click is meant for what the first one hit. When something else has appeared under the
 * pointer since then, that press does nothing: the new button could start a walk that nobody asked for.
 */
export function ignoreDoublePress(view: Window) {
  let last = { x: 0, y: 0, at: -Infinity, on: null as Element | null }
  let ignored = false
  const aim = (e: Event) => {
    const node = e.target as Element
    return node.closest?.(pressable) ?? node
  }
  view.addEventListener(
    'pointerdown',
    e => {
      const on = aim(e)
      ignored =
        e.timeStamp - last.at < 500 &&
        Math.hypot(e.clientX - last.x, e.clientY - last.y) < 8 &&
        on !== last.on &&
        on.matches(pressable) &&
        !on.matches(free)
      last = { x: e.clientX, y: e.clientY, at: e.timeStamp, on }
      if (ignored) e.stopPropagation()
    },
    true,
  )
  view.addEventListener(
    'click',
    e => {
      // A press of a key makes a click too, without a finger or a mouse before it.
      if (!ignored || !e.detail) return
      ignored = false
      e.preventDefault()
      e.stopPropagation()
    },
    true,
  )
}
