import { test } from 'node:test'
import assert from 'node:assert/strict'
import { hearing, neighbours, nearness } from '../src/hearing.ts'

const duck = (id, name, beacon, nearby = []) => ({ id, name, beacon, nearby })

test('a duck names the ducks it hears, loudest first, in words', () => {
  const sky = duck('sky', 'Sky', 0x3d2a)
  const me = duck('duck', 'Duck', 0x10, [
    { id: 0x3d2a, rssi: -55, age: 40, singing: true },
    { id: 0x1f, rssi: -84, age: 900, singing: false },
  ])
  assert.equal(hearing(me, [me, sky]), 'Hears Sky right beside it, Duck 001F far away')
  assert.deepEqual(
    neighbours(me, [me, sky]).map(d => [d.name, d.rssi, d.singing]),
    [
      ['Sky', -55, true],
      ['Duck 001F', -84, false],
    ],
  )
  assert.equal(hearing(duck('sun', 'Sun', null), [me, sky]), null, 'older firmware says nothing')
  assert.equal(hearing({ id: 'old', name: 'Old' }, []), null)
})

test('signal strength reads as rough nearness', () => {
  assert.deepEqual([-50, -60, -65, -75, -90, null].map(nearness), [
    'right beside it',
    'right beside it',
    'nearby',
    'across the room',
    'far away',
    'in range',
  ])
})
