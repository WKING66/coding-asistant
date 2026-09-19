<script setup lang="ts">
import { ArrowLeft, Plus } from '@element-plus/icons-vue'
</script>

<template>
  <div class="min-h-screen bg-[var(--app-bg)]">
    <header class="border-b border-[var(--app-border)] px-6 py-4">
      <div class="mx-auto flex max-w-6xl items-center justify-between">
        <div class="flex items-center gap-3">
          <router-link to="/chat"><el-button text :icon="ArrowLeft">返回聊天</el-button></router-link>
          <h1 class="text-xl font-semibold">模型配置</h1>
        </div>
        <el-button type="primary" :icon="Plus">添加服务商</el-button>
      </div>
    </header>

    <main class="mx-auto max-w-6xl px-6 py-8">
      <nav class="mb-6 flex gap-2 text-sm">
        <router-link class="rounded-lg px-3 py-2 hover:bg-black/5 dark:hover:bg-white/5" to="/admin/users">用户管理</router-link>
        <router-link class="rounded-lg bg-black/5 px-3 py-2 font-medium dark:bg-white/10" to="/admin/providers">模型配置</router-link>
      </nav>
      <div class="mb-6">
        <h2 class="text-lg font-medium">模型服务商</h2>
        <p class="mt-1 text-sm text-[var(--app-muted)]">配置 OpenAI-compatible 或 Ollama 服务。</p>
      </div>
      <el-table :data="[]" class="w-full">
        <el-table-column prop="name" label="名称" />
        <el-table-column prop="providerType" label="类型" width="180" />
        <el-table-column prop="baseUrl" label="Base URL" />
        <el-table-column prop="enabled" label="状态" width="100" />
        <el-table-column label="操作" width="160" />
        <template #empty>
          <div class="py-14 text-[var(--app-muted)]">尚未配置模型服务商</div>
        </template>
      </el-table>
    </main>
  </div>
</template>
