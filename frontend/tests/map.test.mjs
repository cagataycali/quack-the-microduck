import { test } from 'node:test'
import assert from 'node:assert/strict'
import {
  ago,
  area,
  doing,
  firm,
  fit,
  ground,
  metres,
  onMap,
  onScreen,
  outcome,
  roomy,
  saw,
  stepTo,
  whereabouts,
  zoomed,
} from '../src/map.ts'

// Four cells of 50 cm: a wall, open floor above it, and two that nobody has seen.
const grid = { res_m: 0.5, origin: [-1, -1], width: 2, height: 2, cells: '#?.?', keyframes: [], pose: null }
const seen = { pose: { x: 0, y: 0, yaw: 0 }, collecting: false, keyframes: 7 }
const duck = (map, more = {}) => ({
  name: 'Sky',
  online: true,
  games: [],
  control: { combo: null },
  map: { seen, trouble: null, places: [], route: [], sightings: [], ...map },
  ...more,
})
const walking = (...steps) => ({ control: { combo: { steps, at: 0 } } })

test('the map shows all that was seen, and a tap finds the spot under it', () => {
  assert.deepEqual(area(grid), { left: -1, right: -0.5, low: -1, high: 0 })
  assert.equal(area({ ...grid, cells: '????' }), null)
  const box = { width: 400, height: 300 }
  const look = fit({ left: 0, right: 8, low: 0, high: 4 }, box, [50, 20, 10, 20])
  const [left, top] = onScreen(look, box, 0, 4)
  const [right, bottom] = onScreen(look, box, 8, 0)
  assert(left >= 20 && right <= 380.001 && top >= 50 && bottom <= 290.001)
  assert.deepEqual(onMap(look, box, ...onScreen(look, box, 3, 1)).map(Math.round), [3, 1])
})

test('zooming keeps the spot under the fingers', () => {
  const box = { width: 400, height: 300 }
  const look = { x: 1, y: 2, scale: 50 }
  const before = onMap(look, box, 90, 40)
  const after = onMap(zoomed(look, box, 2, 90, 40), box, 90, 40)
  before.forEach((v, i) => assert(Math.abs(v - after[i]) < 1e-9))
})

test('a label that would cover another one stays away', () => {
  const marks = [
    { at: [100, 100], text: 'Kitchen' },
    { at: [130, 104], text: 'cat' },
    { at: [100, 140], text: 'cup' },
  ]
  assert.deepEqual(roomy(marks), [false, true, true], 'A label does not lie over another mark')
  marks[0].over = true
  assert.deepEqual(roomy(marks), [true, false, true], 'The name of a place goes before what was seen')
})

test('distances and times are said in words', () => {
  assert.deepEqual([metres(0.354), metres(2.25)], ['35 cm', '2.3 m'])
  assert.deepEqual([ago(2), ago(40), ago(300), ago(7300)], ['just now', '40 s ago', '5 min ago', '2 h ago'])
})

test('somebody who points at a wall or at unseen floor is told so', () => {
  assert.match(ground(grid, -0.9, -0.9), /stops beside it/)
  assert.equal(ground(grid, -0.9, -0.4), '')
  assert.match(ground(grid, 0, 0), /not seen/)
  assert.match(ground(grid, 9, 9), /not seen/)
})

test('the newest of each kind it saw comes first, without what was only in its way', () => {
  const list = [
    { label: 'cat', x: 0, y: 0, last: 10 },
    { label: 'obstacle', x: 0, y: 0, last: 40 },
    { label: 'cup', x: 0, y: 0, last: 20 },
    { label: 'cat', x: 1, y: 1, last: 30 },
  ]
  assert.deepEqual(
    saw(list).map(s => [s.label, s.last]),
    [
      ['cat', 30],
      ['cup', 20],
    ],
  )
})

test('only what the camera recognised again and again is somewhere to go', () => {
  // A real duck that looked at socks for a minute and a half.
  const list = [
    { label: 'tv', seen: 19 },
    { label: 'book', seen: 33 },
    { label: 'bottle', seen: 3 },
    { label: 'cake', seen: 1 },
    { label: 'person', seen: 3 },
    { label: 'cat' },
  ]
  assert.deepEqual(
    list.filter(firm).map(s => s.label),
    ['tv', 'book', 'person', 'cat'],
    'An older dashboard does not tell how often: then it is shown',
  )
})

test('the duck is sent by name only where the server finds the same goal by it', () => {
  const kitchen = { x: 1, y: 2, name: 'Kitchen' }
  const cat = { label: 'cat', x: 3, y: 4, last: 30 }
  const old = { ...cat, x: 9, last: 10 }
  const place = (name, places = [{ ...kitchen, name }]) =>
    stepTo({ ...kitchen, name, kind: 'place' }, places, [])
  assert.equal(place('Kitchen'), 'go to kitchen')
  assert.equal(place('left'), 'go to 1.00 2.00')
  assert.equal(place('The sofa'), 'go to 1.00 2.00')
  assert.equal(place('Küche'), 'go to 1.00 2.00')
  assert.equal(place('Kitchen', [kitchen, { ...kitchen, name: 'kitchen' }]), 'go to 1.00 2.00')
  const thing = (s, places = []) =>
    stepTo({ x: s.x, y: s.y, last: s.last, name: s.label, kind: 'thing' }, places, [old, cat])
  assert.equal(thing(cat), 'go to cat')
  assert.equal(thing(old), 'go to 9.00 4.00')
  assert.equal(thing(cat, [{ name: 'cat flap', x: 0, y: 0 }]), 'go to 3.00 4.00')
  assert.equal(stepTo({ ...kitchen, name: '', kind: 'spot' }, [kitchen], []), 'go to 1.00 2.00')
})

test('how a trip went is said without the numbers of the spot', () => {
  assert.equal(
    outcome('Stopped 0.13 m from (0.65, -0.26), as something stands there. Walked 1.9 m'),
    'Stopped 13 cm from the spot, as something stands there. Walked 1.9 m',
  )
  assert.equal(
    outcome('Arrived at Kitchen, 5 cm from it, after 1.2 m'),
    'Arrived at Kitchen, 5 cm from it, after 1.2 m',
  )
  assert.equal(outcome('Looked all around. The map has 4 stops, 3 of them new'), 'Looked all around')
  assert.equal(
    outcome('Stopped at go to 1.00 -2.00. No way there'),
    'Stopped at go to the spot. No way there',
  )
})

test('a lost duck is nowhere, and the map says what to do', () => {
  assert.deepEqual(whereabouts(duck(), grid), seen.pose)
  const lost = duck({ seen: { ...seen, pose: null, lost: 'carried' } })
  assert.equal(whereabouts(lost, { ...grid, pose: seen.pose }), null)
  assert.equal(doing(lost, grid).kind, 'lost')
  assert.match(doing(lost, grid).detail, /^Someone carried it\. Let it look around/)
  assert.equal(whereabouts(duck({ trouble: 'No recent samples' }), grid), null)
})

test('the map says what the duck does and knows', () => {
  const kind = (map, more, at = grid) => doing(duck(map, more), at).kind
  assert.equal(kind({ seen: null }), 'waiting')
  assert.equal(kind({}, {}, null), 'waiting')
  assert.equal(kind({ trouble: 'mapd is off' }), 'trouble')
  assert.equal(kind({ seen: { ...seen, keyframes: 0 } }), 'empty')
  assert.equal(kind({ seen: { ...seen, keyframes: 1 } }), 'new')
  assert.equal(kind({}, { online: false }), 'trouble')
  assert.equal(kind({}, { games: ['solo'] }), 'playing')
  const trip = doing(
    duck(
      {
        route: [
          [0, 0],
          [1, 0],
          [1, 1],
        ],
      },
      walking('go to Kitchen'),
    ),
    grid,
  )
  assert.deepEqual([trip.title, trip.detail], ['On its way to Kitchen', '2.0 m to go'])
  assert.equal(doing(duck({}, walking('go to (1.20, 0.40)')), grid).title, 'On its way')
  assert.equal(doing(duck({}, walking('look all around')), grid).kind, 'looking')
  const places = [{ name: 'Kitchen', x: 0.1, y: 0 }]
  assert.deepEqual(doing(duck({ places }), grid), {
    kind: 'here',
    title: 'Where should Sky go?',
    detail: 'It is at Kitchen.',
  })
  assert.equal(doing(duck({ places: [{ name: 'Sofa', x: 4, y: 0 }] }), grid).detail, '')
})
