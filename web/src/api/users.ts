import { request } from './http'

export interface ManagedUser {
  id: number
  email: string
  role: 'USER' | 'ADMIN'
  status: 'ACTIVE' | 'DISABLED'
  mustChangePassword: boolean
  createdAt: string
}

export interface UserPage {
  items: ManagedUser[]
  total: number
  page: number
  pageSize: number
}

export const usersApi = {
  list: (page: number, pageSize: number, keyword: string) => {
    const query = new URLSearchParams({ page: String(page), pageSize: String(pageSize), keyword })
    return request<UserPage>(`/admin/users?${query}`)
  },
  createAdmin: (email: string, password: string) =>
    request<ManagedUser>('/admin/users/admins', {
      method: 'POST',
      body: JSON.stringify({ email, password }),
    }),
  updateStatus: (id: number, status: ManagedUser['status']) =>
    request<ManagedUser>(`/admin/users/${id}/status`, {
      method: 'PATCH',
      body: JSON.stringify({ status }),
    }),
}
