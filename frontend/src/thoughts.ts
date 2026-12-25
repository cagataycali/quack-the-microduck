import type { Part, Row, ThinkerTurn } from './api'

/** A line of the conversation: a saved row, what a Thinker did in a turn, or turns in which it only watched. */
export type Entry = { key: string; row: Row; turn?: ThinkerTurn; quiet?: ThinkerTurn[] }

const does = (p: Part) => p.type === 'tool' || p.type === 'tool_start' || p.type === 'text'

/** The turns of the Thinkers between the saved rows, in the order in which it happened. A turn that wrote something is
 *  also a saved row. It has its pictures only as a turn, so that one stands there while it is known. `from` is the time
 *  before which rows are missing. */
export function weave(rows: Row[], thinkers: { name: string; turns: ThinkerTurn[] }[], from = 0): Entry[] {
  const own = thinkers
    .flatMap(({ name, turns }) => turns.map(turn => ({ name, turn })))
    .filter(({ turn }) => turn.ts >= from)
    .sort((a, b) => a.turn.ts - b.turn.ts)
  const told = new Set(own.map(({ turn }) => turn.row))
  const entries: Entry[] = []
  function add({ name, turn }: (typeof own)[number]) {
    const acted = turn.parts.some(does)
    // It has only begun, and there is nothing to say about it yet.
    if (!acted && !turn.plan && !turn.parts.some(p => p.type === 'reasoning')) return
    const last = entries.at(-1)
    // Turns in which it only watched are one line together.
    if (!acted && last?.quiet && last.row.duck === name) return void last.quiet.push(turn)
    const row: Row = {
      id: turn.id,
      ts: turn.ts,
      kind: 'thought',
      actor: 'thinker',
      text: '',
      channel: 'thinker',
      duck: name,
      parts: turn.parts,
    }
    entries.push({ key: name + turn.id, row, ...(acted ? { turn } : { quiet: [turn] }) })
  }
  for (const row of rows) {
    while (own.length && own[0].turn.ts < row.ts) add(own.shift()!)
    if (!told.has(row.id)) entries.push({ key: 'row' + row.id, row })
  }
  own.forEach(add)
  return entries
}

/** What to ask for next: everything after the last turn that is known to its end. */
export const known = (turns: ThinkerTurn[]) => {
  const open = turns.find(t => !t.over)
  return open ? open.id - 1 : (turns.at(-1)?.id ?? 0)
}
