import { test } from 'node:test'
import assert from 'node:assert/strict'
import { lasts, origin, reach, mishap, rehearsal, stepName } from '../src/moves.ts'

test('a move says where it was published, and one of the robot says nothing', () => {
  assert.deepEqual(origin({ source: 'friend/tiny#hop.onnx@abc' }), {
    id: 'friend/tiny#hop.onnx',
    sha: 'abc',
    repo: 'friend/tiny',
  })
  assert.equal(origin({ source: '' }), null)
})

test('a rehearsal plays like a recording and calls itself a rehearsal', () => {
  const frame = [1, 2, 0.1, 1, 0, 0, 0, 0.5, 0.6]
  const { title, take, frames } = rehearsal({ hz: 50, frames: [frame, frame], name: 'hop', seconds: 1 })
  assert.deepEqual([title, take.seconds, frames[1].t], ['Rehearsal', 1, 0.02])
  assert.deepEqual(frames[0].joints, [0.5, 0.6])
  assert.deepEqual(
    [frames[0].pose, frames[0].body],
    [
      [1, 2, 0],
      [0.1, 1, 0, 0, 0],
    ],
  )
})

test('a move that fell over or lay on the floor on the way says so', () => {
  assert.deepEqual(
    [mishap(true, false), mishap(true, true), mishap(false, true), mishap(false, false)],
    ['', 'tipped over', 'fell over', 'fell over'],
  )
})

test('what a move takes is said in words', () => {
  assert.deepEqual([lasts(2), lasts(0.52)], ['2 s', '0.5 s'])
  assert.equal(reach({ travel: 0.29, height: 0.03 }), 'moves 29 cm, 3 cm off the floor')
  assert.equal(reach({ travel: 0.01, height: 0 }), '')
})

test('a step has the name of its move, or its own words', () => {
  const moves = [{ name: 'tiny_hop', label: 'Tiny hop' }]
  assert.deepEqual(
    ['tiny_hop', 'walk forward 1', 'wait 2.5 s', 'happy_dance', 'sit', 'go to (1.20, -0.40)'].map(s =>
      stepName(s, moves),
    ),
    ['Tiny hop', 'Walk forward, 1 s', 'Wait, 2.5 s', 'Happy dance', 'Sit', 'Go to a spot'],
  )
})
