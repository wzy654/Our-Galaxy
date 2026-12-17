<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { searchMemories } from '@/api/memories'
import type { MemoryStar } from '@/types/api'
import { groupByMonth } from '@/utils/memoryArchive'

const visible = defineModel<boolean>({ required: true })
const props = defineProps<{ stars: MemoryStar[] }>()
const emit = defineEmits<{ select: [id: number] }>()
const keyword = ref('')
const year = ref('')
const limit = ref(50)
const searching = ref(false)
const error = ref('')
const matches = ref<Set<number> | null>(null)
const years = computed(() => [...new Set(props.stars.map((star) => star.eventDate.slice(0, 4)))])
const results = computed(() => props.stars.filter((star) =>
  star.eventDate.startsWith(year.value) && (!matches.value || matches.value.has(star.id))))
const groups = computed(() => groupByMonth(results.value.slice(0, limit.value)))

watch(year, () => { limit.value = 50 })
watch([keyword, () => props.stars], ([input], _, onCleanup) => {
  if (!years.value.includes(year.value)) year.value = ''
  limit.value = 50
  error.value = ''
  matches.value = null
  const term = input.trim()
  searching.value = Boolean(term)
  if (!term) return

  const controller = new AbortController()
  const timer = setTimeout(async () => {
    try {
      const ids = await searchMemories(term, controller.signal)
      if (!controller.signal.aborted) matches.value = new Set(ids)
    } catch (cause) {
      if (!controller.signal.aborted) error.value = cause instanceof Error ? cause.message : '搜索失败'
    } finally {
      if (!controller.signal.aborted) searching.value = false
    }
  }, 280)
  onCleanup(() => {
    clearTimeout(timer)
    controller.abort()
  })
})
</script>

<template>
  <el-drawer v-model="visible" direction="ltr" size="min(440px, 100vw)"
    :with-header="false" title="回忆时间线" class="timeline-drawer">
    <header>
      <div class="heading">
        <h2>回忆时间线</h2>
        <button class="close" type="button" aria-label="关闭时间线" @click="visible = false">×</button>
      </div>
      <div class="filters">
        <input v-model="keyword" type="search" maxlength="100" aria-label="搜索回忆"
          placeholder="搜索标题、正文、标签、地点或日期" />
        <select v-model="year" aria-label="按年份筛选">
          <option value="">全部年份</option>
          <option v-for="value in years" :key="value" :value="value">{{ value }} 年</option>
        </select>
      </div>
      <p role="status">{{ searching ? '正在搜索…' : error || (results.length ? `共 ${results.length} 段回忆` : '没有找到匹配的回忆') }}</p>
    </header>
    <div v-if="!searching && !error" class="months">
      <section v-for="group in groups" :key="group.month">
        <h3>{{ group.month.slice(0, 4) }} 年 {{ Number(group.month.slice(5)) }} 月</h3>
        <button v-for="item in group.items" :key="item.id" type="button" class="entry"
          @click="emit('select', item.id)">
          <time :datetime="item.eventDate">{{ item.eventDate.slice(8) }}</time>
          <span>
            <strong>{{ item.title }}</strong>
            <small v-if="item.locationName">{{ item.locationName }}</small>
          </span>
          <small v-if="item.mediaCount">{{ item.mediaCount }} 张</small>
        </button>
      </section>
      <button v-if="limit < results.length" class="more" type="button" @click="limit += 50">查看更早的回忆</button>
    </div>
  </el-drawer>
</template>

<style scoped lang="scss">
:global(.timeline-drawer .el-drawer__body) {
  display: flex;
  flex-direction: column;
  padding: 0;
  background: radial-gradient(ellipse at 5% 0%, #192038, transparent 55%), #080b15;
  color: #d7dce8;
}

header { padding: 28px 24px 0; }
.heading, .filters { display: flex; align-items: center; gap: 10px; }
.heading { justify-content: space-between; margin-bottom: 22px; }
h2, h3 { margin: 0; color: #e1cfaf; font-family: 'Songti SC', 'SimSun', serif; font-weight: 400; }
h2 { font-size: 24px; letter-spacing: .08em; }
h3 { font-size: 16px; margin: 18px 0 10px; }

input, select {
  min-width: 0;
  border-radius: 10px;
  padding: 0 10px;
  border: 1px solid #bbc8ef2b;
  background: #0b1020;
  color: inherit;
  font-size: 13px;
  height: 42px;
  color-scheme: dark;
}
input { flex: 1; }
button { background: none; border: 0; cursor: pointer; color: inherit; }
button:hover, button:focus-visible { color: #f3d8a0; background: #e9c3800a; }
.close { width: 36px; height: 36px; font-size: 26px; color: #aab4ce; }
.months { overflow-y: auto; padding: 0 24px 32px; }
.entry {
  width: 100%;
  text-align: left;
  display: grid;
  grid-template-columns: 36px 1fr auto;
  align-items: center;
  gap: 12px;
  padding: 15px 4px;
  border-bottom: 1px solid #c9d5ff12;
}
time { font: 22px Georgia, serif; color: #baa781; }
strong { font-size: 15px; font-weight: 400; overflow-wrap: anywhere; }
small, p { color: #98a5c1; font-size: 12px; }
.entry span small { display: block; margin-top: 6px; overflow-wrap: anywhere; }
.more { width: 100%; padding: 18px; font-size: 13px; color: #d9bf8a; }
</style>
