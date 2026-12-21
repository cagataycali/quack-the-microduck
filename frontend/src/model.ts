import * as T from 'three'
import type { Body } from './api'

type XYZ = [number, number, number]
type Pose = { p: XYZ; q: [number, number, number, number] }
type MeshData = { offset: number; vertices: number; triangles: number; lo: XYZ; span: XYZ }
type Model = {
  bodies: (Pose & { parent: number; joint: number })[]
  parts: (Pose & { body: number; mesh: string })[]
  meshes: Record<string, MeshData>
  joints: string[]
  stand: number[]
}

export const colors = { cream: 0xffefd0, sky: 0x86c9ee, lavender: 0xc1b0ee, graphite: 0x44454a }
export type Shell = keyof typeof colors
const TRUNK = 0.12
const accent = 0xffa000
const rubber = 0x292b2b
const finishes: Record<string, number> = {
  ankle_left: accent,
  ankle_right: accent,
  foot_left: accent,
  foot_right: accent,
  bottom_head_shell: 0xff8a0a,
  jaw: 0xff9910,
  soft_mouth_top: 0xe85f09,
  jaw_soft: 0xff7b04,
  noenoeil: accent,
  lens: 0x17191a,
  face_part: 0x535559,
  m12_lens_holder: rubber,
  sole_left: 0x353939,
  sole_right: 0x353939,
  bearing_roll: rubber,
  trunk_base: 0x46474a,
  np_f970: 0x36373a,
  xl330: 0x323539,
  yaw2roll: 0xd4d2ca,
  upper_leg_rigidity_plate: 0xbdbbb7,
  neck_pitch: 0x36383d,
  leg: 0xd4d4d0,
  yaw_roll_motion: 0xd3d2ce,
  speaker: 0x222528,
}

function geometry(buffer: ArrayBuffer, start: number, mesh: MeshData) {
  const { vertices: n, triangles, lo, span } = mesh
  const base = start + mesh.offset
  const p = new Uint16Array(buffer, base, n * 3)
  const normal = new Int8Array(buffer, base + n * 6, n * 3)
  const ao = new Uint8Array(buffer, base + n * 9, n)
  const g = new T.BufferGeometry()
  const positions = new Float32Array(n * 3),
    color = new Float32Array(n * 3)
  for (let i = 0; i < p.length; i++) {
    positions[i] = lo[i % 3] + (p[i] * span[i % 3]) / 65535
    color[i] = 0.1 + 0.9 * Math.pow(ao[Math.floor(i / 3)] / 255, 1.14)
  }
  g.setAttribute('position', new T.BufferAttribute(positions, 3))
  g.setAttribute('normal', new T.BufferAttribute(normal, 3, true))
  g.setAttribute('color', new T.BufferAttribute(color, 3))
  g.setIndex(new T.BufferAttribute(new Uint16Array(buffer, base + n * 10, triangles * 3), 1))
  g.computeBoundingBox()
  return g
}

function place(node: T.Object3D, pose: Pose) {
  node.position.fromArray(pose.p)
  node.quaternion.fromArray(pose.q).normalize()
}

let downloaded: Promise<ArrayBuffer> | null = null

// The docs site serves the model from its own folder, so it passes the address in.
export async function loadDuck(url = '/duck.bin') {
  if (!downloaded) {
    downloaded = fetch(url)
      .then(r => {
        if (!r.ok) throw new Error('Model unavailable')
        return r.arrayBuffer()
      })
      .catch(e => {
        downloaded = null
        throw e
      })
  }
  const buffer = await downloaded
  const view = new DataView(buffer)
  if (view.getUint32(0) !== 0x4d444b31) throw new Error('Unexpected duck model')
  const length = view.getUint32(4, true)
  const model: Model = JSON.parse(new TextDecoder().decode(new Uint8Array(buffer, 8, length)))
  const meshes = new Map<string, T.BufferGeometry>()
  const materials = new Map<string, T.MeshStandardMaterial>()
  const root = new T.Group()
  const bones: T.Group[] = []
  const hinges: T.Group[] = []
  const soles: T.Mesh[] = []
  const shells: T.MeshStandardMaterial[] = []
  for (const body of model.bodies) {
    const anchor = new T.Group()
    place(anchor, body)
    const parent = body.parent >= 0 ? bones[body.parent] : root
    parent.add(anchor)
    const hinge = new T.Group()
    anchor.add(hinge)
    bones.push(hinge)
    if (body.joint >= 0) hinges[body.joint] = hinge
  }

  const jaw = new T.Group()
  jaw.position.set(-0.0013, 0, -0.018)
  hinges[8].add(jaw)
  hinges[9] = jaw
  for (const part of model.parts) {
    const name = part.mesh
    if (!meshes.has(name)) {
      meshes.set(name, geometry(buffer, 8 + length, model.meshes[name]))
      const metal = name.startsWith('seeed_bearing') || name === 'leg'
      const hue = metal ? 0xabaeb0 : finishes[name]
      const mat = new T.MeshStandardMaterial({
        color: hue ?? colors.cream,
        vertexColors: true,
        roughness: name === 'lens' ? 0.13 : metal ? 0.27 : 0.42,
        metalness: metal ? 0.7 : name === 'lens' ? 0.42 : 0.02,
        envMapIntensity: 0.25,
      })
      materials.set(name, mat)
      if (!hue) shells.push(mat)
    }
    const mesh = new T.Mesh(meshes.get(name)!, materials.get(name)!)
    mesh.name = name
    place(mesh, part)
    if (['jaw', 'jaw_soft'].includes(name)) {
      mesh.position.sub(jaw.position)
      jaw.add(mesh)
    } else {
      bones[part.body].add(mesh)
    }
    mesh.castShadow = mesh.receiveShadow = true
    if (name.startsWith('sole')) soles.push(mesh)
  }
  const box = new T.Box3()
  const turn = new T.Quaternion()
  const trunk = new T.Vector3()
  const up = new T.Vector3(0, 0, 1)
  let standing = 0
  function pose(angles: number[], heading = 0, body?: Body | null) {
    const [height, w, x, y, z] = body ?? [null, 1, 0, 0, 0]
    root.quaternion.set(x, y, z, w).normalize().premultiply(turn.setFromAxisAngle(up, heading))
    for (const [j, hinge] of hinges.entries()) {
      if (j === 9) hinge.rotation.y = -angles[j]
      else hinge.rotation.z = angles[j]
    }
    if (height != null) {
      trunk.set(0, 0, TRUNK).applyQuaternion(root.quaternion)
      root.position.set(-trunk.x, -trunk.y, TRUNK + standing + height - trunk.z)
      return
    }
    root.position.set(0, 0, 0)
    root.updateMatrixWorld(true)
    let floor = Infinity
    for (const sole of soles) {
      box.copy(sole.geometry.boundingBox!).applyMatrix4(sole.matrixWorld)
      floor = Math.min(floor, box.min.z)
    }
    root.position.z = -floor
  }
  pose(model.stand)
  standing = root.position.z
  return {
    root,
    pose,
    rest: model.stand,

    viewFromLens: (camera: T.PerspectiveCamera, x: number, y: number) => {
      const head = hinges[8]
      head.updateWorldMatrix(true, false)
      camera.position.set(0.0155, 0, -0.065).applyMatrix4(head.matrixWorld)
      camera.position.x += x
      camera.position.y += y
      head.getWorldQuaternion(camera.quaternion)
      camera.rotateZ(-Math.PI / 2)
    },
    color: (key: Shell) => shells.forEach(m => m.color.setHex(colors[key])),
  }
}
