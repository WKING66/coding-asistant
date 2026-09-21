import { AUTH_EXPIRED_STORAGE_KEY, TOKEN_STORAGE_KEY } from '@/constants/auth'

const API_BASE = import.meta.env.VITE_API_BASE_URL ?? '/api'

interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
}

export class ApiError extends Error {
  constructor(
    public readonly status: number,
    public readonly code: number | string,
    message: string,
  ) {
    super(message)
  }
}

export function getToken(): string | null {
  return localStorage.getItem(TOKEN_STORAGE_KEY)
}

export function setToken(token: string | null): void {
  if (token) localStorage.setItem(TOKEN_STORAGE_KEY, token)
  else localStorage.removeItem(TOKEN_STORAGE_KEY)
}

export function consumeAuthExpired(): boolean {
  const expired = sessionStorage.getItem(AUTH_EXPIRED_STORAGE_KEY) === '1'
  if (expired) sessionStorage.removeItem(AUTH_EXPIRED_STORAGE_KEY)
  return expired
}

export function authHeaders(headers: HeadersInit = {}): Headers {
  const result = new Headers(headers)
  const token = getToken()
  if (token) result.set('Authorization', `Bearer ${token}`)
  return result
}

export async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = authHeaders(init.headers)
  if (init.body && !(init.body instanceof FormData)) {
    headers.set('Content-Type', 'application/json')
  }

  const response = await fetch(`${API_BASE}${path}`, { ...init, headers })
  // 非 JSON 响应也统一转为 ApiError，避免业务组件分别处理代理页或空响应。
  const payload = (await response.json().catch(() => null)) as ApiEnvelope<T> | null

  if (!response.ok || !payload || payload.code !== 0) {
    // 401 表示本地 Token 已不可用，立即清理可避免路由守卫反复请求失效会话。
    if (response.status === 401) {
      if (getToken()) sessionStorage.setItem(AUTH_EXPIRED_STORAGE_KEY, '1')
      setToken(null)
    }
    throw new ApiError(
      response.status,
      payload?.code ?? 'INVALID_RESPONSE',
      payload?.message ?? `请求失败（${response.status}）`,
    )
  }

  return payload.data
}

export function apiUrl(path: string): string {
  return `${API_BASE}${path}`
}
