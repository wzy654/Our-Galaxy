import { describe, expect, it } from 'vitest'
import type { Memory, MemoryStar } from '@/types/api'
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

  it('moves an edited star across months without duplicating it', () => {
    let stars: MemoryStar[] = []
    for (const id of [1, 2]) stars = saveStar(stars, memory(id, '2024-03-01'))
    const updated = saveStar(stars, memory(1, '2024-04-30'))
    expect(updated.map((s) => s.id)).toEqual([1, 2])
    expect(groupByMonth(updated).map((g) => g.month)).toEqual(['2024-04', '2024-03'])
  })
})
