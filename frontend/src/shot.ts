// One moment of a camera flight around the duck; the docs site's scrolling makes these (docs/stage.ts, scene.ts).
export type Shot = {
  azimuth: number
  tilt: number
  // How much of the picture's height a standing duck takes.
  size: number
  // What the camera looks at, in metres from the duck's feet.
  ahead: number
  aside: number
  height: number
  // Where that point stands in the picture: 0, 0 is the middle, 1 the right and the upper edge.
  x: number
  y: number
  // How clearly the floor's grid shows, from 0 to 1.
  grid: number
}
export const DUCK = 0.27 // metres a standing duck is high
