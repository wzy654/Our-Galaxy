export type Coordinates = { latitude: number; longitude: number }

export function coordinateText({ latitude, longitude }: { latitude?: number | null; longitude?: number | null }) {
  if (latitude == null || longitude == null) return ''
  const decimal = (n: number) => n.toFixed(7).replace(/\.?0+$/, '')
  return decimal(latitude) + ', ' + decimal(longitude)
}

// Empty input clears both columns. An incomplete pair must never become (0, 0).
export function parseCoordinates(input: string) {
  const value = input.trim()
  if (!value) return { latitude: null, longitude: null }
  const parts = value.split(/\s*[,，]\s*|\s+/)
  if (parts.length !== 2 || !parts.every((part) => /^[+-]?\d{1,3}(?:\.\d{1,7})?$/.test(part))) return null
  const [latitude, longitude] = parts.map(Number)
  return Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180 ? { latitude, longitude } : null
}
