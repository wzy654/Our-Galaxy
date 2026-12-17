import { expect, it } from 'vitest'
import { PerspectiveCamera, Raycaster, Scene, Texture, Vector2, Vector3 } from 'three'
import { createCapsuleOrbit } from './capsuleOrbit'

it('picks and reuses a ringed capsule without any memory stars, then releases it', () => {
  const scene = new Scene()
  const camera = new PerspectiveCamera(54, 1, 0.1, 180)
  camera.position.z = 38
  camera.updateMatrixWorld()
  const orbit = createCapsuleOrbit(scene, new Texture())
  orbit.sync([{ id: 1, state: 'locked' }], 0)
  orbit.animate(camera, 0, 0, true)
  scene.updateMatrixWorld()
  const planet = scene.children[0]
  const point = new Vector3().copy(planet.position).project(camera)
  const ray = new Raycaster()
  ray.setFromCamera(new Vector2(point.x, point.y), camera)
  expect(orbit.pick(ray)).toBe(1)
  orbit.sync([{ id: 1, state: 'ready' }], 1)
  expect(scene.children[0]).toBe(planet)
  orbit.dispose()
  expect(orbit.pick(ray)).toBeNull()
  expect(scene.children).toHaveLength(0)
})
