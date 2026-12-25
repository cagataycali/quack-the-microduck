import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { marks, pause, remedy, thinking, told } from '../src/story.ts'
import { starters } from '../src/suggest.ts'
import { known, weave } from '../src/thoughts.ts'
import {
  memoryState,
  musing,
  talkState,
  telegramState,
  thinkersState,
  voiceState,
} from '../src/agents/states.ts'

test('every tool of the agents has words of its own', () => {
  const read = name => readFileSync(new URL('../../app/' + name, import.meta.url), 'utf8')
  const names = ['agent.py', 'thinker.py', 'footage.py', 'suggest.py'].flatMap(file =>
    [...read(file).matchAll(/@tool[^\n]*\n\s+(?:async )?def (?:duck_)?(\w+)/g)].map(m => m[1]),
  )
  assert(names.length > 20)
  const plain = name => name.charAt(0).toUpperCase() + name.slice(1).replaceAll('_', ' ')
  for (const name of names) assert.notEqual(told(name, 'done'), plain(name), name)
  // Voice writes the names with a space, and a tool from a newer server still has one.
  assert.equal(told('find moves', 'doing'), 'Looking for moves')
  assert.equal(told('brew_tea', 'done'), 'Brew tea')
  assert.equal(told('brew_tea', 'failed'), 'Brew tea did not work')
})

test('what a Thinker did stands between the messages, and quiet turns are one line', () => {
  const row = (id, ts) => ({ id, ts, kind: 'reply', channel: 'chat', text: 'x' })
  const why = { type: 'reasoning', text: '**Looking**' }
  const tool = { type: 'tool', name: 'look', input: '', ok: true, text: 'Done' }
  const turn = (id, ts, parts, more) => ({ id, ts, plan: '', over: true, row: 0, parts, ...more })
  const turns = [
    turn(101, 11, [why]),
    turn(102, 12, [], { plan: 'Wait.' }),
    turn(103, 13, [why, tool], { row: 3 }),
    turn(104, 21, [why]),
    turn(105, 22, [{ type: 'frames', images: [] }], { over: false }),
  ]
  // The third row is what the turn at 13 wrote. It is not told twice.
  const rows = [row(1, 5), row(2, 10), row(3, 14), row(4, 20)]
  const shape = (...args) =>
    weave(...args).map(e => (e.quiet ? e.quiet.map(t => t.id) : e.turn ? 'turn ' + e.turn.id : e.row.id))
  assert.deepEqual(shape(rows, [{ name: 'Duck', turns }]), [1, 2, [101, 102], 'turn 103', 4, [104]])
  // Where older messages are not loaded, neither are turns from then.
  assert.deepEqual(shape(rows.slice(3), [{ name: 'Duck', turns }], 20), [4, [104]])
  const sky = { name: 'Sky', turns: [turn(200, 11.5, [], { plan: 'Hum.' })] }
  assert.deepEqual(shape([], [{ name: 'Duck', turns: turns.slice(0, 2) }, sky]), [[101], [200], [102]])
  assert.equal(known(turns), 104, 'The turn that goes on is asked for again')
  assert.equal(known(turns.slice(0, 4)), 104)
  assert.equal(known([]), 0)
})

test('it says who else is thinking', () => {
  assert.equal(thinking('', 'Duck', false), '')
  assert.equal(thinking('Chat', 'Duck', false), 'Duck is thinking')
  assert.equal(thinking('Chat', 'Duck', true), '', 'The answer in this window says so itself')
  assert.equal(
    thinking('Sky · Thinker · Telegram', 'Duck', false),
    'Sky is thinking by itself. Duck is answering on Telegram',
  )
})

test('the time stands where a talk begins', () => {
  const now = new Date(2026, 5, 15, 12)
  const at = (days, minutes = 0) => +new Date(2026, 5, 15 - days, 9, minutes) / 1000
  assert.notEqual(pause(at(0), undefined, now), '')
  assert.equal(pause(at(0, 10), at(0), now), '')
  assert.notEqual(pause(at(0, 20), at(0), now), '')
  assert.match(pause(at(1), undefined, now), /^Yesterday, /)
  assert.match(pause(at(3), undefined, now), /12/)
  assert(!pause(at(3), undefined, now).includes('2026'))
  assert.match(pause(at(400), undefined, now), /2025/)
})

test('a row says who it is with only where that changes', () => {
  const row = (channel, kind = 'reply', more = {}) => ({
    ts: 1000,
    channel,
    kind,
    actor: 'agent',
    duck: '',
    ...more,
  })
  const from = rows => marks(rows).map(m => m.from)
  const mine = row('chat', 'user', { actor: 'operator' })
  assert.deepEqual(from([mine, row('chat')]), ['', ''])
  // The owner and a friend write in one conversation, and each reads who the other is.
  const friend = row('chat', 'user', { actor: 'Ada' })
  const talk = [mine, row('chat'), friend, row('chat'), mine]
  assert.deepEqual(from(talk), ['', '', 'Ada', '', 'You'])
  assert.deepEqual(
    marks(talk, undefined, 'Ada').map(m => m.from),
    ['The owner', '', 'You', '', 'The owner'],
  )
  const ada = row('telegram', 'user', { actor: 'Ada' })
  const bob = row('telegram', 'user', { actor: 'Bob' })
  assert.deepEqual(from([ada, row('telegram'), ada, row('telegram'), bob, mine]), [
    'Ada on Telegram',
    '',
    '',
    '',
    'Bob on Telegram',
    'You',
  ])
  const alone = duck => row('thinker', 'thought', { duck })
  assert.deepEqual(from([alone('Duck'), alone('Duck'), alone('Sky')]), [
    'Duck, by itself',
    '',
    'Sky, by itself',
  ])
  assert.deepEqual(from([row('voice', 'user', { duck: 'Duck' }), row('voice', 'tool')]), [
    'Heard by Duck',
    '',
  ])
})

test('a failure leads to the page that puts it right', () => {
  assert.equal(remedy('Add an API key for OpenAI under Agents.')?.name, 'agents')
  assert.equal(remedy('Anthropic rejected the API key. Check it in Settings.')?.page, 'agent')
  assert.equal(remedy('Could not reach Ollama.'), null)
})

test('what one can say at first works at that moment', () => {
  const words = (...args) => starters(...args).map(c => c.say)
  assert(words(true, false).includes('Look left, then chirp'))
  assert(!words(true, false).includes('What can you do?'), 'Short commands do not know that')
  assert(!words(false, true).includes('Look left, then chirp'), 'Nothing that needs the controls')
  assert.equal(starters(true, true), starters(true, true), 'The same ones, so nothing is drawn again')
})

const thinker = more => ({ on: false, live: '', error: '', state: 'off', next: 0, ...more })
const info = more => ({
  model: true,
  voice: {
    provider: 'a',
    ready: false,
    active: false,
    error: '',
    devices: [],
    options: [{ id: 'a', label: 'A', key: true }],
  },
  telegram: { has_token: true, on: true, state: 'on', error: '', people: [], strangers: [] },
  thinkers: { duck: thinker(), sky: thinker() },
  memory: { error: '', past: false, reading: false },
  notes_total: 0,
  ...more,
})
const ducks = [
  { id: 'duck', name: 'Duck' },
  { id: 'sky', name: 'Sky' },
]

test('each agent says how it stands and what it needs', () => {
  assert.match(voiceState(info(), 'Duck').about, /Needs a key from A/)
  assert.equal(telegramState(info(), 'Duck').about, 'Nobody can write yet. Add yourself first')
  const people = [
    { id: 1, name: 'Bob', owner: false },
    { id: 2, name: 'Ada', owner: true },
  ]
  const telegram = { ...info().telegram, people }
  assert.equal(telegramState(info({ telegram }), 'Duck').about, 'You and Bob can write to Duck')
  assert.equal(thinkersState(info({ model: false }), ducks.slice(0, 1)).value, undefined)
  assert.match(thinkersState(info({ model: false }), ducks.slice(0, 1)).about, /Needs a model first/)
  assert.equal(thinkersState(info(), ducks).about, 'Duck and Sky act only when someone asks')
  const awake = { duck: thinker(), sky: thinker({ on: true, state: 'on' }) }
  assert.deepEqual(thinkersState(info({ thinkers: awake }), ducks), {
    value: 'On',
    about: 'Sky also acts by itself',
  })
  const ill = { duck: thinker({ on: true, error: 'No key' }), sky: thinker() }
  assert.deepEqual(thinkersState(info({ thinkers: ill }), ducks), { about: 'No key', warn: true })
  const hears = { on: true, senses: true, listening: true }
  assert.equal(talkState('Duck', thinker(hears)), 'Duck listens to you')
  const deaf = { ...hears, listening: false, error: 'Lost the duck camera' }
  assert.equal(talkState('Duck', thinker(deaf)), 'Duck cannot listen now')
  assert.equal(talkState('Duck', thinker({ on: true })), 'Duck acts by itself')
  assert.equal(musing({ plan: 'Find the sock.', reasoning: '**Looking**' }), 'Find the sock.')
  assert.equal(musing({ plan: '', reasoning: '\n**Looking around**\n\nNobody.' }), 'Looking around')
  assert.match(memoryState(info()).about, /Remember that/)
  assert.equal(memoryState(info({ notes_total: 1 })).value, '1 note')
})
