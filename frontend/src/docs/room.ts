// room.ts: the flat that grows around the landing page's duck in "Roam". The duck of the page is recorded on an empty
// floor; this puts the walls where its walk leaves room for them, so it leaves the living room, turns in the hall and
// finds the cat in the kitchen. Everything is in metres from where the walk began.
import * as T from 'three'

type Box = [x0: number, y0: number, x1: number, y1: number, seen: number]
const HIGH = 0.1
const THICK = 0.02
// The last number is when the duck has seen the part, from 0, the start of its walk, to 1, its end.
const walls: Box[] = [
  [-0.5, -0.42, 0.5, -0.42, 0.02],
  [-0.5, -0.42, -0.5, 0.42, 0.05],
  [-0.5, 0.42, -0.12, 0.42, 0.1],
  [0.18, 0.42, 0.5, 0.42, 0.14],
  [0.5, -0.42, 0.5, -0.16, 0.16],
  [0.5, 0.16, 0.5, 0.42, 0.2],
  [0.5, -0.42, 1.65, -0.42, 0.26],
  [1.2, -0.42, 1.2, -0.02, 0.3],
  [1.2, 0.26, 1.2, 0.42, 0.33],
  [1.65, -0.42, 1.65, 0.42, 0.36],
  [0.5, 0.42, 0.78, 0.42, 0.4],
  [1.14, 0.42, 1.65, 0.42, 0.43],
  [0.5, 0.42, 0.5, 1.28, 0.5],
  [1.65, 0.42, 1.65, 1.28, 0.55],
  [0.5, 1.28, 1.65, 1.28, 0.6],
  [-0.5, 0.42, -0.5, 1.28, 0.64],
  [-0.5, 1.28, 0.5, 1.28, 0.68],
]
const floors: Box[] = [
  [-0.5, -0.42, 0.5, 0.42, 0],
  [0.5, -0.42, 1.2, 0.42, 0.18],
  [1.2, -0.42, 1.65, 0.42, 0.32],
  [0.5, 0.42, 1.65, 1.28, 0.42],
  [-0.5, 0.42, 0.5, 1.28, 0.6],
]
// Things that stand in the rooms: a box, its height, and whether it is soft.
const things: [...Box, high: number, soft: boolean][] = [
  [-0.46, -0.14, -0.3, 0.32, 0.08, 0.05, true],
  [-0.46, -0.14, -0.41, 0.32, 0.08, 0.1, true],
  [-0.14, -0.38, 0.22, -0.31, 0.12, 0.12, false],
  [0.6, 1.12, 1.25, 1.24, 0.6, 0.09, false],
  [0.56, 0.62, 0.72, 0.9, 0.57, 0.07, false],
  [1.35, -0.38, 1.6, -0.14, 0.38, 0.05, false],
  [-0.42, 0.78, 0.02, 1.2, 0.7, 0.06, true],
]
const names: [text: string, x: number, y: number, seen: number, cat?: true][] = [
  ['sofa', -0.08, 0.22, 0.12],
  ['hall', 0.86, -0.28, 0.3],
  ['kitchen', 0.9, 1.03, 0.6],
  ['cat, 12 min ago', 1.35, 0.56, 0.66, true],
]
const CAT = { x: 1.38, y: 0.76, seen: 0.62 }

const WAY: [number, number][] = [
  [0, 0],
  [0.81, 0],
  [1.1, 0.76],
]

function write(text: string, color: string) {
  const canvas = document.createElement('canvas')
  const ctx = canvas.getContext('2d')!
  const font = '600 64px Inter, system-ui, sans-serif'
  ctx.font = font
  canvas.width = Math.ceil(ctx.measureText(text).width) + 16
  canvas.height = 88
  ctx.font = font
  ctx.fillStyle = color
  ctx.textBaseline = 'middle'
  ctx.fillText(text, 8, 46)
  const map = new T.CanvasTexture(canvas)
  map.colorSpace = T.SRGBColorSpace
  map.anisotropy = 8
  const high = 0.105
  return new T.Mesh(
    new T.PlaneGeometry((high * canvas.width) / canvas.height, high),
    new T.MeshBasicMaterial({ map, transparent: true, depthWrite: false, toneMapped: false }),
  )
}

function cat(color: string) {
  const group = new T.Group()
  const fur = new T.MeshStandardMaterial({ color, roughness: 0.7, envMapIntensity: 0.3 })
  const add = (
    shape: T.BufferGeometry,
    x: number,
    y: number,
    z: number,
    turn?: [number, number, number],
  ) => {
    const mesh = new T.Mesh(shape, fur)
    mesh.position.set(x, y, z)
    if (turn) mesh.rotation.set(...turn)
    group.add(mesh)
  }
  // A cat that sits and waits: a round back, a round head, two ears and a tail around its feet.
  const back = new T.SphereGeometry(0.034, 24, 18)
  back.scale(1, 0.86, 1.25)
  add(back, 0, 0, 0.04)
  add(new T.SphereGeometry(0.024, 24, 18), 0.018, 0, 0.094)
  for (const side of [-1, 1])
    add(new T.ConeGeometry(0.0095, 0.02, 12), 0.016, side * 0.0135, 0.119, [Math.PI / 2, 0, 0])
  add(new T.TorusGeometry(0.036, 0.0065, 10, 28, Math.PI * 1.1), 0.004, 0.002, 0.0075, [
    0,
    0,
    -Math.PI * 0.2,
  ])
  return group
}

const bounce = (t: number) => {
  const k = Math.min(1, Math.max(0, t))
  return 1 + 2.1 * Math.pow(k - 1, 3) + 1.1 * Math.pow(k - 1, 2)
}

export function buildRoom(css: CSSStyleDeclaration) {
  const color = (name: string) => css.getPropertyValue(name).trim()
  const group = new T.Group()
  group.visible = false
  const parts: { seen: number; show: (k: number) => void }[] = []

  const plaster = new T.MeshStandardMaterial({
    color: color('--panel'),
    roughness: 0.8,
    envMapIntensity: 0.3,
  })
  const wood = new T.MeshStandardMaterial({ color: '#e7d9bd', roughness: 0.75, envMapIntensity: 0.35 })
  const cloth = new T.MeshStandardMaterial({ color: '#7fcfa3', roughness: 0.9, envMapIntensity: 0.3 })
  const block = ([x0, y0, x1, y1]: number[], high: number, material: T.Material) => {
    const shape = new T.BoxGeometry(x1 - x0, y1 - y0, high)
    shape.translate(0, 0, high / 2)
    const mesh = new T.Mesh(shape, material)
    mesh.position.set((x0 + x1) / 2, (y0 + y1) / 2, 0.001)
    group.add(mesh)
    return mesh
  }
  const rise = (mesh: T.Object3D, seen: number) =>
    parts.push({
      seen,
      show(k) {
        mesh.visible = k > 0
        mesh.scale.z = Math.max(0.001, bounce(k))
      },
    })
  for (const [x0, y0, x1, y1, seen] of walls) {
    const h = THICK / 2
    rise(block([x0 - h, y0 - h, x1 + h, y1 + h], HIGH, plaster), seen)
  }
  for (const [x0, y0, x1, y1, seen, high, soft] of things)
    rise(block([x0, y0, x1, y1], high, soft ? cloth : wood), seen)

  for (const [x0, y0, x1, y1, seen] of floors) {
    const mesh = new T.Mesh(
      new T.PlaneGeometry(x1 - x0, y1 - y0),
      new T.MeshBasicMaterial({
        color: color('--mint'),
        transparent: true,
        depthWrite: false,
        toneMapped: false,
      }),
    )
    mesh.position.set((x0 + x1) / 2, (y0 + y1) / 2, 0.0006)
    mesh.renderOrder = -2
    group.add(mesh)
    parts.push({ seen, show: k => void (mesh.material.opacity = Math.min(1, Math.max(0, k))) })
  }
  for (const [text, x, y, seen, isCat] of names) {
    const mesh = write(text, color(isCat ? '--amber' : '--ink'))
    mesh.position.set(x, y, 0.0016)
    group.add(mesh)
    parts.push({ seen, show: k => void (mesh.material.opacity = Math.min(1, Math.max(0, k))) })
  }
  const friend = cat('#ffa817')
  friend.position.set(CAT.x, CAT.y, 0)
  friend.rotation.z = Math.PI
  group.add(friend)
  parts.push({
    seen: CAT.seen,
    show(k) {
      friend.visible = k > 0
      friend.scale.setScalar(Math.max(0.001, bounce(k)))
    },
  })

  // The way it walked, drawn on the floor behind it.
  const steps: T.Mesh[] = []
  const dot = new T.CircleGeometry(0.009, 16)
  const paint = new T.MeshBasicMaterial({ color: color('--accent'), toneMapped: false })
  for (let leg = 1; leg < WAY.length; leg++) {
    const [a, b] = [WAY[leg - 1], WAY[leg]]
    const long = Math.hypot(b[0] - a[0], b[1] - a[1])
    for (let d = 0; d < long; d += 0.052) {
      const mesh = new T.Mesh(dot, paint)
      mesh.position.set(a[0] + ((b[0] - a[0]) * d) / long, a[1] + ((b[1] - a[1]) * d) / long, 0.0022)
      mesh.visible = false
      group.add(mesh)
      steps.push(mesh)
    }
  }

  return {
    group,
    // How much the duck has seen, how clearly the flat stands there at all, and how far it has walked, all 0 to 1.
    show(seen: number, there: number, walked: number) {
      group.visible = there > 0.002
      if (!group.visible) return
      for (const part of parts) part.show(Math.min((seen - part.seen) / 0.1, there * 1.4))
      steps.forEach((step, i) => (step.visible = there > 0.5 && i < walked * steps.length))
    },
  }
}
