import { describe, expect, it } from 'vitest'
import type { Memory, MemoryStar } from '@/types/api'
import { coordinateText, parseCoordinates } from './coordinates'
import { groupByMonth, saveStar } from './memoryArchive'

function memory(id: number, eventDate: string): Memory {
  return {
    id, eventDate, title: '那一天', content: '正文', contentVersion: 1,
    media: [], tags: [], locationName: null, latitude: null, longitude: null,
    starType: 'CLASSIC', creatorName: '星星', creatorId: 1, createdAt: '', updatedAt: '',
  }
}

describe('memory archive', () => {
  it('inserts by event date then id, retaining unchanged stars and omitting detail fields', () => {
    const before = saveStar([], memory(2, '2025-06-17'))
    const after = saveStar(saveStar(before, memory(3, '2025-06-17')), memory(4, '2024-09-02'))
    expect(after.map((s) => s.id)).toEqual([3, 2, 4])
    expect(after[1]).toBe(before[0])
    expect(after[0]).not.toHaveProperty('content')
    expect(after[0]).not.toHaveProperty('media')
    expect(groupByMonth(after).map((g) => g.items.length)).toEqual([2, 1])
  })

  it('round trips geographic coordinates including zero and the smallest stored decimal', () => {
    const geo = { latitude: 0, longitude: -0.0000001 }
    const star = saveStar([], { ...memory(7, '2025-01-01'), ...geo })[0]
    expect(coordinateText(star)).toBe('0, -0.0000001')
    expect(parseCoordinates(coordinateText(star))).toEqual(geo)
    expect(parseCoordinates(' 90， -180 ')).toEqual({ latitude: 90, longitude: -180 })
    expect(parseCoordinates('')).toEqual({ latitude: null, longitude: null })
    expect(coordinateText(saveStar([star], memory(7, '2025-01-01'))[0])).toBe('')
  })

  it('rejects partial, invalid or out-of-range coordinates', () => {
    for (const text of ['12', '12,', '12,,30', '91,0', '0,-181', '0.12345678,0', 'NaN, 3']) {
      expect(parseCoordinates(text)).toBeNull()
    }
  })

  it('moves an edited star across months without duplicating it', () => {
    let stars: MemoryStar[] = []
    for (const id of [1, 2]) stars = saveStar(stars, memory(id, '2024-03-01'))
    const updated = saveStar(stars, memory(1, '2024-04-30'))
    expect(updated.map((s) => s.id)).toEqual([1, 2])
    expect(groupByMonth(updated).map((g) => g.month)).toEqual(['2024-04', '2024-03'])
  })
})
