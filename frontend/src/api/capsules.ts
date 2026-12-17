import type { Memory } from '@/types/api'
import { get, post } from './http'

export type Recipient = 'SELF' | 'PARTNER' | 'BOTH'

export interface Capsule {
  id: number
  creatorId: number
  recipientUserId: number | null
  recipient: boolean
  title: string
  createdAt: string
  openAt: string
  openedAt: string | null
  openedById: number | null
  replyToId?: number | null
  jointOpening?: boolean
  confirmedById?: number | null
  waitingForPartner?: boolean
}

export interface Letter {
  title: string
  content: string
  recipient: Recipient
  replyToId?: number | null
  jointOpening?: boolean
  openAt: string
}

export interface CapsuleDetail {
  capsule: Capsule
  content?: string
  photoIds?: number[]
  memoryId?: number
}

export function fetchMailbox() {
  return get<{ serverTime: string; items: Capsule[] }>('/capsules')
}

export function fetchCapsule(id: number) {
  return get<CapsuleDetail>(`/capsules/${id}`)
}

export function openCapsule(id: number) {
  return post<CapsuleDetail>(`/capsules/${id}/open`)
}

export function sealCapsule(letter: Letter, photos: File[]) {
  if (!photos.length) return post<Capsule>('/capsules', letter)
  const data = new FormData()
  data.append('letter', new Blob([JSON.stringify(letter)], { type: 'application/json' }))
  for (const file of photos) data.append('photos', file)
  return post<Capsule>('/capsules', data, { timeout: 60_000 })
}

export function shareCapsule(id: number, openedAt: string) {
  return post<Memory>(`/capsules/${id}/memory`, {
    confirmSharing: true, utcOffsetMinutes: -new Date(openedAt).getTimezoneOffset(),
  })
}
