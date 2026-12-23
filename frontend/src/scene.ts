import * as T from 'three'
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js'
import { createCourse, toys } from './course'
import { loadDuck, type Shell } from './model'
import { DUCK, type Shot } from './shot'
import type { Body, Spot } from './api'

function floorTexture() {
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 512
  const ctx = canvas.getContext('2d')!
  const fade = ctx.createRadialGradient(256, 256, 1, 256, 256, 255)
  fade.addColorStop(0, 'rgba(12,20,14,.30)')
  fade.addColorStop(0.42, 'rgba(12,20,14,.15)')
  fade.addColorStop(1, 'rgba(12,20,14,0)')
  ctx.fillStyle = fade
  ctx.fillRect(0, 0, 512, 512)
  return new T.CanvasTexture(canvas)
}

export function studio(scene: T.Scene, renderer: T.WebGLRenderer, arena = false) {
  const pmrem = new T.PMREMGenerator(renderer)
  const room = new RoomEnvironment()
  const env = pmrem.fromScene(room, 0.04)
  scene.environment = env.texture
  room.dispose()
  pmrem.dispose()
  const sky = new T.HemisphereLight(0xfffdf7, 0xd9e1dc, 0.93)
  sky.up.set(0, 0, 1)
  sky.position.set(0, 0, 1)
  scene.add(sky)
  const sun = new T.DirectionalLight(0xfff8e6, 1.47)
  sun.position.set(0.17, 0.33, 0.86)
  sun.castShadow = true
  sun.shadow.mapSize.set(1024, 1024)
  Object.assign(sun.shadow.camera, {
    left: -0.28,
    right: 0.28,
    top: 0.28,
    bottom: -0.28,
    near: 0.02,
    far: 2,
  })
  if (arena) {
    sun.position.multiplyScalar(2)
    Object.assign(sun.shadow.camera, { left: -1, right: 1, top: 1, bottom: -1, far: 4 })
    sun.shadow.camera.updateProjectionMatrix()
  }
  sun.shadow.normalBias = 0.0006
  sun.shadow.bias = -0.0002
  sun.shadow.radius = 8
  scene.add(sun)
  const rim = new T.DirectionalLight(0xe2efff, 1.05)
  rim.position.set(-0.32, -0.28, 0.42)
  scene.add(rim)
  const effects = new T.Group()
  const shadow = new T.Mesh(
    new T.PlaneGeometry(2, 2),
    new T.ShadowMaterial({ opacity: 0.085, color: 0x102916 }),
  )
  shadow.receiveShadow = true
  effects.add(shadow)
  const contact = new T.Mesh(
    new T.PlaneGeometry(0.275, 0.265),
    new T.MeshBasicMaterial({ transparent: true, depthWrite: false, map: floorTexture() }),
  )
  contact.position.z = 0.0005
  if (!arena) effects.add(contact)
  else {
    contact.geometry.dispose()
    contact.material.dispose()
  }
  scene.add(effects)
  return {
    effects,
    release() {
      sun.shadow.dispose()
      contact.material.map?.dispose()
      env.dispose()
    },
  }
}

export type ViewProps = {
  color: Shell
  joints?: number[] | null
  body?: Body | null
  pose?: number[] | null
  camera?: boolean

  ball?: Spot | null
  dot?: Spot | null
}

type Loaded = Awaited<ReturnType<typeof loadDuck>>

// What the docs site changes about the view; the dashboard uses none of it.
export type ViewOptions = {
  // Where the duck's model is: the docs site serves its own copy.
  model?: string
  // Among text the page scrolls with the wheel, so only a pinch zooms there.
  wheel?: boolean
  // A grid that slides under the duck as it walks, so a walk reads as one: the duck itself stays put.
  floor?: boolean
  // Where the view starts, as azimuth and tilt in radians and a zoom factor.
  azimuth?: number
  tilt?: number
  zoom?: number
  // How clearly the floor's grid shows, from 0 to 1.
  grid?: number
  // Called between the steps of setting up, so a page that is being read stays quick to answer.
  breath?: () => Promise<void>
  // Puts more into the picture than the duck, before the first one is drawn.
  setup?: (stage: { scene: T.Scene; duck: T.Object3D; renderer: T.WebGLRenderer }) => void
}

const CELL = 0.1
function floorGrid() {
  const size = 2.4
  const lines = document.createElement('canvas')
  lines.width = lines.height = 128
  const ink = lines.getContext('2d')!
  ink.strokeStyle = 'rgba(96,118,104,.5)'
  ink.lineWidth = 2
  ink.strokeRect(0, 0, 128, 128)
  const grid = new T.CanvasTexture(lines)
  grid.wrapS = grid.wrapT = T.RepeatWrapping
  grid.repeat.set(size / CELL, size / CELL)
  grid.anisotropy = 8
  const fade = document.createElement('canvas')
  fade.width = fade.height = 256
  const paint = fade.getContext('2d')!
  const glow = paint.createRadialGradient(128, 128, 0, 128, 128, 128)
  glow.addColorStop(0, '#fff')
  glow.addColorStop(0.45, '#777')
  glow.addColorStop(1, '#000')
  paint.fillStyle = glow
  paint.fillRect(0, 0, 256, 256)
  const alpha = new T.CanvasTexture(fade)
  const mesh = new T.Mesh(
    new T.PlaneGeometry(size, size),
    new T.MeshBasicMaterial({
      map: grid,
      alphaMap: alpha,
      transparent: true,
      depthWrite: false,
      toneMapped: false,
    }),
  )
  mesh.position.z = 0.0002
  return {
    mesh,
    // The grid is fixed to the floor, so it slides by the duck's own travel, one cell at a time.
    follow: (x: number, y: number) => grid.offset.set((x / CELL) % 1, (y / CELL) % 1),
    dispose() {
      grid.dispose()
      alpha.dispose()
    },
  }
}

class Stance {
  private joints: number[]
  private attitude = new T.Quaternion()
  private wanted = new T.Quaternion()
  private height = 0
  private airborne = false
  private color = ''
  x = 0
  y = 0
  private heading = 0
  private goal = new T.Vector2()
  private ball?: Spot | null
  private dot?: Spot | null
  framing = new T.Vector2()

  constructor(rest: number[]) {
    this.joints = rest.slice()
  }

  follow(state: ViewProps, rest: number[], elapsed: number) {
    const ease = 1 - Math.exp(-elapsed / 47)
    const target = state.joints || rest
    let moved = state.color !== this.color
    this.color = state.color
    this.joints = this.joints.map((now, j) => {
      if (Math.abs(now - target[j]) < 0.00065) return now
      moved = true
      return now + (target[j] - now) * ease
    })
    const [height, w, x, y, z] = state.body ?? [null, 1, 0, 0, 0]
    this.wanted.set(x, y, z, w).normalize()
    if (this.attitude.angleTo(this.wanted) > 0.001) {
      this.attitude.slerp(this.wanted, ease)
      moved = true
    }
    const airborne = height != null
    if (airborne !== this.airborne) this.height = height ?? 0
    const step = (height ?? 0) - this.height
    if (Math.abs(step) > 0.0002 || airborne !== this.airborne) moved = true
    this.airborne = airborne
    this.height += step * ease
    const [px, py, heading] = state.pose || [0, 0, 0]
    if (px !== this.x || py !== this.y || heading !== this.heading) moved = true
    this.x = px
    this.y = py
    this.heading = heading
    const changed = (a?: Spot | null, b?: Spot | null) => a?.[0] !== b?.[0] || a?.[1] !== b?.[1]
    if (changed(this.ball, state.ball) || changed(this.dot, state.dot)) moved = true
    this.ball = state.ball
    this.dot = state.dot
    const toy = this.ball ?? this.dot
    if (toy && !state.camera) this.goal.set(toy[0] - px, toy[1] - py)
    else this.goal.set(0, 0)
    if (!this.goal.equals(this.framing)) {
      this.framing.lerp(this.goal, 1 - Math.exp(-elapsed / 140))
      if (this.goal.distanceToSquared(this.framing) < 1e-6) this.framing.copy(this.goal)
      moved = true
    }
    return moved
  }

  place(objects: ReturnType<typeof toys>) {
    const relative = (at?: Spot | null): Spot | null => (at ? [at[0] - this.x, at[1] - this.y] : null)
    objects.place(relative(this.ball), relative(this.dot))
  }

  apply(duck: Loaded) {
    const { x, y, z, w } = this.attitude
    duck.pose(this.joints, this.heading, [this.airborne ? this.height : null, w, x, y, z])
    duck.color(this.color as Shell)
  }
}

const SMOOTH = 40

// Without a graphics card one picture can take half a second, and pictures asked for meanwhile pile up. Controls and
// live media share that machine, so the next picture waits until the last one is finished, and a slow one earns a rest.
function pacer(renderer: T.WebGLRenderer) {
  const gl = renderer.getContext() as WebGL2RenderingContext
  let fence: WebGLSync | null = null,
    began = 0,
    rest = 0
  return {
    ready() {
      const now = performance.now()
      if (fence) {
        if (gl.clientWaitSync(fence, 0, 0) === gl.TIMEOUT_EXPIRED) return false
        gl.deleteSync(fence)
        fence = null
        const took = now - began
        rest = now + 3 * Math.max(0, took - SMOOTH)
      }
      if (now < rest) return false
      began = now
      return true
    },
    drew() {
      fence = gl.fenceSync(gl.SYNC_GPU_COMMANDS_COMPLETE, 0)
      gl.flush()
    },
  }
}

async function openStage(canvas: HTMLCanvasElement, model?: string, breath?: () => Promise<void>) {
  const duck = await loadDuck(model)
  await breath?.()
  const renderer = new T.WebGLRenderer({
    canvas,
    alpha: true,
    antialias: true,
    powerPreference: 'low-power',
  })
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = T.PCFShadowMap
  renderer.setPixelRatio(Math.min(devicePixelRatio, 2))
  renderer.toneMapping = T.NeutralToneMapping
  renderer.toneMappingExposure = 0.9
  await breath?.()
  const scene = new T.Scene()
  const lights = studio(scene, renderer)
  await breath?.()
  const near = toys(true)
  scene.add(duck.root, near.group)
  const camera = new T.PerspectiveCamera(30, 1, 0.01, 48)
  camera.up.set(0, 0, 1)
  const target = new T.Vector3()
  return {
    duck,
    renderer,
    scene,
    camera,

    orbit(stance: Stance, azimuth: number, tilt: number, zoom: number) {
      stance.place(near)
      const { x, y } = stance.framing
      const cx = 0.009 + x * 0.47
      const cy = y * 0.47
      const side = Math.sin(azimuth)
      const front = Math.cos(azimuth)
      const across = Math.abs(y * front - x * side)
      const along = Math.abs(x * front + y * side)
      const elevation = Math.min(1.45, tilt + Math.min(0.41, Math.hypot(x, y) * 1.6))
      const height = Math.sin(elevation)
      const horizontal = Math.cos(elevation)
      const halfView = Math.tan(T.MathUtils.degToRad(camera.fov / 2)) * 0.83
      const r =
        (0.53 * along * horizontal +
          Math.max(
            0.675,
            (0.113 + 0.53 * across) / (halfView * camera.aspect),
            (0.148 + 0.53 * along * height) / halfView,
          )) /
        zoom
      camera.position.set(cx + r * front * horizontal, cy + r * side * horizontal, 0.136 + r * height)
      camera.lookAt(cx, cy, 0.136)
    },
    film(stance: Stance, shot: Shot, azimuth: number, tilt: number, zoom: number) {
      stance.place(near)
      target.set(shot.ahead, shot.aside, shot.height)
      const elevation = T.MathUtils.clamp(tilt, 0.01, 1.5)
      const r = DUCK / (shot.size * zoom * 2 * Math.tan(T.MathUtils.degToRad(camera.fov / 2)))
      camera.position
        .set(
          Math.cos(azimuth) * Math.cos(elevation),
          Math.sin(azimuth) * Math.cos(elevation),
          Math.sin(elevation),
        )
        .multiplyScalar(r)
        .add(target)
      camera.lookAt(target)
      // The picture moves on the film rather than the camera, so the duck keeps its shape off the middle.
      camera.updateProjectionMatrix()
      camera.projectionMatrix.elements[8] = -shot.x
      camera.projectionMatrix.elements[9] = -shot.y
      camera.projectionMatrixInverse.copy(camera.projectionMatrix).invert()
    },
    resize(w: number, h: number) {
      renderer.setSize(w, h, false)
      camera.aspect = w / h
      camera.updateProjectionMatrix()
    },
    dispose() {
      lights.release()
      scene.traverse(obj => {
        if (obj instanceof T.Mesh) {
          obj.geometry.dispose()
          for (const material of [obj.material].flat()) material.dispose()
        }
      })
      renderer.dispose()
    },
  }
}

// Compiles the shaders beside the page instead of in the first picture. A part that a plane cuts has a shader of its own.
async function prepare(
  { renderer, scene, camera, duck }: Awaited<ReturnType<typeof openStage>>,
  breath: () => Promise<void>,
) {
  renderer.debug.checkShaderErrors = false
  for (const part of scene.children) {
    if (part instanceof T.Light) continue
    if (part === duck.root)
      duck.root.traverse(mesh => {
        if (mesh instanceof T.Mesh) renderer.clippingPlanes = mesh.material.clippingPlanes ?? []
      })
    await renderer.compileAsync(part, camera, scene)
    renderer.clippingPlanes = []
    await breath()
  }
}

const FRONT = { azimuth: -0.58, tilt: 0.245 }
export type Portrait = { canvas: HTMLCanvasElement; state: ViewProps }

export async function createPortraits(list: () => Map<string, Portrait>) {
  const stage = await openStage(document.createElement('canvas'))
  const stances = new Map<string, Stance>()
  const drawn = new Map<string, string>()
  let frame = 0,
    last = performance.now(),
    w = 0,
    h = 0
  const pace = pacer(stage.renderer)
  function draw(now: number) {
    frame = requestAnimationFrame(draw)
    if (!pace.ready() || now - last < 1000 / 26) return
    const elapsed = now - last
    last = now
    for (const [id, { canvas, state }] of list()) {
      const stance = stances.get(id) ?? new Stance(stage.duck.rest)
      stances.set(id, stance)
      const ratio = stage.renderer.getPixelRatio()
      const size = [canvas.clientWidth, canvas.clientHeight]
      const key = size.join('x')
      const moved = stance.follow(state, stage.duck.rest, elapsed)
      const context = canvas.getContext('2d')
      if (!size[0] || !size[1] || !context || (!moved && drawn.get(id) === key && canvas.dataset.drawn))
        continue
      if (w !== size[0] || h !== size[1]) {
        ;[w, h] = size
        stage.resize(w, h)
      }
      const [width, height] = size.map(side => Math.floor(side * ratio))
      if (canvas.width !== width || canvas.height !== height) {
        canvas.width = width
        canvas.height = height
      }
      stage.orbit(stance, FRONT.azimuth, FRONT.tilt, 1)
      stance.apply(stage.duck)
      stage.renderer.render(stage.scene, stage.camera)
      context.clearRect(0, 0, width, height)
      context.drawImage(stage.renderer.domElement, 0, 0, width, height)
      canvas.dataset.drawn = 'yes'
      drawn.set(id, key)
    }
    pace.drew()
  }
  frame = requestAnimationFrame(draw)
  return {
    dispose() {
      cancelAnimationFrame(frame)
      stage.dispose()
    },
  }
}

export async function createView(
  canvas: HTMLCanvasElement,
  state: () => ViewProps,
  options: ViewOptions = {},
) {
  const stage = await openStage(canvas, options.model, options.breath)
  const { duck, renderer, scene, camera } = stage
  const stance = new Stance(duck.rest)
  const floor = options.floor ? floorGrid() : null
  if (floor) scene.add(floor.mesh)
  options.setup?.({ scene, duck: duck.root, renderer })
  if (options.breath) await prepare(stage, options.breath)
  let course: ReturnType<typeof createCourse> | undefined
  const start = {
    azimuth: options.azimuth ?? FRONT.azimuth,
    tilt: options.tilt ?? FRONT.tilt,
    zoom: options.zoom ?? 1,
  }
  let w = 0,
    h = 0,
    { azimuth, tilt, zoom } = start
  let shot: Shot | null = null
  let returning = false
  let last = 0,
    frame = 0,
    dirty = true
  let firstPerson = false
  const clamp = T.MathUtils.clamp
  const observer = new ResizeObserver(() => {
    dirty = true
  })
  observer.observe(canvas)

  const pointers = new Map<number, [number, number]>()
  let pinch = 0
  function down(e: PointerEvent) {
    if (state().camera || e.button !== 0) return
    canvas.setPointerCapture(e.pointerId)
    pointers.set(e.pointerId, [e.clientX, e.clientY])
    canvas.classList.add('dragging')
  }
  function move(e: PointerEvent) {
    const prev = pointers.get(e.pointerId)
    if (!prev) return
    returning = false
    pointers.set(e.pointerId, [e.clientX, e.clientY])
    if (pointers.size === 2) {
      const [a, b] = [...pointers.values()]
      const length = Math.hypot(a[0] - b[0], a[1] - b[1])
      if (pinch) zoom = clamp((zoom * length) / pinch, 0.6, 2.4)
      pinch = length
    } else {
      azimuth -= (e.clientX - prev[0]) * 0.009
      tilt = clamp(tilt + (e.clientY - prev[1]) * 0.007, -0.12, 1.45)
    }
    dirty = true
  }
  function up(e: PointerEvent) {
    pointers.delete(e.pointerId)
    pinch = 0
    if (!pointers.size) canvas.classList.remove('dragging')
  }
  function wheel(e: WheelEvent) {
    if (state().camera) return
    e.preventDefault()
    zoom = clamp(zoom * Math.exp(-e.deltaY / 520), 0.6, 2.4)
    dirty = true
  }
  canvas.addEventListener('pointerdown', down)
  canvas.addEventListener('pointermove', move)
  canvas.addEventListener('lostpointercapture', up)
  if (options.wheel !== false) canvas.addEventListener('wheel', wheel, { passive: false })

  const pace = pacer(renderer)
  function draw(now: number) {
    frame = requestAnimationFrame(draw)
    if (!pace.ready() || (now - last < 1000 / 32 && !dirty)) return
    const data = state()
    const elapsed = now - last
    if (stance.follow(data, duck.rest, elapsed)) dirty = true
    last = now
    if (returning) {
      const ease = 1 - Math.exp(-elapsed / 260)
      azimuth += (start.azimuth - azimuth) * ease
      tilt += (start.tilt - tilt) * ease
      zoom += (start.zoom - zoom) * ease
      dirty = true
      returning =
        Math.abs(start.azimuth - azimuth) + Math.abs(start.tilt - tilt) + Math.abs(start.zoom - zoom) >
        0.002
    }
    if (firstPerson !== !!data.camera) {
      firstPerson = !!data.camera
      camera.fov = firstPerson ? 65 : 30
      camera.updateProjectionMatrix()
      dirty = true
    }
    if (!dirty) return
    dirty = false
    if (w !== canvas.clientWidth || h !== canvas.clientHeight) {
      w = canvas.clientWidth
      h = canvas.clientHeight
      if (!w || !h) return
      stage.resize(w, h)
    }
    if (!w || !h) return
    stance.apply(duck)
    if (firstPerson) {
      course ??= createCourse()
      course.toys.place(data.ball, data.dot)
      duck.viewFromLens(camera, stance.x, stance.y)
      renderer.render(course.room, camera)
      pace.drew()
      return
    }
    if (shot) stage.film(stance, shot, shot.azimuth + azimuth, shot.tilt + tilt, zoom)
    else stage.orbit(stance, azimuth, tilt, zoom)
    floor?.follow(stance.x, stance.y)
    if (floor) floor.mesh.material.opacity = (shot ?? options).grid ?? 1
    renderer.render(scene, camera)
    pace.drew()
  }
  frame = requestAnimationFrame(draw)
  return {
    zoom: (delta: number) => {
      zoom = clamp(zoom * delta, 0.6, 2.4)
      dirty = true
    },
    reset: () => {
      ;({ azimuth, tilt, zoom } = start)
      dirty = true
    },
    // Flies to a shot. How far a finger turned the duck is kept on top of it, until the page scrolls on.
    aim: (next: Shot) => {
      const moved =
        !shot || Object.entries(next).some(([k, v]) => Math.abs(shot![k as keyof Shot] - v) > 1e-4)
      if (!moved) return
      if (!pointers.size) returning = true
      shot = next
      dirty = true
    },
    redraw: () => {
      dirty = true
    },
    dispose: () => {
      cancelAnimationFrame(frame)
      observer.disconnect()
      canvas.removeEventListener('pointerdown', down)
      canvas.removeEventListener('pointermove', move)
      canvas.removeEventListener('lostpointercapture', up)
      canvas.removeEventListener('wheel', wheel)
      course?.dispose()
      floor?.dispose()
      stage.dispose()
    },
  }
}
