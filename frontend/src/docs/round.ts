// round.ts: the edge of the shadow under a duck that is seen from afar.
import { Mesh, ShadowMaterial, type Object3D } from 'three'

// The duck's shadow falls on a square of floor. Here that floor is seen from afar, so the shadow runs out in a circle
// and the square never shows, not even where a browser cannot compare depths and shades all of it.
export function round(scene: Object3D) {
  scene.traverse(part => {
    if (!(part instanceof Mesh && part.material instanceof ShadowMaterial)) return
    part.material.onBeforeCompile = shader => {
      const start = 'void main() {'
      shader.vertexShader = shader.vertexShader.replace(
        start,
        `varying vec2 vFrom;\n${start}\nvFrom = position.xy;`,
      )
      shader.fragmentShader = shader.fragmentShader
        .replace(start, `varying vec2 vFrom;\n${start}`)
        .replace(/}\s*$/, 'gl_FragColor.a *= 1.0 - smoothstep(0.17, 0.34, length(vFrom));\n}')
    }
  })
}
