import axios, { type AxiosRequestConfig, type InternalAxiosRequestConfig } from 'axios'
import type { ApiResponse, TokenResponse } from '@/types/api'

export const TOKEN_STORAGE_KEY = 'our_galaxy_access_token'
export const REFRESH_TOKEN_STORAGE_KEY = 'our_galaxy_refresh_token'
export const TOKEN_EXPIRES_AT_STORAGE_KEY = 'our_galaxy_token_expires_at'
export const AUTH_REFRESHED_EVENT = 'our-galaxy:auth-refreshed'
export const AUTH_EXPIRED_EVENT = 'our-galaxy:auth-expired'

const REFRESH_LEAD_MS = 90_000
let refreshTimer: ReturnType<typeof setTimeout> | null = null
let refreshPromise: Promise<string> | null = null
let refreshRetryDelay = 0
let sessionVersion = 0

export const http = axios.create({
  baseURL: '/api',
  timeout: 10_000,
  headers: {
    Accept: 'application/json',
  },
})

export function getStoredToken(): string | null {
  return localStorage.getItem(TOKEN_STORAGE_KEY)
}

export function getStoredRefreshToken(): string | null {
  return localStorage.getItem(REFRESH_TOKEN_STORAGE_KEY)
}

function getStoredExpiresAt(): string | null {
  return localStorage.getItem(TOKEN_EXPIRES_AT_STORAGE_KEY)
}

export function setStoredSession(token: string, refreshToken: string, expiresAt: string): void {
  sessionVersion += 1
  localStorage.setItem(TOKEN_STORAGE_KEY, token)
  localStorage.setItem(REFRESH_TOKEN_STORAGE_KEY, refreshToken)
  localStorage.setItem(TOKEN_EXPIRES_AT_STORAGE_KEY, expiresAt)
  refreshRetryDelay = 0
  scheduleTokenRefresh()
}

export function clearStoredToken(): void {
  sessionVersion += 1
  localStorage.removeItem(TOKEN_STORAGE_KEY)
  localStorage.removeItem(REFRESH_TOKEN_STORAGE_KEY)
  localStorage.removeItem(TOKEN_EXPIRES_AT_STORAGE_KEY)
  if (refreshTimer !== null) {
    clearTimeout(refreshTimer)
    refreshTimer = null
  }
}

export function scheduleTokenRefresh(): void {
  if (refreshTimer !== null) {
    clearTimeout(refreshTimer)
    refreshTimer = null
  }
  const expiresAt = getStoredExpiresAt()
  if (!getStoredToken() || !getStoredRefreshToken() || !expiresAt) return
  const expirationTime = Date.parse(expiresAt)
  if (!Number.isFinite(expirationTime)) return
  const delay = Math.max(refreshRetryDelay, expirationTime - Date.now() - REFRESH_LEAD_MS, 0)
  refreshTimer = setTimeout(() => {
    refreshTimer = null
    void refreshAccessToken()
  }, Math.min(delay, 2_147_000_000))
}

async function requestRefresh(refreshToken: string): Promise<TokenResponse> {
  try {
    const response = await axios.post<ApiResponse<TokenResponse>>(
      '/api/auth/refresh',
      { refreshToken },
      { timeout: 10_000, headers: { Accept: 'application/json' } },
    )
    const body = response.data
    if (body.code !== 0 || !body.data?.token || !body.data.refreshToken) {
      throw new ApiError(body.message || '登录状态续期失败', response.status)
    }
    return body.data
  } catch (error) {
    if (error instanceof ApiError) throw error
    if (axios.isAxiosError(error)) {
      throw new ApiError(
        error.response?.data?.message || '登录状态续期失败',
        error.response?.status,
      )
    }
    throw error
  }
}

function expireSession(): void {
  clearStoredToken()
  window.dispatchEvent(new Event(AUTH_EXPIRED_EVENT))
}

export function refreshAccessToken(): Promise<string> {
  if (refreshPromise) return refreshPromise
  const refreshToken = getStoredRefreshToken()
  if (!refreshToken) {
    expireSession()
    return Promise.reject(new ApiError('登录状态已失效，请重新登录', 401))
  }
  const version = sessionVersion

  refreshPromise = (async () => {
    try {
      const result = await requestRefresh(refreshToken)
      if (version !== sessionVersion) {
        throw new ApiError('登录状态已变化', 401)
      }
      setStoredSession(result.token, result.refreshToken, result.expiresAt)
      window.dispatchEvent(new CustomEvent<TokenResponse>(AUTH_REFRESHED_EVENT, { detail: result }))
      return result.token
    } catch (cause) {
      const latestRefreshToken = getStoredRefreshToken()
      if (latestRefreshToken && latestRefreshToken !== refreshToken) {
        try {
          const result = await requestRefresh(latestRefreshToken)
          if (version !== sessionVersion) {
            throw new ApiError('登录状态已变化', 401)
          }
          setStoredSession(result.token, result.refreshToken, result.expiresAt)
          window.dispatchEvent(new CustomEvent<TokenResponse>(AUTH_REFRESHED_EVENT, { detail: result }))
          return result.token
        } catch {}
      }
      if (cause instanceof ApiError && cause.status === 401) {
        if (version === sessionVersion) expireSession()
      } else {
        refreshRetryDelay = Math.min((refreshRetryDelay || 30_000) * 2, 300_000)
      }
      throw cause
    } finally {
      refreshPromise = null
      scheduleTokenRefresh()
    }
  })()

  return refreshPromise
}

http.interceptors.request.use((config) => {
  const token = getStoredToken()
  if (token) config.headers.set('Authorization', `Bearer ${token}`)
  return config
})

http.interceptors.response.use(
  (response) => response,
  async (error: unknown) => {
    if (!axios.isAxiosError(error) || error.response?.status !== 401 || !error.config) throw error
    const config = error.config as InternalAxiosRequestConfig & { retryAfterRefresh?: boolean }
    const url = config.url || ''
    if (url.includes('/auth/login') || url.includes('/auth/refresh') || url.includes('/auth/logout')) {
      throw error
    }
    if (config.retryAfterRefresh) {
      expireSession()
      throw error
    }

    try {
      const token = await refreshAccessToken()
      config.retryAfterRefresh = true
      config.headers.set('Authorization', `Bearer ${token}`)
      return http.request(config)
    } catch (refreshError) {
      if (refreshError instanceof ApiError && refreshError.status !== 401) throw refreshError
      throw error
    }
  },
)

export class ApiError extends Error {
  constructor(message: string, public readonly status?: number) {
    super(message)
    this.name = 'ApiError'
  }
}

async function request<T>(
  method: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE',
  url: string,
  data?: unknown,
  config?: AxiosRequestConfig,
): Promise<T> {
  try {
    const response = await http.request<ApiResponse<T>>({ ...config, method, url, data })
    const body = response.data
    if (body.code !== 0) {
      throw new ApiError(body.message || '请求失败', response.status)
    }
    return body.data
  } catch (error) {
    if (error instanceof ApiError) throw error
    if (axios.isAxiosError(error)) {
      const serverMessage = error.response?.data?.message
      const message = serverMessage || (error.code === 'ECONNABORTED'
        ? '请求超时，请稍后重试'
        : error.response?.status === 401
          ? '登录状态已失效，请重新登录'
          : '暂时无法连接到 Our Galaxy，请稍后重试')
      throw new ApiError(message, error.response?.status)
    }
    throw error
  }
}

export function get<T>(url: string, config?: AxiosRequestConfig): Promise<T> {
  return request<T>('GET', url, undefined, config)
}

export function post<T>(url: string, data?: unknown, config?: AxiosRequestConfig): Promise<T> {
  return request<T>('POST', url, data, config)
}

export function upload<T>(url: string, formData: FormData): Promise<T> {
  return request<T>('POST', url, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
  })
}

export function put<T>(url: string, data?: unknown): Promise<T> {
  return request<T>('PUT', url, data)
}

export function patch<T>(url: string, data?: unknown): Promise<T> {
  return request<T>('PATCH', url, data)
}

export function deleteRequest<T>(url: string): Promise<T> {
  return request<T>('DELETE', url)
}

scheduleTokenRefresh()
