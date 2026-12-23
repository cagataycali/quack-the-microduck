import { test } from 'node:test'
import assert from 'node:assert/strict'
import { LINGER, SETTLE, Steady, none, suggested } from '../src/suggest.ts'

const chip = (label, say = label) => ({ label, say })

test('a duck shows its own suggestions, else those for the flock', () => {
  const chips = { all: [chip('All sit')], ducks: { duck: [chip('Go home')], sky: [] } }
  assert.equal(suggested(chips, 'duck')[0].label, 'Go home')
  assert.equal(suggested(chips, 'sky')[0].label, 'All sit')
  assert.equal(suggested(chips, 'ash')[0].label, 'All sit')
  assert.equal(suggested(chips)[0].label, 'All sit')
  assert.deepEqual(suggested(none, 'duck'), [])
})

test('a suggestion never changes under a finger', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  let now = 1000
  t.mock.method(performance, 'now', () => now)
  const drawn = []
  const row = new Steady([chip('One')], chips => drawn.push(chips[0].label))
  row.offer([chip('One')])
  assert.deepEqual(drawn, [], 'the same ones need no drawing')
  assert.ok(row.ready)

  row.offer([chip('Two')])
  assert.deepEqual(drawn, ['Two'])
  assert.ok(!row.ready, 'a tap on its way to the old one does not send the new one')
  now += SETTLE
  assert.ok(row.ready)

  row.hold()
  row.offer([chip('Three')])
  row.offer([chip('Four')])
  assert.equal(row.shown[0].label, 'Two')
  row.release()
  t.mock.timers.tick(LINGER - 1)
  assert.equal(row.shown[0].label, 'Two', 'the click still finds its chip')
  row.hold()
  t.mock.timers.tick(LINGER)
  assert.equal(row.shown[0].label, 'Two')
  row.release()
  t.mock.timers.tick(LINGER)
  assert.deepEqual(drawn, ['Two', 'Four'], 'only the newest comes')

  row.hold()
  row.offer([chip('Five')])
  row.offer([chip('Four')])
  row.release()
  t.mock.timers.tick(LINGER)
  assert.deepEqual(drawn, ['Two', 'Four'], 'taken back while it waited')
})
