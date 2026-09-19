<script setup lang="ts">
import { ref } from 'vue'
import { EditPen, Menu, Promotion } from '@element-plus/icons-vue'
import { useAuthStore } from '@/stores/auth'

const draft = ref('')
const sidebarOpen = ref(false)
const auth = useAuthStore()
</script>

<template>
  <div class="flex h-screen overflow-hidden bg-[var(--app-bg)]">
    <aside
      class="fixed inset-y-0 left-0 z-20 flex w-72 flex-col border-r border-[var(--app-border)] bg-[var(--app-sidebar)] p-3 transition-transform md:static md:translate-x-0"
      :class="sidebarOpen ? 'translate-x-0' : '-translate-x-full'"
    >
      <button class="flex items-center gap-3 rounded-xl border border-[var(--app-border)] px-3 py-2.5 text-left hover:bg-black/5 dark:hover:bg-white/5">
        <el-icon><EditPen /></el-icon>
        <span class="text-sm font-medium">新建对话</span>
      </button>
      <div class="mt-6 px-2 text-xs font-medium text-[var(--app-muted)]">最近对话</div>
      <div class="flex flex-1 items-center justify-center text-sm text-[var(--app-muted)]">暂无会话</div>
      <router-link v-if="auth.isAdmin" class="rounded-lg px-3 py-2 text-sm hover:bg-black/5 dark:hover:bg-white/5" to="/admin/users">
        管理后台
      </router-link>
    </aside>

    <main class="flex min-w-0 flex-1 flex-col">
      <header class="flex h-14 items-center gap-3 border-b border-[var(--app-border)] px-4">
        <el-button class="md:hidden" text :icon="Menu" @click="sidebarOpen = !sidebarOpen" />
        <button class="rounded-lg px-2 py-1 text-sm font-medium hover:bg-black/5 dark:hover:bg-white/5">选择模型</button>
      </header>

      <section class="flex flex-1 items-center justify-center overflow-y-auto px-5">
        <div class="max-w-xl text-center">
          <h1 class="text-3xl font-semibold tracking-tight">今天想写点什么？</h1>
          <p class="mt-3 text-sm leading-6 text-[var(--app-muted)]">
            询问代码、调试思路或实现方案。AI 生成的 Java、Python 和 JavaScript 代码可在沙箱中运行。
          </p>
        </div>
      </section>

      <footer class="mx-auto w-full max-w-3xl px-4 pb-5">
        <div class="flex items-end gap-2 rounded-3xl border border-[var(--app-border)] bg-[var(--app-surface)] p-3 shadow-sm">
          <textarea
            v-model="draft"
            class="max-h-48 min-h-12 flex-1 resize-none bg-transparent px-2 py-2 outline-none"
            placeholder="给 AI 编程助手发送消息"
            rows="1"
          />
          <el-button type="primary" circle :icon="Promotion" :disabled="!draft.trim()" aria-label="发送" />
        </div>
        <p class="mt-2 text-center text-xs text-[var(--app-muted)]">AI 可能会犯错，请检查生成的代码。</p>
      </footer>
    </main>
  </div>
</template>
