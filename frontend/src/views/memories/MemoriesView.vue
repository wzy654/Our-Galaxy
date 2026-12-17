<script setup lang="ts">
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import MemoryGalaxyScene from '@/components/memories/MemoryGalaxyScene.vue'
import UserAvatar from '@/components/UserAvatar.vue'
import { cancelWarp } from '@/utils/warpNavigation'
import { fetchCurrentSpace } from '@/api/spaces'
import { deleteMemory, fetchStars, fetchMemory, updateMemoryPosition } from '@/api/memories'
import { useAuthStore } from '@/stores/auth'
import { saveStar } from '@/utils/memoryArchive'
import { useMailbox } from '@/utils/capsules'
import type { CoupleSpace, Memory, MemoryStar } from '@/types/api'
import type { MemoryGalaxyPosition } from '@/utils/memoryGalaxyScene'

const CapsuleDialog = defineAsyncComponent(() => import('@/components/CapsuleDialog.vue'))
const TravelDialog = defineAsyncComponent(() => import('@/components/memories/TravelDialog.vue'))
const MemoryTimeline = defineAsyncComponent(() => import('@/components/memories/MemoryTimeline.vue'))
const MemoryFormDialog = defineAsyncComponent(() => import('@/components/memories/MemoryFormDialog.vue'))
const MemoryDetailPanel = defineAsyncComponent(() => import('@/components/memories/MemoryDetailPanel.vue'))
const SpaceSetupDialog = defineAsyncComponent(() => import('@/components/SpaceSetupDialog.vue'))
const UserProfileDialog = defineAsyncComponent(() => import('@/components/UserProfileDialog.vue'))
const AiCompanionDialog = defineAsyncComponent(() => import('@/components/AiCompanionDialog.vue'))

const router = useRouter()
const route = useRoute()
const timelineOpen = ref(false)
const travelOpen = ref(false)
const auth = useAuthStore()
const memories = ref<MemoryStar[]>([])
const currentSpace = ref<CoupleSpace | null>(null)
const hasSpace = computed(() => Boolean(currentSpace.value))
const mailboxOpen = ref(false)
const capsuleId = ref<number | null>(null)
const { items, stars: capsuleStars, readyCount, now, loaded, error: mailboxError, update, refresh } =
  useMailbox(() => currentSpace.value?.id)

function showMailbox(id: number | null = null) {
  capsuleId.value = id
  mailboxOpen.value = true
  void refresh()
}

const loading = ref(false)
const error = ref('')
const selectedId = ref<number | null>(null)
const detailMemory = ref<Memory | null>(null)
const detailOpen = ref(false)
const formOpen = ref(false)
const spaceDialogOpen = ref(false)
const profileDialogOpen = ref(false)
const aiDialogOpen = ref(false)
const editingMemory = ref<Memory | null>(null)
const sceneRef = ref<InstanceType<typeof MemoryGalaxyScene>>()
let requestId = 0
let detailRequestId = 0
const positionRequestIds = new Map<number, number>()

async function load(initial = false) {
  const currentRequest = ++requestId
  if (initial) loading.value = true
  error.value = ''
  try {
    const space = await fetchCurrentSpace()
    if (currentRequest !== requestId) return
    currentSpace.value = space
    const stars = space ? await fetchStars() : []
    if (currentRequest !== requestId) return
    memories.value = stars
    if (initial && space && route.query.capsules === 'inbox') {
      void router.replace({ name: 'memories' })
      showMailbox()
    } else if (initial && space && route.query.memory) {
      const id = Number(route.query.memory)
      void router.replace({ name: 'memories' })
      if (stars.some((star) => star.id === id)) void selectMemory(id)
      else ElMessage.warning('这段回忆已不可用')
    }
    if (selectedId.value && !memories.value.some((memory) => memory.id === selectedId.value)) {
      closeDetail()
    }
  } catch (cause) {
    if (currentRequest === requestId) error.value = cause instanceof Error ? cause.message : '回忆加载失败'
  } finally {
    if (currentRequest === requestId) loading.value = false
  }
}

async function selectMemory(memoryId: number) {
  const currentRequest = ++detailRequestId
  selectedId.value = memoryId
  detailMemory.value = null
  detailOpen.value = true
  try {
    const memory = await fetchMemory(memoryId)
    if (currentRequest !== detailRequestId || selectedId.value !== memoryId) return
    detailMemory.value = memory
  } catch (cause) {
    if (currentRequest === detailRequestId) {
      closeDetail()
      ElMessage.error(cause instanceof Error ? cause.message : '回忆详情加载失败')
    }
  }
}

function closeDetail() {
  detailRequestId += 1
  detailOpen.value = false
  selectedId.value = null
  detailMemory.value = null
}

function handleDetailVisibility(visible: boolean) {
  if (!visible) closeDetail()
}

function openCreate() {
  editingMemory.value = null
  formOpen.value = true
}

async function editStop(id: number) {
  const request = ++detailRequestId
  try {
    const memory = await fetchMemory(id)
    if (travelOpen.value && request === detailRequestId) openEdit(memory)
  } catch (cause) {
    if (travelOpen.value && request === detailRequestId) {
      ElMessage.error(cause instanceof Error ? cause.message : '回忆详情加载失败')
    }
  }
}

function openEdit(memory: Memory) {
  editingMemory.value = memory
  closeDetail()
  formOpen.value = true
}

function handleSaved(memory: Memory) {
  memories.value = saveStar(memories.value, memory)
}

async function handleMove(memoryId: number, position: MemoryGalaxyPosition) {
  const memory = memories.value.find((item) => item.id === memoryId)
  if (!memory) return
  const currentRequest = (positionRequestIds.get(memoryId) || 0) + 1
  positionRequestIds.set(memoryId, currentRequest)
  try {
    const updated = await updateMemoryPosition(memoryId, position)
    if (positionRequestIds.get(memoryId) !== currentRequest) return
    const current = memories.value.find((item) => item.id === memoryId)
    if (current) {
      current.positionX = updated.positionX
      current.positionY = updated.positionY
      current.positionZ = updated.positionZ
    }
    ElMessage.success('星星位置已保存')
  } catch (cause) {
    if (positionRequestIds.get(memoryId) === currentRequest) {
      ElMessage.error(cause instanceof Error ? cause.message : '星星位置保存失败')
    }
    throw cause
  }
}

async function handleSpaceChanged() {
  await load()
}

function openPersonalProfile() {
  aiDialogOpen.value = false
  profileDialogOpen.value = true
}

async function confirmDelete(memory: Memory) {
  try {
    await ElMessageBox.confirm(`确定删除“${memory.title}”吗？此操作会隐藏这段回忆。`, '删除回忆', {
      type: 'warning',
      confirmButtonText: '删除',
      cancelButtonText: '取消',
    })
    await deleteMemory(memory.id)
    ElMessage.success('回忆已删除')
    if (selectedId.value === memory.id) closeDetail()
    memories.value = memories.value.filter((item) => item.id !== memory.id)
  } catch (cause) {
    if (cause !== 'cancel' && cause !== 'close') {
      ElMessage.error(cause instanceof Error ? cause.message : '删除失败')
    }
  }
}

function returnHome() {
  void router.push('/')
}

onMounted(() => load(true))
onBeforeUnmount(() => {
  requestId += 1
  detailRequestId += 1
  cancelWarp()
})
</script>

<template>
  <main class="memories-universe">
    <div class="universe-backdrop" aria-hidden="true" />
    <div class="universe-vignette" aria-hidden="true" />

    <MemoryGalaxyScene
      v-if="hasSpace && !loading && !error"
      ref="sceneRef"
      :memories="memories"
      :capsules="capsuleStars"
      @capsule="showMailbox"
      :selected-id="selectedId"
      :on-move="handleMove"
      @select="selectMemory"
    />

    <button v-if="hasSpace && !loading && !error" type="button" class="timeline-control mailbox-control"
      @click="showMailbox()">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" aria-hidden="true">
        <circle cx="12" cy="12" r="6.5" />
        <ellipse cx="12" cy="12" rx="11" ry="3.4" transform="rotate(-26 12 12)" />
      </svg>
      时间胶囊
      <span v-if="readyCount" :aria-label="readyCount + ' 封待开启'">{{ readyCount }}</span>
    </button>

    <button v-if="hasSpace && memories.length && !loading && !error" type="button"
      class="timeline-control" @click="timelineOpen = true">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" aria-hidden="true">
        <path d="M5 6v12M10 5h10M10 12h7M10 19h10" />
        <circle v-for="y in [5, 12, 19]" :key="y" cx="5" :cy="y" r="1.6" fill="currentColor" />
      </svg>
      时间线
    </button>

    <button v-if="hasSpace && !loading && !error" type="button"
      class="timeline-control travel-control" :class="{ alone: !memories.length }" @click="travelOpen = true">
      <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" aria-hidden="true">
        <circle cx="5" cy="18" r="2.5" /><circle cx="19" cy="6" r="2.5" />
        <path d="M7.5 18H16a3 3 0 0 0 0-6H8a3 3 0 0 1 0-6h8.5" />
      </svg>
      旅行轨迹
    </button>

    <div v-if="hasSpace && memories.some(item => item.coverFileId) && !loading && !error" class="galaxy-drag-hint">
      拖动照片星星，调整它在星图中的位置
    </div>

    <div v-if="loading" class="galaxy-state" role="status">
      <span class="state-orbit" />
    </div>

    <div v-else-if="error" class="galaxy-state" role="alert">
      <span class="state-mark">!</span>
      <p>{{ error }}</p>
      <button type="button" @click="load(true)">重新连接</button>
    </div>

    <div v-else-if="!hasSpace" class="galaxy-state">
      <span class="state-star">✦</span>
      <p>先建立或进入你们的宇宙</p>
      <button type="button" @click="spaceDialogOpen = true">开始</button>
    </div>

    <div v-else-if="!memories.length && !items.length" class="empty-universe">
      <span class="empty-orbit" aria-hidden="true"><i /></span>
      <p>这里还很安静</p>
      <button type="button" @click="openCreate">点亮第一段回忆</button>
    </div>

    <nav v-if="!loading && !error" class="galaxy-controls" aria-label="星图操作">
      <button type="button" aria-label="返回宇宙首页" title="返回首页" @click="returnHome">
        <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <path d="M19 12H5M11 6L5 12L11 18" />
        </svg>
      </button>
      <button type="button" aria-label="宇宙与邀请" title="宇宙与邀请" @click="spaceDialogOpen = true">
        <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <circle cx="9" cy="12" r="5" />
          <circle cx="15" cy="12" r="5" />
        </svg>
      </button>
      <span aria-hidden="true" />
      <button v-if="hasSpace" type="button" class="create-control" aria-label="记录新回忆" title="记录新回忆" @click="openCreate">
        <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <path d="M12 5V19M5 12H19" />
        </svg>
      </button>
      <button v-if="hasSpace && (memories.length || items.length)" type="button" aria-label="重置星图视角" title="重置视角" @click="sceneRef?.resetView()">
        <svg viewBox="0 0 24 24" fill="none" aria-hidden="true">
          <circle cx="12" cy="12" r="6" />
          <circle cx="12" cy="12" r="1.5" />
          <path d="M12 2V4M12 20V22M2 12H4M20 12H22" />
        </svg>
      </button>
    </nav>

    <button
      v-if="hasSpace && !loading && !error"
      type="button"
      class="ai-orbit-control"
      aria-label="打开 AI 伴侣对话"
      title="AI 伴侣"
      @click="aiDialogOpen = true"
    >
      <span class="ai-orbit-ring" aria-hidden="true" />
      <UserAvatar :file-id="auth.user?.avatarFileId || null" :name="auth.user?.nickname || '星'" :size="28" />
      <span class="ai-orbit-label">AI 伴侣</span>
    </button>

    <CapsuleDialog
      v-if="mailboxOpen && currentSpace"
      :space="currentSpace"
      :items="items"
      :now="now"
      :initial-id="capsuleId"
      :error="mailboxError"
      :loaded="loaded"
      @close="mailboxOpen = false"
      @retry="refresh"
      @update="update"
      @saved="handleSaved"
      @view-memory="selectMemory"
    />
    <TravelDialog v-if="travelOpen && hasSpace" :stars="memories" @close="travelOpen = false"
      @select="selectMemory" @edit="editStop" @create="openCreate" />
    <MemoryTimeline v-if="timelineOpen" v-model="timelineOpen" :stars="memories" @select="selectMemory" />
    <MemoryDetailPanel
      :model-value="detailOpen"
      :memory="detailMemory"
      @update:model-value="handleDetailVisibility"
      @edit="openEdit"
      @delete="confirmDelete"
    />
    <MemoryFormDialog v-model="formOpen" :memory="editingMemory" @saved="handleSaved" />
    <SpaceSetupDialog v-model="spaceDialogOpen" @changed="handleSpaceChanged" />
    <AiCompanionDialog v-model="aiDialogOpen" @edit-profile="openPersonalProfile" />
    <UserProfileDialog v-model="profileDialogOpen" />
  </main>
</template>

<style scoped lang="scss">
.memories-universe {
  position: relative;
  height: 100svh;
  overflow: hidden;
  background: #03050b;
  color: #d8ddea;
}

.universe-backdrop,
.universe-vignette {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.universe-backdrop {
  overflow: hidden;
  background:
    radial-gradient(circle at 18% 22%, rgba(45, 63, 108, 0.22), transparent 38%),
    radial-gradient(circle at 78% 70%, rgba(73, 46, 86, 0.2), transparent 40%),
    radial-gradient(circle at 52% 48%, rgba(24, 55, 70, 0.14), transparent 44%),
    #03050b;
}

.universe-backdrop::before {
  position: absolute;
  inset: -28%;
  background:
    radial-gradient(ellipse at 32% 42%, rgba(74, 56, 139, 0.22), transparent 38%),
    radial-gradient(ellipse at 68% 58%, rgba(35, 112, 126, 0.17), transparent 40%),
    radial-gradient(ellipse at 56% 18%, rgba(109, 71, 62, 0.11), transparent 34%);
  content: '';
  transform: rotate(-8deg);
  animation: universe-drift 38s ease-in-out infinite alternate;
  will-change: transform;
}

.universe-backdrop::after {
  position: absolute;
  inset: -20%;
  background:
    radial-gradient(ellipse at 50% 56%, rgba(82, 94, 168, 0.1), transparent 54%),
    linear-gradient(118deg, transparent 28%, rgba(72, 139, 174, 0.055) 43%, transparent 58%);
  content: '';
  transform: rotate(7deg);
  animation: universe-aurora 28s ease-in-out infinite alternate;
  will-change: transform;
}

.universe-vignette {
  z-index: 1;
  background:
    linear-gradient(180deg, rgba(2, 4, 10, 0.16), transparent 24%, transparent 72%, rgba(2, 4, 10, 0.28)),
    radial-gradient(ellipse at center, transparent 42%, rgba(1, 3, 8, 0.46) 100%);
}

.galaxy-state {
  position: absolute;
  top: 50%;
  left: 50%;
  z-index: 5;
  display: flex;
  width: min(360px, calc(100% - 48px));
  align-items: center;
  flex-direction: column;
  color: #8993aa;
  gap: 18px;
  text-align: center;
  transform: translate(-50%, -50%);
}

.galaxy-state p {
  margin: 0;
  font-size: 11px;
  letter-spacing: 0.08em;
}

.galaxy-state button,
.empty-universe button {
  padding: 9px 16px;
  border: 1px solid rgba(216, 187, 128, 0.25);
  border-radius: 999px;
  background: rgba(216, 187, 128, 0.05);
  color: #c9b48d;
  cursor: pointer;
  font: inherit;
  font-size: 10px;
  letter-spacing: 0.06em;
}

.state-star {
  color: #dec28d;
  font-size: 42px;
  text-shadow: 0 0 34px rgba(216, 187, 128, 0.4);
}

.state-mark {
  display: grid;
  width: 38px;
  height: 38px;
  place-items: center;
  border: 1px solid rgba(201, 143, 143, 0.35);
  border-radius: 50%;
  color: #d59c9c;
  font-family: Georgia, serif;
  font-size: 18px;
}

.state-orbit {
  width: 42px;
  height: 42px;
  border: 1px solid rgba(216, 187, 128, 0.12);
  border-top-color: rgba(216, 187, 128, 0.75);
  border-radius: 50%;
  animation: state-orbit 1.3s linear infinite;
}

.empty-universe {
  position: absolute;
  top: 50%;
  left: 50%;
  z-index: 4;
  display: flex;
  align-items: center;
  flex-direction: column;
  color: #707c94;
  gap: 15px;
  text-align: center;
  transform: translate(-50%, -50%);
}

.empty-universe p {
  margin: 0;
  font-family: 'Songti SC', 'STSong', Georgia, serif;
  font-size: 15px;
  letter-spacing: 0.12em;
}

.empty-orbit {
  position: relative;
  display: grid;
  width: 46px;
  height: 46px;
  place-items: center;
  border: 1px solid rgba(216, 187, 128, 0.16);
  border-radius: 50%;
}

.empty-orbit::after {
  position: absolute;
  width: 66px;
  height: 20px;
  border: 1px solid rgba(216, 187, 128, 0.13);
  border-radius: 50%;
  content: '';
  transform: rotate(-24deg);
}

.empty-orbit i {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #cbb790;
  box-shadow: 0 0 22px rgba(216, 187, 128, 0.3);
}

.timeline-control {
  position: absolute;
  z-index: 3;
  top: max(22px, env(safe-area-inset-top));
  left: max(20px, env(safe-area-inset-left));
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 11px 18px;
  background: #080d1acc;
  border: 1px solid #d8bb8040;
  border-radius: 24px;
  font-size: 13px;
  color: #dac7a5;
  cursor: pointer;
}
.travel-control:not(.alone) { left: calc(max(20px, env(safe-area-inset-left)) + 116px); }
.mailbox-control {
  left: auto;
  right: max(20px, env(safe-area-inset-right));
}
.mailbox-control span {
  min-width: 17px;
  padding: 2px 4px;
  border-radius: 20px;
  background: #e8ca8d;
  color: #251800;
  font-size: 11px;
}
.timeline-control svg { width: 16px; height: 16px; }
.timeline-control:hover { border-color: #d8bb80a8; }
@media (max-width: 860px) {
  .memories-universe .galaxy-drag-hint { display: none; }
}
@media (max-width: 480px) {
  .timeline-control { font-size: 12px; padding: 10px 11px; gap: 5px; }
  .timeline-control svg { display: none; }
  .travel-control:not(.alone) { left: calc(max(20px, env(safe-area-inset-left)) + 68px); }
}

.galaxy-drag-hint {
  position: absolute;
  top: max(22px, env(safe-area-inset-top));
  left: 50%;
  z-index: 2;
  padding: 8px 14px;
  border: 1px solid rgba(216, 187, 128, 0.1);
  border-radius: 999px;
  background: rgba(5, 8, 16, 0.34);
  color: #788399;
  font-size: 9px;
  letter-spacing: 0.06em;
  pointer-events: none;
  transform: translateX(-50%);
  backdrop-filter: blur(10px);
}

.galaxy-controls {
  position: absolute;
  bottom: max(24px, env(safe-area-inset-bottom));
  left: 50%;
  z-index: 6;
  display: flex;
  padding: 5px;
  align-items: center;
  border: 1px solid rgba(190, 205, 232, 0.09);
  border-radius: 999px;
  background: rgba(5, 8, 16, 0.44);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.18);
  gap: 3px;
  opacity: 0.42;
  transform: translateX(-50%);
  transition: opacity 300ms ease, border-color 300ms ease, background 300ms ease;
  backdrop-filter: blur(16px);
}

.galaxy-controls:hover,
.galaxy-controls:focus-within {
  border-color: rgba(216, 187, 128, 0.18);
  background: rgba(5, 8, 16, 0.72);
  opacity: 1;
}

.galaxy-controls button {
  display: grid;
  width: 36px;
  height: 36px;
  padding: 0;
  place-items: center;
  border: 0;
  border-radius: 50%;
  background: transparent;
  color: #8994ab;
  cursor: pointer;
  transition: color 200ms ease, background 200ms ease;
}

.galaxy-controls button:hover {
  background: rgba(216, 187, 128, 0.08);
  color: #e2cfaa;
}

.galaxy-controls button.create-control {
  background: rgba(216, 187, 128, 0.11);
  color: #d8c29b;
}

.galaxy-controls svg {
  width: 17px;
  height: 17px;
  stroke: currentColor;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-width: 1.2;
}

.galaxy-controls > span {
  width: 1px;
  height: 14px;
  margin: 0 3px;
  background: rgba(255, 255, 255, 0.08);
}

.ai-orbit-control {
  position: absolute;
  right: max(26px, env(safe-area-inset-right));
  bottom: max(24px, env(safe-area-inset-bottom));
  z-index: 7;
  display: flex;
  min-width: 48px;
  height: 48px;
  padding: 7px 14px 7px 8px;
  align-items: center;
  border: 1px solid rgba(216, 187, 128, 0.2);
  border-radius: 999px;
  background: rgba(7, 10, 20, 0.68);
  box-shadow: 0 12px 36px rgba(0, 0, 0, 0.3), 0 0 28px rgba(216, 187, 128, 0.06);
  color: #d8c29b;
  cursor: pointer;
  gap: 9px;
  opacity: 0.76;
  backdrop-filter: blur(18px);
  transition: opacity 220ms ease, border-color 220ms ease, transform 220ms ease;
}

.ai-orbit-control:hover,
.ai-orbit-control:focus-visible {
  border-color: rgba(216, 187, 128, 0.42);
  outline: none;
  opacity: 1;
  transform: translateY(-2px);
}

.ai-orbit-ring {
  position: absolute;
  inset: -4px;
  border: 1px solid rgba(216, 187, 128, 0.11);
  border-radius: inherit;
  pointer-events: none;
}

.ai-orbit-ring::after {
  position: absolute;
  top: -2px;
  right: 9px;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: #d8bb80;
  box-shadow: 0 0 10px rgba(216, 187, 128, 0.7);
  content: '';
}

.ai-orbit-label {
  font-size: 10px;
  letter-spacing: 0.08em;
  white-space: nowrap;
}

@media (max-width: 640px) {
  .universe-backdrop::before,
  .universe-backdrop::after {
    animation: none;
  }

  .ai-orbit-control {
    right: max(14px, env(safe-area-inset-right));
    bottom: max(78px, env(safe-area-inset-bottom));
    min-width: 44px;
    height: 44px;
    padding: 6px;
  }

  .ai-orbit-label {
    display: none;
  }
}

@keyframes state-orbit {
  to { transform: rotate(360deg); }
}

@keyframes universe-drift {
  0% { transform: rotate(-8deg) translate3d(-2%, -1%, 0) scale(1); }
  50% { transform: rotate(-4deg) translate3d(2%, 1.5%, 0) scale(1.035); }
  100% { transform: rotate(-10deg) translate3d(-1%, 2%, 0) scale(1.02); }
}

@keyframes universe-aurora {
  0% { transform: rotate(7deg) translate3d(-3%, 2%, 0) scale(1); opacity: 0.65; }
  50% { transform: rotate(2deg) translate3d(2%, -1%, 0) scale(1.06); opacity: 1; }
  100% { transform: rotate(11deg) translate3d(3%, 1%, 0) scale(1.02); opacity: 0.78; }
}

@media (hover: none) {
  .galaxy-controls {
    opacity: 0.72;
  }
}

@media (prefers-reduced-motion: reduce) {
  .universe-backdrop::before,
  .universe-backdrop::after {
    animation: none;
  }

  .state-orbit {
    animation: none;
  }

  .galaxy-controls,
  .galaxy-controls button {
    transition: none;
  }
}
</style>
