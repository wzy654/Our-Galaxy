export type AiMessageRole = 'USER' | 'ASSISTANT'
export type AiProfileSource = 'INITIAL' | 'MANUAL' | 'AI'

export interface AiProfileRevision {
  version: number
  source: AiProfileSource
  reason: string | null
  createdAt: string
}

export interface AiProfile {
  id: number
  content: string
  version: number
  updatedAt: string
  revisions: AiProfileRevision[]
}

export interface AiPartner {
  userId: number
  nickname: string
  avatarFileId: number | null
}

export interface AiMessage {
  id: number
  role: AiMessageRole
  content: string
  profileVersion: number
  createdAt: string
}

export interface AiConversation {
  id: number
  title: string
  partner: AiPartner | null
  messages: AiMessage[]
  aiConfigured: boolean
  sharedMemoryCount: number
}

export interface AiCompanion {
  profile: AiProfile
  conversation: AiConversation
}

export interface SendAiMessageResponse {
  userMessage: AiMessage
  assistantMessage: AiMessage
  profileVersion: number
  profileUpdated: boolean
  notice: string | null
}
