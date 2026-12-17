<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { fetchCapsule, openCapsule, sealCapsule, shareCapsule, type Capsule, type CapsuleDetail, type Recipient } from '@/api/capsules'
import type { CoupleSpace, Memory } from '@/types/api'
import { countdown, displayTime, localInputDate, stateOf } from '@/utils/capsules'
import MemoryImage from './MemoryImage.vue'

const props = defineProps<{
  items: Capsule[]
  space: CoupleSpace
  initialId: number | null
  now: number
  error: string
  loaded: boolean
}>()
const emit = defineEmits<{ close: []; update: [item: Capsule]; retry: []; saved: [memory: Memory]; viewMemory: [id: number] }>()
const mode = ref<'list' | 'write' | 'detail'>('list')
const title = ref('')
const content = ref('')
const recipient = ref<Recipient>('SELF')
const joint = ref(false)
const replyingTo = ref<Capsule>()
const openDate = ref(localInputDate(new Date(props.now + 86400000)))
const photos = ref<File[]>([])
const busy = ref(false)
const failure = ref('')
const detail = ref<CapsuleDetail>()
const sealed = ref(false)
const revealed = ref(false)
const selected = computed(() => detail.value?.capsule)
const status = computed(() => selected.value && stateOf(selected.value, props.now))
const hasDraft = computed(() => !!(replyingTo.value || title.value || content.value || photos.value.length))
const related = computed(() => {
  const current = selected.value
  if (!current) return []
  return props.items.filter((item) => item.id === current.replyToId || item.replyToId === current.id)
})
const ready = computed(() => props.items.filter((item) => stateOf(item, props.now) === 'ready'))
const waiting = computed(() => props.items.filter((item) => !item.openedAt && stateOf(item, props.now) !== 'ready'))
const opened = computed(() => props.items.filter((item) => item.openedAt)
  .sort((a, b) => Date.parse(b.openedAt!) - Date.parse(a.openedAt!)))
const sections = computed(() => [
  { name: '等待拆封', items: ready.value },
  { name: '等待伴侣确认', items: waiting.value.filter((item) => item.waitingForPartner) },
  { name: '寄往未来', items: waiting.value.filter((item) => !item.waitingForPartner) },
  { name: '已开启', items: opened.value },
])
const audience = computed(() => ({
  SELF: '只有你能看到这封信和它的星星。',
  PARTNER: '仅伴侣可拆阅。封存后，你只能查看信封和投递状态。',
  BOTH: joint.value ? '到期后两人各确认一次才能阅读，无需同时在线。'
    : '到期后任一方拆封，双方都能阅读，包括之后加入空间的伴侣。',
}[recipient.value]))
const previews = ref<string[]>([])
watch(photos, (files, _, onCleanup) => {
  const urls = files.map((file) => URL.createObjectURL(file))
  previews.value = urls
  onCleanup(() => urls.forEach((url) => URL.revokeObjectURL(url)))
})
let active = true
onBeforeUnmount(() => { active = false })

function member(id: number) {
  return props.space.members.find((person) => person.userId === id)?.nickname || '空间成员'
}

function destination(item: Capsule) {
  if (item.recipientUserId == null) return item.jointOpening ? '共同拆封' : '写给我们'
  if (item.recipientUserId === item.creatorId) return '写给自己'
  return item.recipient ? member(item.creatorId) + ' 寄给你' : '寄给 ' + member(item.recipientUserId)
}

function back() {
  failure.value = ''
  sealed.value = false
  revealed.value = false
  detail.value = undefined
  mode.value = 'list'
}

function reply(item: Capsule) {
  if (hasDraft.value || busy.value) return
  replyingTo.value = item
  recipient.value = item.recipientUserId == null ? 'BOTH' : item.creatorId === item.recipientUserId ? 'SELF' : 'PARTNER'
  joint.value = !!item.jointOpening
  title.value = '回信 · ' + item.title.replace(/^(回信 · )+/, '').slice(0, 190)
  mode.value = 'write'
  failure.value = ''
}

async function leave(memoryId?: number) {
  if (busy.value) return
  if (hasDraft.value) {
    try {
      await ElMessageBox.confirm('未封存的文字与照片会丢失。', '放弃这封信？', {
        confirmButtonText: '放弃', cancelButtonText: '继续写',
      })
    } catch { return }
  }
  if (memoryId) emit('viewMemory', memoryId)
  emit('close')
}

function close() {
  return leave()
}

async function share() {
  const letter = detail.value
  if (busy.value || !letter?.content || !letter.capsule.openedAt || letter.memoryId) return
  busy.value = true
  failure.value = ''
  try {
    try {
      await ElMessageBox.confirm(
        '标题、正文和照片将复制到共同回忆。当前和以后加入空间的成员都能查看，正文也可能发送给 AI 伴侣的模型服务。原信的阅读权限保持不变。',
        '保存为共同回忆？', { confirmButtonText: '确认分享', cancelButtonText: '保留在信箱', type: 'warning' },
      )
    } catch { return }
    if (!active) return
    const memory = await shareCapsule(letter.capsule.id, letter.capsule.openedAt)
    if (!active) return
    letter.memoryId = memory.id
    emit('saved', memory)
  } catch (cause) {
    failure.value = cause instanceof Error ? cause.message : '保存失败，请稍后重试'
  } finally { busy.value = false }
}

function addPhotos(event: Event) {
  const input = event.target as HTMLInputElement
  const next = [...photos.value, ...Array.from(input.files || [])]
  input.value = ''
  failure.value = ''
  if (next.length > 3 || next.reduce((sum, file) => sum + file.size, 0) > 10 * 1024 * 1024) {
    failure.value = '最多附 3 张照片，合计不超过 10 MB'
  } else if (next.some((file) => !['image/jpeg', 'image/png', 'image/gif'].includes(file.type))) {
    failure.value = '请选择 JPEG、PNG 或 GIF 照片'
  } else photos.value = next
}

async function seal() {
  if (busy.value) return
  const date = new Date(openDate.value)
  if (!title.value.trim() || !content.value.trim()) {
    failure.value = '请填写信封标题和正文'
    return
  }
  if (!Number.isFinite(date.getTime()) || date.getTime() <= props.now || localInputDate(date) !== openDate.value) {
    failure.value = '请选择有效的未来时间'
    return
  }
  busy.value = true
  failure.value = ''
  try {
    try {
      await ElMessageBox.confirm('封存后无法修改或撤回。' + audience.value, '确认在 ' + displayTime(date.toISOString()) + ' 开启？', {
        confirmButtonText: '确认封存', cancelButtonText: '再想想',
      })
    } catch { return }
    const capsule = await sealCapsule({
      ...(replyingTo.value ? { replyToId: replyingTo.value.id } : {}),
      ...(recipient.value === 'BOTH' && joint.value ? { jointOpening: true } : {}),
      title: title.value.trim(), content: content.value.trim(), recipient: recipient.value, openAt: date.toISOString(),
    }, photos.value)
    if (!active) return
    title.value = ''
    content.value = ''
    photos.value = []
    recipient.value = 'SELF'
    joint.value = false
    replyingTo.value = undefined
    openDate.value = localInputDate(new Date(props.now + 86400000))
    emit('update', capsule)
    detail.value = { capsule }
    mode.value = 'detail'
    sealed.value = true
  } catch (cause) {
    failure.value = cause instanceof Error ? cause.message : '封存失败，请稍后重试'
  } finally { busy.value = false }
}

async function read(id: number, opening = false) {
  if (busy.value) return
  busy.value = true
  failure.value = ''
  try {
    const result = await (opening ? openCapsule(id) : fetchCapsule(id))
    if (!active) return
    detail.value = result
    mode.value = 'detail'
    sealed.value = false
    revealed.value = opening && !!result.capsule.openedAt
    emit('update', result.capsule)
  } catch (cause) {
    failure.value = cause instanceof Error ? cause.message : '读取胶囊失败'
    // A failed automatic detail refresh must not trigger another mailbox poll.
    if (opening) emit('retry')
  } finally { busy.value = false }
}

if (props.initialId) void read(props.initialId)
watch(() => props.items, (items) => {
  const item = items.find((entry) => entry.id === selected.value?.id)
  if (item?.openedAt && !selected.value?.openedAt && !busy.value) void read(item.id)
})
</script>

<template>
  <el-dialog :model-value="true" class="capsule-dialog" title="时间胶囊" append-to-body
    width="min(540px, calc(100vw - 24px))" top="6vh" :show-close="false"
    :close-on-click-modal="false" :before-close="close">
    <template #header>
      <header>
        <button v-if="mode !== 'list'" type="button" :disabled="busy" @click="back">‹ 信箱</button>
        <span v-else class="eyebrow">TIME CAPSULE</span>
        <button type="button" class="close" :disabled="busy" aria-label="关闭时间胶囊" @click="close">×</button>
      </header>
    </template>

    <div v-if="mode === 'list'" class="inbox">
      <div class="heading">
        <h2>时间胶囊</h2>
        <button class="gold" type="button" :disabled="busy" @click="mode = 'write'; failure = ''">
          {{ hasDraft ? '继续写信' : '写一封信' }}
        </button>
      </div>
      <p v-if="error" role="alert">{{ error }} <button type="button" @click="emit('retry')">重试</button></p>
      <p v-else-if="!loaded || busy" role="status">正在读取信箱…</p>
      <div v-else-if="!items.length" class="welcome">
        <div class="planet" aria-hidden="true" />
        <h3>留一封信给未来</h3>
        <p>选好开启的日子，这封信会化作星图中一颗带环的星。</p>
      </div>
      <section v-for="group in sections.filter(group => group.items.length)" :key="group.name">
        <h3>{{ group.name }} · {{ group.items.length }}</h3>
        <button v-for="item in group.items" :key="item.id" type="button" class="envelope"
          :class="stateOf(item, now)" :disabled="busy" @click="read(item.id)">
          <i aria-hidden="true" />
          <span><strong>{{ item.title }}</strong><small>{{ destination(item) }} · {{ displayTime(item.openAt) }}</small></span>
          <span>{{ item.openedAt ? (item.recipient ? '重读' : '已送达') : stateOf(item, now) === 'ready' ? '可拆封' : '查看' }} ›</span>
        </button>
      </section>
    </div>

    <form v-else-if="mode === 'write'" @submit.prevent="seal">
      <h2>{{ replyingTo ? '写一封回信' : '写给未来' }}</h2>
      <p v-if="replyingTo" class="reference">回复《{{ replyingTo.title }}》 · 收信范围已锁定</p>
      <fieldset :disabled="busy">
        <legend>{{ replyingTo ? '寄给' + ({ SELF: '自己', PARTNER: '伴侣', BOTH: '我们' })[recipient] : '收信人' }}</legend>
        <div v-if="!replyingTo" class="recipients">
          <button type="button" :aria-pressed="recipient === 'SELF'" @click="recipient = 'SELF'">自己</button>
          <button type="button" :aria-pressed="recipient === 'PARTNER'" :disabled="space.memberCount < 2"
            @click="recipient = 'PARTNER'">伴侣</button>
          <button type="button" :aria-pressed="recipient === 'BOTH'" @click="recipient = 'BOTH'">我们</button>
        </div>
        <label v-if="recipient === 'BOTH' && space.memberCount === 2" class="joint">
          <input v-model="joint" type="checkbox" /> 需要两人共同拆封
        </label>
        <small>{{ audience }}</small>
        <small v-if="space.memberCount < 2">伴侣加入空间后，可单独寄给对方。</small>
        <label>信封标题 · 封存时可见
          <input v-model="title" maxlength="200" required placeholder="写给明年春天的我们" />
        </label>
        <label>正文
          <textarea v-model="content" maxlength="20000" required rows="6" placeholder="当你读到这封信的时候……" />
        </label>
        <label>开启时间 · 本地时间
          <input v-model="openDate" type="datetime-local" required :min="localInputDate(new Date(now))" />
        </label>
        <div v-if="previews.length" class="previews">
          <button v-for="(url, index) in previews" :key="url" type="button" :aria-label="'移除照片 ' + (index + 1)"
            @click="photos = photos.filter((_, i) => i !== index)">
            <img :src="url" alt="" /><span>×</span>
          </button>
        </div>
        <label class="photos">附上照片 · 最多 3 张，合计 10 MB
          <input type="file" multiple accept="image/png,image/jpeg,image/gif" @change="addPhotos" />
        </label>
        <button type="submit" class="gold primary">{{ busy ? '正在封存…' : '封存这封信' }}</button>
      </fieldset>
    </form>

    <article v-else-if="selected" :class="{ revealed, sealed }">
      <div class="planet" :class="status" aria-hidden="true" />
      <p class="eyebrow">{{ sealed ? '已封存 · ' : '' }}{{ destination(selected) }}</p>
      <h2>{{ selected.title }}</h2>
      <p>{{ member(selected.creatorId) }} · {{ displayTime(selected.createdAt) }} 寄出</p>
      <template v-if="selected.openedAt">
        <p v-if="selected.jointOpening">两人已于 {{ displayTime(selected.openedAt) }} 共同拆封</p>
        <p v-else>{{ member(selected.openedById!) }} 于 {{ displayTime(selected.openedAt) }} 首次开启</p>
        <div v-if="detail?.content" class="paper">
          <div>{{ detail.content }}</div>
          <MemoryImage v-for="id in detail.photoIds" :key="id" :file-id="id" alt="随信照片" />
        </div>
        <p v-else>对方已拆封。只有收信人可以阅读。</p>
        <template v-if="detail?.content">
          <button v-if="!hasDraft" type="button" class="gold reply" :disabled="busy" @click="reply(selected)">写回信</button>
          <p v-else>信箱中还有未封存的草稿，请先处理草稿再回信。</p>
          <button v-if="detail.memoryId" type="button" class="share" :disabled="busy"
            @click="leave(detail.memoryId)">查看共同回忆 ›</button>
          <button v-else type="button" class="share" :disabled="busy" @click="share">保存为共同回忆</button>
        </template>
      </template>
      <template v-else>
        <p>{{ displayTime(selected.openAt) }} 可开启</p>
        <div v-if="Date.parse(selected.openAt) > now" class="countdown">{{ countdown(selected.openAt, now) }}</div>
        <p v-if="selected.waitingForPartner">你已确认，等待伴侣确认后一起阅读。</p>
        <p v-else-if="selected.jointOpening && selected.confirmedById">伴侣已确认，等你一起拆封。</p>
        <p v-else-if="selected.jointOpening">到期后需两人各确认一次才能阅读。</p>
        <p v-if="!selected.recipient">只有收信人可以拆阅这封信。</p>
        <button v-else-if="status === 'ready'" type="button" class="gold primary" :disabled="busy"
          @click="read(selected.id, true)">{{ busy ? '开启中…' : selected.jointOpening ? '确认共同拆封' : '拆开这封信' }}</button>
      </template>
      <nav v-if="related.length" aria-label="往来信件">
        <button v-for="item in related" :key="item.id" class="reference" type="button" :disabled="busy" @click="read(item.id)">
          {{ item.id === selected.replyToId ? '查看原信' : '查看回信' }} · {{ item.title }} ›
        </button>
      </nav>
    </article>
    <p v-if="failure" class="error" role="alert">{{ failure }}</p>
  </el-dialog>
</template>

<style scoped lang="scss">
:global(.el-dialog.capsule-dialog) {
  --el-dialog-padding-primary: 0px;
  --el-text-color-regular: #ced5e6;
  border: 1px solid #e3c38338;
  background: radial-gradient(ellipse at 50% 0, #22263f 0, #0d1223 43%, #080c17 90%);
  border-radius: 22px;
  box-shadow: 0 32px 100px #01030aaa;
  overflow: hidden;
}
:global(.capsule-dialog .el-dialog__header) { padding: 0; }
:global(.capsule-dialog .el-dialog__body) {
  padding: 8px clamp(18px, 5vw, 34px) 32px;
  max-height: 77dvh;
  overflow: auto;
  color: #ced5e6;
  scrollbar-width: thin;
}
header, .heading, .previews { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
header { padding: 16px 22px 0; color: #d4b681; }
h2, h3, p { margin: 0; }
h2 { font: 26px/1.45 'Songti SC', SimSun, serif; letter-spacing: .07em; color: #f1e6d0; overflow-wrap: anywhere; }
h3 { font-size: 14px; color: #e0c79c; font-weight: 400; margin: 26px 0 9px; }
p, small { display: block; color: #9ea9c1; font-size: 12px; line-height: 1.8; margin-top: 8px; }
button { border: 0; cursor: pointer; color: inherit; background: transparent; padding: 6px; font: inherit; }
button:hover { color: #fff1cf; }
button:disabled { opacity: .5; cursor: default; }
.close { font: 24px/1 Georgia, serif; width: 36px; }
.eyebrow { font-size: 11px; letter-spacing: .2em; color: #d9bf90; }
.gold { background: linear-gradient(120deg, #f1dfba, #d0a870); color: #271c13; padding: 11px 19px; border-radius: 24px; }
.gold:hover { color: #180f08; filter: brightness(1.09); }
.primary { margin-top: 22px; width: 100%; padding: 14px; }
.envelope {
  width: 100%;
  text-align: left;
  display: grid;
  grid-template-columns: 25px minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 15px 8px;
  border-bottom: 1px solid #8798bc25;
}
.envelope:hover { background: #acc3f308; }
.envelope strong { font-weight: 400; font-size: 16px; overflow-wrap: anywhere; }
.envelope span:last-child { font-size: 12px; color: #cebb9b; }
.envelope small { margin: 3px 0 0; }
.envelope i, .planet {
  position: relative;
  display: block;
  width: 16px;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(circle at 28% 24%, #acb5dd, #4b5685 25%, #11172b 70%);
  box-shadow: 0 0 24px #7c99ff40;
  color: #a3b2e3;
}
.envelope i::after, .planet::after {
  content: '';
  position: absolute;
  inset: 29% -37%;
  border: 1px solid currentColor;
  border-radius: 50%;
  transform: rotate(-23deg);
}
.ready i, .planet.ready {
  background: radial-gradient(circle at 35% 30%, #fff9dc, #e8b773 50%, #9d512e);
  color: #ffe5a9;
  box-shadow: 0 0 25px #ffc87595;
}
.opened i, .planet.opened { background: #74aeae; color: #9fd4dc; box-shadow: 0 0 24px #62ced369; }
.planet { width: 64px; margin: 32px auto; }
.welcome, article { text-align: center; padding: 5px 0 12px; }
article h2 { margin: 10px 0; }
.countdown { margin-top: 24px; font: 26px Georgia, serif; font-variant-numeric: tabular-nums; color: #edd2a3; }
.paper {
  text-align: left;
  color: #e2dfd9;
  margin-top: 24px;
  padding: 22px;
  background: #e1c2880b;
  border: 1px solid #c9ae7329;
  border-radius: 14px;
  font: 17px/2 'Songti SC', SimSun, serif;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
}
.paper :deep(img) { border-radius: 10px; margin-top: 20px; height: auto; }
fieldset { padding: 0; margin: 18px 0 0; border: none; min-width: 0; }
label, legend { font-size: 13px; color: #c5cee0; }
label { margin-top: 16px; display: block; }
input, textarea, .recipients {
  box-sizing: border-box;
  display: block;
  width: 100%;
  min-width: 0;
  margin-top: 8px;
  border: 1px solid #95a4cc35;
  border-radius: 12px;
  color: #e8e6e3;
  background: #05091685;
  color-scheme: dark;
  padding: 11px;
}
input, textarea { font-family: inherit; font-size: 15px; line-height: 1.6; }
textarea { resize: vertical; }
.recipients { display: flex; padding: 4px; }
.recipients button { flex: 1; padding: 8px 4px; color: #a8afc2; border-radius: 9px; }
.recipients [aria-pressed="true"] { color: #ebce9c; background: #d1a76b24; }
.share { display: block; margin: 12px auto 0; color: #dbc28f; }
.reply { margin-top: 20px; }
.reference { overflow-wrap: anywhere; }
nav { border-top: 1px solid #e3c38330; padding-top: 12px; margin-top: 18px; }
nav button { display: block; color: #d4b681; width: 100%; }
.joint { display: flex; align-items: center; gap: 8px; }
.joint input { width: 16px; height: 16px; margin: 0; accent-color: #d0a870; }
.photos input { font-size: 12px; }
.previews { margin-top: 14px; justify-content: start; }
.previews button { position: relative; padding: 0; }
.previews img { width: 64px; height: 64px; object-fit: cover; border-radius: 8px; }
.previews span { position: absolute; top: 0; right: 0; background: #000a; border-radius: 50%; width: 20px; }
.error { color: #f3b4a1; }
@media (prefers-reduced-motion: no-preference) {
  .sealed .planet { animation: seal 1.1s ease-out; }
  .revealed .planet { animation: light 1.3s ease-out; }
  .revealed .paper { animation: unfold .85s .35s ease-out backwards; }
  @keyframes seal { from { transform: scale(1.8) rotate(90deg); opacity: 0; } }
  @keyframes light { 35% { box-shadow: 0 0 90px 20px #ffdb8b99; transform: scale(1.15); } }
  @keyframes unfold { from { opacity: 0; transform: translateY(20px); } }
}
</style>
