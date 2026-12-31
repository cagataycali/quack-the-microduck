import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { Vector3 } from 'three'
import { loadDuck } from '../src/model.ts'

const file = readFileSync(new URL('../public/duck.bin', import.meta.url))
const offset = 8 + file.readUInt32LE(4)
const model = JSON.parse(file.subarray(8, offset).toString())

test('the kinematic tree resolves every joint in IPC order', () => {
  assert.equal(file.toString('ascii', 0, 4), 'MDK1')
  assert(file.length < 1_200_000)
  assert(model.parts.reduce((sum, p) => sum + model.meshes[p.mesh].triangles, 0) < 140_000)
  assert.equal(model.stand.length, 15)
  assert.deepEqual(model.joints.slice(5, 10), [
    'neck_pitch',
    'head_pitch',
    'head_yaw',
    'head_roll',
    'mouth',
  ])
  const hinges = [9]
  model.bodies.forEach((body, i) => {
    assert(body.parent < i && body.parent >= -1)
    if (body.joint >= 0) hinges.push(body.joint)
    assert(Math.abs(Math.hypot(...body.q) - 1) < 0.001)
  })
  assert.deepEqual(
    hinges.sort((a, b) => a - b),
    Array.from({ length: 15 }, (_, i) => i),
  )
  for (const part of model.parts) {
    assert(model.bodies[part.body])
    assert(model.meshes[part.mesh])
  }
})

test('packed geometry is complete, aligned and bounded', () => {
  let pos = offset
  for (const mesh of Object.values(model.meshes)) {
    assert.equal(offset + mesh.offset, pos)
    assert.equal(pos % 2, 0)
    const start = pos + mesh.vertices * 10
    pos = start + mesh.triangles * 6
    for (let i = start; i < pos; i += 2) assert(file.readUInt16LE(i) < mesh.vertices)
  }
  assert.equal(pos, file.length)
})

test('the beak opens downwards', async () => {
  const duck = await loadDuck('data:application/octet-stream;base64,' + file.toString('base64'))
  const jaw = duck.root.getObjectByName('jaw')
  const points = jaw.geometry.getAttribute('position')
  // Where each point of the lower half is, with the beak this far open, in radians.
  const at = open => {
    duck.pose(duck.rest.map((angle, joint) => (joint === 9 ? open : angle)))
    duck.root.updateMatrixWorld(true)
    return Array.from({ length: points.count }, (_, i) =>
      new Vector3().fromBufferAttribute(points, i).applyMatrix4(jaw.matrixWorld),
    )
  }
  const shut = at(0)
  const tip = shut.reduce((best, p, i) => (p.x > shut[best].x ? i : best), 0)
  const sinks = shut[tip].z - at(0.5)[tip].z
  assert(sinks > 0.01, `its tip sinks ${(sinks * 100).toFixed(1)} cm`)
})
