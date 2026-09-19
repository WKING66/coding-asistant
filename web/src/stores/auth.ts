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

  async function loadUser() {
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
      clear()
    }
  }

  function clear() {
    token.value = null
    user.value = null
    setToken(null)
  }

  return { user, token, isLoggedIn, isAdmin, login, loadUser, logout, clear }
})
