import type { Memory, MemoryStar } from '@/types/api'

export function saveStar(stars: MemoryStar[], memory: Memory): MemoryStar[] {
  const { id, title, eventDate, locationName, latitude, longitude, starType, positionX, positionY, positionZ, media } = memory
  const star: MemoryStar = {
    id, title, eventDate, locationName, latitude, longitude, starType, positionX, positionY, positionZ,
    coverFileId: media[0]?.fileId ?? null,
    mediaCount: media.length,
  }
  const next = stars.filter((item) => item.id !== id)
  const index = next.findIndex((item) => item.eventDate < eventDate
    || (item.eventDate === eventDate && item.id < id))
  next.splice(index < 0 ? next.length : index, 0, star)
  return next
}

export function groupByMonth(stars: MemoryStar[]) {
  const groups = new Map<string, MemoryStar[]>()
  for (const star of stars) {
    const month = star.eventDate.slice(0, 7)
    if (!groups.has(month)) groups.set(month, [])
    groups.get(month)!.push(star)
  }
  return Array.from(groups, ([month, items]) => ({ month, items }))
}
