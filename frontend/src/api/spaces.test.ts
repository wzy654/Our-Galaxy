import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { http } from './http'
import { createSpace, revokeInvitation, updateSpace } from './spaces'

const originalAdapter = http.defaults.adapter

describe('space settings api', () => {
  beforeEach(() => {
    http.defaults.adapter = async (config) => ({
      data: { code: 0, data: { id: 1, name: '宇宙', anniversaryDate: null, description: null, role: 'OWNER', memberCount: 2, members: [] } },
      status: 200,
      statusText: 'OK',
      headers: {},
      config,
    })
  })

  afterEach(() => {
    http.defaults.adapter = originalAdapter
  })

  it('sends a PUT request to the space resource when updating settings', async () => {
    const requests: Array<{ method?: string; url?: string; body?: unknown }> = []
    http.defaults.adapter = async (config) => {
      requests.push({
        method: config.method,
        url: config.url,
        body: typeof config.data === 'string' ? JSON.parse(config.data) : config.data,
      })
      return {
        data: { code: 0, data: { id: 7, name: '新名字', anniversaryDate: '2024-05-20', description: null, role: 'OWNER', memberCount: 2, members: [] } },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      }
    }

    const updated = await updateSpace(7, {
      name: '新名字',
      anniversaryDate: '2024-05-20',
      description: '',
    })

    expect(requests).toHaveLength(1)
    expect(requests[0].method).toBe('put')
    expect(requests[0].url).toBe('/spaces/7')
    expect(requests[0].body).toEqual({
      name: '新名字',
      anniversaryDate: '2024-05-20',
      description: '',
    })
    expect(updated.anniversaryDate).toBe('2024-05-20')
  })

  it('keeps the anniversary date nullable so it can be cleared', async () => {
    const requests: Array<{ body?: unknown }> = []
    http.defaults.adapter = async (config) => {
      requests.push({
        body: typeof config.data === 'string' ? JSON.parse(config.data) : config.data,
      })
      return {
        data: { code: 0, data: { id: 7, name: '宇宙', anniversaryDate: null, description: null, role: 'OWNER', memberCount: 2, members: [] } },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      }
    }

    await updateSpace(7, { name: '宇宙', anniversaryDate: null, description: '' })

    expect(requests[0].body).toMatchObject({ anniversaryDate: null })
  })

  it('sends a DELETE request to the invitations endpoint when revoking', async () => {
    const requests: Array<{ method?: string; url?: string }> = []
    http.defaults.adapter = async (config) => {
      requests.push({ method: config.method, url: config.url })
      return {
        data: { code: 0, data: null },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      }
    }

    await revokeInvitation()

    expect(requests).toHaveLength(1)
    expect(requests[0].method).toBe('delete')
    expect(requests[0].url).toBe('/spaces/invitations')
  })

  it('posts to the collection endpoint when creating a space', async () => {
    const requests: Array<{ method?: string; url?: string }> = []
    http.defaults.adapter = async (config) => {
      requests.push({ method: config.method, url: config.url })
      return {
        data: { code: 0, data: { id: 1, name: '宇宙', anniversaryDate: null, description: null, role: 'OWNER', memberCount: 1, members: [] } },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      }
    }

    await createSpace({ name: '宇宙', anniversaryDate: null, description: '' })

    expect(requests[0].method).toBe('post')
    expect(requests[0].url).toBe('/spaces')
  })
})
