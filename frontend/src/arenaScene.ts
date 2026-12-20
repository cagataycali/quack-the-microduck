import * as T from 'three'
import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
import { loadDuck, type Shell } from './model'
import { studio } from './scene'
import type { Episode } from './Arena'

export type Slot = { name: string; color: Shell; ink: string }

export async function createArena(canvas: HTMLCanvasElement, labels: HTMLElement[], slots: Slot[]) {
  const ducks = await Promise.all(slots.map(() => loadDuck()))
  const renderer = new T.WebGLRenderer({ canvas, alpha: true, antialias: true })
  renderer.setPixelRatio(Math.min(devicePixelRatio, 1.8))
  renderer.shadowMap.enabled = true
  renderer.shadowMap.type = T.PCFShadowMap
  renderer.toneMapping = T.NeutralToneMapping
  renderer.toneMappingExposure = 0.94
  const scene = new T.Scene()
  const light = studio(scene, renderer, true)
  const camera = new T.OrthographicCamera(-1, 1, 1, -1, 0.01, 15)
  camera.up.set(0, 0, 1)
  const orbit = new OrbitControls(camera, canvas)
  orbit.enablePan = false
  orbit.minZoom = 0.65
  orbit.maxZoom = 3
  orbit.maxPolarAngle = Math.PI * 0.42
  orbit.target.set(0, 0, 0.108)
  function reset(top = false) {
    camera.zoom = top ? 1 : 1.2
    camera.position.set(top ? 0 : 1.12, top ? -0.001 : -2.9, top ? 4 : 2.83)
    camera.updateProjectionMatrix()
    orbit.update()
  }
  reset()
  const grid = new T.GridHelper(2.4, 24, 0x839f9b, 0x8ba19b)
  grid.rotation.x = Math.PI / 2
  grid.material.transparent = true
  grid.material.opacity = 0.23
  grid.position.z = -0.001
  scene.add(grid)
  const shade = slots.map(({ ink, color }, i) => {
    const duck = ducks[i]
    duck.color(color)
    const basic = (opacity: number) =>
      new T.MeshBasicMaterial({ color: ink, transparent: true, opacity, depthWrite: false })
    const ring = new T.Mesh(new T.RingGeometry(0.079, 0.085, 64), basic(0.98))
    const pad = new T.Mesh(new T.CircleGeometry(0.08, 64), basic(0.15))
    const dot = new T.Mesh(new T.CircleGeometry(0.013, 24), basic(0.88))
    ring.add(pad, dot)
    const halo = new T.Mesh(new T.RingGeometry(0.066, 0.07, 48), basic(0.82))
    const trace = new T.Line(
      new T.BufferGeometry(),
      new T.LineBasicMaterial({ color: ink, transparent: true, opacity: 0.95 }),
    )
    const pins = new T.Points(
      new T.BufferGeometry(),
      new T.PointsMaterial({ color: ink, size: 4, sizeAttenuation: false }),
    )
    scene.add(duck.root, ring, halo, trace, pins)
    return { ring, pad, trace, halo, pins }
  })
  const up = new T.Vector3()
  let run: Episode | null = null
  let frame = 0
  let goals: number[][] = []
  function draw() {
    if (!run) return
    const w = canvas.clientWidth,
      h = canvas.clientHeight
    if (!w || !h) return
    camera.updateMatrixWorld()
    ducks.forEach((duck, i) => {
      const row = run!.frames[frame][i]
      const [x, y, dz, qw, qx, qy, qz] = row
      const [gx, gy] = goals[i]
      duck.pose(row.slice(7), 0, [dz, qw, qx, qy, qz])
      duck.root.position.x += x
      duck.root.position.y += y
      const { ring, pad, trace, halo, pins } = shade[i]
      ring.position.set(gx, gy, 0.002)
      pad.material.opacity = Math.hypot(x - gx, y - gy) <= run!.radius ? 0.45 : 0.13
      halo.position.set(x, y, 0.002)
      trace.geometry.setDrawRange(0, frame + 1)
      pins.geometry.setDrawRange(0, Math.floor(frame / 5) + 1)
      up.set(x, y, 0.24 + dz).project(camera)
      labels[i].style.left = ((up.x + 1) * w) / 2 + 'px'
      labels[i].style.top = ((1 - up.y) * h) / 2 - (h * camera.zoom * 0.09) / (camera.top * 2) + 'px'
    })
    renderer.render(scene, camera)
  }
  function resize() {
    const w = canvas.clientWidth,
      h = canvas.clientHeight
    if (!w || !h) return
    renderer.setSize(w, h, false)
    const x = Math.max(0.9, (0.8 * w) / h)
    Object.assign(camera, { left: -x, right: x, top: (x * h) / w, bottom: (-x * h) / w })
    camera.updateProjectionMatrix()
    draw()
  }
  const ro = new ResizeObserver(resize)
  ro.observe(canvas)
  orbit.addEventListener('change', draw)
  resize()
  return {
    reset,
    place(clientX: number, clientY: number) {
      const rect = canvas.getBoundingClientRect()
      const ray = new T.Raycaster()
      ray.setFromCamera(
        new T.Vector2(
          ((clientX - rect.left) / rect.width) * 2 - 1,
          1 - ((clientY - rect.top) / rect.height) * 2,
        ),
        camera,
      )
      const hit = ray.ray.intersectPlane(new T.Plane(new T.Vector3(0, 0, 1), 0), new T.Vector3())
      return hit ? [hit.x, hit.y].map(n => Math.max(-0.62, Math.min(0.62, n))) : null
    },
    render(data: Episode, at: number, targets: number[][], editing: boolean) {
      if (run !== data) {
        shade.forEach(({ trace, pins }, i) => {
          const points = data.frames.map(rows => new T.Vector3(rows[i][0], rows[i][1], 0.003))
          trace.geometry.setFromPoints(points)
          pins.geometry.setFromPoints(points.filter((_, i) => i % 5 === 0))
        })
      }
      run = data
      frame = at
      goals = targets
      orbit.enabled = !editing
      draw()
    },
    dispose() {
      ro.disconnect()
      orbit.dispose()
      light.release()
      scene.traverse(obj => {
        if (obj instanceof T.Mesh || obj instanceof T.Line || obj instanceof T.Points) {
          obj.geometry.dispose()
          obj.material.dispose()
        }
      })
      renderer.dispose()
    },
  }
}
