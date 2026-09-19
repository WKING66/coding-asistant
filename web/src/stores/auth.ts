import { defineStore } from 'pinia'
import { computed, ref } from 'vue'
import { authApi, type CurrentUser } from '@/api/auth'
import { getToken, setToken } from '@/api/http'

export const useAuthStore = defineStore('auth', () => {
  const user = ref<CurrentUser | null>(null)
  const token = ref<string | null>(getToken())
  const isLoggedIn = computed(() => Boolean(token.value))
  const isAdmin = computed(() => user.value?.role === 'ADMIN')

  async function login(email: string, password: string) {
    const result = await authApi.login(email, password)
    token.value = result.token
    user.value = result.user
    setToken(result.token)
  }

  async function register(email: string, password: string, code: string) {
    const result = await authApi.register(email, password, code)
    token.value = result.token
    user.value = result.user
    setToken(result.token)
  }

  async function changePassword(currentPassword: string, newPassword: string) {
    user.value = await authApi.changePassword(currentPassword, newPassword)
  }

  async function loadUser() {
    // Token 存在但 Pinia 状态尚未恢复时才访问 /me，避免每次路由跳转重复请求。
    if (!token.value || user.value) return
    try {
      user.value = await authApi.me()
    } catch {
      clear()
    }
  }

  async function logout() {
    try {
      await authApi.logout()
    } finally {
      // 即使服务端暂不可达，本地也必须退出，不能留下看似有效的登录状态。
      clear()
    }
  }

  function clear() {
    token.value = null
    user.value = null
    setToken(null)
  }

  return { user, token, isLoggedIn, isAdmin, login, register, changePassword, loadUser, logout, clear }
})
