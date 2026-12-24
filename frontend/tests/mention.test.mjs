import assert from 'node:assert/strict'
import { test } from 'node:test'
import { has, mention, toggle } from '../src/mention.ts'

const [basket, spot, one, twelve, crown] = [
  { id: 198, name: 'Sock basket' },
  { id: 110, name: 'Waypoint 1' },
  { id: 1, name: null },
  { id: 12 },
  { id: 140, name: 'Crown tag 1' },
]

test('picked tags are written into the message', () => {
  assert.equal(toggle('', basket), 'Sock basket (tag 198) ')
  assert.equal(toggle('go to', basket), 'go to Sock basket (tag 198) ')
  assert.equal(toggle('go to ', one), 'go to tag 1 ')
  const both = toggle(toggle('', basket), spot)
  assert.equal(both, 'Sock basket (tag 198), Waypoint 1 (tag 110) ')
  assert.equal(toggle(both, one), 'Sock basket (tag 198), Waypoint 1 (tag 110), tag 1 ')
})

test('taking one out leaves the rest alone', () => {
  const both = 'Sock basket (tag 198), Waypoint 1 (tag 110) '
  assert.equal(toggle(both, basket), 'Waypoint 1 (tag 110) ')
  assert.equal(toggle(both, spot), 'Sock basket (tag 198) ')
  assert.equal(toggle('go to Sock basket (tag 198) ', basket), 'go to ')
  assert.equal(toggle('look at tag 1 and jump', one), 'look at and jump')
  for (const draft of ['', 'go to ', both])
    for (const tag of [one, twelve]) assert.equal(toggle(toggle(draft, tag), tag), draft, draft)
})

test('one tag is never taken for another', () => {
  assert.equal(mention(crown), 'Crown tag 1 (tag 140)')
  assert.ok(has('look at tag 1.', one) && has('tag 1', one) && has('look at Sock basket (tag 198)', basket))
  for (const draft of ['tag 12', 'Foo (tag 1)', 'Crown tag 1 (tag 140)', 'hashtag 1', ''])
    assert.ok(!has(draft, one), draft)
})
