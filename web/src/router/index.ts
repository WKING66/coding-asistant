import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'

declare module 'vue-router' {
  interface RouteMeta {
    requiresAuth?: boolean
    requiresAdmin?: boolean
    title?: string
  }
}

const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', redirect: '/chat' },
    {
      path: '/login',
      component: () => import('@/views/LoginView.vue'),
      meta: { title: '登录' },
    },
    {
      path: '/register',
      component: () => import('@/views/RegisterView.vue'),
      meta: { title: '注册' },
    },
    {
      path: '/chat/:conversationId?',
      component: () => import('@/views/ChatView.vue'),
      meta: { requiresAuth: true, title: '对话' },
    },
    {
      path: '/change-password',
      component: () => import('@/views/ChangePasswordView.vue'),
      meta: { requiresAuth: true, title: '修改密码' },
    },
    {
      path: '/admin/users',
      component: () => import('@/views/AdminUsersView.vue'),
      meta: { requiresAuth: true, requiresAdmin: true, title: '用户管理' },
    },
    {
      path: '/admin/providers',
      component: () => import('@/views/AdminProvidersView.vue'),
      meta: { requiresAuth: true, requiresAdmin: true, title: '模型配置' },
    },
  ],
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (to.meta.requiresAuth && !auth.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath } }
  }

  if (to.meta.requiresAuth) {
    await auth.loadUser()
    if (!auth.isLoggedIn) return { path: '/login', query: { redirect: to.fullPath } }
    if (auth.user?.mustChangePassword && to.path !== '/change-password') return '/change-password'
    if (!auth.user?.mustChangePassword && to.path === '/change-password') return '/chat'
  }

  if (to.meta.requiresAdmin) {
    if (!auth.isAdmin) return '/chat'
  }

  document.title = to.meta.title ? `${to.meta.title} · AI 编程助手` : 'AI 编程助手'
})

export default router
