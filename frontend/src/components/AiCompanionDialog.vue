<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import UserAvatar from '@/components/UserAvatar.vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  fetchAiCompanion,
  resetAiConversation,
  restoreAiProfileRevision,
  sendAiMessage,
  updateAiProfile,
} from '@/api/ai'
import type { AiMessage, AiProfileRevision } from '@/types/ai'

const props = defineProps<{
  modelValue: boolean
}>()

const emit = defineEmits<{
  'update:modelValue': [visible: boolean]
  editProfile: []
}>()

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})
const activeTab = ref<'chat' | 'profile'>('chat')
const loading = ref(false)
const refreshingProfile = ref(false)
const loadError = ref('')
const profileError = ref('')
const profile = ref<Awaited<ReturnType<typeof fetchAiCompanion>>['profile'] | null>(null)
const conversation = ref<Awaited<ReturnType<typeof fetchAiCompanion>>['conversation'] | null>(null)
const profileDraft = ref('')
const profileStale = ref(false)
const profileSaving = ref(false)
const draft = ref('')
const sending = ref(false)
const sendError = ref('')
const failedMessageIds = ref<number[]>([])
const messageList = ref<HTMLElement | null>(null)
let requestSequence = 0

const partner = computed(() => conversation.value?.partner || null)
const partnerName = computed(() => partner.value?.nickname || '你的 AI 伴侣')
const messages = computed(() => conversation.value?.messages || [])
const profileDirty = computed(() => Boolean(profile.value) && profileDraft.value !== profile.value?.content)
const memoryCount = computed(() => profile.value?.revisions.filter((revision) => revision.source === 'AI').length || 0)
const sharedMemoryCount = computed(() => conversation.value?.sharedMemoryCount || 0)
const canSend = computed(() => Boolean(draft.value.trim()) && !sending.value && Boolean(conversation.value?.aiConfigured))

const sourceLabels: Record<AiProfileRevision['source'], string> = {
  INITIAL: '初始',
  MANUAL: '手动',
  AI: 'AI 记忆',
}

watch(() => props.modelValue, (open) => {
  if (!open) return
  activeTab.value = 'chat'
  profileError.value = ''
  sendError.value = ''
  void loadCompanion()
})

onBeforeUnmount(() => {
  requestSequence += 1
})

async function loadCompanion() {
  const currentRequest = ++requestSequence
  loading.value = true
  loadError.value = ''
  try {
    const companion = await fetchAiCompanion()
    if (currentRequest !== requestSequence) return
    profile.value = companion.profile
    conversation.value = companion.conversation
    profileDraft.value = companion.profile.content
    profileStale.value = false
    failedMessageIds.value = []
    await nextTick()
    scrollToBottom(false)
  } catch (cause) {
    if (currentRequest === requestSequence) {
      loadError.value = cause instanceof Error ? cause.message : 'AI 伴侣加载失败'
    }
  } finally {
    if (currentRequest === requestSequence) loading.value = false
  }
}

async function refreshProfile() {
  if (!profile.value || refreshingProfile.value) return
  refreshingProfile.value = true
  profileError.value = ''
  try {
    const companion = await fetchAiCompanion()
    const shouldReplaceDraft = !profileDirty.value
    profile.value = companion.profile
    conversation.value = companion.conversation
    if (shouldReplaceDraft) profileDraft.value = companion.profile.content
    profileStale.value = false
  } catch (cause) {
    profileError.value = cause instanceof Error ? cause.message : '档案刷新失败'
  } finally {
    refreshingProfile.value = false
  }
}

async function selectTab(tab: 'chat' | 'profile') {
  activeTab.value = tab
  if (tab === 'chat') {
    await nextTick()
    scrollToBottom(false)
    return
  }
  if (profileStale.value && !profileDirty.value) await refreshProfile()
}

async function send() {
  const content = draft.value.trim()
  if (!content || sending.value || !conversation.value?.aiConfigured) return

  const temporaryId = -Date.now()
  const temporaryMessage: AiMessage = {
    id: temporaryId,
    role: 'USER',
    content,
    profileVersion: profile.value?.version || 1,
    createdAt: new Date().toISOString(),
  }
  conversation.value.messages.push(temporaryMessage)
  draft.value = ''
  sending.value = true
  sendError.value = ''
  await nextTick()
  scrollToBottom()

  try {
    const response = await sendAiMessage(content)
    const currentMessages = conversation.value?.messages
    if (!currentMessages) return
    const temporaryIndex = currentMessages.findIndex((message) => message.id === temporaryId)
    if (temporaryIndex >= 0) currentMessages.splice(temporaryIndex, 1, response.userMessage)
    else currentMessages.push(response.userMessage)
    currentMessages.push(response.assistantMessage)
    failedMessageIds.value = failedMessageIds.value.filter((id) => id !== temporaryId)

    if (profile.value) {
      profile.value = { ...profile.value, version: response.profileVersion }
    }
    if (response.profileUpdated) profileStale.value = true
    if (response.notice) ElMessage.info(response.notice)
    await nextTick()
    scrollToBottom()
  } catch (cause) {
    failedMessageIds.value = [...failedMessageIds.value, temporaryId]
    sendError.value = cause instanceof Error ? cause.message : '消息发送失败，请稍后重试'
  } finally {
    sending.value = false
  }
}

function handleKeydown(event: KeyboardEvent) {
  if (event.key === 'Enter' && !event.shiftKey && !event.isComposing) {
    event.preventDefault()
    void send()
  }
}

async function saveProfile() {
  if (!profile.value) return
  const content = profileDraft.value.trim()
  if (!content) {
    profileError.value = '档案内容不能为空'
    return
  }

  profileSaving.value = true
  profileError.value = ''
  try {
    const updated = await updateAiProfile(content, profile.value.version)
    profile.value = updated
    profileDraft.value = updated.content
    profileStale.value = false
    ElMessage.success('伴侣档案已保存')
  } catch (cause) {
    profileError.value = cause instanceof Error ? cause.message : '档案保存失败'
  } finally {
    profileSaving.value = false
  }
}

async function restoreRevision(version: number) {
  try {
    await ElMessageBox.confirm(`确定回滚到档案版本 ${version} 吗？当前内容会保留在历史记录中。`, '回滚档案', {
      type: 'warning',
      confirmButtonText: '回滚',
      cancelButtonText: '取消',
    })
    const updated = await restoreAiProfileRevision(version)
    profile.value = updated
    profileDraft.value = updated.content
    profileStale.value = false
    profileError.value = ''
    ElMessage.success('档案已回滚')
  } catch (cause) {
    if (cause !== 'cancel' && cause !== 'close') {
      profileError.value = cause instanceof Error ? cause.message : '档案回滚失败'
    }
  }
}

async function resetConversation() {
  try {
    await ElMessageBox.confirm('确定开始一段新对话吗？当前消息会被清空，伴侣档案和长期记忆会保留。', '开始新对话', {
      type: 'warning',
      confirmButtonText: '开始新对话',
      cancelButtonText: '取消',
    })
    const updated = await resetAiConversation()
    conversation.value = updated
    failedMessageIds.value = []
    sendError.value = ''
    ElMessage.success('已开始新的对话')
  } catch (cause) {
    if (cause !== 'cancel' && cause !== 'close') {
      ElMessage.error(cause instanceof Error ? cause.message : '对话重置失败')
    }
  }
}

function editPersonalProfile() {
  visible.value = false
  emit('editProfile')
}

function isFailed(message: AiMessage) {
  return failedMessageIds.value.includes(message.id)
}

function formatTime(value: string) {
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return ''
  return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit' })
}

function scrollToBottom(smooth = true) {
  const element = messageList.value
  if (!element) return
  element.scrollTo({
    top: element.scrollHeight,
    behavior: smooth && !window.matchMedia('(prefers-reduced-motion: reduce)').matches ? 'smooth' : 'auto',
  })
}
</script>

<template>
  <el-dialog
    v-model="visible"
    class="ai-companion-dialog"
    append-to-body
    destroy-on-close
    :modal="false"
    :close-on-click-modal="false"
    :show-close="false"
  >
    <section class="ai-companion-shell">
      <header class="companion-header">
        <div class="companion-avatar">
          <UserAvatar
            :file-id="partner?.avatarFileId || null"
            :name="partnerName"
            :size="42"
          />
          <span aria-hidden="true" />
        </div>
        <div class="companion-heading">
          <p>AI COMPANION</p>
          <h2>{{ partnerName }}</h2>
          <small>
            <i aria-hidden="true" />
            虚拟伴侣
            <span v-if="profile">· 档案 v{{ profile.version }}</span>
            <span v-if="sharedMemoryCount">· 已读 {{ sharedMemoryCount }} 段回忆</span>
          </small>
        </div>
        <div class="header-actions">
          <button type="button" title="我的资料" aria-label="编辑我的个人资料" @click="editPersonalProfile">
            <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
              <circle cx="12" cy="8" r="3.5" />
              <path d="M5.5 20c.7-4 3-6 6.5-6s5.8 2 6.5 6" />
            </svg>
          </button>
          <button type="button" title="关闭" aria-label="关闭 AI 对话" @click="visible = false">
            <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
              <path d="m6 6 12 12M18 6 6 18" />
            </svg>
          </button>
        </div>
      </header>

      <nav class="companion-tabs" aria-label="AI 伴侣面板">
        <button type="button" :class="{ active: activeTab === 'chat' }" @click="selectTab('chat')">对话</button>
        <button type="button" :class="{ active: activeTab === 'profile' }" @click="selectTab('profile')">
          伴侣档案
          <span v-if="memoryCount">+{{ memoryCount }}</span>
        </button>
      </nav>

      <div v-if="loading" class="companion-state" role="status">
        <span class="loading-orbit" />
        <p>正在连接你的 AI 伴侣…</p>
      </div>

      <div v-else-if="loadError" class="companion-state error-state" role="alert">
        <span>!</span>
        <p>{{ loadError }}</p>
        <button type="button" @click="loadCompanion">重新连接</button>
      </div>

      <div v-else class="companion-body">
        <section v-if="activeTab === 'chat'" class="chat-panel">
          <div v-if="conversation && !conversation.aiConfigured" class="config-warning">
            AI 服务尚未配置，你仍可维护伴侣档案。
          </div>

          <div ref="messageList" class="message-list" role="log" aria-live="polite">
            <div v-if="!messages.length" class="chat-empty">
              <span class="empty-orbit" aria-hidden="true"><i /></span>
              <h3>我在这里</h3>
              <p>可以说说今天过得怎么样，或者让我记住一件重要的小事。</p>
            </div>

            <article
              v-for="message in messages"
              :key="message.id"
              class="message-row"
              :class="[message.role.toLowerCase(), { failed: isFailed(message) }]"
            >
              <div class="message-meta">
                <span>{{ message.role === 'USER' ? '你' : partnerName }}</span>
                <time>{{ formatTime(message.createdAt) }}</time>
              </div>
              <div class="message-bubble">{{ message.content }}</div>
              <small v-if="isFailed(message)" class="failed-label">未收到回复，可继续发送下一条消息</small>
            </article>

            <div v-if="sending" class="typing-row" aria-label="AI 正在输入">
              <span /><span /><span />
              <small>正在组织语言</small>
            </div>
          </div>

          <div v-if="sendError" class="send-error" role="alert">{{ sendError }}</div>

          <form class="message-form" @submit.prevent="send">
            <textarea
              v-model="draft"
              rows="2"
              maxlength="4000"
              :disabled="sending"
              :placeholder="conversation?.aiConfigured ? '和 TA 说点什么…' : 'AI 服务尚未配置'"
              @keydown="handleKeydown"
            />
            <button type="submit" :disabled="!canSend" :aria-label="sending ? '正在发送' : '发送消息'">
              <svg v-if="!sending" viewBox="0 0 24 24" fill="none" aria-hidden="true">
                <path d="m4 4 17 8-17 8 3-8-3-8Z" />
                <path d="M7 12h14" />
              </svg>
              <span v-else class="sending-dot" />
            </button>
          </form>
          <footer class="chat-footer">AI 可能会产生不准确信息 · 对话与档案仅你可见</footer>
        </section>

        <section v-else class="profile-panel">
          <div class="profile-intro">
            <div>
              <p>COMPANION MEMORY</p>
              <h3>伴侣档案</h3>
            </div>
            <span>v{{ profile?.version || 1 }}</span>
          </div>
          <p class="profile-help">
            AI 每轮都会读取这份 Markdown 档案。对话中出现值得长期记住的信息时，会写入“动态记忆”，不会改动你的静态设定。
          </p>

          <label class="profile-editor">
            <span>Markdown 档案</span>
            <textarea
              v-model="profileDraft"
              maxlength="20000"
              spellcheck="false"
              :disabled="profileSaving || refreshingProfile"
            />
            <small>{{ profileDraft.length }} / 20000</small>
          </label>

          <div v-if="profileError" class="profile-error" role="alert">{{ profileError }}</div>
          <div v-if="profileStale && profileDirty" class="profile-warning">
            AI 已写入新记忆。保存前请确认是否保留当前未保存编辑。
          </div>

          <div class="profile-actions">
            <button type="button" class="primary-action" :disabled="profileSaving || refreshingProfile || !profileDirty" @click="saveProfile">
              {{ profileSaving ? '正在保存…' : '保存档案' }}
            </button>
            <button type="button" :disabled="refreshingProfile" @click="refreshProfile">刷新</button>
          </div>

          <div class="revision-section">
            <div class="revision-heading">
              <h4>演进记录</h4>
              <small>保留最近 20 个版本</small>
            </div>
            <div v-if="profile?.revisions.length" class="revision-list">
              <button
                v-for="revision in profile.revisions"
                :key="revision.version"
                type="button"
                :class="{ current: revision.version === profile.version }"
                @click="revision.version !== profile.version && restoreRevision(revision.version)"
              >
                <span class="revision-version">v{{ revision.version }}</span>
                <span class="revision-copy">
                  <strong>{{ sourceLabels[revision.source] }}</strong>
                  <small>{{ revision.reason || '档案更新' }}</small>
                </span>
                <span class="revision-date">{{ formatTime(revision.createdAt) }}</span>
              </button>
            </div>
            <p v-else class="revision-empty">还没有档案演进记录。</p>
          </div>

          <button type="button" class="reset-action" :disabled="sending" @click="resetConversation">开始新对话</button>
        </section>
      </div>
    </section>
  </el-dialog>
</template>

<style scoped lang="scss">
:global(.ai-companion-dialog) {
  position: fixed !important;
  inset: auto 22px 22px auto !important;
  width: min(430px, calc(100vw - 32px)) !important;
  height: min(720px, calc(100svh - 44px)) !important;
  margin: 0 !important;
  overflow: hidden;
  border: 1px solid rgba(216, 187, 128, 0.2);
  border-radius: 20px;
  background: rgba(7, 10, 20, 0.97);
  box-shadow: 0 28px 100px rgba(0, 0, 0, 0.56), 0 0 60px rgba(112, 83, 142, 0.08);
  backdrop-filter: blur(26px);
}

:global(.ai-companion-dialog .el-dialog__header),
:global(.ai-companion-dialog .el-dialog__body) {
  padding: 0;
  margin: 0;
}

:global(.ai-companion-dialog .el-dialog__body) {
  height: 100%;
}

.ai-companion-shell {
  display: flex;
  height: 100%;
  flex-direction: column;
  color: #d8ddea;
  background:
    radial-gradient(circle at 84% 4%, rgba(116, 83, 146, 0.14), transparent 30%),
    linear-gradient(155deg, rgba(15, 19, 34, 0.98), rgba(5, 8, 17, 0.99));
}

.companion-header {
  display: flex;
  padding: 18px 18px 14px;
  align-items: center;
  gap: 12px;
}

.companion-avatar {
  position: relative;
  flex: 0 0 auto;
}

.companion-avatar > span {
  position: absolute;
  right: 1px;
  bottom: 1px;
  width: 9px;
  height: 9px;
  border: 2px solid #0b0e1a;
  border-radius: 50%;
  background: #8fc7a6;
  box-shadow: 0 0 10px rgba(143, 199, 166, 0.5);
}

.companion-heading {
  min-width: 0;
  flex: 1;
}

.companion-heading p,
.profile-intro p {
  margin: 0 0 5px;
  color: #9a8767;
  font-size: 8px;
  letter-spacing: 0.22em;
}

.companion-heading h2 {
  overflow: hidden;
  margin: 0;
  color: #eee5d6;
  font-family: 'Songti SC', 'STSong', Georgia, serif;
  font-size: 19px;
  font-weight: 400;
  letter-spacing: 0.04em;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.companion-heading small {
  display: flex;
  margin-top: 5px;
  align-items: center;
  gap: 5px;
  color: #778299;
  font-size: 9px;
}

.companion-heading small i {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #8fc7a6;
}

.header-actions {
  display: flex;
  gap: 5px;
}

.header-actions button {
  display: grid;
  width: 30px;
  height: 30px;
  padding: 0;
  place-items: center;
  border: 1px solid rgba(255, 255, 255, 0.07);
  border-radius: 50%;
  background: transparent;
  color: #828da3;
  cursor: pointer;
  transition: color 180ms ease, border-color 180ms ease, background 180ms ease;
}

.header-actions button:hover {
  border-color: rgba(216, 187, 128, 0.25);
  background: rgba(216, 187, 128, 0.05);
  color: #ddc79f;
}

.header-actions svg {
  width: 15px;
  height: 15px;
  stroke: currentColor;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.4;
}

.companion-tabs {
  display: flex;
  padding: 0 18px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.06);
  gap: 20px;
}

.companion-tabs button {
  position: relative;
  padding: 10px 0 11px;
  border: 0;
  background: transparent;
  color: #788399;
  cursor: pointer;
  font: inherit;
  font-size: 10px;
  letter-spacing: 0.06em;
}

.companion-tabs button::after {
  position: absolute;
  right: 0;
  bottom: -1px;
  left: 0;
  height: 1px;
  background: transparent;
  content: '';
}

.companion-tabs button.active {
  color: #dec69b;
}

.companion-tabs button.active::after {
  background: #c8aa73;
  box-shadow: 0 0 12px rgba(200, 170, 115, 0.35);
}

.companion-tabs button span {
  margin-left: 5px;
  color: #9a8767;
  font-size: 8px;
}

.companion-body {
  display: flex;
  min-height: 0;
  flex: 1;
}

.companion-state {
  display: flex;
  min-height: 280px;
  flex: 1;
  align-items: center;
  justify-content: center;
  flex-direction: column;
  gap: 14px;
  color: #7f8aa1;
  text-align: center;
}

.companion-state p {
  margin: 0;
  font-size: 10px;
}

.loading-orbit {
  width: 34px;
  height: 34px;
  border: 1px solid rgba(216, 187, 128, 0.12);
  border-top-color: rgba(216, 187, 128, 0.7);
  border-radius: 50%;
  animation: orbit 1.2s linear infinite;
}

.error-state > span {
  display: grid;
  width: 34px;
  height: 34px;
  place-items: center;
  border: 1px solid rgba(213, 143, 143, 0.3);
  border-radius: 50%;
  color: #d59c9c;
}

.companion-state button {
  padding: 7px 14px;
  border: 1px solid rgba(216, 187, 128, 0.2);
  border-radius: 999px;
  background: rgba(216, 187, 128, 0.04);
  color: #c9b48d;
  cursor: pointer;
  font: inherit;
  font-size: 9px;
}

.chat-panel {
  display: flex;
  width: 100%;
  min-height: 0;
  flex-direction: column;
}

.config-warning,
.send-error,
.profile-error,
.profile-warning {
  padding: 8px 16px;
  font-size: 9px;
  line-height: 1.5;
}

.config-warning {
  background: rgba(184, 139, 74, 0.08);
  color: #c3a374;
}

.send-error,
.profile-error {
  background: rgba(170, 82, 82, 0.1);
  color: #d6a0a0;
}

.profile-warning {
  background: rgba(184, 139, 74, 0.08);
  color: #c3a374;
}

.message-list {
  display: flex;
  min-height: 0;
  flex: 1;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 18px 16px 8px;
  flex-direction: column;
  gap: 16px;
  scrollbar-color: rgba(216, 187, 128, 0.18) transparent;
  scrollbar-width: thin;
}

.chat-empty {
  display: flex;
  margin: auto 0;
  padding: 28px 12px;
  align-items: center;
  flex-direction: column;
  color: #7a859c;
  text-align: center;
}

.empty-orbit {
  position: relative;
  display: grid;
  width: 48px;
  height: 48px;
  margin-bottom: 18px;
  place-items: center;
  border: 1px solid rgba(216, 187, 128, 0.17);
  border-radius: 50%;
}

.empty-orbit::after {
  position: absolute;
  width: 68px;
  height: 22px;
  border: 1px solid rgba(216, 187, 128, 0.12);
  border-radius: 50%;
  content: '';
  transform: rotate(-24deg);
}

.empty-orbit i {
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: radial-gradient(circle at 30% 25%, #ead8b1, #8d7146);
  box-shadow: 0 0 20px rgba(216, 187, 128, 0.28);
}

.chat-empty h3 {
  margin: 0 0 9px;
  color: #d8c9ad;
  font-family: 'Songti SC', 'STSong', Georgia, serif;
  font-size: 17px;
  font-weight: 400;
  letter-spacing: 0.08em;
}

.chat-empty p {
  max-width: 260px;
  margin: 0;
  font-size: 10px;
  line-height: 1.8;
}

.message-row {
  display: flex;
  max-width: 88%;
  flex-direction: column;
  gap: 6px;
}

.message-row.user {
  align-self: flex-end;
  align-items: flex-end;
}

.message-row.assistant {
  align-self: flex-start;
}

.message-row.failed {
  opacity: 0.72;
}

.message-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  color: #69758d;
  font-size: 8px;
}

.message-meta time {
  color: #505b70;
}

.message-bubble {
  padding: 10px 12px;
  border: 1px solid rgba(255, 255, 255, 0.06);
  border-radius: 4px 14px 14px 14px;
  background: rgba(255, 255, 255, 0.035);
  color: #cfd6e4;
  font-size: 11px;
  line-height: 1.75;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}

.user .message-bubble {
  border-color: rgba(216, 187, 128, 0.16);
  border-radius: 14px 4px 14px 14px;
  background: linear-gradient(135deg, rgba(216, 187, 128, 0.16), rgba(216, 187, 128, 0.08));
  color: #eadcc2;
}

.failed-label {
  color: #b98484;
  font-size: 8px;
}

.typing-row {
  display: flex;
  align-items: center;
  align-self: flex-start;
  gap: 4px;
}

.typing-row > span {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #9a8767;
  animation: typing 1.2s ease-in-out infinite;
}

.typing-row > span:nth-child(2) {
  animation-delay: 150ms;
}

.typing-row > span:nth-child(3) {
  animation-delay: 300ms;
}

.typing-row small {
  margin-left: 5px;
  color: #66738b;
  font-size: 8px;
}

.message-form {
  display: flex;
  padding: 10px 12px;
  align-items: flex-end;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
  gap: 8px;
}

.message-form textarea {
  min-height: 42px;
  max-height: 112px;
  flex: 1;
  resize: none;
  border: 1px solid rgba(255, 255, 255, 0.07);
  border-radius: 12px;
  outline: none;
  background: rgba(1, 4, 10, 0.42);
  color: #d9deea;
  font: inherit;
  font-size: 11px;
  line-height: 1.6;
  padding: 10px 12px;
}

.message-form textarea:focus {
  border-color: rgba(216, 187, 128, 0.28);
}

.message-form textarea::placeholder {
  color: #566177;
}

.message-form textarea:disabled {
  opacity: 0.62;
}

.message-form > button {
  display: grid;
  width: 38px;
  height: 38px;
  flex: 0 0 auto;
  padding: 0;
  place-items: center;
  border: 1px solid rgba(216, 187, 128, 0.34);
  border-radius: 50%;
  background: #cdb17e;
  color: #171526;
  cursor: pointer;
  transition: opacity 180ms ease, transform 180ms ease;
}

.message-form > button:hover:not(:disabled) {
  transform: translateY(-1px);
}

.message-form > button:disabled {
  cursor: not-allowed;
  opacity: 0.32;
}

.message-form svg {
  width: 17px;
  height: 17px;
  stroke: currentColor;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.3;
}

.sending-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #171526;
  animation: typing 1s ease-in-out infinite;
}

.chat-footer {
  padding: 0 14px 10px;
  color: #4f5a70;
  font-size: 8px;
  text-align: center;
}

.profile-panel {
  width: 100%;
  overflow-y: auto;
  padding: 18px;
  scrollbar-color: rgba(216, 187, 128, 0.18) transparent;
  scrollbar-width: thin;
}

.profile-intro {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.profile-intro h3 {
  margin: 0;
  color: #e4d8c3;
  font-family: 'Songti SC', 'STSong', Georgia, serif;
  font-size: 19px;
  font-weight: 400;
}

.profile-intro > span {
  padding: 4px 8px;
  border: 1px solid rgba(216, 187, 128, 0.15);
  border-radius: 999px;
  color: #a99573;
  font-size: 9px;
}

.profile-help {
  margin: 13px 0 16px;
  color: #7c879d;
  font-size: 10px;
  line-height: 1.75;
}

.profile-editor {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.profile-editor > span {
  color: #aab2c3;
  font-size: 9px;
  letter-spacing: 0.04em;
}

.profile-editor textarea {
  width: 100%;
  min-height: 250px;
  resize: vertical;
  border: 1px solid rgba(255, 255, 255, 0.07);
  border-radius: 10px;
  outline: none;
  background: rgba(1, 4, 10, 0.46);
  color: #cdd4e2;
  font-family: 'Cascadia Code', 'SFMono-Regular', Consolas, monospace;
  font-size: 10px;
  line-height: 1.7;
  padding: 12px;
}

.profile-editor textarea:focus {
  border-color: rgba(216, 187, 128, 0.28);
}

.profile-editor small {
  align-self: flex-end;
  color: #566177;
  font-size: 8px;
}

.profile-actions {
  display: flex;
  margin-top: 12px;
  gap: 8px;
}

.profile-actions button,
.reset-action {
  padding: 8px 13px;
  border: 1px solid rgba(216, 187, 128, 0.18);
  border-radius: 999px;
  background: rgba(216, 187, 128, 0.04);
  color: #c7b28e;
  cursor: pointer;
  font: inherit;
  font-size: 9px;
}

.profile-actions .primary-action {
  border-color: rgba(216, 187, 128, 0.42);
  background: #cdb17e;
  color: #171526;
}

.profile-actions button:disabled {
  cursor: not-allowed;
  opacity: 0.4;
}

.revision-section {
  margin-top: 22px;
}

.revision-heading {
  display: flex;
  margin-bottom: 9px;
  align-items: center;
  justify-content: space-between;
}

.revision-heading h4 {
  margin: 0;
  color: #aab2c3;
  font-size: 10px;
  font-weight: 500;
}

.revision-heading small,
.revision-empty {
  color: #58647a;
  font-size: 8px;
}

.revision-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.revision-list button {
  display: flex;
  width: 100%;
  padding: 9px 10px;
  align-items: center;
  border: 1px solid rgba(255, 255, 255, 0.055);
  border-radius: 9px;
  background: rgba(255, 255, 255, 0.025);
  color: #9ba6ba;
  cursor: pointer;
  font: inherit;
  gap: 10px;
  text-align: left;
}

.revision-list button:hover:not(.current) {
  border-color: rgba(216, 187, 128, 0.18);
  background: rgba(216, 187, 128, 0.04);
}

.revision-list button.current {
  cursor: default;
  border-color: rgba(216, 187, 128, 0.14);
}

.revision-version {
  min-width: 24px;
  color: #bca47d;
  font-size: 9px;
}

.revision-copy {
  display: flex;
  min-width: 0;
  flex: 1;
  flex-direction: column;
  gap: 3px;
}

.revision-copy strong {
  color: #aab2c3;
  font-size: 9px;
  font-weight: 500;
}

.revision-copy small {
  overflow: hidden;
  color: #5f6b81;
  font-size: 8px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.revision-date {
  color: #515d72;
  font-size: 8px;
}

.reset-action {
  margin-top: 20px;
  border-color: rgba(170, 82, 82, 0.18);
  color: #b58d8d;
}

.reset-action:disabled {
  cursor: not-allowed;
  opacity: 0.4;
}

@keyframes orbit {
  to { transform: rotate(360deg); }
}

@keyframes typing {
  0%, 60%, 100% { opacity: 0.35; transform: translateY(0); }
  30% { opacity: 1; transform: translateY(-2px); }
}

@media (max-width: 640px) {
  :global(.ai-companion-dialog) {
    inset: auto 12px 12px auto !important;
    width: calc(100vw - 24px) !important;
    height: min(720px, calc(100svh - 24px)) !important;
    border-radius: 16px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .loading-orbit,
  .typing-row > span,
  .sending-dot {
    animation: none;
  }
}
</style>
