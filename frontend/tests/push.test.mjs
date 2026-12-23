import { test } from 'node:test'
import assert from 'node:assert/strict'
import { shape } from '../src/push.ts'

test('a thumb that rests in the middle asks for nothing', () => {
  for (const at of [
    [0, 0],
    [0.1, -0.1],
    [0, 0.15],
    [NaN, 0],
  ])
    assert.deepEqual(shape(...at), [0, 0])
})

test('the rim asks for everything, and further out for no more', () => {
  assert.deepEqual(shape(0, 1), [0, 1])
  assert.deepEqual(shape(0, 9), [0, 1])
  assert.deepEqual(shape(-1, 0), [-1, 0])
  const [right, up] = shape(5, 5)
  assert(Math.hypot(right, up) <= 1.001)
})

test('a thumb a little beside straight walks straight', () => {
  assert.equal(shape(0.1, 0.9)[0], 0)
  assert.equal(shape(-0.9, 0.1)[1], 0)
  assert(shape(0.4, 0.8)[0] > 0.2)
})

test('it starts softly', () => {
  const [, slow] = shape(0, 0.2)
  assert(slow > 0 && slow < 0.06)
  assert(shape(0, 0.5)[1] < 0.5)
})
