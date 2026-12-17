import type { MemoryStar } from '@/types/api'
import type { Coordinates } from './coordinates'

export interface Stop {
  memory: MemoryStar & Coordinates
  position: [number, number]
  km: number
  totalKm: number
}

export function located(star: MemoryStar): star is MemoryStar & Coordinates {
  return star.latitude != null && star.longitude != null &&
    Math.abs(star.latitude) <= 90 && Math.abs(star.longitude) <= 180
}

export function distanceKm(a: Coordinates, b: Coordinates) {
  const rad = Math.PI / 180
  const h = Math.sin((a.latitude - b.latitude) * rad / 2) ** 2
    + Math.cos(a.latitude * rad) * Math.cos(b.latitude * rad)
    * Math.sin((a.longitude - b.longitude) * rad / 2) ** 2
  return 12742 * Math.asin(Math.sqrt(Math.min(1, Math.max(0, h))))
}

export function itinerary(stars: MemoryStar[]): Stop[] {
  const route: Stop[] = []
  const points = stars.filter(located).sort((a, b) => a.eventDate.localeCompare(b.eventDate) || a.id - b.id)
  for (const memory of points) {
    const last = route.at(-1)
    const km = last ? distanceKm(last.memory, memory) : 0
    // Pick the nearest copy of Earth across the date line, without modifying stored longitudes.
    const turns = last ? Math.round((last.position[1] - memory.longitude) / 360) : 0
    route.push({
      memory, position: [memory.latitude, memory.longitude + 360 * turns],
      km, totalKm: (last?.totalKm ?? 0) + km,
    })
  }
  return route
}

export function formatDistance(km: number) {
  if (km > 0 && km < 1) return Math.max(1, Math.round(km * 1000)) + ' 米'
  return km.toLocaleString('zh-CN', { maximumFractionDigits: 1 }) + ' 公里'
}
