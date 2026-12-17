import * as THREE from 'three'
import type { CapsuleStar, CapsuleState } from './capsules'

const colors = { locked: 0x879bd5, ready: 0xffce7e, opened: 0x7bd4d1 }

function createPlanet(id: number, glowTexture: THREE.Texture) {
  const group = new THREE.Group()
  const angle = id * 2.39996323
  const radius = 5 + (id * 7 % 13) * 0.87
  group.position.set(Math.cos(angle) * radius, Math.sin(angle) * radius * 0.76, 3 + Math.sin(id * 3.6) * 4)
  const material = new THREE.ShaderMaterial({
    uniforms: { tint: { value: new THREE.Color() }, light: { value: 0 } },
    vertexShader: `
      varying vec3 vNormal;
      void main() {
        vNormal = normalMatrix * normal;
        gl_Position = projectionMatrix * modelViewMatrix * vec4(position, 1.);
      }
    `,
    fragmentShader: `
      varying vec3 vNormal;
      uniform vec3 tint;
      uniform float light;
      void main() {
        vec3 n = normalize(vNormal);
        float rim = pow(1. - max(0., n.z), 2.5);
        float sun = max(dot(n, normalize(vec3(-.6, .7, .35))), 0.);
        vec3 c = tint * (.025 + .35 * sun * sun + rim + light * (.75 + sun));
        gl_FragColor = vec4(c + vec3(.005, .008, .025), 1.);
        #include <colorspace_fragment>
      }
    `,
  })
  const globe = new THREE.Mesh(new THREE.SphereGeometry(0.86, 32, 20), material)
  globe.userData.capsuleId = id
  const rings = new THREE.Group()
  rings.rotation.x = 1.22
  const band = new THREE.MeshBasicMaterial({ side: THREE.DoubleSide, transparent: true, opacity: 0.88 })
  rings.add(new THREE.Mesh(new THREE.RingGeometry(1.18, 1.26, 72), band))
  rings.add(new THREE.Mesh(new THREE.RingGeometry(1.38, 1.4, 72), band))
  const halo = new THREE.Sprite(new THREE.SpriteMaterial({
    map: glowTexture, blending: THREE.AdditiveBlending, transparent: true, depthWrite: false,
  }))
  halo.scale.setScalar(5)
  group.add(globe, rings, halo)
  return { group, globe, halo, rings, band, state: 'locked' as CapsuleState, brightness: 0, birth: -1 }
}

export function createCapsuleOrbit(scene: THREE.Scene, glowTexture: THREE.Texture) {
  const planets = new Map<number, ReturnType<typeof createPlanet>>()
  let initialized = false

  function remove(id: number) {
    const planet = planets.get(id)!
    scene.remove(planet.group)
    planet.globe.geometry.dispose()
    planet.globe.material.dispose()
    planet.halo.material.dispose()
    planet.band.dispose()
    for (const ring of planet.rings.children) (ring as THREE.Mesh).geometry.dispose()
    planets.delete(id)
  }

  function sync(stars: CapsuleStar[], elapsed: number) {
    const ids = new Set(stars.map((star) => star.id))
    for (const id of planets.keys()) if (!ids.has(id)) remove(id)
    for (const star of stars) {
      let planet = planets.get(star.id)
      if (!planet) {
        planet = createPlanet(star.id, glowTexture)
        if (initialized) planet.birth = elapsed
        planets.set(star.id, planet)
        scene.add(planet.group)
      }
      planet.state = star.state
      planet.band.color.setHex(colors[star.state])
      planet.halo.material.color.copy(planet.band.color)
      planet.globe.material.uniforms.tint.value.copy(planet.band.color)
    }
    initialized = true
  }

  function animate(camera: THREE.Camera, elapsed: number, delta: number, reduced: boolean) {
    for (const [id, planet] of planets) {
      const ready = planet.state === 'ready'
      const target = ready ? 1 : planet.state === 'opened' ? 0.34 : 0.02
      planet.brightness = reduced ? target : THREE.MathUtils.damp(planet.brightness, target, 2.5, delta)
      planet.globe.material.uniforms.light.value = planet.brightness
      planet.halo.material.opacity = 0.15 + planet.brightness * 0.65
      planet.group.quaternion.copy(camera.quaternion)
      planet.group.rotateZ(0.38 + (reduced ? 0 : Math.sin(elapsed * .32 + id) * .12))
      const scale = reduced || planet.birth < 0 ? 1 : THREE.MathUtils.smoothstep(elapsed - planet.birth, 0, .8)
      planet.group.scale.setScalar(scale * (ready && !reduced ? 1.1 + .05 * Math.sin(elapsed * 2) : 1))
    }
  }

  function pick(raycaster: THREE.Raycaster): number | null {
    const hit = raycaster.intersectObjects(Array.from(planets.values(), (p) => p.globe), false)[0]
    return hit?.object.userData.capsuleId ?? null
  }

  return { sync, animate, pick, dispose: () => { for (const id of planets.keys()) remove(id) } }
}
