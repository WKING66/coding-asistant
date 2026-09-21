import { beforeEach, describe, expect, it, vi } from 'vitest'
import { consumeAuthExpired, getToken, request, setToken } from './http'

function memoryStorage(): Storage {
  const values = new Map<string, string>()
  return {
    get length() { return values.size },
    clear: () => values.clear(),
    getItem: (key) => values.get(key) ?? null,
    key: (index) => [...values.keys()][index] ?? null,
    removeItem: (key) => { values.delete(key) },
    setItem: (key, value) => { values.set(key, value) },
  }
}

describe('request authentication expiry', () => {
  beforeEach(() => {
    vi.stubGlobal('localStorage', memoryStorage())
    vi.stubGlobal('sessionStorage', memoryStorage())
  })

  it('clears an expired token and leaves a one-time login notice', async () => {
    setToken('expired-token')
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue(new Response(
      JSON.stringify({ code: 401, message: '未登录', data: null }),
      { status: 401, headers: { 'Content-Type': 'application/json' } },
    )))

    await expect(request('/auth/me')).rejects.toThrow('未登录')
    expect(getToken()).toBeNull()
    expect(consumeAuthExpired()).toBe(true)
    expect(consumeAuthExpired()).toBe(false)
  })
})
