import { createRouter, createWebHistory } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { consumeAuthExpired } from '@/api/http'
import { AUTH_EXPIRED_REASON } from '@/constants/auth'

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
    {
      path: '/admin/runner-config',
      component: () => import('@/views/AdminRunnerConfigView.vue'),
      meta: { requiresAuth: true, requiresAdmin: true, title: '代码运行配置' },
    },
  ],
})

router.beforeEach(async (to) => {
  const auth = useAuthStore()
  if (to.meta.requiresAuth && !auth.isLoggedIn) {
    return { path: '/login', query: { redirect: to.fullPath, ...(consumeAuthExpired() && { reason: AUTH_EXPIRED_REASON }) } }
  }

  if (to.meta.requiresAuth) {
    await auth.loadUser()
    if (!auth.isLoggedIn) {
      return { path: '/login', query: { redirect: to.fullPath, ...(consumeAuthExpired() && { reason: AUTH_EXPIRED_REASON }) } }
    }
    // 初始管理员在完成改密前不能进入其他业务页面。
    if (auth.user?.mustChangePassword && to.path !== '/change-password') return '/change-password'
  }

  if (to.meta.requiresAdmin) {
    // 这里只负责导航体验，真正的 ADMIN 校验仍由后端 Sa-Token 拦截器完成。
    if (!auth.isAdmin) return '/chat'
  }

  document.title = to.meta.title ? `${to.meta.title} · AI 编程助手` : 'AI 编程助手'
})

export default router
