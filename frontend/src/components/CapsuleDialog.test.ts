import { afterEach, describe, expect, it, vi } from 'vitest'
import { createApp, h, nextTick, ref } from 'vue'
import { ElMessageBox } from 'element-plus/es'
import type { Memory } from '@/types/api'
import { fetchCapsule, openCapsule, sealCapsule, shareCapsule, type Capsule } from '@/api/capsules'
import CapsuleDialog from './CapsuleDialog.vue'
import { countdown, localInputDate, stateOf } from '@/utils/capsules'

vi.mock('@/api/capsules', () => ({ fetchCapsule: vi.fn(), openCapsule: vi.fn(), sealCapsule: vi.fn(), shareCapsule: vi.fn() }))
vi.mock('element-plus/es', async (original) => ({
  ...await original<typeof import('element-plus/es')>(),
  ElMessageBox: { confirm: vi.fn().mockResolvedValue('confirm') },
}))

const envelope: Capsule = {
  id: 27, creatorId: 1, recipientUserId: 1, recipient: true, title: '明信片',
  createdAt: '2026-01-01T00:00:00Z', openAt: '2027-01-01T00:00:00Z',
  openedAt: null, openedById: null,
}
const due = Date.parse(envelope.openAt)
const cleanup: (() => void)[] = []

async function mountDialog(initialId: number | null, item = envelope) {
  const host = document.createElement('div')
  document.body.appendChild(host)
  const now = ref(due - 1000)
  const update = vi.fn()
  const retry = vi.fn()
  const saved = vi.fn()
  const viewMemory = vi.fn()
  const items = ref([item])
  vi.mocked(fetchCapsule).mockResolvedValue({ capsule: item })
  const app = createApp({ render: () => h(CapsuleDialog, {
    onSaved: saved, onViewMemory: viewMemory,
    now: now.value, items: items.value, initialId, loaded: true, error: '', onUpdate: update, onRetry: retry,
    space: { id: 1, name: '时光', members: [], memberCount: 1, role: 'OWNER', anniversaryDate: null, description: null },
  }) })
  app.mount(host)
  cleanup.push(() => { app.unmount(); host.remove() })
  await nextTick()
  await nextTick()
  const dialog = document.querySelector<HTMLElement>('.capsule-dialog')!
  return { dialog, now, update, retry, items, saved, viewMemory }
}

afterEach(() => {
  cleanup.splice(0).forEach((fn) => fn())
  vi.clearAllMocks()
})

describe('capsule delivery', () => {
  it('handles date boundaries and does not count outgoing mail as ready', () => {
    expect(countdown(envelope.openAt, due - 86400001)).toBe('1 天 00:00:01')
    expect(countdown(envelope.openAt, due + 1)).toBe('00:00:00')
    expect(stateOf(envelope, due - 1)).toBe('locked')
    expect(stateOf(envelope, due)).toBe('ready')
    expect(stateOf({ ...envelope, recipient: false }, due)).toBe('locked')
    expect(stateOf({ ...envelope, openedAt: envelope.openAt }, due)).toBe('opened')
    expect(localInputDate(new Date(2028, 1, 29, 0, 5))).toBe('2028-02-29T00:05')
  })

  it('shows the countdown, waits for an explicit open, then shows the returned letter', async () => {
    const { now, dialog } = await mountDialog(27)
    expect(dialog.textContent).toContain('00:00:01')
    expect(dialog.querySelector('.primary')).toBeNull()
    now.value = due
    await nextTick()
    expect(openCapsule).not.toHaveBeenCalled()
    vi.mocked(openCapsule).mockResolvedValue({
      capsule: { ...envelope, openedAt: envelope.openAt, openedById: 1 }, content: '那天我们看到了鲸鱼。',
    })
    dialog.querySelector<HTMLButtonElement>('.primary')!.click()
    await vi.waitFor(() => expect(dialog.textContent).toContain('那天我们看到了鲸鱼。'))
    expect(openCapsule).toHaveBeenCalledWith(27)
  })

  it('requires consent before sharing, then navigates to the existing memory', async () => {
    const opened = { ...envelope, openedAt: envelope.openAt, openedById: 1 }
    vi.mocked(fetchCapsule).mockResolvedValueOnce({ capsule: opened, content: '仅自己可读' })
    const { dialog, saved, viewMemory } = await mountDialog(27, opened)
    const button = dialog.querySelector<HTMLButtonElement>('.share')!
    vi.mocked(ElMessageBox.confirm).mockRejectedValueOnce('cancel')
    button.click()
    await nextTick()
    expect(ElMessageBox.confirm).toHaveBeenCalledTimes(1)
    await vi.waitFor(() => expect(button.disabled).toBe(false))
    expect(shareCapsule).not.toHaveBeenCalled()
    const memory = { id: 112 } as Memory
    vi.mocked(shareCapsule).mockResolvedValueOnce(memory)
    button.click()
    await vi.waitFor(() => expect(dialog.textContent).toContain('查看共同回忆'))
    expect(shareCapsule).toHaveBeenCalledWith(27, envelope.openAt)
    expect(saved).toHaveBeenCalledWith(memory)
    dialog.querySelector<HTMLButtonElement>('.share')!.click()
    expect(viewMemory).toHaveBeenCalledWith(112)
    expect(shareCapsule).toHaveBeenCalledTimes(1)
  })

  it('starts a separate reply addressed to the author without copying private content', async () => {
    const received = { ...envelope, recipientUserId: 2, openedById: 2, openedAt: envelope.openAt }
    vi.mocked(fetchCapsule).mockResolvedValueOnce({ capsule: received, content: '原文' })
    const { dialog } = await mountDialog(27, received)
    dialog.querySelector<HTMLButtonElement>('.reply')!.click()
    await nextTick()
    expect(dialog.textContent).toContain('寄给伴侣')
    expect(dialog.querySelector('.recipients')).toBeNull()
    const body = dialog.querySelector('textarea')!
    expect(body.value).toBe('')
    body.value = '新年见'
    body.dispatchEvent(new Event('input'))
    vi.mocked(sealCapsule).mockResolvedValueOnce({ ...envelope, id: 28, replyToId: 27 })
    dialog.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => expect(dialog.textContent).toContain('查看原信'))
    expect(sealCapsule).toHaveBeenCalledWith(expect.objectContaining({
      replyToId: 27, recipient: 'PARTNER', content: '新年见',
    }), [])
  })

  it('waits after the first confirmation and reveals only after the second member confirms', async () => {
    const joint = { ...envelope, recipientUserId: null, jointOpening: true }
    const { now, items, dialog } = await mountDialog(27, joint)
    now.value = due
    await nextTick()
    expect(dialog.textContent).toContain('确认共同拆封')
    const pending = { ...joint, confirmedById: 1, waitingForPartner: true }
    vi.mocked(openCapsule).mockResolvedValueOnce({ capsule: pending })
    dialog.querySelector<HTMLButtonElement>('.primary')!.click()
    await vi.waitFor(() => expect(dialog.textContent).toContain('等待伴侣确认'))
    expect(dialog.querySelector('.primary')).toBeNull()
    expect(stateOf(pending, due)).toBe('locked')
    const opened = { ...pending, openedAt: envelope.openAt, openedById: 2, waitingForPartner: false }
    vi.mocked(fetchCapsule).mockResolvedValueOnce({ capsule: opened, content: '一起读吧' })
    items.value = [opened]
    await vi.waitFor(() => expect(dialog.textContent).toContain('一起读吧'))
  })

  it('avoids a retry loop when a letter opened elsewhere fails to load', async () => {
    const { items, dialog, retry } = await mountDialog(27)
    vi.mocked(fetchCapsule).mockRejectedValueOnce(new Error('读取失败'))
    items.value = [{ ...envelope, openedAt: envelope.openAt, openedById: 1 }]
    await vi.waitFor(() => expect(dialog.textContent).toContain('读取失败'))
    expect(retry).not.toHaveBeenCalled()
    vi.mocked(fetchCapsule).mockResolvedValueOnce({ capsule: items.value[0], content: '另一台设备已拆封' })
    items.value = [...items.value]
    await vi.waitFor(() => expect(dialog.textContent).toContain('另一台设备已拆封'))
  })

  it('keeps an outgoing letter closed even after its delivery date', async () => {
    const { now, dialog } = await mountDialog(27, { ...envelope, recipient: false, recipientUserId: 2 })
    now.value = due + 1
    await nextTick()
    expect(dialog.querySelector('.primary')).toBeNull()
    expect(dialog.textContent).toContain('只有收信人')
  })

  it('seals a letter in UTC, disallows an absent partner and clears the form', async () => {
    const { dialog, update } = await mountDialog(null)
    dialog.querySelector<HTMLButtonElement>('.gold')!.click()
    await nextTick()
    expect(dialog.querySelectorAll<HTMLButtonElement>('.recipients button')[1].disabled).toBe(true)
    dialog.querySelectorAll<HTMLButtonElement>('.recipients button')[2].click()
    const shared = { ...envelope, recipientUserId: null }
    const title = dialog.querySelector<HTMLInputElement>('input[maxlength]')!
    const body = dialog.querySelector('textarea')!
    title.value = envelope.title
    body.value = '不要提前显示'
    for (const field of [title, body]) field.dispatchEvent(new Event('input'))
    const date = dialog.querySelector<HTMLInputElement>('input[type=datetime-local]')!.value
    vi.mocked(sealCapsule).mockResolvedValue(shared)
    dialog.querySelector('form')!.dispatchEvent(new Event('submit', { cancelable: true }))
    await vi.waitFor(() => expect(update).toHaveBeenCalledWith(shared))
    expect(sealCapsule).toHaveBeenCalledWith({
      title: envelope.title, content: body.value, recipient: 'BOTH', openAt: new Date(date).toISOString(),
    }, [])
    expect(dialog.textContent).toContain('已封存')
    expect(dialog.textContent).not.toContain('不要提前显示')
    dialog.querySelector<HTMLButtonElement>('header button')!.click()
    await nextTick()
    dialog.querySelector<HTMLButtonElement>('.gold')!.click()
    await nextTick()
    expect(dialog.querySelector('.recipients [aria-pressed="true"]')?.textContent).toBe('自己')
    expect(dialog.querySelector('textarea')!.value).toBe('')
  })
})
