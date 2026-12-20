import * as T from 'three'
import type { Spot } from './api'

const bays = ['01', '02', '03', '04']
const paint = ['#007f54', '#317db2', '#7356a4', '#be5419']
const cones = [
  [0.55, 0.31],
  [0.55, -0.31],
  [1.05, -0.45],
  [1.05, 0.09],
  [1.57, 0.03],
  [1.57, 0.57],
  [-0.85, -0.82],
  [-0.34, 1.45],
  [-1.25, 1.23],
]

export function toys(markers = false) {
  const group = new T.Group()
  const ball = new T.Mesh(
    new T.SphereGeometry(0.03, 32, 20),
    new T.MeshStandardMaterial({ color: 0x8a3fd1, roughness: 0.42 }),
  )
  ball.castShadow = true
  ball.position.z = 0.03
  const dot = new T.Mesh(
    new T.CircleGeometry(0.014, 24),
    new T.MeshBasicMaterial({ color: 0xff2418, toneMapped: false }),
  )
  dot.position.z = 0.002
  group.add(ball, dot)
  if (markers) {
    for (const [toy, color] of [
      [ball, 0x813cd0],
      [dot, 0xff2418],
    ] as const) {
      const ring = new T.Mesh(
        new T.RingGeometry(0.046, 0.05, 48),
        new T.MeshBasicMaterial({ color, side: T.DoubleSide, transparent: true, opacity: 0.72 }),
      )
      ring.position.z = 0.001 - toy.position.z
      toy.add(ring)
    }
  }
  return {
    group,
    place(at?: Spot | null, spot?: Spot | null) {
      for (const [thing, where] of [
        [ball, at],
        [dot, spot],
      ] as const) {
        thing.visible = !!where
        if (where) {
          thing.position.x = where[0]
          thing.position.y = where[1]
        }
      }
    },
  }
}

function surface(w: number, h: number, draw: (ctx: CanvasRenderingContext2D) => void) {
  const canvas = document.createElement('canvas')
  canvas.width = w
  canvas.height = h
  draw(canvas.getContext('2d')!)
  const map = new T.CanvasTexture(canvas)
  map.colorSpace = T.SRGBColorSpace
  map.anisotropy = 4
  return map
}

function marker(ctx: CanvasRenderingContext2D, x: number, y: number, radius: number, color: string) {
  ctx.beginPath()
  ctx.arc(x, y, radius, 0, Math.PI * 2)
  ctx.fillStyle = color
  ctx.fill()
}

function floor() {
  return surface(2048, 2048, ctx => {
    ctx.fillStyle = '#dfe4e3'
    ctx.fillRect(0, 0, 2048, 2048)
    ctx.translate(1024, 1024)
    ctx.scale(512, -512)
    for (let i = -8; i <= 8; i++) {
      ctx.fillStyle = '#ccd4d2'
      ctx.fillRect(-2, i / 4, 4, 0.0025)
      ctx.fillRect(i / 4, -2, 0.0025, 4)
    }
    for (const col of paint) {
      ctx.fillStyle = col
      ctx.fillRect(1.87, -1.9, 0.035, 3.8)
      ctx.fillStyle = '#fbfffe'
      ctx.fillRect(1.84, -1.9, 0.022, 3.8)
      ctx.rotate(Math.PI / 2)
    }
    ctx.fillStyle = '#fafdfb'
    for (let x = 0.2; x < 1.75; x += 0.2) {
      const y = Math.sin((x - 0.55) * 5.2) * -0.17
      ctx.beginPath()
      ctx.moveTo(x + 0.06, y)
      ctx.lineTo(x, y + 0.05)
      ctx.lineTo(x, y - 0.05)
      ctx.fill()
    }
    for (const [x, y] of cones) {
      ctx.save()
      ctx.translate(x + 0.015, y - 0.02)
      ctx.scale(1, 1.25)
      const shadow = ctx.createRadialGradient(0, 0, 0.035, 0, 0, 0.126)
      shadow.addColorStop(0, '#20262373')
      shadow.addColorStop(1, '#171f1b00')
      ctx.fillStyle = shadow
      ctx.fillRect(-0.13, -0.13, 0.26, 0.26)
      ctx.restore()
    }
    for (let i = 0; i < 3; i++) {
      marker(ctx, -1, 0, 0.54 - 0.14 * i, i % 2 ? '#fafdfb' : '#4381ac')
      marker(ctx, -0.15, -1.29, 0.39 - 0.1 * i, i % 2 ? '#fafdfb' : '#e99934')
    }
    const fade = ctx.createLinearGradient(1.72, 0, 2, 0)
    fade.addColorStop(0, '#39443a00')
    fade.addColorStop(1, '#39443a55')
    for (let i = 0; i < 4; i++) {
      ctx.fillStyle = fade
      ctx.fillRect(1.72, -2, 0.28, 4)
      ctx.rotate(Math.PI / 2)
    }
  })
}

function wall(i: number) {
  return surface(2048, 1024, ctx => {
    const shade = ctx.createLinearGradient(0, 0, 0, 1024)
    shade.addColorStop(0, '#c5ceca')
    shade.addColorStop(0.5, '#f8faf7')
    shade.addColorStop(1, '#e2e6e3')
    ctx.fillStyle = shade
    ctx.fillRect(0, 0, 2048, 1024)
    ctx.fillStyle = paint[i]
    ctx.fillRect(0, 822, 2048, 32)
    ctx.fillRect(0, 864, 2048, 6)
    ctx.fillRect(882, 612, 284, 355)
    ctx.fillStyle = '#f7fffb'
    ctx.font = 'bold 184px Inter, sans-serif'
    ctx.textAlign = 'center'
    ctx.fillText(bays[i], 1024, 829)
    ctx.fillStyle = '#38433f'
    ctx.fillRect(0, 976, 2048, 48)
    ctx.fillStyle = '#68716c'
    ctx.fillRect(0, 976, 2048, 6)
    for (let x = 0; x < 2100; x += 256) {
      ctx.fillStyle = '#a4b5ae'
      ctx.fillRect(x, 190, 256, 342)
      const sky = ctx.createLinearGradient(0, 200, 0, 520)
      sky.addColorStop(0, '#cae2f2')
      sky.addColorStop(1, '#ffffff')
      ctx.fillStyle = sky
      ctx.fillRect(x + 5, 202, 245, 316)
      ctx.fillStyle = '#1d342419'
      ctx.fillRect(x, 535, 256, 8)
      ctx.fillStyle = '#eaf0eb'
      ctx.fillRect(x + 5, 294, 245, 7)
      ctx.fillStyle = '#414b481a'
      if (x !== 1024) ctx.fillRect(x, 546, 2, 425)
    }
  })
}

export function createCourse() {
  const room = new T.Scene()
  room.background = new T.Color(0xf6f8f7)
  const maps: T.Texture[] = []
  function plane(w: number, h: number, map: T.CanvasTexture) {
    const mesh = new T.Mesh(new T.PlaneGeometry(w, h), new T.MeshBasicMaterial({ map, toneMapped: false }))
    maps.push(map)
    room.add(mesh)
    return mesh
  }
  plane(4, 4, floor())
  for (let i = 0; i < 4; i++) {
    const panel = plane(4, 2, wall(i))
    const a = (i * Math.PI) / 2
    panel.rotation.order = 'ZXY'
    panel.rotation.x = Math.PI / 2
    panel.rotation.z = a - Math.PI / 2
    panel.position.set(2 * Math.cos(a), 2 * Math.sin(a), 1)
  }
  const sun = new T.DirectionalLight(0xfff6ed, 2.1)
  sun.position.set(-1, 1, 3)
  room.add(new T.AmbientLight(0xffffff, 1.9), sun)
  const orange = new T.MeshStandardMaterial({ color: 0xff5a0a, roughness: 0.45 })
  const rubber = new T.MeshStandardMaterial({ color: 0x393c3d })
  const stripe = new T.MeshStandardMaterial({ color: 0xfffdfa })
  const cone = new T.Group()
  const base = new T.Mesh(new T.BoxGeometry(0.14, 0.14, 0.012), rubber)
  base.position.z = 0.006
  cone.add(base)
  const radius = (h: number) => 0.064 - h * 0.27
  let prev = 0.012
  for (const top of [0.076, 0.102, 0.14, 0.166, 0.194]) {
    const shell = new T.Mesh(
      new T.CylinderGeometry(radius(top), radius(prev), top - prev, 40),
      top === 0.102 || top === 0.166 ? stripe : orange,
    )
    shell.rotation.x = Math.PI / 2
    shell.position.z = (top + prev) / 2
    cone.add(shell)
    prev = top
  }
  for (const [x, y] of cones) {
    const instance = cone.clone()
    instance.position.set(x, y, 0)
    instance.rotation.z = Math.sin(x * y * 9) / 3
    room.add(instance)
  }
  const things = toys()
  room.add(things.group)
  return {
    room,
    toys: things,
    dispose: () => {
      maps.forEach(map => map.dispose())
      room.traverse(obj => {
        if (obj instanceof T.Mesh) {
          obj.geometry.dispose()
          obj.material.dispose()
        }
      })
    },
  }
}
