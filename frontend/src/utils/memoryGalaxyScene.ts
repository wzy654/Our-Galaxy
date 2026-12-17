import * as THREE from 'three'
import { OrbitControls } from 'three/examples/jsm/controls/OrbitControls.js'
import { createCapsuleOrbit } from './capsuleOrbit'
import type { CapsuleStar } from './capsules'
import type { MemoryStar } from '@/types/api'

type Disposable = { dispose: () => void }

export interface MemoryGalaxyPosition {
  x: number
  y: number
  z: number
}

interface MemoryGalaxyOptions {
  onSelect: (memoryId: number) => void
  onCapsule?: (id: number) => void
  onMove: (memoryId: number, position: MemoryGalaxyPosition) => Promise<void>
  loadImage: (fileId: number, size: 256 | 512, signal: AbortSignal) => Promise<Blob>
  onReady?: () => void
}

interface PlanetVisual {
  fileId: number
  request?: AbortController
  retryAfter: number
  memoryId: number
  group: THREE.Group
  disc: THREE.Mesh<THREE.CircleGeometry, THREE.MeshBasicMaterial>
  glow: THREE.Sprite
  orbitCenter: THREE.Vector3
  orbitOffset: THREE.Vector3
  orbitAxis: THREE.Vector3
  orbitSpeed: number
  phase: number
  speedX: number
  speedY: number
  orbitPhase: number
  spinTime: number
  customPosition: THREE.Vector3 | null
  savingPosition: boolean
  currentScale: number
  size: number
}

interface MeteorVisual {
  group: THREE.Group
  trail: THREE.Mesh<THREE.PlaneGeometry, THREE.MeshBasicMaterial>
  head: THREE.Sprite
  velocity: THREE.Vector3
  life: number
  maxLife: number
  active: boolean
}

interface PlanetDrag {
  memoryId: number
  pointerId: number
  startPosition: THREE.Vector3
  originalPosition: THREE.Vector3 | null
  currentPosition: THREE.Vector3
  moved: boolean
}

export interface MemoryGalaxyHandle {
  updateMemories: (memories: MemoryStar[]) => void
  updateCapsules: (items: CapsuleStar[]) => void
  setSelected: (memoryId: number | null) => void
  resetView: () => void
  dispose: () => void
}

const MEMORY_VERTEX_SHADER = `
  uniform float uTime;
  uniform float uPixelRatio;
  attribute float aSize;
  attribute float aPhase;
  attribute float aSelected;
  attribute vec3 aColor;
  varying vec3 vColor;
  varying float vAlpha;

  void main() {
    vec4 viewPosition = modelViewMatrix * vec4(position, 1.0);
    gl_Position = projectionMatrix * viewPosition;
    float pulse = 1.0 + sin(uTime * 1.8 + aPhase) * 0.12;
    float selected = 1.0 + aSelected * 0.75;
    gl_PointSize = clamp(aSize * uPixelRatio * pulse * selected * (58.0 / max(8.0, -viewPosition.z)), 4.0, 42.0 * uPixelRatio);
    vColor = aColor;
    vAlpha = 0.82 + aSelected * 0.18;
  }
`

const MEMORY_FRAGMENT_SHADER = `
  varying vec3 vColor;
  varying float vAlpha;

  void main() {
    vec2 uv = gl_PointCoord - vec2(0.5);
    float radius = length(uv);
    if (radius > 0.5) discard;
    float glow = 1.0 - smoothstep(0.0, 0.5, radius);
    float core = 1.0 - smoothstep(0.0, 0.13, radius);
    float flare = (1.0 - smoothstep(0.0, 0.055, abs(uv.x))) * (1.0 - smoothstep(0.0, 0.48, abs(uv.y)));
    flare += (1.0 - smoothstep(0.0, 0.055, abs(uv.y))) * (1.0 - smoothstep(0.0, 0.48, abs(uv.x)));
    float alpha = (glow * glow * 0.76 + core * 0.3 + flare * 0.24) * vAlpha;
    gl_FragColor = vec4(vColor, alpha);
    #include <colorspace_fragment>
  }
`

const BACKGROUND_VERTEX_SHADER = `
  uniform float uTime;
  uniform float uPixelRatio;
  attribute float aSize;
  attribute float aPhase;
  attribute vec3 aColor;
  varying vec3 vColor;
  varying float vTwinkle;

  void main() {
    vec4 viewPosition = modelViewMatrix * vec4(position, 1.0);
    gl_Position = projectionMatrix * viewPosition;
    float wave = 0.5 + 0.5 * sin(uTime * (0.45 + fract(aPhase) * 1.15) + aPhase * 6.2831);
    float pulse = 0.7 + wave * 0.56;
    gl_PointSize = clamp(aSize * uPixelRatio * pulse * (72.0 / max(12.0, -viewPosition.z)), 1.0, 18.0 * uPixelRatio);
    vColor = aColor;
    vTwinkle = 0.32 + wave * 0.68;
  }
`

const BACKGROUND_FRAGMENT_SHADER = `
  varying vec3 vColor;
  varying float vTwinkle;

  void main() {
    vec2 uv = gl_PointCoord - vec2(0.5);
    float radius = length(uv);
    if (radius > 0.5) discard;
    float glow = 1.0 - smoothstep(0.0, 0.5, radius);
    float core = 1.0 - smoothstep(0.0, 0.1, radius);
    float flare = (1.0 - smoothstep(0.0, 0.04, abs(uv.x))) * (1.0 - smoothstep(0.0, 0.48, abs(uv.y)));
    flare += (1.0 - smoothstep(0.0, 0.04, abs(uv.y))) * (1.0 - smoothstep(0.0, 0.48, abs(uv.x)));
    float alpha = (glow * glow * 0.9 + core * 0.55 + flare * 0.3) * vTwinkle;
    if (alpha < 0.015) discard;
    gl_FragColor = vec4(vColor * (1.0 + core * 0.9), alpha);
    #include <colorspace_fragment>
  }
`

const STAR_COLORS: Record<string, THREE.Color> = {
  CLASSIC: new THREE.Color('#c9d9ff'),
  GOLDEN: new THREE.Color('#f2cf8c'),
  ROSE: new THREE.Color('#efa6b9'),
  BLUE: new THREE.Color('#78d9ef'),
}

const CLUSTER_CENTERS = [
  new THREE.Vector3(-9, 5, -2),
  new THREE.Vector3(8, 6, -5),
  new THREE.Vector3(-7, -6, 2),
  new THREE.Vector3(9, -5, -1),
]

const GALAXY_BOUNDS = {
  minX: -24,
  maxX: 24,
  minY: -16,
  maxY: 16,
  minZ: -20,
  maxZ: 14,
}

function createRandom(seed: number) {
  let value = seed >>> 0
  return () => {
    value += 0x6d2b79f5
    let result = value
    result = Math.imul(result ^ (result >>> 15), result | 1)
    result ^= result + Math.imul(result ^ (result >>> 7), result | 61)
    return ((result ^ (result >>> 14)) >>> 0) / 4294967296
  }
}

function hashValue(value: number) {
  const result = Math.sin(value * 12.9898 + 78.233) * 43758.5453
  return result - Math.floor(result)
}

function isCompactDevice() {
  return window.innerWidth < 768 || (navigator.hardwareConcurrency || 8) <= 4
}

function createGlowTexture() {
  const canvas = document.createElement('canvas')
  canvas.width = 64
  canvas.height = 64
  const context = canvas.getContext('2d')!
  const gradient = context.createRadialGradient(32, 32, 0, 32, 32, 32)
  gradient.addColorStop(0, 'rgba(255,255,255,1)')
  gradient.addColorStop(0.12, 'rgba(255,255,255,0.95)')
  gradient.addColorStop(0.35, 'rgba(255,255,255,0.28)')
  gradient.addColorStop(1, 'rgba(255,255,255,0)')
  context.fillStyle = gradient
  context.fillRect(0, 0, 64, 64)
  return new THREE.CanvasTexture(canvas)
}

function createRingTexture() {
  const canvas = document.createElement('canvas')
  canvas.width = 128
  canvas.height = 128
  const context = canvas.getContext('2d')!
  const gradient = context.createRadialGradient(64, 64, 42, 64, 64, 62)
  gradient.addColorStop(0, 'rgba(216,187,128,0)')
  gradient.addColorStop(0.55, 'rgba(216,187,128,0.08)')
  gradient.addColorStop(0.72, 'rgba(244,224,184,0.9)')
  gradient.addColorStop(0.82, 'rgba(216,187,128,0.18)')
  gradient.addColorStop(1, 'rgba(216,187,128,0)')
  context.fillStyle = gradient
  context.fillRect(0, 0, 128, 128)
  return new THREE.CanvasTexture(canvas)
}

function createNebulaTexture(seed: number, colors: readonly string[]) {
  const random = createRandom(seed)
  const canvas = document.createElement('canvas')
  canvas.width = 256
  canvas.height = 256
  const context = canvas.getContext('2d')!
  const layers = [5, 11, 23].map((size) => ({
    size,
    values: Float32Array.from({ length: (size + 1) ** 2 }, () => random()),
  }))
  const rgbColors = colors.map((color) => ({
    r: Number.parseInt(color.slice(1, 3), 16),
    g: Number.parseInt(color.slice(3, 5), 16),
    b: Number.parseInt(color.slice(5, 7), 16),
  }))

  function sampleNoise(layer: (typeof layers)[number], x: number, y: number) {
    const scaledX = Math.min(x * layer.size, layer.size - 0.000001)
    const scaledY = Math.min(y * layer.size, layer.size - 0.000001)
    const left = Math.floor(scaledX)
    const top = Math.floor(scaledY)
    const mixX = scaledX - left
    const mixY = scaledY - top
    const stride = layer.size + 1
    const upperLeft = layer.values[top * stride + left]
    const upperRight = layer.values[top * stride + left + 1]
    const lowerLeft = layer.values[(top + 1) * stride + left]
    const lowerRight = layer.values[(top + 1) * stride + left + 1]
    const upper = upperLeft + (upperRight - upperLeft) * mixX
    const lower = lowerLeft + (lowerRight - lowerLeft) * mixX
    return upper + (lower - upper) * mixY
  }

  const image = context.createImageData(256, 256)
  for (let y = 0; y < 256; y += 1) {
    for (let x = 0; x < 256; x += 1) {
      const u = x / 255
      const v = y / 255
      const coarse = sampleNoise(layers[0], u, v)
      const medium = sampleNoise(layers[1], u, v)
      const fine = sampleNoise(layers[2], u, v)
      const noise = coarse * 0.52 + medium * 0.34 + fine * 0.14
      const distance = Math.hypot((u - 0.5) * 2, (v - 0.5) * 2)
      const edge = Math.max(0, 1 - distance) ** 1.35
      const ribbon = 0.58 + Math.sin((u * 0.82 + v * 0.37) * 11 + seed) * 0.24 + Math.cos(v * 17 - seed) * 0.1
      const density = Math.max(0, noise - 0.2) * 1.45 * edge * ribbon
      const colorIndex = Math.floor((medium + fine * 0.3) * rgbColors.length) % rgbColors.length
      const nextColor = rgbColors[(colorIndex + 1) % rgbColors.length]
      const mix = Math.min(1, Math.max(0, (fine - 0.35) * 2.2))
      const color = rgbColors[colorIndex]
      const offset = (y * 256 + x) * 4
      image.data[offset] = color.r + (nextColor.r - color.r) * mix
      image.data[offset + 1] = color.g + (nextColor.g - color.g) * mix
      image.data[offset + 2] = color.b + (nextColor.b - color.b) * mix
      image.data[offset + 3] = Math.min(255, density * 245)
    }
  }
  context.putImageData(image, 0, 0)
  context.globalCompositeOperation = 'lighter'

  for (let index = 0; index < 14; index += 1) {
    const x = 70 + random() * 116
    const y = 70 + random() * 116
    const radius = 24 + random() * 50
    const gradient = context.createRadialGradient(x, y, 0, x, y, radius)
    gradient.addColorStop(0, `${colors[index % colors.length]}20`)
    gradient.addColorStop(1, `${colors[index % colors.length]}00`)
    context.fillStyle = gradient
    context.fillRect(x - radius, y - radius, radius * 2, radius * 2)
  }

  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  return texture
}

function createMeteorTexture() {
  const canvas = document.createElement('canvas')
  canvas.width = 256
  canvas.height = 32
  const context = canvas.getContext('2d')!
  const gradient = context.createLinearGradient(0, 16, 256, 16)
  gradient.addColorStop(0, 'rgba(79, 137, 216, 0)')
  gradient.addColorStop(0.55, 'rgba(91, 164, 231, 0.03)')
  gradient.addColorStop(0.8, 'rgba(124, 190, 244, 0.2)')
  gradient.addColorStop(0.95, 'rgba(202, 230, 255, 0.82)')
  gradient.addColorStop(1, 'rgba(255, 255, 255, 1)')
  context.fillStyle = gradient
  context.fillRect(0, 0, 256, 32)
  const head = context.createRadialGradient(250, 16, 0, 250, 16, 15)
  head.addColorStop(0, 'rgba(255,255,255,1)')
  head.addColorStop(0.25, 'rgba(194,225,255,0.85)')
  head.addColorStop(1, 'rgba(125,188,255,0)')
  context.fillStyle = head
  context.fillRect(230, 0, 26, 32)
  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  return texture
}

async function loadImageSource(blob: Blob): Promise<CanvasImageSource> {
  if ('createImageBitmap' in window) return createImageBitmap(blob)

  const url = URL.createObjectURL(blob)
  try {
    const image = new Image()
    image.src = url
    await image.decode()
    return image
  } finally {
    URL.revokeObjectURL(url)
  }
}

function createPlanetTexture(source: CanvasImageSource, compact: boolean) {
  const dimensions = source as { width: number; height: number }
  const width = source instanceof HTMLImageElement ? source.naturalWidth : dimensions.width
  const height = source instanceof HTMLImageElement ? source.naturalHeight : dimensions.height
  const canvas = document.createElement('canvas')
  canvas.width = compact ? 256 : 512
  canvas.height = compact ? 256 : 512
  const context = canvas.getContext('2d')!
  const scale = Math.max(canvas.width / width, canvas.height / height)
  const drawWidth = width * scale
  const drawHeight = height * scale
  context.drawImage(source, (canvas.width - drawWidth) / 2, (canvas.height - drawHeight) / 2, drawWidth, drawHeight)

  const texture = new THREE.CanvasTexture(canvas)
  texture.colorSpace = THREE.SRGBColorSpace
  texture.needsUpdate = true
  return texture
}

function disposeObject(object: THREE.Object3D) {
  object.traverse((child) => {
    const renderable = child as THREE.Object3D & {
      geometry?: THREE.BufferGeometry
      material?: THREE.Material | THREE.Material[]
    }
    renderable.geometry?.dispose()
    if (Array.isArray(renderable.material)) renderable.material.forEach((material) => material.dispose())
    else renderable.material?.dispose()
  })
}

export function mountMemoryGalaxy(
  host: HTMLDivElement,
  initialMemories: MemoryStar[],
  options: MemoryGalaxyOptions,
): MemoryGalaxyHandle {
  const renderer = new THREE.WebGLRenderer({ alpha: true, antialias: true, powerPreference: 'high-performance' })
  renderer.setClearColor(0x000000, 0)
  renderer.outputColorSpace = THREE.SRGBColorSpace
  renderer.toneMapping = THREE.NoToneMapping
  renderer.domElement.setAttribute('aria-hidden', 'true')
  host.appendChild(renderer.domElement)

  const scene = new THREE.Scene()
  const camera = new THREE.PerspectiveCamera(54, 1, 0.1, 180)
  camera.position.set(0, 0, 38)

  const controls = new OrbitControls(camera, renderer.domElement)
  controls.enableDamping = true
  controls.dampingFactor = 0.055
  controls.enablePan = false
  controls.minDistance = 13
  controls.maxDistance = 72
  controls.autoRotate = true
  controls.autoRotateSpeed = 0.22
  controls.target.set(0, 0, 0)
  controls.saveState()

  const textures = new Set<Disposable>()
  const glowTexture = createGlowTexture()
  const capsules = createCapsuleOrbit(scene, glowTexture)
  const ringTexture = createRingTexture()
  const meteorTexture = createMeteorTexture()
  const nebulaTextures = [
    createNebulaTexture(0x41a7, ['#3d63a5', '#674799', '#287f91']),
    createNebulaTexture(0x92d1, ['#9b673b', '#8e4d68', '#4c5f9c']),
    createNebulaTexture(0x33c9, ['#278b7e', '#405fb0', '#7a8747']),
  ]
  textures.add(glowTexture)
  textures.add(ringTexture)
  textures.add(meteorTexture)
  nebulaTextures.forEach((texture) => textures.add(texture))

  const compact = isCompactDevice()
  const random = createRandom(0x71c9a2)
  const backgroundGeometry = new THREE.BufferGeometry()
  const backgroundCount = compact ? 820 : 1580
  const backgroundPositions = new Float32Array(backgroundCount * 3)
  const backgroundColors = new Float32Array(backgroundCount * 3)
  const backgroundSizes = new Float32Array(backgroundCount)
  const backgroundPhases = new Float32Array(backgroundCount)
  for (let index = 0; index < backgroundCount; index += 1) {
    const offset = index * 3
    backgroundPositions[offset] = (random() - 0.5) * 108
    backgroundPositions[offset + 1] = (random() - 0.5) * 68
    backgroundPositions[offset + 2] = -12 - random() * 82
    const color = new THREE.Color(
      random() > 0.91 ? '#f0c995' : random() > 0.76 ? '#8c7fd4' : random() > 0.5 ? '#7ab9d8' : '#c7d2e8',
    )
    backgroundColors[offset] = color.r
    backgroundColors[offset + 1] = color.g
    backgroundColors[offset + 2] = color.b
    backgroundSizes[index] = 1.1 + random() ** 4 * 4.6
    backgroundPhases[index] = random()
  }
  backgroundGeometry.setAttribute('position', new THREE.BufferAttribute(backgroundPositions, 3))
  backgroundGeometry.setAttribute('aColor', new THREE.BufferAttribute(backgroundColors, 3))
  backgroundGeometry.setAttribute('aSize', new THREE.BufferAttribute(backgroundSizes, 1))
  backgroundGeometry.setAttribute('aPhase', new THREE.BufferAttribute(backgroundPhases, 1))
  const backgroundMaterial = new THREE.ShaderMaterial({
    uniforms: {
      uTime: { value: 0 },
      uPixelRatio: { value: renderer.getPixelRatio() },
    },
    vertexShader: BACKGROUND_VERTEX_SHADER,
    fragmentShader: BACKGROUND_FRAGMENT_SHADER,
    transparent: true,
    depthWrite: false,
    blending: THREE.AdditiveBlending,
  })
  const backgroundStars = new THREE.Points(backgroundGeometry, backgroundMaterial)
  backgroundStars.renderOrder = -20
  scene.add(backgroundStars)

  const dustGeometry = new THREE.BufferGeometry()
  const dustCount = compact ? 130 : 260
  const dustPositions = new Float32Array(dustCount * 3)
  for (let index = 0; index < dustCount; index += 1) {
    const angle = random() * Math.PI * 2
    const radius = 12 + random() * 38
    dustPositions[index * 3] = Math.cos(angle) * radius
    dustPositions[index * 3 + 1] = Math.sin(angle) * radius * 0.45
    dustPositions[index * 3 + 2] = -20 - random() * 20
  }
  dustGeometry.setAttribute('position', new THREE.BufferAttribute(dustPositions, 3))
  const backgroundDust = new THREE.Points(
    dustGeometry,
    new THREE.PointsMaterial({
      size: compact ? 0.46 : 0.62,
      map: glowTexture,
      color: '#6d79b2',
      transparent: true,
      opacity: 0.18,
      depthWrite: false,
      depthTest: false,
      blending: THREE.AdditiveBlending,
    }),
  )
  backgroundDust.renderOrder = -18
  scene.add(backgroundDust)

  const nebulaSettings = [
    { position: [-18, 10, -32], scale: [56, 35, 1], opacity: 0.4, texture: nebulaTextures[0], rotation: -0.2, speed: 0.025 },
    { position: [19, 3, -35], scale: [60, 37, 1], opacity: 0.34, texture: nebulaTextures[1], rotation: 0.32, speed: 0.02 },
    { position: [-2, -19, -29], scale: [52, 31, 1], opacity: 0.3, texture: nebulaTextures[2], rotation: -0.42, speed: 0.03 },
    { position: [20, 18, -43], scale: [50, 30, 1], opacity: 0.23, texture: nebulaTextures[0], rotation: 0.1, speed: 0.018 },
    { position: [-25, -9, -40], scale: [54, 34, 1], opacity: 0.21, texture: nebulaTextures[1], rotation: 0.5, speed: 0.023 },
    { position: [2, 15, -48], scale: [64, 27, 1], opacity: 0.18, texture: nebulaTextures[2], rotation: -0.16, speed: 0.017 },
    { position: [-13, -1, -49], scale: [60, 34, 1], opacity: 0.17, texture: nebulaTextures[0], rotation: 0.24, speed: 0.021 },
  ]
  const nebulaSprites = nebulaSettings.slice(0, compact ? 5 : 7).map((setting, index) => {
    const material = new THREE.SpriteMaterial({
      map: setting.texture,
      transparent: true,
      opacity: setting.opacity,
      depthWrite: false,
      depthTest: false,
      blending: THREE.AdditiveBlending,
      rotation: setting.rotation,
    })
    const sprite = new THREE.Sprite(material)
    sprite.position.set(setting.position[0], setting.position[1], setting.position[2])
    sprite.scale.set(setting.scale[0], setting.scale[1], setting.scale[2])
    sprite.renderOrder = -12 + index
    scene.add(sprite)
    return { sprite, baseY: setting.position[1], rotation: setting.rotation, speed: setting.speed, phase: index * 1.73 }
  })

  const orbitGuideGroup = new THREE.Group()
  const orbitColors = ['#6278a8', '#a58562', '#527f86', '#80658c']
  CLUSTER_CENTERS.forEach((center, clusterIndex) => {
    const ringCount = compact ? 1 : 2
    for (let ringIndex = 0; ringIndex < ringCount; ringIndex += 1) {
      const radiusX = 5.4 + clusterIndex * 0.35 + ringIndex * 2.3
      const radiusY = 3.5 + ringIndex * 1.45
      const points: THREE.Vector3[] = []
      for (let step = 0; step < 96; step += 1) {
        const angle = (step / 96) * Math.PI * 2
        points.push(new THREE.Vector3(Math.cos(angle) * radiusX, Math.sin(angle) * radiusY, Math.sin(angle * 2) * 0.18))
      }
      const geometry = new THREE.BufferGeometry().setFromPoints(points)
      const material = new THREE.LineBasicMaterial({
        color: orbitColors[clusterIndex],
        transparent: true,
        opacity: compact ? 0.07 : 0.095 - ringIndex * 0.025,
        depthWrite: false,
        blending: THREE.AdditiveBlending,
      })
      const orbit = new THREE.LineLoop(geometry, material)
      orbit.position.copy(center)
      orbit.rotation.set(0.14 * (clusterIndex - 1.5), 0.08 * ringIndex, -0.08 + clusterIndex * 0.045)
      orbit.renderOrder = -3
      orbitGuideGroup.add(orbit)
    }
  })
  const lanePoints = Array.from({ length: 160 }, (_, index) => {
    const angle = (index / 160) * Math.PI * 2
    return new THREE.Vector3(Math.cos(angle) * 24, Math.sin(angle) * 10.5, Math.sin(angle * 2) * 1.4)
  })
  const galaxyLane = new THREE.LineLoop(
    new THREE.BufferGeometry().setFromPoints(lanePoints),
    new THREE.LineBasicMaterial({
      color: '#6d75a7',
      transparent: true,
      opacity: 0.045,
      depthWrite: false,
      blending: THREE.AdditiveBlending,
    }),
  )
  galaxyLane.rotation.z = -0.13
  orbitGuideGroup.add(galaxyLane)
  scene.add(orbitGuideGroup)

  const meteors: MeteorVisual[] = Array.from({ length: compact ? 3 : 6 }, () => {
    const group = new THREE.Group()
    const geometry = new THREE.PlaneGeometry(1, 1)
    geometry.translate(-0.5, 0, 0)
    const trail = new THREE.Mesh(
      geometry,
      new THREE.MeshBasicMaterial({
        map: meteorTexture,
        transparent: true,
        opacity: 0,
        depthWrite: false,
        depthTest: false,
        blending: THREE.AdditiveBlending,
        side: THREE.DoubleSide,
      }),
    )
    const head = new THREE.Sprite(
      new THREE.SpriteMaterial({
        map: glowTexture,
        color: '#d8edff',
        transparent: true,
        opacity: 0,
        depthWrite: false,
        depthTest: false,
        blending: THREE.AdditiveBlending,
      }),
    )
    head.scale.set(0.75, 0.75, 1)
    trail.renderOrder = 5
    head.renderOrder = 6
    group.add(trail, head)
    group.visible = false
    scene.add(group)
    return { group, trail, head, velocity: new THREE.Vector3(), life: 0, maxLife: 1, active: false }
  })

  const selectionMaterial = new THREE.SpriteMaterial({
    map: ringTexture,
    transparent: true,
    opacity: 0.9,
    depthWrite: false,
    depthTest: false,
    blending: THREE.AdditiveBlending,
  })
  const selectionSprite = new THREE.Sprite(selectionMaterial)
  selectionSprite.scale.set(2.6, 2.6, 1)
  selectionSprite.visible = false
  selectionSprite.renderOrder = 4
  scene.add(selectionSprite)

  let memories: MemoryStar[] = []
  const memoryGroup = new THREE.Group()
  let memoryPoints: THREE.Points | null = null
  let memoryLines: THREE.LineSegments | null = null
  let linePairs: Array<[number, number]> = []
  let memoryMaterial: THREE.ShaderMaterial | null = null
  let selectedId: number | null = null
  let hoveredId: number | null = null
  let activeDrag: PlanetDrag | null = null
  let pointerIsDown = false
  let disposed = false
  let loadingPhotos = 0
  let nextPhotoCheck = 0
  const planetVisuals: PlanetVisual[] = []
  const planetByMemoryId = new Map<number, PlanetVisual>()
  let reducedMotion = false
  let animationFrame: number | null = null
  let lastFrameTime = 0
  let elapsed = 0
  let nextMeteorAt = 1.6
  let ready = false
  let rotateTimer: number | null = null
  const raycaster = new THREE.Raycaster()
  raycaster.params.Points.threshold = 0.72
  const pointer = new THREE.Vector2()
  const pointerStart = new THREE.Vector2()
  const dragPlane = new THREE.Plane()
  const dragOffset = new THREE.Vector3()
  const dragIntersection = new THREE.Vector3()
  const cameraDirection = new THREE.Vector3()
  const tempPosition = new THREE.Vector3()
  const tempParentQuaternion = new THREE.Quaternion()
  const tempDiscQuaternion = new THREE.Quaternion()
  const tempMeteorDirection = new THREE.Vector3()
  const identityQuaternion = new THREE.Quaternion()
  const motionQuery = window.matchMedia('(prefers-reduced-motion: reduce)')
  reducedMotion = motionQuery.matches
  controls.autoRotate = !reducedMotion
  controls.enableDamping = !reducedMotion
  scene.add(memoryGroup)

  function resetMeteor(meteor: MeteorVisual) {
    const fromLeft = Math.random() > 0.5
    const length = (compact ? 3.4 : 5.5) + Math.random() * 2.5
    meteor.group.position.set(
      fromLeft ? -21 - Math.random() * 9 : 21 + Math.random() * 9,
      9 + Math.random() * 10,
      -7 - Math.random() * 13,
    )
    meteor.velocity
      .set(fromLeft ? 1 : -1, -(0.46 + Math.random() * 0.38), -0.04 - Math.random() * 0.08)
      .normalize()
      .multiplyScalar(12 + Math.random() * 7)
    meteor.maxLife = 1.65 + Math.random() * 1.1
    meteor.life = meteor.maxLife
    meteor.active = true
    meteor.trail.scale.set(length, 0.12 + Math.random() * 0.1, 1)
    meteor.trail.material.opacity = 0
    meteor.head.material.opacity = 0
    meteor.group.visible = true
  }

  function updateAtmosphere(delta: number) {
    if (reducedMotion) {
      for (const meteor of meteors) {
        meteor.active = false
        meteor.group.visible = false
      }
      return
    }

    backgroundMaterial.uniforms.uTime.value = elapsed
    backgroundStars.rotation.y = Math.sin(elapsed * 0.018) * 0.018
    backgroundStars.rotation.z = Math.sin(elapsed * 0.012) * 0.008
    backgroundDust.rotation.z = elapsed * 0.0035
    backgroundDust.position.x = Math.sin(elapsed * 0.05) * 0.7
    orbitGuideGroup.rotation.z = Math.sin(elapsed * 0.035) * 0.014
    orbitGuideGroup.rotation.y = Math.sin(elapsed * 0.022) * 0.02

    for (const nebula of nebulaSprites) {
      nebula.sprite.material.rotation = nebula.rotation + Math.sin(elapsed * nebula.speed + nebula.phase) * 0.075
      nebula.sprite.position.y = nebula.baseY + Math.sin(elapsed * nebula.speed * 1.8 + nebula.phase) * 0.85
      nebula.sprite.position.x += Math.sin(elapsed * 0.025 + nebula.phase) * delta * 0.018
    }

    if (elapsed >= nextMeteorAt) {
      const spawnCount = !compact && Math.random() > 0.7 ? 2 : 1
      for (let index = 0; index < spawnCount; index += 1) {
        const meteor = meteors.find((item) => !item.active)
        if (meteor) resetMeteor(meteor)
      }
      nextMeteorAt = elapsed + (compact ? 4.8 : 3) + Math.random() * (compact ? 2.4 : 2.6)
    }

    tempDiscQuaternion.copy(camera.quaternion).invert()
    for (const meteor of meteors) {
      if (!meteor.active) continue
      meteor.life -= delta
      if (meteor.life <= 0) {
        meteor.active = false
        meteor.group.visible = false
        continue
      }
      meteor.group.position.addScaledVector(meteor.velocity, delta)
      const remaining = meteor.life / meteor.maxLife
      const opacity = Math.min(1, (1 - remaining) * 7) * Math.min(1, remaining * 3.2)
      meteor.trail.material.opacity = opacity * 0.9
      meteor.head.material.opacity = opacity
      const headScale = 0.68 + Math.sin(elapsed * 22 + meteor.maxLife) * 0.08
      meteor.head.scale.set(headScale, headScale, 1)
      meteor.group.quaternion.copy(camera.quaternion)
      tempMeteorDirection.copy(meteor.velocity).applyQuaternion(tempDiscQuaternion)
      meteor.group.rotateZ(Math.atan2(tempMeteorDirection.y, tempMeteorDirection.x))
    }
  }

  function updateMemoryPositions() {
    if (!memoryPoints) return
    const positionAttribute = memoryPoints.geometry.getAttribute('position') as THREE.BufferAttribute
    memories.forEach((memory, index) => {
      const planet = planetByMemoryId.get(memory.id)
      if (!planet) return
      positionAttribute.setXYZ(index, planet.group.position.x, planet.group.position.y, planet.group.position.z)
    })
    positionAttribute.needsUpdate = true
  }

  function updateConstellation() {
    if (!memoryLines || !memoryPoints) return
    const lineAttribute = memoryLines.geometry.getAttribute('position') as THREE.BufferAttribute
    const pointAttribute = memoryPoints.geometry.getAttribute('position') as THREE.BufferAttribute
    linePairs.forEach(([fromIndex, toIndex], index) => {
      const fromPlanet = planetByMemoryId.get(memories[fromIndex].id)
      const toPlanet = planetByMemoryId.get(memories[toIndex].id)
      if (fromPlanet) tempPosition.copy(fromPlanet.group.position)
      else tempPosition.fromBufferAttribute(pointAttribute, fromIndex)
      lineAttribute.setXYZ(index * 2, tempPosition.x, tempPosition.y, tempPosition.z)
      if (toPlanet) tempPosition.copy(toPlanet.group.position)
      else tempPosition.fromBufferAttribute(pointAttribute, toIndex)
      lineAttribute.setXYZ(index * 2 + 1, tempPosition.x, tempPosition.y, tempPosition.z)
    })
    lineAttribute.needsUpdate = true
  }

  function updateSelection() {
    const highlightId = hoveredId ?? selectedId
    if (highlightId === null) {
      selectionSprite.visible = false
      return
    }
    const planet = planetByMemoryId.get(highlightId)
    if (planet) {
      selectionSprite.position.copy(planet.group.position)
    } else if (memoryPoints) {
      const index = memories.findIndex((memory) => memory.id === highlightId)
      if (index >= 0) {
        selectionSprite.position.fromBufferAttribute(memoryPoints.geometry.getAttribute('position') as THREE.BufferAttribute, index)
      }
    }
    selectionSprite.visible = true
    selectionSprite.material.opacity = hoveredId !== null ? 1 : 0.78
    if (!reducedMotion) {
      const pulse = 2.6 + Math.sin(elapsed * 2.2) * 0.18
      selectionSprite.scale.set(pulse, pulse, 1)
    }
  }

  function renderFrame(delta = 0) {
    if (disposed || document.hidden) return
    const frameDelta = reducedMotion ? 0 : delta
    updateAtmosphere(frameDelta)
    capsules.animate(camera, elapsed, frameDelta, reducedMotion)
    if (memoryMaterial) memoryMaterial.uniforms.uTime.value = elapsed
    for (const planet of planetVisuals) {
      const isHovered = planet.memoryId === hoveredId
      const isDragging = activeDrag?.memoryId === planet.memoryId
      if (!reducedMotion && !isHovered && !isDragging) {
        planet.spinTime += frameDelta
        planet.group.rotation.x = planet.phase + planet.spinTime * planet.speedX
        planet.group.rotation.y = planet.phase * 0.7 + planet.spinTime * planet.speedY
        planet.group.rotation.z = Math.sin(planet.spinTime * 0.16 + planet.orbitPhase) * 0.28
        if (planet.customPosition) {
          planet.group.position.copy(planet.customPosition)
        } else {
          planet.group.position
            .copy(planet.orbitOffset)
            .applyAxisAngle(planet.orbitAxis, planet.spinTime * planet.orbitSpeed)
            .add(planet.orbitCenter)
        }
      }
      const hoverScale = planet.memoryId === hoveredId ? 1.52 : 1
      const selectedScale = planet.memoryId === selectedId ? 1.14 : 1
      const targetScale = Math.max(hoverScale, selectedScale)
      planet.currentScale = reducedMotion
        ? targetScale
        : THREE.MathUtils.damp(planet.currentScale, targetScale, 11, frameDelta)
      planet.group.scale.setScalar(planet.currentScale)
      const glowPulse = reducedMotion ? 1 : 1 + Math.sin(elapsed * 1.65 + planet.orbitPhase) * 0.055
      const glowScale = planet.size * 3.2 * glowPulse * (isHovered ? 1.2 : 1)
      planet.glow.scale.set(glowScale, glowScale, 1)
      planet.glow.material.opacity = isHovered ? 0.66 : planet.memoryId === selectedId ? 0.4 : 0.24
      if (isHovered) {
        planet.group.getWorldQuaternion(tempParentQuaternion)
        tempDiscQuaternion.copy(tempParentQuaternion).invert().multiply(camera.quaternion)
      } else {
        tempDiscQuaternion.copy(identityQuaternion)
      }
      planet.disc.quaternion.slerp(
        tempDiscQuaternion,
        reducedMotion ? 1 : 1 - Math.exp(-12 * frameDelta),
      )
    }
    updateMemoryPositions()
    updateConstellation()
    updateSelection()
    renderer.render(scene, camera)
    if (reducedMotion || performance.now() >= nextPhotoCheck) schedulePhotos()
    if (!ready) {
      ready = true
      options.onReady?.()
    }
  }

  function stopAnimation() {
    if (animationFrame !== null) cancelAnimationFrame(animationFrame)
    animationFrame = null
    lastFrameTime = 0
  }

  function animate(now: number) {
    animationFrame = null
    if (disposed || reducedMotion || document.hidden) return
    const sinceLastFrame = lastFrameTime === 0 ? 33 : now - lastFrameTime
    if (sinceLastFrame + 0.25 < 33) {
      animationFrame = requestAnimationFrame(animate)
      return
    }
    const delta = Math.min(sinceLastFrame / 1000, 0.05)
    elapsed += delta
    lastFrameTime = now - (sinceLastFrame % 33)
    controls.update()
    renderFrame(delta)
    animationFrame = requestAnimationFrame(animate)
  }

  function startAnimation() {
    if (animationFrame !== null || disposed || reducedMotion || document.hidden) return
    lastFrameTime = 0
    animationFrame = requestAnimationFrame(animate)
  }

  function scheduleRotation() {
    if (rotateTimer !== null) window.clearTimeout(rotateTimer)
    if (!reducedMotion && hoveredId === null && !pointerIsDown) {
      rotateTimer = window.setTimeout(() => {
        if (hoveredId === null && !pointerIsDown) controls.autoRotate = true
      }, 6500)
    }
  }

  function resize() {
    if (disposed) return
    const width = Math.max(1, host.clientWidth)
    const height = Math.max(1, host.clientHeight)
    camera.aspect = width / height
    camera.updateProjectionMatrix()
    renderer.setPixelRatio(Math.min(window.devicePixelRatio || 1, compact ? 1.25 : 1.5))
    renderer.setSize(width, height, false)
    backgroundMaterial.uniforms.uPixelRatio.value = renderer.getPixelRatio()
    if (memoryMaterial) memoryMaterial.uniforms.uPixelRatio.value = renderer.getPixelRatio()
    renderFrame()
  }

  function planetSize(memory: MemoryStar) {
    return 1.45 + Math.min(memory.mediaCount, 4) * 0.12 + hashValue(memory.id + 37) * 0.24
  }

  function createMemoryPlanet(
    memory: MemoryStar,
    index: number,
    positions: Float32Array,
    center: THREE.Vector3,
  ) {
    const fileId = memory.coverFileId
    if (!fileId) return

    const hasCustomPosition = typeof memory.positionX === 'number'
      && typeof memory.positionY === 'number'
      && typeof memory.positionZ === 'number'
    const basePosition = hasCustomPosition
      ? new THREE.Vector3(memory.positionX!, memory.positionY!, memory.positionZ!)
      : new THREE.Vector3().fromArray(positions, index * 3)
    const customPosition = hasCustomPosition ? basePosition.clone() : null
    const orbitOffset = basePosition.clone().sub(center)
    const orbitAxis = new THREE.Vector3(
      (hashValue(memory.id + 51) - 0.5) * 0.38,
      (hashValue(memory.id + 53) - 0.5) * 0.38,
      1,
    ).normalize()
    const orbitSpeed = (0.028 + hashValue(memory.id + 57) * 0.032) * (hashValue(memory.id + 59) > 0.5 ? 1 : -1)
    const group = new THREE.Group()
    group.position.copy(basePosition)
    const phase = hashValue(memory.id + 31) * Math.PI * 2
    group.rotation.set(phase * 0.12, phase * 0.2, phase * 0.08)

    const geometry = new THREE.CircleGeometry(1, 48)
    const material = new THREE.MeshBasicMaterial({
      color: 0xffffff,
      transparent: true,
      opacity: 0,
      side: THREE.DoubleSide,
      depthWrite: false,
      depthTest: false,
    })
    const disc = new THREE.Mesh(geometry, material)
    disc.renderOrder = 3
    disc.userData.memoryId = memory.id

    const glowMaterial = new THREE.SpriteMaterial({
      map: glowTexture,
      color: STAR_COLORS[memory.starType] || STAR_COLORS.CLASSIC,
      transparent: true,
      opacity: 0.22,
      depthWrite: false,
      depthTest: false,
      blending: THREE.AdditiveBlending,
    })
    const glow = new THREE.Sprite(glowMaterial)
    glow.renderOrder = 2
    group.add(glow, disc)
    memoryGroup.add(group)

    const size = planetSize(memory)
    disc.scale.setScalar(size)
    glow.scale.set(size * 3.2, size * 3.2, 1)
    const planet: PlanetVisual = {
      fileId,
      retryAfter: 0,
      memoryId: memory.id,
      group,
      disc,
      glow,
      orbitCenter: center.clone(),
      orbitOffset,
      orbitAxis,
      orbitSpeed,
      phase,
      speedX: 0.07 + hashValue(memory.id + 41) * 0.06,
      speedY: (hashValue(memory.id + 43) > 0.5 ? 1 : -1) * (0.1 + hashValue(memory.id + 47) * 0.08),
      orbitPhase: phase,
      spinTime: 0,
      customPosition,
      savingPosition: false,
      currentScale: 1,
      size,
    }
    planetVisuals.push(planet)
    planetByMemoryId.set(memory.id, planet)
  }

  function releasePhoto(planet: PlanetVisual) {
    planet.request?.abort()
    const material = planet.disc.material
    material.map?.dispose()
    material.map = null
    material.opacity = 0
    material.needsUpdate = true
  }

  async function loadPhoto(planet: PlanetVisual) {
    const request = new AbortController()
    planet.request = request
    loadingPhotos++
    try {
      const small = compact || planetVisuals.length > 64
      const blob = await options.loadImage(planet.fileId, small ? 256 : 512, request.signal)
      if (request.signal.aborted) return
      const source = await loadImageSource(blob)
      try {
        if (request.signal.aborted) return
        const material = planet.disc.material
        material.map = createPlanetTexture(source, small)
        material.opacity = 1
        material.needsUpdate = true
      } finally {
        if ('close' in source && typeof source.close === 'function') source.close()
      }
    } catch {
      // 暂时保留星点，避免网络故障导致每帧重试。
      planet.retryAfter = performance.now() + 30_000
    } finally {
      loadingPhotos--
      planet.request = undefined
      if (!disposed && !document.hidden) {
        if (reducedMotion) renderFrame()
        else schedulePhotos()
      }
    }
  }

  // 只为视口内的星星加载照片。保留少量视口外纹理，避免轻微转动就重复下载。
  function schedulePhotos() {
    const now = performance.now()
    nextPhotoCheck = now + 300
    const candidates: PlanetVisual[] = []
    const outside: PlanetVisual[] = []
    let resident = 0
    for (const planet of planetVisuals) {
      const point = tempPosition.copy(planet.group.position).project(camera)
      const visible = Math.abs(point.x) < 1.1 && Math.abs(point.y) < 1.1 && Math.abs(point.z) <= 1
      if (planet.disc.material.map) {
        resident++
        if (!visible) outside.push(planet)
      } else if (!planet.request && planet.retryAfter <= now && (visible || planet.memoryId === selectedId)) {
        candidates.push(planet)
      }
    }
    const keep = compact ? 48 : 96
    for (const planet of outside) {
      if (resident <= keep) break
      if (planet.memoryId === selectedId) continue
      releasePhoto(planet)
      resident--
    }
    for (const planet of candidates) {
      if (loadingPhotos >= 4) break
      void loadPhoto(planet)
    }
  }

  function syncMemories(nextMemories: MemoryStar[]) {
    if (ready && nextMemories.length === memories.length && nextMemories.every((next, i) => {
      const prev = memories[i]
      return next.id === prev.id && next.coverFileId === prev.coverFileId && next.starType === prev.starType
        && next.mediaCount === prev.mediaCount && next.positionX === prev.positionX
        && next.positionY === prev.positionY && next.positionZ === prev.positionZ
    })) {
      memories = nextMemories
      return
    }

    const byId = new Map(nextMemories.map((item) => [item.id, item]))
    for (const [id, planet] of planetByMemoryId) {
      if (byId.get(id)?.coverFileId === planet.fileId) continue
      releasePhoto(planet)
      memoryGroup.remove(planet.group)
      disposeObject(planet.group)
      planetByMemoryId.delete(id)
    }
    planetVisuals.length = 0
    planetVisuals.push(...planetByMemoryId.values())
    if (hoveredId && !byId.has(hoveredId)) hoveredId = null
    // 点和连线共用批量缓冲区，照片网格、已解码的纹理与镜头保持不变。
    for (const mesh of [memoryPoints, memoryLines]) {
      if (!mesh) continue
      memoryGroup.remove(mesh)
      disposeObject(mesh)
    }
    linePairs = []
    memoryLines = null
    memoryPoints = null
    memoryMaterial = null
    selectionSprite.visible = false
    memories = nextMemories
    nextPhotoCheck = 0
    if (!memories.length) {
      renderFrame()
      return
    }

    const clusterCounts = [0, 0, 0, 0]
    const assignments = memories.map((memory) => {
      const cluster = Math.floor(hashValue(memory.id) * CLUSTER_CENTERS.length) % CLUSTER_CENTERS.length
      const index = clusterCounts[cluster]
      clusterCounts[cluster] += 1
      return { cluster, index }
    })
    const positions = new Float32Array(memories.length * 3)
    const sizes = new Float32Array(memories.length)
    const phases = new Float32Array(memories.length)
    const selected = new Float32Array(memories.length)
    const colors = new Float32Array(memories.length * 3)

    memories.forEach((memory, index) => {
      const assignment = assignments[index]
      const center = CLUSTER_CENTERS[assignment.cluster]
      const angle = assignment.index * 2.399963 + hashValue(memory.id + 3) * 0.5
      const radius = 1.1 + Math.sqrt(assignment.index + 1) * 1.65
      const offset = index * 3
      if (typeof memory.positionX === 'number'
        && typeof memory.positionY === 'number'
        && typeof memory.positionZ === 'number') {
        positions[offset] = memory.positionX
        positions[offset + 1] = memory.positionY
        positions[offset + 2] = memory.positionZ
      } else {
        positions[offset] = center.x + Math.cos(angle) * radius * 1.12
        positions[offset + 1] = center.y + Math.sin(angle) * radius * 0.74
        positions[offset + 2] = center.z + (hashValue(memory.id + 9) - 0.5) * 9
      }
      sizes[index] = 5.2 + Math.min(memory.mediaCount, 5) * 0.85 + hashValue(memory.id + 17) * 2.2
      phases[index] = hashValue(memory.id + 23) * Math.PI * 2
      const color = STAR_COLORS[memory.starType] || STAR_COLORS.CLASSIC
      colors[offset] = color.r
      colors[offset + 1] = color.g
      colors[offset + 2] = color.b
    })

    const geometry = new THREE.BufferGeometry()
    geometry.setAttribute('position', new THREE.BufferAttribute(positions, 3))
    geometry.setAttribute('aSize', new THREE.BufferAttribute(sizes, 1))
    geometry.setAttribute('aPhase', new THREE.BufferAttribute(phases, 1))
    geometry.setAttribute('aSelected', new THREE.BufferAttribute(selected, 1))
    geometry.setAttribute('aColor', new THREE.BufferAttribute(colors, 3))
    geometry.computeBoundingSphere()

    memoryMaterial = new THREE.ShaderMaterial({
      uniforms: {
        uTime: { value: elapsed },
        uPixelRatio: { value: renderer.getPixelRatio() },
      },
      vertexShader: MEMORY_VERTEX_SHADER,
      fragmentShader: MEMORY_FRAGMENT_SHADER,
      transparent: true,
      depthWrite: false,
      depthTest: false,
      blending: THREE.AdditiveBlending,
      toneMapped: false,
    })
    memoryPoints = new THREE.Points(geometry, memoryMaterial)
    memoryPoints.renderOrder = 2
    memoryPoints.frustumCulled = false
    memoryGroup.add(memoryPoints)

    const linePositions: number[] = []
    for (let index = 0; index < memories.length - 1; index += 1) {
      const current = new THREE.Vector3().fromArray(positions, index * 3)
      const next = new THREE.Vector3().fromArray(positions, (index + 1) * 3)
      if (current.distanceTo(next) > 24) continue
      linePairs.push([index, index + 1])
      linePositions.push(...current.toArray(), ...next.toArray())
    }
    if (linePositions.length) {
      const lineGeometry = new THREE.BufferGeometry()
      lineGeometry.setAttribute('position', new THREE.Float32BufferAttribute(linePositions, 3))
      const lineMaterial = new THREE.LineBasicMaterial({
        color: 0x7890b8,
        transparent: true,
        opacity: 0.13,
        depthWrite: false,
        blending: THREE.AdditiveBlending,
      })
      memoryLines = new THREE.LineSegments(lineGeometry, lineMaterial)
      memoryLines.frustumCulled = false
      memoryGroup.add(memoryLines)
    }

    memories.forEach((memory, index) => {
      const center = CLUSTER_CENTERS[assignments[index].cluster]
      const existing = planetByMemoryId.get(memory.id)
      if (!existing) {
        createMemoryPlanet(memory, index, positions, center)
        return
      }
      existing.size = planetSize(memory)
      existing.disc.scale.setScalar(existing.size)
      existing.glow.material.color.copy(STAR_COLORS[memory.starType] || STAR_COLORS.CLASSIC)
      if (!existing.savingPosition && activeDrag?.memoryId !== memory.id) {
        const position = new THREE.Vector3().fromArray(positions, index * 3)
        existing.customPosition = memory.positionX != null ? position : null
        existing.orbitOffset.copy(position).sub(center)
        existing.group.position.copy(position)
      }
    })

    setSelected(selectedId)
    renderFrame()
  }

  function setSelected(memoryId: number | null) {
    selectedId = memoryId

    if (!memoryPoints || memoryId === null) {
      selectionSprite.visible = false
      if (memoryPoints) {
        const attribute = memoryPoints.geometry.getAttribute('aSelected') as THREE.BufferAttribute
        attribute.array.fill(0)
        attribute.needsUpdate = true
      }
      renderFrame()
      return
    }

    const index = memories.findIndex((memory) => memory.id === memoryId)
    if (index < 0) {
      selectionSprite.visible = false
      renderFrame()
      return
    }

    const attribute = memoryPoints.geometry.getAttribute('aSelected') as THREE.BufferAttribute
    attribute.array.fill(0)
    attribute.setX(index, 1)
    attribute.needsUpdate = true
    const position = memoryPoints.geometry.getAttribute('position') as THREE.BufferAttribute
    selectionSprite.position.fromBufferAttribute(position, index)
    selectionSprite.visible = true
    renderFrame()
  }

  function updatePointer(event: PointerEvent) {
    const rect = renderer.domElement.getBoundingClientRect()
    pointer.set(
      ((event.clientX - rect.left) / rect.width) * 2 - 1,
      -((event.clientY - rect.top) / rect.height) * 2 + 1,
    )
    raycaster.setFromCamera(pointer, camera)
  }

  function pickPlanetId(event: PointerEvent) {
    if (!memoryPoints || !memories.length) return null
    updatePointer(event)
    const intersection = raycaster.intersectObjects(planetVisuals.map((planet) => planet.disc), false)[0]
    return intersection ? intersection.object.userData.memoryId as number : null
  }

  function updateHover(event: PointerEvent) {
    if (pointerIsDown) return
    updatePointer(event)
    const overCapsule = capsules.pick(raycaster) !== null
    const nextId = overCapsule ? null : pickPlanetId(event)
    renderer.domElement.classList.toggle('is-hovering', overCapsule || nextId !== null)
    if (nextId === hoveredId) return
    hoveredId = nextId
    if (hoveredId !== null) {
      if (rotateTimer !== null) window.clearTimeout(rotateTimer)
      controls.autoRotate = false
    } else {
      scheduleRotation()
    }
    renderFrame()
  }

  function pickMemoryId(event: PointerEvent) {
    const planetId = pickPlanetId(event)
    if (planetId !== null) return planetId
    if (!memoryPoints) return null
    updatePointer(event)
    const pointIntersection = raycaster.intersectObject(memoryPoints, false)[0]
    if (pointIntersection?.index !== undefined && memories[pointIntersection.index]) {
      return memories[pointIntersection.index].id
    }
    return null
  }

  function pickMemory(event: PointerEvent) {
    updatePointer(event)
    const id = capsules.pick(raycaster)
    if (id !== null) {
      options.onCapsule?.(id)
      return
    }
    const memoryId = pickMemoryId(event)
    if (memoryId !== null) options.onSelect(memoryId)
  }

  function handlePointerDown(event: PointerEvent) {
    if (event.button !== 0 || pointerIsDown) return
    pointerStart.set(event.clientX, event.clientY)
    pointerIsDown = true
    hoveredId = null
    controls.autoRotate = false
    renderer.domElement.classList.remove('is-hovering')

    updatePointer(event)
    if (capsules.pick(raycaster) !== null) return
    const memoryId = pickPlanetId(event)
    if (memoryId === null) return
    const planet = planetByMemoryId.get(memoryId)
    if (!planet || planet.savingPosition) return

    event.preventDefault()
    event.stopImmediatePropagation()
    const startPosition = planet.group.position.clone()
    camera.getWorldDirection(cameraDirection)
    dragPlane.setFromNormalAndCoplanarPoint(cameraDirection, startPosition)
    updatePointer(event)
    if (!raycaster.ray.intersectPlane(dragPlane, dragIntersection)) {
      dragOffset.set(0, 0, 0)
    } else {
      dragOffset.copy(startPosition).sub(dragIntersection)
    }
    activeDrag = {
      memoryId,
      pointerId: event.pointerId,
      startPosition,
      originalPosition: planet.customPosition?.clone() || null,
      currentPosition: startPosition.clone(),
      moved: false,
    }
    hoveredId = memoryId
    controls.enabled = false
    renderer.domElement.classList.add('is-dragging')
    renderer.domElement.setPointerCapture(event.pointerId)
    renderFrame()
  }

  function handlePointerMove(event: PointerEvent) {
    if (activeDrag) {
      if (activeDrag.pointerId !== event.pointerId) return
      event.preventDefault()
      updatePointer(event)
      if (!raycaster.ray.intersectPlane(dragPlane, dragIntersection)) return
      activeDrag.currentPosition.copy(dragIntersection).add(dragOffset)
      activeDrag.currentPosition.x = THREE.MathUtils.clamp(activeDrag.currentPosition.x, GALAXY_BOUNDS.minX, GALAXY_BOUNDS.maxX)
      activeDrag.currentPosition.y = THREE.MathUtils.clamp(activeDrag.currentPosition.y, GALAXY_BOUNDS.minY, GALAXY_BOUNDS.maxY)
      activeDrag.currentPosition.z = THREE.MathUtils.clamp(activeDrag.currentPosition.z, GALAXY_BOUNDS.minZ, GALAXY_BOUNDS.maxZ)
      if (activeDrag.currentPosition.distanceTo(activeDrag.startPosition) > 0.04) activeDrag.moved = true
      const planet = planetByMemoryId.get(activeDrag.memoryId)
      if (planet) planet.group.position.copy(activeDrag.currentPosition)
      renderFrame()
      return
    }
    if (pointerIsDown) return
    updateHover(event)
  }

  async function finishPlanetDrag(event: PointerEvent, cancelled: boolean) {
    const drag = activeDrag
    if (!drag || drag.pointerId !== event.pointerId) return
    activeDrag = null
    pointerIsDown = false
    controls.enabled = true
    renderer.domElement.classList.remove('is-dragging')
    if (renderer.domElement.hasPointerCapture(event.pointerId)) {
      renderer.domElement.releasePointerCapture(event.pointerId)
    }

    const planet = planetByMemoryId.get(drag.memoryId)
    if (planet && cancelled) {
      planet.group.position.copy(drag.originalPosition || drag.startPosition)
      hoveredId = null
    }
    if (planet && drag.moved && !cancelled) {
      planet.customPosition = drag.currentPosition.clone()
      planet.group.position.copy(planet.customPosition)
      planet.savingPosition = true
      try {
        await options.onMove(drag.memoryId, {
          x: planet.customPosition.x,
          y: planet.customPosition.y,
          z: planet.customPosition.z,
        })
      } catch {
        if (!disposed && planetByMemoryId.get(planet.memoryId) === planet) {
          planet.customPosition = drag.originalPosition
          planet.group.position.copy(drag.originalPosition || drag.startPosition)
          renderFrame()
        }
      } finally {
        planet.savingPosition = false
      }
    }

    if (disposed) return
    if (!cancelled) {
      if (!drag.moved) options.onSelect(drag.memoryId)
      updateHover(event)
    }
    scheduleRotation()
    renderFrame()
  }

  function handlePointerUp(event: PointerEvent) {
    if (activeDrag) {
      event.preventDefault()
      event.stopImmediatePropagation()
      void finishPlanetDrag(event, false)
      return
    }
    if (!pointerIsDown) return
    const wasClick = pointerStart.distanceTo(new THREE.Vector2(event.clientX, event.clientY)) < 6
    pointerIsDown = false
    if (wasClick) pickMemory(event)
    updateHover(event)
    scheduleRotation()
  }

  function handlePointerLeave() {
    if (pointerIsDown) return
    hoveredId = null
    renderer.domElement.classList.remove('is-hovering')
    scheduleRotation()
    renderFrame()
  }

  function handlePointerCancel(event: PointerEvent) {
    if (activeDrag) {
      void finishPlanetDrag(event, true)
      return
    }
    pointerIsDown = false
    hoveredId = null
    renderer.domElement.classList.remove('is-hovering', 'is-dragging')
    scheduleRotation()
    renderFrame()
  }

  function handleVisibilityChange() {
    if (document.hidden) stopAnimation()
    else if (!reducedMotion) startAnimation()
    else renderFrame()
  }

  function handleMotionChange(event: MediaQueryListEvent) {
    reducedMotion = event.matches
    controls.autoRotate = !reducedMotion && hoveredId === null && !pointerIsDown
    controls.enableDamping = !reducedMotion
    if (reducedMotion) stopAnimation()
    else startAnimation()
    renderFrame()
  }

  function resetView() {
    controls.reset()
    controls.autoRotate = !reducedMotion && hoveredId === null && !pointerIsDown
    renderFrame()
  }

  function dispose() {
    if (disposed) return
    disposed = true
    stopAnimation()
    if (rotateTimer !== null) window.clearTimeout(rotateTimer)
    resizeObserver.disconnect()
    controls.dispose()
    window.removeEventListener('resize', resize)
    document.removeEventListener('visibilitychange', handleVisibilityChange)
    motionQuery.removeEventListener('change', handleMotionChange)
    renderer.domElement.removeEventListener('pointerdown', handlePointerDown, true)
    renderer.domElement.removeEventListener('pointerup', handlePointerUp, true)
    renderer.domElement.removeEventListener('pointermove', handlePointerMove, true)
    renderer.domElement.removeEventListener('pointerleave', handlePointerLeave)
    renderer.domElement.removeEventListener('pointercancel', handlePointerCancel, true)
    capsules.dispose()
    disposeObject(scene)
    for (const planet of planetVisuals) releasePhoto(planet)
    for (const texture of textures) texture.dispose()
    textures.clear()
    renderer.dispose()
    try {
      renderer.forceContextLoss()
    } catch {}
    renderer.domElement.remove()
  }

  const resizeObserver = new ResizeObserver(resize)
  resizeObserver.observe(host)
  window.addEventListener('resize', resize, { passive: true })
  document.addEventListener('visibilitychange', handleVisibilityChange)
  renderer.domElement.addEventListener('pointerdown', handlePointerDown, true)
  renderer.domElement.addEventListener('pointerup', handlePointerUp, true)
  renderer.domElement.addEventListener('pointermove', handlePointerMove, true)
  renderer.domElement.addEventListener('pointerleave', handlePointerLeave)
  renderer.domElement.addEventListener('pointercancel', handlePointerCancel, true)
  motionQuery.addEventListener('change', handleMotionChange)
  controls.addEventListener('start', () => {
    controls.autoRotate = false
    if (rotateTimer !== null) window.clearTimeout(rotateTimer)
  })
  controls.addEventListener('end', scheduleRotation)
  controls.addEventListener('change', () => {
    if (reducedMotion) renderFrame()
  })

  resize()
  syncMemories(initialMemories)
  if (!reducedMotion) startAnimation()

  return {
    updateMemories: syncMemories,
    updateCapsules(items) {
      capsules.sync(items, elapsed)
      renderFrame()
    },
    setSelected,
    resetView,
    dispose,
  }
}
