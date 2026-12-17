import { afterEach, expect, it, vi } from 'vitest'
import { mountMemoryGalaxy } from './memoryGalaxyScene'

vi.mock('three', async (importOriginal) => {
  const three = await importOriginal<typeof import('three')>()
  return {
    ...three,
    WebGLRenderer: class {
      domElement = document.createElement('canvas')
      setClearColor() {}
      getPixelRatio() { return 1 }
      setPixelRatio() {}
      setSize() {}
      render(scene: import('three').Scene, camera: import('three').Camera) {
        scene.updateMatrixWorld()
        camera.updateMatrixWorld()
      }
      dispose() {}
      forceContextLoss() {}
    },
  }
})

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
})

it('limits in-flight thumbnails and reuses photos when stars change', async () => {
  const gradient = () => ({ addColorStop() {} })
  vi.spyOn(HTMLCanvasElement.prototype, 'getContext').mockReturnValue({
    createRadialGradient: gradient, createLinearGradient: gradient,
    createImageData: () => ({ data: new Uint8ClampedArray(256 * 256 * 4) }),
    putImageData() {}, fillRect() {}, drawImage() {},
  } as unknown as CanvasRenderingContext2D)
  vi.stubGlobal('matchMedia', () => ({ matches: true, addEventListener() {}, removeEventListener() {} }))
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
  vi.stubGlobal('createImageBitmap', async () => ({ width: 256, height: 256, close() {} }))
  const stars = Array.from({ length: 300 }, (_, id) => ({
    id: id + 1, title: '海', eventDate: '2025-04-05', locationName: null, latitude: null, longitude: null, starType: 'CLASSIC',
    coverFileId: id + 10, mediaCount: 1, positionX: id < 6 ? id : 24, positionY: 0, positionZ: 0,
  }))
  const loadImage = vi.fn(async (_file: number, _size: number, _signal: AbortSignal) => new Blob())
  const host = document.createElement('div')
  const scene = mountMemoryGalaxy(host, stars, { loadImage, onSelect: vi.fn(), onMove: vi.fn() })
  try {
    expect(loadImage).toHaveBeenCalledTimes(4)
    expect(loadImage.mock.calls[0][1]).toBe(256)
    await vi.waitFor(() => expect(loadImage).toHaveBeenCalledTimes(6))
    scene.updateMemories(stars.map((star) => ({ ...star, title: '海边' })))
    scene.updateMemories(stars.slice(1))
    expect(loadImage).toHaveBeenCalledTimes(6)
    scene.updateMemories([{ ...stars[1], coverFileId: 99 }, ...stars.slice(2)])
    expect(loadImage).toHaveBeenCalledTimes(7)
    expect(loadImage.mock.lastCall?.[0]).toBe(99)
  } finally {
    scene.dispose()
  }
  expect(loadImage.mock.lastCall?.[2].aborted).toBe(true)
  expect(host.childElementCount).toBe(0)
})
