import { test } from 'node:test'
import assert from 'node:assert/strict'
import { chooseInput, EchoGuard, resampler, toPcm } from '../src/media.ts'

const tone = (length, rate, volume = 0.5, offset = 0) =>
  Float32Array.from({ length }, (_, i) => volume * Math.sin((2 * Math.PI * 440 * (i + offset)) / rate))

test('the microphone is converted to the rate each voice model wants', () => {
  for (const [from, to] of [
    [48000, 24000],
    [48000, 16000],
    [44100, 24000],
    [44100, 16000],
    [16000, 24000],
    [24000, 24000],
  ]) {
    const convert = resampler(from, to)
    const out = []
    for (let i = 0; i < from; i += 1024) out.push(...convert(tone(1024, from, 0.5, i)))
    const seconds = Math.ceil(from / 1024) * (1024 / from)
    assert(Math.abs(out.length - to * seconds) < 4, `${from} to ${to} keeps time`)
    let crossings = 0
    for (let i = 1; i < out.length; i++) if (out[i - 1] < 0 && out[i] >= 0) crossings++
    assert(Math.abs(crossings - 440 * seconds) < 3, `${from} to ${to} keeps pitch`)
    const peak = Math.max(...out)
    assert(peak > 0.45 && peak <= 0.51, `${from} to ${to} keeps level`)
  }
  assert.deepEqual([...toPcm(Float32Array.of(0, 2, -2))], [0, 32767, -32767])
})

test('the duck does not hear itself, and a person can interrupt', () => {
  const guard = new EchoGuard()
  const rate = 48000
  const say = (volume, speaking) => guard.check(tone(1024, rate, volume), rate, speaking)
  assert.equal(say(0.4, false), 'open')
  for (let i = 0; i < 100; i++) assert.equal(say(0.08, true), 'echo')
  const heard = Array.from({ length: 20 }, () => say(0.5, true))
  assert.equal(heard[0], 'echo', 'One loud click is not a person')
  assert.equal(heard.filter(v => v === 'interrupt').length, 1)
  assert.equal(heard.at(-1), 'open')
  assert.equal(say(0.08, false), 'open')
  assert.equal(say(0.08, true), 'echo', 'The next reply is guarded again')
})

test('phone cameras and microphones require an explicit choice on a Mac', () => {
  for (const kind of ['audioinput', 'videoinput']) {
    const devices = ['iPhone', 'USB', 'MacBook Pro'].map(label => ({ kind, label, deviceId: label }))
    assert.equal(chooseInput(devices, kind, '')?.deviceId, 'MacBook Pro')
    assert.equal(chooseInput(devices, kind, 'iPhone')?.deviceId, 'iPhone')
    assert.equal(chooseInput(devices.slice(0, 1), kind, 'gone'), undefined)
  }
})
