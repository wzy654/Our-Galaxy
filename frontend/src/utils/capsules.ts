import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { fetchMailbox, type Capsule } from '@/api/capsules'

export type CapsuleState = 'locked' | 'ready' | 'opened'
export type CapsuleStar = { id: number; state: CapsuleState }

export function stateOf(item: Capsule, now: number): CapsuleState {
  if (item.openedAt) return 'opened'
  return item.recipient && !item.waitingForPartner && Date.parse(item.openAt) <= now ? 'ready' : 'locked'
}

export function countdown(openAt: string, now: number) {
  const seconds = Math.max(0, Math.ceil((Date.parse(openAt) - now) / 1000))
  const days = Math.floor(seconds / 86400)
  const clock = [Math.floor(seconds / 3600) % 24, Math.floor(seconds / 60) % 60, seconds % 60]
    .map((value) => String(value).padStart(2, '0')).join(':')
  return days ? `${days} 天 ${clock}` : clock
}

export function displayTime(value: string) {
  return new Date(value).toLocaleString('zh-CN', {
    year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', hour12: false,
  })
}

export function localInputDate(date: Date) {
  return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16)
}

export function useMailbox(spaceId: () => number | undefined) {
  const items = ref<Capsule[]>([])
  const now = ref(Date.now())
  const error = ref('')
  const loaded = ref(false)
  let version = 0
  let offset = 0

  const readyCount = computed(() => items.value.filter((item) => stateOf(item, now.value) === 'ready').length)
  const next = computed(() => items.value.find((item) =>
    item.recipient && !item.openedAt && Date.parse(item.openAt) > now.value))
  const stars = computed<CapsuleStar[]>((previous) => {
    const result = items.value.map((item) => ({ id: item.id, state: stateOf(item, now.value) }))
    return previous && previous.length === result.length
      && previous.every((star, index) => star.id === result[index].id && star.state === result[index].state)
      ? previous : result
  })

  async function refresh() {
    if (!spaceId()) return
    const request = ++version
    try {
      const mailbox = await fetchMailbox()
      if (version !== request) return
      offset = Date.parse(mailbox.serverTime) - Date.now()
      now.value = Date.now() + offset
      items.value = mailbox.items
      loaded.value = true
      error.value = ''
    } catch (cause) {
      if (version === request) error.value = cause instanceof Error ? cause.message : '胶囊暂时无法读取'
    }
  }

  function update(item: Capsule) {
    version++
    items.value = [...items.value.filter((old) => old.id !== item.id), item]
      .sort((a, b) => Date.parse(a.openAt) - Date.parse(b.openAt) || a.id - b.id)
  }

  watch(spaceId, (id, _, onCleanup) => {
    version++
    items.value = []
    error.value = ''
    loaded.value = false
    if (!id) return
    void refresh()
    const tick = window.setInterval(() => { now.value = Date.now() + offset }, 1000)
    function sync() {
      if (!document.hidden) void refresh()
    }
    const poll = window.setInterval(sync, 60000)
    document.addEventListener('visibilitychange', sync)
    onCleanup(() => {
      clearInterval(tick)
      clearInterval(poll)
      document.removeEventListener('visibilitychange', sync)
    })
  }, { immediate: true })
  onBeforeUnmount(() => { version++ })
  return { items, stars, readyCount, next, loaded, now, error, update, refresh }
}
