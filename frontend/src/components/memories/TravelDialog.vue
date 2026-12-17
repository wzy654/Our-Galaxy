<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import type { MemoryStar } from '@/types/api'
import { formatDistance, itinerary, located } from '@/utils/travel'
import { coordinateText } from '@/utils/coordinates'
import RouteMap from './RouteMap.vue'

const props = defineProps<{ stars: MemoryStar[] }>()
const emit = defineEmits<{ close: []; select: [id: number]; edit: [id: number]; create: [] }>()
const start = ref('')
const end = ref('')
const current = ref(0)
const playing = ref(false)
const list = ref<HTMLElement>()
const invalid = computed(() => !!end.value && start.value > end.value)
const range = computed(() => props.stars.filter(({ eventDate }) =>
  (!start.value || eventDate >= start.value) && (!end.value || eventDate <= end.value)))
const stops = computed(() => itinerary(range.value))
const missing = computed(() => range.value.filter((item) => !located(item)))
const selected = computed(() => stops.value[current.value])
const last = computed(() => stops.value.length - 1)
let timer: number | undefined
let activeId: number | undefined

function pause() {
  window.clearInterval(timer)
  playing.value = false
}

function focus(index: number) {
  activeId = stops.value[index]?.memory.id
  current.value = index
  void nextTick(() => {
    const row = list.value?.querySelector<HTMLElement>('[aria-current="step"]')
    if (row && list.value) list.value.scrollTop = row.offsetTop - (list.value.clientHeight - row.offsetHeight) / 2
  })
}

function select(index: number) {
  pause()
  focus(index)
}

function play() {
  if (playing.value) return pause()
  if (current.value >= last.value) focus(0)
  playing.value = true
  timer = window.setInterval(() => {
    focus(current.value + 1)
    if (current.value >= last.value) pause()
  }, 2200)
}

watch(stops, (route) => {
  pause()
  current.value = Math.max(0, route.findIndex((item) => item.memory.id === activeId))
  if (route.length) focus(current.value)
})
function open(id: number, edit = false) {
  pause()
  activeId = id
  if (edit) emit('edit', id)
  else emit('select', id)
}
onBeforeUnmount(pause)
</script>

<template>
  <el-dialog :model-value="true" append-to-body :show-close="false" title="旅行轨迹"
    width="min(1080px, calc(100vw - 24px))" top="4vh" class="travel-dialog" @close="emit('close')">
    <template #header>
      <header>
        <div><small>LOVE MAP</small><h2>旅行轨迹</h2></div>
        <button class="close" type="button" aria-label="关闭旅行轨迹" @click="emit('close')">×</button>
      </header>
    </template>
    <div class="filters">
      <input v-model="start" type="date" aria-label="开始日期" :max="end || undefined" />
      <span>至</span>
      <input v-model="end" type="date" aria-label="结束日期" :min="start || undefined" />
      <button type="button" :disabled="!start && !end" @click="start = end = ''">全部</button>
      <strong v-if="stops.length">{{ stops.length }} 站 · 直线约 {{ formatDistance(stops[last].totalKm) }}</strong>
    </div>
    <p v-if="invalid" role="alert">结束日期应晚于或等于开始日期。</p>
    <div v-else class="layout">
      <div class="viewport">
        <RouteMap :stops="stops" :active="current" @select="select" />
        <div v-if="!selected" class="empty">
          <h3>{{ !range.length && stars.length ? '所选日期没有回忆' : '还没有标记足迹' }}</h3>
          <p v-if="range.length || !stars.length">在回忆中添加经纬度，留下第一站。</p>
          <button v-if="!stars.length" type="button" @click="emit('create')">记录新回忆</button>
        </div>
      </div>
      <aside>
        <template v-if="selected">
          <section aria-live="polite">
            <small>第 {{ current + 1 }} 站 · {{ selected.memory.eventDate }}</small>
            <h3>{{ selected.memory.locationName || selected.memory.title }}</h3>
            <p>{{ coordinateText(selected.memory) }}</p>
            <button class="view" type="button" @click="open(selected.memory.id)">查看回忆 ›</button>
          </section>
          <div class="controls">
            <button type="button" aria-label="上一站" :disabled="!current" @click="select(current - 1)">‹</button>
            <button type="button" class="play" :disabled="!last" @click="play">
              {{ !last ? '仅有一站' : playing ? '暂停' : current === last ? '重新回放' : current ? '继续回放' : '回放路线' }}
            </button>
            <button type="button" aria-label="下一站" :disabled="current >= last" @click="select(current + 1)">›</button>
          </div>
        </template>
        <div ref="list" class="stops">
          <button v-for="(stop, i) in stops" :key="stop.memory.id" class="stop" type="button"
            :aria-current="i === current ? 'step' : undefined" @click="select(i)">
            <b>{{ i + 1 }}</b>
            <span>{{ stop.memory.title }}<em>{{ stop.memory.eventDate }} · {{ stop.memory.locationName || coordinateText(stop.memory) }}</em></span>
            <em>{{ i ? formatDistance(stop.km) : '起点' }}</em>
          </button>
          <details v-if="missing.length" :open="!selected">
            <summary>{{ missing.length }} 段回忆未标坐标</summary>
            <button v-for="item in missing" :key="item.id" class="stop" type="button" @click="open(item.id, true)">
              <span>{{ item.title }}<em>{{ item.eventDate }} {{ item.locationName }}</em></span><em>补坐标 ›</em>
            </button>
          </details>
        </div>
        <button v-if="selected" class="add" type="button" @click="pause(); emit('create')">＋ 记录新回忆</button>
      </aside>
    </div>
    <p class="note">按回忆日期连线，同日按创建顺序排列。距离为相邻坐标间的球面距离估算，未标坐标的回忆不计入路线。</p>
  </el-dialog>
</template>

<style scoped>
:global(.el-dialog.travel-dialog) {
  background: radial-gradient(ellipse at 20% 0%, #17263f, #090e1b 65%);
  border-radius: 20px; border: 1px solid #c9aa712e; max-height: 92dvh; overflow: auto;
  --el-dialog-padding-primary: clamp(14px, 2.4vw, 28px); color-scheme: dark;
}
:global(.travel-dialog .el-dialog__body) { color: #cddaea; }
header, .filters, .controls, .stop { display: flex; align-items: center; gap: 10px; }
header { justify-content: space-between; }
h2, h3, p { margin: 0; }
h2, h3 { font: 400 25px/1.45 'Songti SC', SimSun, serif; color: #f3dfbb; }
h3 { font-size: 19px; overflow-wrap: anywhere; max-height: 3em; overflow: auto; }
small { font-size: 11px; color: #d7b980; letter-spacing: .1em; }
p, em { font: normal 12px/1.6 system-ui; color: #a2b4c9; }
button { font: inherit; color: #e6cd9f; background: transparent; cursor: pointer; border: 0; padding: 6px; }
button:hover:not(:disabled) { color: #fff2da; }
button:disabled { opacity: .5; cursor: default; }
.close { font-size: 25px; }
.filters { margin-bottom: 16px; flex-wrap: wrap; }
.filters input { min-width: 0; padding: 7px; border: 1px solid #8ba7c03b; color: #e3efff; border-radius: 9px; background: #0b1422; }
strong { margin-left: auto; font-weight: 500; color: #edd3a0; }
.layout { display: grid; grid-template-columns: minmax(0, 1fr) 310px; gap: 18px; }
.viewport, aside { height: clamp(350px, 59dvh, 650px); min-width: 0; }
.viewport { position: relative; }
.empty { position: absolute; top: 50%; left: 50%; transform: translate(-50%,-50%); padding: 22px; width: min(85%, 350px); text-align: center; background: #080f20df; border-radius: 18px; }
aside { display: flex; flex-direction: column; gap: 12px; }
section { position: relative; padding: 16px; background: #1f2b405e; border-radius: 14px; }
section h3 { margin: 7px 0; }
.view { margin: 4px 0 -5px; padding-left: 0; }
.controls button { padding: 4px 12px; border-radius: 20px; background: #182438; font-size: 20px; }
.controls .play { background: #ecd2a3; font-size: 13px; color: #271c0a; flex: 1; padding: 9px; }
.controls .play:hover:not(:disabled) { color: #271c0a; background: #ffdfad; }
.stops { overflow: auto; position: relative; flex: 1; scrollbar-width: thin; }
.stop { width: 100%; padding: 10px; text-align: left; border-radius: 10px; }
.stop[aria-current] { background: #d1a8691e; }
.stop span { min-width: 0; flex: 1; color: #e5ecf8; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.stop span em { display: block; overflow: hidden; text-overflow: ellipsis; }
.stop b { font: 12px system-ui; color: #ebcb92; }
summary { cursor: pointer; color: #b1c6db; padding: 10px; }
.note { margin-top: 14px; }
@media (max-width: 760px) {
  .layout { grid-template-columns: 1fr; gap: 12px; }
  .viewport { height: clamp(225px, 36dvh, 350px); }
  aside { height: auto; }
  .stops { flex: none; max-height: 230px; }
  .filters { gap: 5px; }
  .filters input { flex: 1; width: 90px; font-size: 12px; }
  strong { width: 100%; margin: 6px 0 0; }
  section { padding: 12px; }
  section h3 { margin: 0; padding-right: 76px; }
  .view { position: absolute; top: 40%; right: 12px; }
}
</style>
