import { get, post, put } from './http'
import type {
  AiCompanion,
  AiConversation,
  AiProfile,
  SendAiMessageResponse,
} from '@/types/ai'

export function fetchAiCompanion(): Promise<AiCompanion> {
  return get<AiCompanion>('/ai/companion')
}

export function sendAiMessage(content: string): Promise<SendAiMessageResponse> {
  return post<SendAiMessageResponse>(
    '/ai/conversation/messages',
    { content },
    { timeout: 75_000 },
  )
}

export function updateAiProfile(content: string, version: number): Promise<AiProfile> {
  return put<AiProfile>('/ai/profile', { content, version })
}

export function restoreAiProfileRevision(version: number): Promise<AiProfile> {
  return post<AiProfile>(`/ai/profile/revisions/${version}/restore`)
}

export function resetAiConversation(): Promise<AiConversation> {
  return post<AiConversation>('/ai/conversation/reset')
}
