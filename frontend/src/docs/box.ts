// box.ts: the box a duck comes in, for the opening of the Quickstart. Its lid opens, its sides fall to the floor, and
// the duck walks out over them. Everything is in metres around where the duck stood.
import * as T from 'three'
import { clamp, smooth } from './stage'

const WIDE = 0.25
const HIGH = 0.3
const LID = WIDE / 2 - 0.001
const THICK = 0.004

// What is printed on the side: the command that brings the duck, and its feet as a stamp.
function print(color: string) {
  const canvas = document.createElement('canvas')
  canvas.width = 512
  canvas.height = Math.round((512 * HIGH) / WIDE)
  const ctx = canvas.getContext('2d')!
  const map = new T.CanvasTexture(canvas)
  map.colorSpace = T.SRGBColorSpace
  map.anisotropy = 8
  const font = '700 62px "JetBrains Mono", Menlo, Consolas, monospace'
  function draw() {
    ctx.fillStyle = color
    ctx.fillRect(0, 0, canvas.width, canvas.height)
    ctx.fillStyle = 'rgba(58, 38, 16, .78)'
    ctx.textAlign = 'center'
    ctx.font = font
    ctx.fillText('make start', 256, 372)
    ctx.beginPath()
    for (const x of [196, 272]) ctx.roundRect(x, 206, 44, 82, [20, 20, 8, 8])
    ctx.fill()
    map.needsUpdate = true
  }
  draw()
  // The site's own letters may arrive later than the box.
  document.fonts.load(font).then(draw, () => {})
  return map
}

export function buildBox(css: CSSStyleDeclaration) {
  const dark = css.colorScheme.includes('dark')
  const group = new T.Group()
  group.visible = false
  const card = (color: string) =>
    new T.MeshStandardMaterial({ color, roughness: 0.92, envMapIntensity: dark ? 0.2 : 0.32 })
  const paper = card('#cfb08a')
  const inside = card('#bd9d76')
  const printed = card('#ffffff')
  printed.map = print('#cfb08a')
  // A sheet that turns on its lower edge; +x is its outer side.
  const sheet = (wide: number, high: number, face: T.Material) => {
    const hinge = new T.Group()
    const shape = new T.BoxGeometry(THICK, wide, high)
    shape.translate(0, 0, high / 2)
    // The print stands upright on the outer side.
    const [at, uv] = [shape.attributes.position, shape.attributes.uv]
    for (let i = 0; i < 4; i++) uv.setXY(i, at.getY(i) / wide + 0.5, at.getZ(i) / high)
    hinge.add(new T.Mesh(shape, [face, inside, paper, paper, paper, paper]))
    return hinge
  }
  const sides = [0, 1, 2, 3].map(i => {
    const turn = new T.Group()
    turn.rotation.z = (i * Math.PI) / 2
    const side = sheet(WIDE, HIGH, i % 2 ? paper : printed)
    side.position.set(WIDE / 2, 0, -THICK)
    const lid = sheet(WIDE - 0.004, LID, paper)
    lid.position.z = HIGH
    side.add(lid)
    turn.add(side)
    group.add(turn)
    return { side, lid, late: [0, 0.1, 0.05, 0.14][i] }
  })
  return {
    group,
    // How far it is open, 0 to 1, and where it stands from the duck.
    show(share: number, x: number, y: number) {
      group.visible = share > 0
      group.position.set(-x, -y, 0)
      for (const [i, { side, lid, late }] of sides.entries()) {
        // The lid folds in over the opening; two of its flaps lie under the other two.
        const up = smooth((share - 0.04 - (i % 2 ? 0 : 0.1)) / 0.3)
        const fall = clamp((share - 0.46 - late) / 0.36)
        const down = fall ** 2.2
        lid.rotation.y = -Math.PI / 2 + up * (Math.PI / 2 + 0.5 * (1 - down)) + (i % 2 ? -0.012 : 0)
        side.rotation.y = (down * Math.PI) / 2
      }
    },
  }
}
