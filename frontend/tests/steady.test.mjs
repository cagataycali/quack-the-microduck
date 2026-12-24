import { test } from 'node:test'
import assert from 'node:assert/strict'
import { follow, steady } from '../src/steady.ts'

const tag = (id, x = 100, tip = 20) => ({
  id,
  corners_px: [
    [x - 9, 41],
    [x + 9, 41],
    [x + 9, 59],
    [x - 9, 59],
  ],
  center_px: [x, 50],
  axes_px: [
    [x + tip, 50],
    [x, 50 - tip],
    [x - 4, 44],
  ],
})
const lane = { center_px: [240, 232] }
const reading = (tags, more) => ({ size: [960, 540], tags, issue: 'incomplete', lane: null, ...more })
const ids = r => r?.tags.map(t => t.id + (t.late ? ' late' : ''))

test('a tag that one picture misses stays, and goes when it is really gone', () => {
  let shown = steady(null, reading([tag(194), tag(195, 200)]), 0)
  assert.deepEqual(ids(shown), ['194', '195'])
  shown = steady(shown, reading([tag(195, 200)]), 90)
  assert.deepEqual(ids(shown), ['194 late', '195'])
  shown = steady(shown, reading([tag(194), tag(195, 200)]), 180)
  assert.deepEqual(ids(shown), ['194', '195'])
  shown = steady(shown, reading([tag(195, 200)]), 500)
  shown = steady(shown, reading([tag(195, 200)]), 590)
  assert.deepEqual(ids(shown), ['195'])
})

test('pictures without any reading do not clear the tags at once', () => {
  const shown = steady(steady(null, reading([tag(194)]), 0), null, 100)
  assert.deepEqual(ids(shown), ['194 late'])
  assert.equal(steady(shown, null, 500), null)
  assert.equal(steady(null, null, 0), null)
})

test('arrows follow their tag without trembling', () => {
  const shown = steady(steady(null, reading([tag(194, 100, 20)]), 0), reading([tag(194, 130, 24)]), 90)
  assert.deepEqual(shown.tags[0].center_px, [130, 50])
  assert.deepEqual(shown.tags[0].axes_px[0], [152, 50])
  const flat = { ...tag(194), axes_px: null }
  assert(!steady(shown, reading([flat]), 180).tags[0].axes_px)
})

test('two tags with the same number both stay', () => {
  let shown = steady(null, reading([tag(194, 100), tag(194, 300)]), 0)
  shown = steady(shown, reading([tag(194, 302)]), 90)
  assert.deepEqual(
    shown.tags.map(t => [t.center_px[0], t.late]),
    [
      [302, false],
      [100, true],
    ],
  )
})

test('the bar holds while a tag is missing, not when the layout is wrong', () => {
  const all = [194, 195, 196, 197].map((id, i) => tag(id, 100 + i * 60))
  const good = steady(null, reading(all, { issue: null, lane }), 0)
  assert.equal(steady(good, reading(all.slice(1)), 90).lane, lane)
  assert.equal(steady(good, reading(all, { issue: 'layout' }), 90).lane, null)
  assert.equal(steady(good, reading([]), 500).lane, null)
})

test('a picture of another size starts afresh', () => {
  const shown = steady(null, reading([tag(194)]), 0)
  assert.deepEqual(ids(steady(shown, reading([], { size: [540, 960] }), 90)), [])
})

const box = (label, x, y = 0.3) => ({ label, score: 0.8, box: [x, y, x + 0.2, y + 0.3] })
const seen = list => list.map(b => b.label + (b.late ? ' late' : ''))

test('a box keeps its identity while it moves, whatever the order', () => {
  const first = follow([], [box('couch', 0.1), box('person', 0.6)], 0)
  const next = follow(first, [box('person', 0.63), box('couch', 0.12)], 400)
  assert.equal(next[0].key, first[1].key)
  assert.equal(next[1].key, first[0].key)
  assert.notEqual(first[0].key, first[1].key)
})

test('a box that is missed once stays a moment, and comes back as the same one', () => {
  const first = follow([], [box('couch', 0.1)], 0)
  const gap = follow(first, [], 1000)
  assert.deepEqual(seen(gap), ['couch late'])
  assert.equal(follow(gap, [box('couch', 0.1)], 1100)[0].key, first[0].key)
  assert.deepEqual(follow(gap, [], 1300), [])
})

test('what is now taken for something else replaces the old box', () => {
  const first = follow([], [box('couch', 0.1)], 0)
  assert.deepEqual(seen(follow(first, [box('chair', 0.12)], 400)), ['chair'])
})
