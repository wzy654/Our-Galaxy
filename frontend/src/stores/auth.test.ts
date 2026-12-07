import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import {
  ApiError,
  clearStoredToken,
  getStoredRefreshToken,
  getStoredToken,
  setStoredSession,
} from '@/api/http'
import {
  fetchMe,
  login,
  logout,
  updateProfile,
} from '@/api/auth'
import { useAuthStore } from './auth'

vi.mock('@/api/http', () => ({
  ApiError: class ApiError extends Error {
    constructor(message: string, public readonly status?: number) {
      super(message)
      this.name = 'ApiError'
    }
  },
  clearStoredToken: vi.fn(),
  getStoredRefreshToken: vi.fn(() => null),
  getStoredToken: vi.fn(() => null),
  setStoredSession: vi.fn(),
}))

vi.mock('@/api/auth', () => ({
  fetchMe: vi.fn(),
  login: vi.fn(),
  logout: vi.fn(),
  register: vi.fn(),
  updateProfile: vi.fn(),
}))

const mockedGetToken = vi.mocked(getStoredToken)
const mockedGetRefreshToken = vi.mocked(getStoredRefreshToken)
const mockedSetSession = vi.mocked(setStoredSession)
const mockedClearToken = vi.mocked(clearStoredToken)
const mockedLogin = vi.mocked(login)
const mockedLogout = vi.mocked(logout)
const mockedFetchMe = vi.mocked(fetchMe)
const mockedUpdateProfile = vi.mocked(updateProfile)

const user = {
  id: 1,
  email: 'star@example.com',
  nickname: '小星',
  avatarFileId: null,
}

describe('auth store', () => {
  beforeEach(() => {
    setActivePinia(createPinia())
    vi.clearAllMocks()
    mockedGetToken.mockReturnValue(null)
    mockedGetRefreshToken.mockReturnValue(null)
  })

  it('stores the access token and authenticated user after login', async () => {
    mockedLogin.mockResolvedValue({
      token: 'jwt-token',
      tokenType: 'Bearer',
      expiresAt: '2026-11-25T01:00:00Z',
      refreshToken: 'refresh-token',
      refreshExpiresAt: '2026-12-02T00:30:00Z',
      user,
    })

    const store = useAuthStore()
    await store.login({ email: user.email, password: 'TestPassword123!' })

    expect(store.isAuthenticated).toBe(true)
    expect(store.user).toEqual(user)
    expect(mockedSetSession).toHaveBeenCalledWith(
      'jwt-token',
      'refresh-token',
      '2026-11-25T01:00:00Z',
    )
  })

  it('clears local authentication after logout', async () => {
    mockedLogin.mockResolvedValue({
      token: 'jwt-token',
      tokenType: 'Bearer',
      expiresAt: '2026-11-25T01:00:00Z',
      refreshToken: 'refresh-token',
      refreshExpiresAt: '2026-12-02T00:30:00Z',
      user,
    })
    mockedLogout.mockResolvedValue(undefined)
    mockedGetRefreshToken.mockReturnValue('refresh-token')

    const store = useAuthStore()
    await store.login({ email: user.email, password: 'TestPassword123!' })
    await store.logout()

    expect(mockedLogout).toHaveBeenCalledWith('refresh-token')
    expect(store.isAuthenticated).toBe(false)
    expect(mockedClearToken).toHaveBeenCalledOnce()
  })

  it('updates the authenticated user profile and avatar', async () => {
    mockedLogin.mockResolvedValue({
      token: 'jwt-token',
      tokenType: 'Bearer',
      expiresAt: '2026-11-25T01:00:00Z',
      refreshToken: 'refresh-token',
      refreshExpiresAt: '2026-12-02T00:30:00Z',
      user,
    })
    const updatedUser = { ...user, nickname: '新的昵称', avatarFileId: 8 }
    mockedUpdateProfile.mockResolvedValue(updatedUser)

    const store = useAuthStore()
    await store.login({ email: user.email, password: 'TestPassword123!' })
    await store.updateProfile({ nickname: updatedUser.nickname, avatarFileId: 8 })

    expect(mockedUpdateProfile).toHaveBeenCalledWith({ nickname: '新的昵称', avatarFileId: 8 })
    expect(store.user).toEqual(updatedUser)
    expect(store.loading).toBe(false)
  })

  it('drops an invalid persisted token during bootstrap', async () => {
    mockedGetToken.mockReturnValue('expired-token')
    mockedFetchMe.mockRejectedValue(new ApiError('登录状态已失效', 401))

    const store = useAuthStore()
    await store.bootstrap()

    expect(store.initialized).toBe(true)
    expect(store.isAuthenticated).toBe(false)
    expect(store.error).toBe('登录状态已失效')
    expect(mockedClearToken).toHaveBeenCalledOnce()
  })

  it('keeps persisted credentials when bootstrap has a network failure', async () => {
    mockedGetToken.mockReturnValue('valid-token')
    mockedFetchMe.mockRejectedValue(new Error('network unavailable'))

    const store = useAuthStore()
    await store.bootstrap()

    expect(store.token).toBe('valid-token')
    expect(store.initialized).toBe(true)
    expect(store.error).toBe('network unavailable')
    expect(mockedClearToken).not.toHaveBeenCalled()
  })
})
