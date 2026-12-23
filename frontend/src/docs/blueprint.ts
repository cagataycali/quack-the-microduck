// blueprint.ts: the same duck as a drawing, for "Teach": a move is tried out in the simulator before a duck learns it.
// Above a level the duck is real and below it is lines, or the other way round; scrolling moves the level.
import * as T from 'three'

const HIGH = 0.31

export function buildBlueprint(
  duck: T.Object3D,
  renderer: T.WebGLRenderer,
  css: CSSStyleDeclaration,
  breath: () => Promise<void>,
) {
  const color = (name: string) => css.getPropertyValue(name).trim()
  renderer.localClippingEnabled = true
  // A plane keeps what is on the side it points to.
  const real = new T.Plane(new T.Vector3(0, 0, -1), HIGH)
  const drawn = new T.Plane(new T.Vector3(0, 0, 1), -HIGH)
  const ink = new T.LineBasicMaterial({
    color: color('--accent'),
    clippingPlanes: [drawn],
    toneMapped: false,
  })
  const paper = new T.MeshBasicMaterial({
    color: color('--paper'),
    clippingPlanes: [drawn],
    polygonOffset: true,
    polygonOffsetFactor: 1.5,
    polygonOffsetUnits: 1.5,
    toneMapped: false,
  })
  const level = new T.Mesh(
    new T.RingGeometry(0.1, 0.104, 72),
    new T.MeshBasicMaterial({
      color: color('--accent'),
      transparent: true,
      side: T.DoubleSide,
      depthWrite: false,
      toneMapped: false,
    }),
  )
  level.visible = false
  const lines: T.Object3D[] = []
  const edges = new Map<T.BufferGeometry, T.EdgesGeometry>()
  const parts: T.Mesh[] = []
  duck.traverse(part => part instanceof T.Mesh && parts.push(part))
  for (const part of parts) (part.material as T.Material).clippingPlanes = [real]
  real.constant = HIGH * 4

  // The parts are drawn one at a time between other things, long before somebody scrolls that far.
  function trace() {
    const part = parts.pop()
    if (!part) return
    if (!edges.has(part.geometry)) edges.set(part.geometry, new T.EdgesGeometry(part.geometry, 24))
    const line = new T.LineSegments(edges.get(part.geometry)!, ink)
    const fill = new T.Mesh(part.geometry, paper)
    line.visible = fill.visible = false
    part.add(line, fill)
    lines.push(line, fill)
  }
  let begun = false
  async function begin() {
    begun = true
    while (parts.length) {
      await breath()
      trace()
    }
  }
  return {
    level,
    // The part of the duck that is only drawn, from the head down, 0 to 1.
    show(share: number) {
      const on = share > 0.001
      if (!begun) void begin()
      while (on && parts.length) trace()
      const at = HIGH * (1 - share)
      real.constant = on ? at : HIGH * 4
      drawn.constant = -at
      for (const line of lines) line.visible = on
      level.visible = on && share < 0.999
      level.position.z = at
      level.material.opacity = Math.min(1, 5 * share * (1 - share))
    },
  }
}
