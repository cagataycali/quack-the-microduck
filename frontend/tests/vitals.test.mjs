import { test } from 'node:test'
import assert from 'node:assert/strict'
import { vitals } from '../src/vitals.ts'

const duck = (health = {}, hz = 49.8) => ({
  health: { motors: { max_c: 34.2 }, cpu_temp_c: 58.3, cpu_throttle: { level: 0 }, ...health },
  loop: hz == null ? null : { hz },
})
const warned = d => vitals(d).flatMap(v => (v.warn ? [v.label] : []))

test('says the numbers without fractions', () => {
  assert.deepEqual(
    vitals(duck()).map(v => v.label + ' ' + v.value),
    ['Motors 34 °C', 'Board 58 °C', 'Loop 50 Hz'],
  )
  assert.deepEqual(warned(duck()), [])
})

test('warns where the duck itself would', () => {
  assert.deepEqual(warned(duck({ motors: { max_c: 59.9 } })), [])
  assert.deepEqual(warned(duck({ motors: { max_c: 60 } })), ['Motors'])
  // A warm board is fine as long as it does not slow down.
  assert.deepEqual(warned(duck({ cpu_temp_c: 79 })), [])
  assert.deepEqual(warned(duck({ cpu_throttle: { level: 1 } })), ['Board'])
})

test('leaves out what the duck does not say', () => {
  assert.deepEqual(vitals({ health: {}, loop: null }), [])
  assert.deepEqual(
    vitals(duck({ motors: null, cpu_throttle: null })).map(v => v.label),
    ['Board', 'Loop'],
  )
})
