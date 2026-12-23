// stand.ts: one duck held at one moment of a scene, for tools/portraits.mjs to photograph.
import type { ViewOptions, ViewProps } from '../scene'
import type { Shell } from '../model'
import { sample, type Scene } from './play'

type Duck = {
  scene: string
  shell?: Shell
  shift?: number
  rise?: number
  view?: ViewOptions
  model: string
}

export async function stand({ scene: name, shell = 'cream', shift = 0, rise = 0, view, model }: Duck) {
  const scene: Scene = await fetch(`/media/scenes/${name}.json`).then(r => r.json())
  scene.shell = shell
  const canvas = document.createElement('canvas')
  canvas.style.cssText = `position:fixed;inset:0;width:100vw;height:100vh;transform:translate(${shift * 100}vw,${-rise * 100}vh)`
  document.body.append(canvas)
  let props: ViewProps = sample(scene, 0)
  const { createView } = await import('./world')
  await createView(canvas, () => props, { ...scene.view, ...view, model, floor: true })
  return async (at: number) => {
    props = sample(scene, at)
    // The view eases into a pose, so it gets a moment to arrive.
    await new Promise(done => setTimeout(done, 260))
  }
}
