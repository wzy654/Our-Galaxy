import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import { fetchOverview } from '@/api/memories'
import { fetchCurrentSpace } from '@/api/spaces'
import type { CoupleSpace, MemoryOverview } from '@/types/api'
import { getDaysTogether, getNextAnniversaryDays } from '@/utils/anniversary'

export const useHomeStore = defineStore('home', () => {
  const space = ref<CoupleSpace | null>(null)
  const memoryCount = ref<number | null>(null)
  const onThisDay = ref<MemoryOverview['onThisDay']>([])
  const loading = ref(false)
  const error = ref('')
  let requestId = 0

  const hasSpace = computed(() => space.value !== null)
  const hasAnniversary = computed(() => Boolean(space.value?.anniversaryDate))
  const daysTogether = computed(() => getDaysTogether(space.value?.anniversaryDate ?? null))
  const nextAnniversaryDays = computed(() => getNextAnniversaryDays(space.value?.anniversaryDate ?? null))

  async function load() {
    if (loading.value) return
    const currentRequest = ++requestId
    space.value = null
    memoryCount.value = null
    onThisDay.value = []
    error.value = ''
    loading.value = true

    try {
      const currentSpace = await fetchCurrentSpace()
      if (currentRequest !== requestId) return
      space.value = currentSpace

      if (currentSpace) {
        const overview = await fetchOverview()
        if (currentRequest !== requestId) return
        memoryCount.value = overview.count
        onThisDay.value = overview.onThisDay
      }
    } catch (reason) {
      if (currentRequest !== requestId) return
      memoryCount.value = null
      onThisDay.value = []
      error.value = reason instanceof Error ? reason.message : '宇宙档案暂时无法读取'
    } finally {
      if (currentRequest === requestId) loading.value = false
    }
  }

  function reset() {
    requestId += 1
    space.value = null
    memoryCount.value = null
    onThisDay.value = []
    loading.value = false
    error.value = ''
  }

  return {
    space,
    memoryCount,
    onThisDay,
    loading,
    error,
    hasSpace,
    hasAnniversary,
    daysTogether,
    nextAnniversaryDays,
    load,
    reset,
  }
})
