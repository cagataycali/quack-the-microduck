// page.ts: the rest of the landing page, moved by its own scrolling. Every [data-scrub] gets --p, how far the reader
// is through it from 0 to 1, and the stylesheet does the rest. "pin" counts while the element's content stands still
// on the screen; anything else counts from the element's first pixel to its last. [data-ink] lights up word by word.
// Without this script --p stays at its end, so everything is there and readable.
import { still } from './play'

function words(box: HTMLElement) {
  const spans: HTMLElement[] = []
  const walk = document.createTreeWalker(box, NodeFilter.SHOW_TEXT)
  const texts: Text[] = []
  while (walk.nextNode()) texts.push(walk.currentNode as Text)
  for (const text of texts) {
    const pieces = text.data.split(/(\s+)/).map(piece => {
      if (!piece.trim()) return piece
      const span = document.createElement('span')
      span.className = 'ink'
      span.textContent = piece
      spans.push(span)
      return span
    })
    text.replaceWith(...pieces)
  }
  return spans
}

export function scrub(page: HTMLElement) {
  const calm = still.matches
  const items = [...page.querySelectorAll<HTMLElement>('[data-scrub]')]
    .filter(() => !calm)
    .map(box => ({
      box,
      pin: box.dataset.scrub === 'pin',
      p: -1,
      ink: [...box.querySelectorAll<HTMLElement>('[data-ink]')]
        .concat(box.matches('[data-ink]') ? box : [])
        .flatMap(words),
      lit: -1,
    }))
  // A coloured section that nobody scrolls open has its colour from the start.
  if (calm)
    page.querySelectorAll('[data-scrub][data-colour]').forEach(box => box.classList.add('is-colour'))
  const colours = [...page.querySelectorAll<HTMLElement>('[data-colour]')]
  let at = scrollY
  function tick() {
    if (!page.isConnected) return document.body.classList.remove('is-over-colour')
    requestAnimationFrame(tick)
    // Over a coloured page the header drops its paper. Each says itself when its colour has come up.
    const over = colours.find(box => {
      const { top, bottom } = box.getBoundingClientRect()
      return top <= 24 && bottom > 24 && box.classList.contains('is-colour')
    })
    document.body.classList.toggle('is-over-colour', !!over)
    if (over) document.body.style.setProperty('--tone', over.dataset.colour!)
    const view = innerHeight
    const away = scrollY - at
    at += Math.abs(away) < 0.4 || Math.abs(away) > view * 3 ? away : away * 0.3
    const places = items.map(item => item.box.getBoundingClientRect())
    items.forEach((item, i) => {
      const { top, height } = places[i]
      const now = top + scrollY - at
      if (now > view * 1.3 || now + height < -view * 0.3) return
      const p = Math.min(
        1,
        Math.max(0, item.pin ? -now / Math.max(1, height - view) : (view - now) / (view + height)),
      )
      if (Math.abs(p - item.p) < 0.0004) return
      item.p = p
      item.box.style.setProperty('--p', p.toFixed(4))
      if (item.pin) item.box.classList.toggle('is-colour', p > 0.36)
      if (!item.ink.length) return
      // Lit from when it comes up to when it stands in the middle of the screen.
      const lit = Math.round(Math.min(1, Math.max(0, (p - 0.16) / 0.36)) * item.ink.length)
      if (lit === item.lit) return
      item.lit = lit
      item.ink.forEach((word, n) => word.classList.toggle('is-lit', n < lit))
    })
  }
  requestAnimationFrame(tick)
}
