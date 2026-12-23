/** A suggestion above the chat's text field. A tap sends `say` as if the person had typed it. */
export type Chip = { label: string; say: string }
/** What the agents suggest, for the whole flock and for each duck by its id. */
export type Chips = { all: Chip[]; ducks: Record<string, Chip[]> }

export const none: Chips = { all: [], ducks: {} }

/** What the agents suggest on the screen of one duck, or without one on the flock's. */
export const suggested = (chips: Chips, duck?: string): Chip[] =>
  (duck && chips.ducks[duck]?.length ? chips.ducks[duck] : chips.all) ?? []

const plain = (...words: string[]): Chip[] => words.map(text => ({ label: text, say: text }))
const starting = {
  model: plain('What can you do?', 'Look left, then chirp', 'How are you?'),
  short: plain('Say hello', 'Look left, then chirp', 'How are you?'),
  still: plain('How are you?', 'How far have you walked?', 'What do you remember?'),
}
/** What stands here until an agent suggests something: three things that work right now. */
export const starters = (moves: boolean, model: boolean): Chip[] =>
  !moves ? starting.still : model ? starting.model : starting.short

const same = (a: Chip[], b: Chip[]) =>
  a.length === b.length && a.every((chip, i) => chip.label === b[i].label && chip.say === b[i].say)

/** After the finger has left, so that the click it made still finds its chip. */
export const LINGER = 300
/** After a change, so that a tap already on its way to the old chip does not send the new one. */
export const SETTLE = 400

/** The chips as they stand on the screen. They change when nobody is about to take one. */
export class Steady {
  shown: Chip[]
  #next: Chip[] | null = null
  #held = false
  #timer: ReturnType<typeof setTimeout> | undefined
  #changed = -Infinity
  #draw: (chips: Chip[]) => void

  constructor(first: Chip[], draw: (chips: Chip[]) => void) {
    this.shown = first
    this.#draw = draw
  }
  offer(chips: Chip[]) {
    this.#next = same(chips, this.shown) ? null : chips
    this.#show()
  }
  /** A finger, the pointer or the keyboard is on the chips. */
  hold() {
    clearTimeout(this.#timer)
    this.#held = true
  }
  release() {
    clearTimeout(this.#timer)
    this.#timer = setTimeout(() => {
      this.#held = false
      this.#show()
    }, LINGER)
  }
  /** Whether a tap was meant for what stands there now. */
  get ready() {
    return performance.now() - this.#changed >= SETTLE
  }
  close() {
    clearTimeout(this.#timer)
  }
  #show() {
    if (this.#held || !this.#next) return
    this.shown = this.#next
    this.#next = null
    this.#changed = performance.now()
    this.#draw(this.shown)
  }
}
