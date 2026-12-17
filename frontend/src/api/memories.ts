import { deleteRequest, get, patch, post, put } from './http'
import type { Memory, MemoryInput, MemoryOverview, MemoryStar } from '@/types/api'

export function fetchStars(): Promise<MemoryStar[]> {
  return get<MemoryStar[]>('/memories/stars')
}

export function fetchOverview(today = new Date()): Promise<MemoryOverview> {
  const month = String(today.getMonth() + 1).padStart(2, '0')
  const day = String(today.getDate()).padStart(2, '0')
  const date = `${today.getFullYear()}-${month}-${day}`
  return get<MemoryOverview>('/memories/overview', { params: { date } })
}

export function searchMemories(keyword: string, signal: AbortSignal): Promise<number[]> {
  return get<number[]>('/memories/search', { params: { keyword }, signal })
}

export function fetchMemory(id: number): Promise<Memory> {
  return get<Memory>(`/memories/${id}`)
}

export function createMemory(input: MemoryInput): Promise<Memory> {
  return post<Memory>('/memories', input)
}

export function updateMemory(id: number, input: MemoryInput): Promise<Memory> {
  return put<Memory>(`/memories/${id}`, input)
}

export function updateMemoryPosition(
  id: number,
  position: { x: number; y: number; z: number },
): Promise<Memory> {
  return patch<Memory>(`/memories/${id}/position`, {
    positionX: position.x,
    positionY: position.y,
    positionZ: position.z,
  })
}

export function deleteMemory(id: number): Promise<void> {
  return deleteRequest<void>(`/memories/${id}`)
}
