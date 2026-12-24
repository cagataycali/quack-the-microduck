import type { Row } from './api'

/** What an agent does with its tools, told in plain words. */
type Words = [doing: string, done: string, failed: string]

/** By the name of the tool, as the server writes it: with "_" in chat and with a space on the other channels. */
const words: Record<string, Words> = {
  perform: ['Moving', 'Moved', 'move'],
  expression: ['Making a face', 'Made a face', 'make that face'],
  sound: ['Making a sound', 'Made a sound', 'make that sound'],
  look: ['Turning its head', 'Turned its head', 'turn its head'],
  light: ['Changing its light', 'Changed its light', 'change its light'],
  volume: ['Changing its volume', 'Changed its volume', 'change its volume'],
  idle: ['Changing how still it is', 'Changed how still it is', 'change how still it is'],
  photo: ['Taking a photo', 'Took a photo', 'take a photo'],
  play: ['Changing the game', 'Changed the game', 'change the game'],
  wander: ['Changing how it roams', 'Changed how it roams', 'change how it roams'],
  status: ['Checking how it is', 'Checked how it is', 'check how it is'],
  report: ['Looking that up', 'Looked that up', 'look that up'],
  stop: ['Stopping', 'Stopped', 'confirm Stop'],
  get_up: ['Getting up', 'Was told to get up', 'get up'],
  find_moves: ['Looking for moves', 'Looked for moves', 'look for moves'],
  learn_move: ['Learning a move', 'Learned a move', 'learn that move'],
  forget_move: ['Forgetting a move', 'Forgot a move', 'forget that move'],
  remember: ['Taking a note', 'Took a note', 'take a note'],
  recall: ['Looking in its memory', 'Looked in its memory', 'look in its memory'],
  forget: ['Deleting a note', 'Deleted a note', 'delete that note'],
  map: ['Looking at its map', 'Looked at its map', 'look at its map'],
  look_at: ['Turning to a tag', 'Turned to a tag', 'turn to that tag'],
  beak: ['Moving its beak', 'Moved its beak', 'move its beak'],
  lidar: ['Measuring how far things are', 'Measured how far things are', 'measure how far things are'],
  read_tag: ['Waiting for a tag', 'Read a tag', 'read a tag'],
  write_tag: ['Waiting for a tag to write', 'Wrote a tag', 'write a tag'],
  go_to: ['Walking there', 'Walked there', 'walk there'],
  explore: ['Exploring', 'Explored', 'explore'],
  place: ['Changing its places', 'Changed its places', 'change its places'],
  sightings: ['Going over what it saw', 'Went over what it saw', 'go over what it saw'],
  set_chips: ['Thinking of what to suggest', 'Suggested what to say next', 'suggest anything'],
  camera: ['Looking through its camera', 'Looked through its camera', 'look through its camera'],
  record_video: ['Filming', 'Filmed', 'film'],
  video_result: ['Watching the film', 'Watched the film', 'watch the film'],
  message: ['Writing on Telegram', 'Wrote on Telegram', 'write on Telegram'],
  voice_say: ['Speaking up', 'Spoke up', 'speak up'],
}
Object.assign(words, { learn: words.learn_move, video: words.record_video })

export function told(name: string, state: 'doing' | 'done' | 'failed') {
  const known = words[name.replaceAll(' ', '_')]
  // A tool that is newer than this page still has a name.
  const own = name.charAt(0).toUpperCase() + name.slice(1).replaceAll('_', ' ')
  if (!known) return own + { doing: '', done: '', failed: ' did not work' }[state]
  return state === 'doing' ? known[0] : state === 'done' ? known[1] : 'Could not ' + known[2]
}

/** Who is thinking now, besides the answer in this window. The server says "Sky · Thinker · Telegram · Chat". */
export function thinking(working: string, name: string, answering: boolean) {
  const parts = working.split(' · ').filter(Boolean)
  return parts
    .flatMap((part, i) =>
      part === 'Thinker'
        ? []
        : parts[i + 1] === 'Thinker'
          ? part + ' is thinking by itself'
          : part === 'Telegram'
            ? name + ' is answering on Telegram'
            : part === 'Chat' && !answering
              ? name + ' is thinking'
              : [],
    )
    .join('. ')
}

/** Rows that lie further apart than this are two talks, and the time stands between them. */
const PAUSE = 15 * 60

/** The time to show above a row, or nothing when it belongs to what stands before it. */
export function pause(ts: number, before: number | undefined, now = new Date()) {
  if (before !== undefined && ts - before < PAUSE) return ''
  const at = new Date(ts * 1000)
  const time = at.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
  if (at.toDateString() === now.toDateString()) return time
  const yesterday = new Date(now.getFullYear(), now.getMonth(), now.getDate() - 1)
  if (at.toDateString() === yesterday.toDateString()) return 'Yesterday, ' + time
  const year = at.getFullYear() === now.getFullYear() ? undefined : ('numeric' as const)
  return at.toLocaleDateString([], { day: 'numeric', month: 'long', year }) + ', ' + time
}

/** Where to put right what the server says is wrong. Its sentences name the place. */
export function remedy(text: string): { label: string; name: 'settings' | 'agents'; page: string } | null {
  if (/under Agents|Choose another/.test(text))
    return { label: 'Set up voice', name: 'agents', page: 'voice' }
  if (/in Settings|and the model/.test(text))
    return { label: 'Check the model', name: 'settings', page: 'agent' }
  return null
}

/** Where a row comes from, when that is not this conversation. */
function origin(r: Row, me: string) {
  // The owner and their friends share one conversation.
  const other = r.kind !== 'user' || r.actor === me ? '' : r.actor === 'operator' ? 'The owner' : r.actor
  if (r.channel === 'thinker') return (r.duck || 'The duck') + ', by itself'
  if (r.channel === 'telegram') return r.kind === 'user' ? r.actor + ' on Telegram' : 'Telegram'
  if (r.channel === 'voice') {
    if (r.kind === 'user' && r.duck) return 'Heard by ' + r.duck
    return other && r.actor !== 'operator' ? other + ' on a call' : 'Voice'
  }
  if (r.channel === 'mcp') return 'An AI app'
  return other
}

/** What stands above each row: when a talk begins, and who it is with where that changes. */
export function marks(rows: Row[], now = new Date(), me = 'operator') {
  let asker = ''
  return rows.map((r, i) => {
    const before = rows[i - 1]
    const time = pause(r.ts, before?.ts, now)
    const from = origin(r, me)
    const fresh = !!time || before?.channel !== r.channel
    // An answer needs no name of its own below the question.
    const said = r.kind === 'user' ? asker : r.channel === 'thinker' && before ? origin(before, me) : from
    // After somebody else, what the reader wrote needs a name too.
    const mine = r.kind === 'user' && r.channel === 'chat' && asker ? 'You' : ''
    if (r.kind === 'user') asker = from
    return { time, from: fresh || said !== from ? from || mine : '' }
  })
}
