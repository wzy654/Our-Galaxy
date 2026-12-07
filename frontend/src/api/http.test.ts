import axios, { type AxiosHeaderValue } from 'axios'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  AUTH_EXPIRED_EVENT,
  clearStoredToken,
  getStoredToken,
  http,
  refreshAccessToken,
  setStoredSession,
} from './http'
import type { TokenResponse } from '@/types/api'

const originalAdapter = http.defaults.adapter
const user = { id: 1, email: 'star@example.com', nickname: '小星', avatarFileId: null }
const refreshedSession: TokenResponse = {
  token: 'new-access-token',
  tokenType: 'Bearer',
  expiresAt: '2026-11-26T20:00:00Z',
  refreshToken: 'new-refresh-token',
  refreshExpiresAt: '2026-12-03T19:30:00Z',
  user,
}

function storeSession() {
  setStoredSession('old-access-token', 'old-refresh-token', '2026-11-26T19:30:00Z')
}

describe('http token refresh', () => {
  beforeEach(() => {
    clearStoredToken()
    vi.restoreAllMocks()
  })

  afterEach(() => {
    clearStoredToken()
    http.defaults.adapter = originalAdapter
    vi.useRealTimers()
  })

  it('shares one refresh request between concurrent callers', async () => {
    storeSession()
    let resolveRequest!: (value: unknown) => void
    const postSpy = vi.spyOn(axios, 'post').mockImplementation(() => new Promise((resolve) => {
      resolveRequest = resolve
    }))

    const first = refreshAccessToken()
    const second = refreshAccessToken()
    expect(postSpy).toHaveBeenCalledOnce()

    resolveRequest({ data: { code: 0, data: refreshedSession } })
    await expect(Promise.all([first, second])).resolves.toEqual([
      'new-access-token',
      'new-access-token',
    ])
    expect(getStoredToken()).toBe('new-access-token')
  })

  it('retries a rejected request once with the refreshed token', async () => {
    storeSession()
    vi.spyOn(axios, 'post').mockResolvedValue({ data: { code: 0, data: refreshedSession } })
    const authorizations: Array<AxiosHeaderValue | undefined> = []
    http.defaults.adapter = async (config) => {
      authorizations.push(config.headers.get('Authorization'))
      if (authorizations.length === 1) {
        throw Object.assign(new Error('expired'), {
          isAxiosError: true,
          config,
          response: { status: 401, data: { message: '登录状态已失效' } },
        })
      }
      return {
        data: { code: 0, data: { ok: true } },
        status: 200,
        statusText: 'OK',
        headers: {},
        config,
      }
    }

    await expect(http.request({ url: '/memories', method: 'GET' })).resolves.toMatchObject({
      data: { code: 0, data: { ok: true } },
    })
    expect(authorizations).toEqual(['Bearer old-access-token', 'Bearer new-access-token'])
  })

  it('clears the session and notifies the app when the refresh token is rejected', async () => {
    storeSession()
    const expiredListener = vi.fn()
    window.addEventListener(AUTH_EXPIRED_EVENT, expiredListener)
    vi.spyOn(axios, 'post').mockRejectedValue(Object.assign(new Error('revoked'), {
      isAxiosError: true,
      response: { status: 401, data: { message: '登录状态已失效' } },
    }))

    await expect(refreshAccessToken()).rejects.toMatchObject({ status: 401 })
    expect(getStoredToken()).toBeNull()
    expect(expiredListener).toHaveBeenCalledOnce()
    window.removeEventListener(AUTH_EXPIRED_EVENT, expiredListener)
  })

  it('keeps the session on a temporary refresh network failure', async () => {
    storeSession()
    vi.spyOn(axios, 'post').mockRejectedValue(Object.assign(new Error('network'), {
      isAxiosError: true,
      code: 'ERR_NETWORK',
    }))

    await expect(refreshAccessToken()).rejects.toBeInstanceOf(Error)
    expect(getStoredToken()).toBe('old-access-token')
  })
})
