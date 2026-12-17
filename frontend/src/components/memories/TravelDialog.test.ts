import { afterEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, ref } from 'vue'
import L from 'leaflet'
import type { MemoryStar } from '@/types/api'
import { itinerary, distanceKm, formatDistance } from '@/utils/travel'
import TravelDialog from './TravelDialog.vue'

function star(id: number, day: string, longitude: number | null): MemoryStar {
  return {
    id, title: '回忆' + id, eventDate: day, locationName: null,
    latitude: longitude === null ? null : 0, longitude, starType: 'CLASSIC', coverFileId: null, mediaCount: 0,
  }
}
const sample = [
  star(4, '2026-03-05', null), star(3, '2026-02-04', -179),
  star(2, '2026-02-04', 180), star(1, '2025-07-08', 179),
]
const cleanup: (() => void)[] = []
async function mount(items = sample) {
  // jsdom has no layout or SVG capability detection. Exercise the real Leaflet SVG renderer.
  const svg = L.Browser.svg
  Object.assign(L.Browser, { svg: true })
  vi.spyOn(HTMLElement.prototype, 'clientWidth', 'get').mockReturnValue(600)
  vi.spyOn(HTMLElement.prototype, 'clientHeight', 'get').mockReturnValue(400)
  vi.stubGlobal('ResizeObserver', class { observe() {} disconnect() {} })
  const host = document.createElement('div')
  document.body.appendChild(host)
  const select = vi.fn()
  const edit = vi.fn()
  const stars = ref(items)
  const app = createApp({ render: () => h(TravelDialog, { stars: stars.value, onSelect: select, onEdit: edit }) })
  cleanup.push(() => { app.unmount(); host.remove(); Object.assign(L.Browser, { svg }) })
  app.mount(host)
  await nextTick()
  await nextTick()
  return { root: document.querySelector<HTMLElement>('.travel-dialog')!, stars, select, edit }
}
afterEach(() => {
  cleanup.splice(0).forEach((dispose) => dispose())
  vi.restoreAllMocks()
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

describe('travel route', () => {
  it('orders ties by id and takes the short path at the antimeridian without changing memories', () => {
    const route = itinerary(sample)
    expect(route.map((s) => s.memory.id)).toEqual([1, 2, 3])
    expect(route.map((s) => s.position[1])).toEqual([179, 180, 181])
    expect(route[2].totalKm).toBeCloseTo(222.39, 2)
    expect(sample[1].longitude).toBe(-179)
    expect(itinerary([sample[0]])).toEqual([])
    const zero = { latitude: 0, longitude: 0 }
    expect(distanceKm(zero, zero)).toBe(0)
    expect(distanceKm(zero, { ...zero, longitude: 180 })).toBeCloseTo(20015.09, 1)
    expect(formatDistance(.125)).toBe('125 米')
  })

  it('draws numbered stops, opens details and filters both the list and map', async () => {
    const { root, select, edit } = await mount()
    const pins = () => root.querySelectorAll<HTMLElement>('.trip-pin')
    expect(pins()).toHaveLength(3)
    expect(root.querySelector('.leaflet-overlay-pane path')?.getAttribute('d')).toContain('L')
    pins()[1].click()
    await nextTick()
    root.querySelector<HTMLButtonElement>('.view')!.click()
    expect(select).toHaveBeenCalledWith(2)
    expect(pins()[1].getAttribute('aria-current')).toBe('step')
    const [start, end] = root.querySelectorAll('input')
    start.value = '2026-02-04'
    start.dispatchEvent(new Event('input'))
    await nextTick()
    expect(pins()).toHaveLength(2)
    root.querySelector<HTMLButtonElement>('details button')!.click()
    expect(edit).toHaveBeenCalledWith(4)
    end.value = '2025-01-01'
    end.dispatchEvent(new Event('input'))
    await nextTick()
    expect(root.textContent).toContain('结束日期应晚于')
    expect(pins()).toHaveLength(0)
  })

  it('replays each stop, pauses, and handles removal of coordinates', async () => {
    vi.useFakeTimers()
    const { root, stars } = await mount()
    const play = root.querySelector<HTMLButtonElement>('.play')!
    play.click()
    await vi.advanceTimersByTimeAsync(2200)
    expect(root.querySelector('.stop[aria-current]')?.textContent).toContain('回忆2')
    play.click()
    await vi.advanceTimersByTimeAsync(4400)
    expect(root.querySelector('.stop[aria-current]')?.textContent).toContain('回忆2')
    play.click()
    await vi.advanceTimersByTimeAsync(2200)
    expect(play.textContent).toContain('重新回放')
    stars.value = [sample[1]]
    await nextTick()
    expect(play.disabled).toBe(true)
    stars.value = [sample[0]]
    await nextTick()
    expect(root.textContent).toContain('还没有标记足迹')
    expect(root.querySelector('.trip-pin')).toBeNull()
    // The world overview has land in view, unlike the open Pacific in the route fixture.
    const land = root.querySelectorAll('.leaflet-earth-pane path[fill="#1e394f"]')
    expect([...land].some((path) => (path.getAttribute('d')?.length ?? 0) > 100)).toBe(true)
  })
})
