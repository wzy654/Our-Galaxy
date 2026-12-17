import { createApp, h, nextTick } from 'vue'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { searchMemories } from '@/api/memories'
import MemoryTimeline from './MemoryTimeline.vue'

vi.mock('@/api/memories', () => ({ searchMemories: vi.fn() }))

const stars = ['2025-02-22', '2024-01-11'].map((eventDate, index) => ({
  id: index + 1, eventDate, title: ['海边', '山顶'][index], starType: 'CLASSIC',
  coverFileId: null, locationName: null, latitude: null, longitude: null, mediaCount: 0,
}))

afterEach(() => {
  vi.useRealTimers()
  vi.clearAllMocks()
})

describe('timeline', () => {
  it('filters by year and ignores stale search results before opening a detail', async () => {
    vi.useFakeTimers()
    const host = document.createElement('div')
    document.body.appendChild(host)
    const select = vi.fn()
    const app = createApp({ render: () => h(MemoryTimeline, { modelValue: true, stars, onSelect: select }) })
    app.mount(host)
    try {
      await nextTick()
      const year = host.querySelector('select')!
      year.value = '2024'
      year.dispatchEvent(new Event('change'))
      await nextTick()
      expect(host.textContent).not.toContain('海边')
      expect(host.textContent).toContain('山顶')
      year.value = ''
      year.dispatchEvent(new Event('change'))
      let finish!: (ids: number[]) => void
      vi.mocked(searchMemories).mockReturnValueOnce(new Promise((resolve) => { finish = resolve }))
        .mockResolvedValueOnce([2])
      const input = host.querySelector('input')!
      for (const text of ['海', '山']) {
        input.value = text
        input.dispatchEvent(new Event('input'))
        await nextTick()
        await vi.advanceTimersByTimeAsync(300)
      }
      finish([1])
      await nextTick()
      expect(vi.mocked(searchMemories).mock.calls[0][1].aborted).toBe(true)
      expect(host.textContent).not.toContain('海边')
      host.querySelector<HTMLButtonElement>('.entry')!.click()
      expect(select).toHaveBeenCalledWith(2)
    } finally {
      app.unmount()
      host.remove()
    }
  })
})
