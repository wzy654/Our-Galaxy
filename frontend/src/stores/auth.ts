import { computed, ref } from 'vue'
import { defineStore } from 'pinia'
import {
  ApiError,
  clearStoredToken,
  getStoredRefreshToken,
  getStoredToken,
  setStoredSession,
} from '@/api/http'
import {
  fetchMe,
  login as loginRequest,
  logout as logoutRequest,
  register as registerRequest,
  updateProfile as updateProfileRequest,
  type LoginInput,
  type RegisterInput,
} from '@/api/auth'
import type { AuthUser, TokenResponse, UserProfileInput } from '@/types/api'

export const useAuthStore = defineStore('auth', () => {
  const token = ref<string | null>(getStoredToken())
  const user = ref<AuthUser | null>(null)
  const loading = ref(false)
  const initialized = ref(false)
  const error = ref('')
  const isAuthenticated = computed(() => Boolean(token.value && user.value))

  function applySession(result: TokenResponse): void {
    token.value = result.token
    user.value = result.user
    initialized.value = true
    setStoredSession(result.token, result.refreshToken, result.expiresAt)
  }

  function clearSession(): void {
    token.value = null
    user.value = null
    initialized.value = true
    clearStoredToken()
  }

  async function bootstrap(force = false): Promise<void> {
    if (initialized.value && !force) return
    if (!token.value) {
      initialized.value = true
      return
    }

    loading.value = true
    error.value = ''
    try {
      user.value = await fetchMe()
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 401) {
        clearSession()
      }
      error.value = cause instanceof Error ? cause.message : '登录状态校验失败'
    } finally {
      loading.value = false
      initialized.value = true
    }
  }

  async function login(input: LoginInput): Promise<void> {
    loading.value = true
    error.value = ''
    try {
      const result = await loginRequest(input)
      applySession(result)
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : '登录失败'
      throw cause
    } finally {
      loading.value = false
    }
  }

  async function register(input: RegisterInput): Promise<void> {
    loading.value = true
    error.value = ''
    try {
      await registerRequest(input)
      const result = await loginRequest({ email: input.email, password: input.password })
      applySession(result)
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : '注册失败'
      throw cause
    } finally {
      loading.value = false
    }
  }

  async function updateProfile(input: UserProfileInput): Promise<void> {
    loading.value = true
    error.value = ''
    try {
      user.value = await updateProfileRequest(input)
    } catch (cause) {
      error.value = cause instanceof Error ? cause.message : '个人资料保存失败'
      throw cause
    } finally {
      loading.value = false
    }
  }

  async function logout(): Promise<void> {
    try {
      if (token.value) await logoutRequest(getStoredRefreshToken() || undefined)
    } finally {
      clearSession()
    }
  }

  return {
    token,
    user,
    loading,
    initialized,
    error,
    isAuthenticated,
    bootstrap,
    login,
    register,
    updateProfile,
    logout,
    applySession,
    clearSession,
  }
})
