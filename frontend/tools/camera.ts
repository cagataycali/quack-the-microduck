import * as T from 'three'
import { createCourse } from '../src/course'
import { loadDuck } from '../src/model'
import type { Body } from '../src/api'

type Sample = { joints: number[]; pose: number[]; body: Body; room: number[]; games: string[] }

export async function open() {
  const duck = await loadDuck()
  const course = createCourse()
  const camera = new T.PerspectiveCamera(65, 4 / 3, 0.01, 12)
  const renderer = new T.WebGLRenderer({ antialias: true })
  renderer.toneMapping = T.NeutralToneMapping
  renderer.toneMappingExposure = 0.9
  renderer.setSize(320, 240)
  return ({ joints, pose, body, room, games }: Sample) => {
    duck.pose(joints, pose[2], body)
    duck.viewFromLens(camera, pose[0], pose[1])
    course.toys.place(
      games.includes('ball') ? [room[0], room[1]] : null,
      games.includes('laser') ? [room[2], room[3]] : null,
    )
    renderer.render(course.room, camera)
    return renderer.domElement.toDataURL('image/png').split(',')[1]
  }
}
