import { request } from './http'

export interface CurrentUser {
  id: number
  email: string
  role: 'USER' | 'ADMIN'
  mustChangePassword: boolean
}

export interface LoginResult {
  token: string
  user: CurrentUser
}

export const authApi = {
  login: (email: string, password: string) =>
    request<LoginResult>('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    }),
  sendRegistrationCode: (email: string) =>
    request<void>('/auth/email-code', {
      method: 'POST',
      body: JSON.stringify({ email }),
    }),
  register: (email: string, password: string, code: string) =>
    request<LoginResult>('/auth/register', {
      method: 'POST',
      body: JSON.stringify({ email, password, code }),
    }),
  changePassword: (currentPassword: string, newPassword: string) =>
    request<CurrentUser>('/auth/password', {
      method: 'POST',
      body: JSON.stringify({ currentPassword, newPassword }),
    }),
  me: () => request<CurrentUser>('/auth/me'),
  logout: () => request<void>('/auth/logout', { method: 'POST' }),
}
