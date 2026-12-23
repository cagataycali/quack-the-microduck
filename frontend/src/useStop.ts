import { useEffect } from 'preact/hooks'
import { held } from './useDrive'
import type { Flock } from './useFlock'

const takesText =
  'textarea,[role="textbox"],[role="searchbox"],[role="combobox"],[role="spinbutton"],' +
  'input:not([type="checkbox"],[type="radio"],[type="range"],[type="file"],[type="color"],[type="button"],[type="submit"])'
const takesPress = 'button,summary,select,input:not([type="range"])'

/** Space stops, except in text and on a button that somebody went to with Tab. A click leaves the focus on
 *  its button too, and must not turn the next Space into another press of it. */
function stopByKey(view: Window, stop: () => void) {
  let clicked = false
  const click = () => (clicked = true)
  function key(event: KeyboardEvent) {
    if (event.key === 'Tab') clicked = false
    if (event.code !== 'Space' || event.isComposing || event.keyCode === 229) return
    if (event.metaKey || event.ctrlKey || event.altKey || event.shiftKey) return
    const path = event.composedPath().filter(el => 'matches' in el) as HTMLElement[]
    if (view.document.designMode === 'on' || path.some(el => el.isContentEditable || el.matches(takesText)))
      return
    if (!clicked && !held.size && path.some(el => el.matches(takesPress))) return
    event.preventDefault()
    event.stopPropagation()
    if (!event.repeat) stop()
  }
  // First in line, so that nothing on the page can keep it for itself.
  view.addEventListener('keydown', key, true)
  view.addEventListener('pointerdown', click, true)
  return () => {
    view.removeEventListener('keydown', key, true)
    view.removeEventListener('pointerdown', click, true)
  }
}

/** Stop by Space and by B on a gamepad, for every duck, whatever is open. `small` is the readings' own window. */
export function useStop({ stop }: Flock, small: Window | null) {
  useEffect(() => stopByKey(window, () => void stop([], 'space key')), [stop])
  useEffect(() => (small ? stopByKey(small, () => void stop([], 'space key')) : undefined), [small, stop])
  useEffect(() => {
    let pressed = false
    const id = window.setInterval(() => {
      const now = !!navigator
        .getGamepads?.()
        .some(pad => pad?.connected && pad.mapping === 'standard' && pad.buttons[1]?.pressed)
      if (now && !pressed) void stop([], 'gamepad')
      pressed = now
    }, 50)
    return () => clearInterval(id)
  }, [stop])
}
