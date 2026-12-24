import { test } from 'node:test'
import assert from 'node:assert/strict'
import { advise } from '../src/care/advice.ts'

const duck = change => ({
  name: 'Sky',
  mode: 'robot',
  online: true,
  allow_motion: true,
  error: '',
  safety: {},
  readiness: { homed: true, enabled: true },
  health: { battery: { percent: 80 }, healthy: true },
  control: {},
  ...change,
})
const links = { radio: true, why: '', host: 'sky.local' }
const titles = (change, read = {}, link = links) => advise(duck(change), read, link).map(a => a.title)
const failed = { 'system.services': [{ unit: 'mapd.service', state: 'failed' }] }

test('nothing is said about a duck that is well', () => {
  assert.deepEqual(titles(), [])
  assert.deepEqual(titles({ mode: 'sim', health: { battery: { percent: 5 } } }), [])
})

test('the most urgent comes first', () => {
  const list = advise(duck({ safety: { fallen: true }, allow_motion: false }), failed, links)
  assert.deepEqual(
    list.map(a => a.level),
    ['now', 'soon', 'idea'],
  )
  assert.equal(list[0].go, 'up')
})

test('a duck that plays lying down has not fallen', () => {
  assert.deepEqual(titles({ safety: { fallen: true }, control: { effect: 'photo' } }), [])
})

test('a low battery is soon, then now', () => {
  assert.deepEqual(titles({ health: { battery: { percent: 29 } } }), ['Charge it soon'])
  assert.deepEqual(titles({ health: { battery: { percent: 14 } } }), ['Charge it now'])
})

test('an offline duck gets a way to look for it', () => {
  const away = { online: false }
  assert.deepEqual(titles(away, {}, { ...links, host: '' }), ['Sky has no address yet'])
  assert.deepEqual(titles(away), ['Sky is offline', 'Its settings still answer'])
  // Away on somebody's phone: the list of its networks answers from everywhere.
  assert.deepEqual(titles(away, {}, { ...links, networks: true }), ['Sky is offline', 'It is switched on'])
  const [first] = advise(duck({ ...away, error: 'Check the robot, LAN and setup code' }), {}, links)
  assert(!first.text.includes('LAN'), 'Plain words for what the server says')
  assert.deepEqual(titles(away, {}, { ...links, radio: false }), [
    'Sky is offline',
    'Did its address change?',
  ])
})

test('programs that restart for an update are no problem of their own', () => {
  assert.deepEqual(titles({}, failed), ['One of its programs is not running'])
  const read = { ...failed, 'update.status': [{ component: 'daemon', phase: 'installing' }] }
  assert.deepEqual(titles({}, read), ['Sky is updating'])
})
