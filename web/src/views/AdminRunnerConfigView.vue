<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ArrowLeft, Delete, Plus } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { ApiError } from '@/api/http'
import { runnerConfigApi, type RunnerExecutionConfig, type RunnerLanguage } from '@/api/runnerConfig'

interface LanguageRow {
  id: string
  image: string
  aliasesText: string
  file: string
  command: string
}

const loading = ref(false)
const saving = ref(false)
const fromDatabase = ref(false)
const updatedAt = ref<string>()
const limits = reactive<RunnerExecutionConfig['limits']>({
  executionTimeoutSeconds: 12,
  maxOutputBytes: 1000000,
  maxConcurrent: 2,
  cpuCores: 0.5,
  memoryMb: 256,
  pids: 64,
  tmpfsSizeMb: 64,
  runtime: '',
})
const imagePolicy = ref<RunnerExecutionConfig['imagePolicy']>('check')
const languages = ref<LanguageRow[]>([])
const updatedAtText = computed(() => (updatedAt.value ? new Date(updatedAt.value).toLocaleString() : ''))

async function load() {
  loading.value = true
  try {
    const view = await runnerConfigApi.get()
    Object.assign(limits, view.config.limits)
    imagePolicy.value = view.config.imagePolicy
    languages.value = view.config.languages.map((language) => ({
      id: language.id,
      image: language.image,
      aliasesText: (language.aliases ?? []).join(', '),
      file: language.file ?? '',
      command: language.command,
    }))
    fromDatabase.value = view.fromDatabase
    updatedAt.value = view.updatedAt
  } catch (error) {
    ElMessage.error(error instanceof ApiError ? error.message : '运行配置加载失败')
  } finally {
    loading.value = false
  }
}

function addLanguage() {
  languages.value.push({ id: '', image: '', aliasesText: '', file: '', command: '' })
}

function toPayload(): RunnerExecutionConfig {
  return {
    limits: { ...limits },
    imagePolicy: imagePolicy.value,
    languages: languages.value.map<RunnerLanguage>((row) => ({
      id: row.id.trim(),
      image: row.image.trim(),
      file: row.file.trim(),
      command: row.command.trim(),
      aliases: row.aliasesText.split(',').map((alias) => alias.trim()).filter(Boolean),
    })),
  }
}

async function save() {
  saving.value = true
  try {
    await runnerConfigApi.save(toPayload())
    ElMessage.success('已保存，运行器会在刷新周期内自动生效')
    await load()
  } catch (error) {
    ElMessage.error(error instanceof ApiError ? error.message : '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(load)
</script>

<template>
  <div class="min-h-screen bg-[var(--app-bg)]">
    <header class="border-b border-[var(--app-border)] px-4 py-4 sm:px-6">
      <div class="mx-auto flex max-w-6xl items-center justify-between">
        <div class="flex items-center gap-3">
          <router-link to="/chat"><el-button text :icon="ArrowLeft">返回聊天</el-button></router-link>
          <h1 class="text-xl font-semibold">代码运行配置</h1>
        </div>
        <el-button type="primary" :loading="saving" @click="save">保存</el-button>
      </div>
    </header>

    <main v-loading="loading" class="mx-auto max-w-6xl space-y-6 px-4 py-8 sm:px-6">
      <nav class="flex gap-2 text-sm">
        <router-link class="rounded-lg px-3 py-2 hover:bg-black/5 dark:hover:bg-white/5" to="/admin/users">用户管理</router-link>
        <router-link class="rounded-lg px-3 py-2 hover:bg-black/5 dark:hover:bg-white/5" to="/admin/providers">模型配置</router-link>
        <router-link class="rounded-lg bg-black/5 px-3 py-2 font-medium dark:bg-white/10" to="/admin/runner-config">代码运行</router-link>
      </nav>

      <p class="rounded-xl bg-black/5 px-4 py-3 text-sm text-[var(--app-muted)] dark:bg-white/5">
        保存后写入数据库，代码运行器在刷新周期内自动拉取生效，不需要重启服务。
        当前配置来源：{{ fromDatabase ? '已保存的配置' : '内置默认值（尚未保存过）' }}<span v-if="updatedAtText"> · 更新于 {{ updatedAtText }}</span>。
        断网、只读文件系统、非 root 运行等隔离项固定在运行器代码里，不在这里配置。
      </p>

      <section class="rounded-2xl border border-[var(--app-border)] bg-[var(--app-surface)] p-5">
        <h2 class="font-semibold">执行限制</h2>
        <div class="mt-4 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          <label class="text-sm">单次超时（秒）
            <el-input-number v-model="limits.executionTimeoutSeconds" class="mt-1 w-full" :min="1" :max="3600" />
          </label>
          <label class="text-sm">输出上限（字节）
            <el-input-number v-model="limits.maxOutputBytes" class="mt-1 w-full" :min="1024" :max="16777216" :step="1024" />
          </label>
          <label class="text-sm">同时运行上限
            <el-input-number v-model="limits.maxConcurrent" class="mt-1 w-full" :min="1" :max="64" />
          </label>
          <label class="text-sm">CPU 核数
            <el-input-number v-model="limits.cpuCores" class="mt-1 w-full" :min="0.01" :max="64" :step="0.5" :precision="2" />
          </label>
          <label class="text-sm">内存上限（MB）
            <el-input-number v-model="limits.memoryMb" class="mt-1 w-full" :min="16" :max="65536" />
          </label>
          <label class="text-sm">进程数上限
            <el-input-number v-model="limits.pids" class="mt-1 w-full" :min="1" :max="4096" />
          </label>
          <label class="text-sm">临时目录容量（MB）
            <el-input-number v-model="limits.tmpfsSizeMb" class="mt-1 w-full" :min="1" :max="4096" />
          </label>
          <label class="text-sm">镜像策略
            <el-select v-model="imagePolicy" class="mt-1 w-full">
              <el-option label="check：检查缺失并告警" value="check" />
              <el-option label="pull：启动/变更时自动拉取" value="pull" />
              <el-option label="none：不检查" value="none" />
            </el-select>
          </label>
          <label class="text-sm">容器运行时（留空为默认，填 runsc 启用 gVisor）
            <el-input v-model="limits.runtime" class="mt-1 w-full" placeholder="runsc" />
          </label>
        </div>
      </section>

      <section class="rounded-2xl border border-[var(--app-border)] bg-[var(--app-surface)] p-5">
        <div class="flex items-center justify-between">
          <h2 class="font-semibold">语言表</h2>
          <el-button :icon="Plus" @click="addLanguage">添加语言</el-button>
        </div>
        <p class="mt-2 text-sm text-[var(--app-muted)]">
          命令模板支持 {source}（容器内源码路径）、{file}、{workDir}、{className}（简单类名）、{mainClass}（全限定类名）；
          源码通过环境变量 RUNNER_SOURCE 传入容器。
        </p>
        <div v-for="(row, index) in languages" :key="index" class="mt-4 rounded-xl border border-[var(--app-border)] p-4">
          <div class="flex items-center justify-between">
            <span class="text-sm text-[var(--app-muted)]">语言 {{ index + 1 }}</span>
            <el-button link type="danger" :icon="Delete" @click="languages.splice(index, 1)">删除</el-button>
          </div>
          <div class="mt-3 grid gap-3 sm:grid-cols-2">
            <label class="text-sm">语言名<el-input v-model="row.id" class="mt-1" placeholder="python" /></label>
            <label class="text-sm">别名（逗号分隔）<el-input v-model="row.aliasesText" class="mt-1" placeholder="py" /></label>
            <label class="text-sm">镜像<el-input v-model="row.image" class="mt-1" placeholder="python:3.13-alpine" /></label>
            <label class="text-sm">源码文件名（用到 {source} 时必填）<el-input v-model="row.file" class="mt-1" placeholder="{className}.java" /></label>
          </div>
          <label class="mt-3 block text-sm">命令模板<el-input v-model="row.command" class="mt-1" type="textarea" :rows="2" placeholder="printf %s &quot;$RUNNER_SOURCE&quot; | python -" /></label>
        </div>
        <div v-if="!languages.length" class="mt-4 rounded-xl border border-dashed border-[var(--app-border)] py-8 text-center text-[var(--app-muted)]">至少需要一种语言</div>
      </section>
    </main>
  </div>
</template>
