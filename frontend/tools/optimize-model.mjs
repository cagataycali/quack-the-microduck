import { readFileSync } from 'node:fs'
import { MeshoptEncoder, MeshoptSimplifier } from 'meshoptimizer'

await Promise.all([MeshoptSimplifier.ready, MeshoptEncoder.ready])
const raw = readFileSync(0)
const base = raw.byteOffset
const start = 8 + raw.readUInt32LE(4)
const model = JSON.parse(raw.subarray(8, start).toString())
const output = []
let length = 0
for (const [name, part] of Object.entries(model.meshes)) {
  const off = base + start + part.offset
  const n = part.vertices
  const original = new Uint16Array(raw.buffer, off, n * 3)
  const normals = new Int8Array(raw.buffer, off + n * 6, n * 3)
  const light = new Uint8Array(raw.buffer, off + n * 9, n)
  const indices = new Uint32Array(new Uint16Array(raw.buffer, off + n * 10, part.triangles * 3))
  const p = new Float32Array(n * 3)
  const attrib = new Float32Array(n * 4)
  for (let i = 0; i < n; i++) {
    for (let axis = 0; axis < 3; axis++) {
      const j = 3 * i + axis
      p[j] = part.lo[axis] + (original[j] * part.span[axis]) / 65535
      attrib[4 * i + axis] = normals[j] / 127
    }
    attrib[4 * i + 3] = light[i] / 255
  }
  const principal = /head|jaw|shell|lens|face|noenoeil|sole|foot/.test(name)
  const budget = principal ? 0.23 : 0.12
  const target = Math.max(80, Math.floor(part.triangles * budget)) * 3
  const [small] = MeshoptSimplifier.simplifyWithAttributes(
    indices,
    p,
    3,
    attrib,
    4,
    [0.017, 0.017, 0.017, 0.006],
    null,
    Math.min(indices.length, target),
    principal ? 0.003 : 0.008,
    ['Permissive', 'Prune'],
  )
  const [remap, count] = MeshoptEncoder.reorderMesh(small, true, false)
  if (!count || count >= 65536) throw new Error('Bad mesh ' + name)
  const block = Buffer.alloc(count * 10 + small.length * 2)
  for (let prev = 0; prev < remap.length; prev++) {
    const next = remap[prev]
    if (next >= count) continue
    for (let axis = 0; axis < 3; axis++) {
      block.writeUInt16LE(original[prev * 3 + axis], next * 6 + axis * 2)
      block.writeInt8(normals[prev * 3 + axis], count * 6 + next * 3 + axis)
    }
    block[count * 9 + next] = light[prev]
  }
  for (let i = 0; i < small.length; i++) block.writeUInt16LE(small[i], count * 10 + i * 2)
  Object.assign(part, { vertices: count, triangles: small.length / 3, offset: length })
  length += block.length
  output.push(block)
}

const data = Buffer.from(JSON.stringify(model))
const header = Buffer.alloc(8 + 4 * Math.ceil(data.length / 4), 32)
header.write('MDK1')
header.writeUInt32LE(header.length - 8, 4)
data.copy(header, 8)
const triangles = model.parts.reduce((sum, p) => sum + model.meshes[p.mesh].triangles, 0)
console.error('Runtime model uses', triangles, 'triangles and', header.length + length, 'bytes')
process.stdout.write(Buffer.concat([header, ...output]))
