<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import { ArrowLeft, Edit, Plus } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { ApiError } from '@/api/http'
import { modelsApi, type ModelConfig, type ModelProvider } from '@/api/models'

const providers = ref<ModelProvider[]>([])
const loading = ref(false)
const saving = ref(false)
const testingModelId = ref<number | null>(null)
const providerDialog = ref(false)
const modelDialog = ref(false)
const editingProviderId = ref<number | null>(null)
const editingModelId = ref<number | null>(null)
const modelProviderId = ref(0)
const providerForm = reactive({ name: '', providerType: 'OPENAI_COMPATIBLE' as ModelProvider['providerType'], baseUrl: '', apiKey: '', enabled: true })
const modelForm = reactive({ modelName: '', displayName: '', temperature: 0.7 as number | undefined, maxOutputTokens: 4096 as number | undefined, connectTimeoutSeconds: 10, readTimeoutSeconds: 120, enabled: true, isDefault: false })

async function load() {
  loading.value = true
  try { providers.value = await modelsApi.providers() }
  catch (error) { ElMessage.error(error instanceof ApiError ? error.message : '模型配置加载失败') }
  finally { loading.value = false }
}

function editProvider(provider?: ModelProvider) {
  editingProviderId.value = provider?.id ?? null
  Object.assign(providerForm, provider ? { ...provider, apiKey: '' } : { name: '', providerType: 'OPENAI_COMPATIBLE', baseUrl: '', apiKey: '', enabled: true })
  providerDialog.value = true
}

function editModel(providerId: number, model?: ModelConfig) {
  modelProviderId.value = providerId
  editingModelId.value = model?.id ?? null
  Object.assign(modelForm, model ?? { modelName: '', displayName: '', temperature: 0.7, maxOutputTokens: 4096, connectTimeoutSeconds: 10, readTimeoutSeconds: 120, enabled: true, isDefault: false })
  modelDialog.value = true
}

async function saveProvider() {
  saving.value = true
  try {
    await modelsApi.saveProvider(editingProviderId.value, providerForm)
    providerDialog.value = false
    ElMessage.success('服务商已保存')
    await load()
  } catch (error) { ElMessage.error(error instanceof ApiError ? error.message : '保存失败') }
  finally { saving.value = false }
}

async function saveModel() {
  saving.value = true
  try {
    await modelsApi.saveModel(modelProviderId.value, editingModelId.value, modelForm)
    modelDialog.value = false
    ElMessage.success('模型已保存')
    await load()
  } catch (error) { ElMessage.error(error instanceof ApiError ? error.message : '保存失败') }
  finally { saving.value = false }
}

async function testModel(providerId: number, modelId: number) {
  testingModelId.value = modelId
  try {
    const result = await modelsApi.testModel(providerId, modelId)
    ElMessage.success(`连接成功，耗时 ${result.durationMs} ms，回复：${result.reply}`)
  } catch (error) { ElMessage.error(error instanceof ApiError ? error.message : '连接测试失败') }
  finally { testingModelId.value = null }
}

onMounted(load)
</script>

<template>
  <div class="min-h-screen bg-[var(--app-bg)]">
    <header class="border-b border-[var(--app-border)] px-4 py-4 sm:px-6">
      <div class="mx-auto flex max-w-6xl items-center justify-between">
        <div class="flex items-center gap-3"><router-link to="/chat"><el-button text :icon="ArrowLeft">返回聊天</el-button></router-link><h1 class="text-xl font-semibold">模型配置</h1></div>
        <el-button type="primary" :icon="Plus" @click="editProvider()">添加服务商</el-button>
      </div>
    </header>
    <main v-loading="loading" class="mx-auto max-w-6xl px-4 py-8 sm:px-6">
      <nav class="mb-6 flex gap-2 text-sm">
        <router-link class="rounded-lg px-3 py-2 hover:bg-black/5 dark:hover:bg-white/5" to="/admin/users">用户管理</router-link>
        <router-link class="rounded-lg bg-black/5 px-3 py-2 font-medium dark:bg-white/10" to="/admin/providers">模型配置</router-link>
        <router-link class="rounded-lg px-3 py-2 hover:bg-black/5 dark:hover:bg-white/5" to="/admin/runner-config">代码运行</router-link>
      </nav>
      <div v-if="!providers.length" class="rounded-2xl border border-dashed border-[var(--app-border)] py-16 text-center text-[var(--app-muted)]">尚未配置模型服务商</div>
      <section v-for="provider in providers" :key="provider.id" class="mb-5 rounded-2xl border border-[var(--app-border)] bg-[var(--app-surface)] p-5">
        <div class="flex flex-wrap items-start justify-between gap-3">
          <div><div class="flex items-center gap-2"><h2 class="font-semibold">{{ provider.name }}</h2><el-tag :type="provider.enabled ? 'success' : 'info'">{{ provider.enabled ? '启用' : '停用' }}</el-tag></div><p class="mt-1 text-sm text-[var(--app-muted)]">{{ provider.providerType }} · {{ provider.baseUrl }} · Key {{ provider.apiKeyConfigured ? '已配置' : '未配置' }}</p></div>
          <div class="flex gap-2"><el-button :icon="Edit" @click="editProvider(provider)">编辑</el-button><el-button type="primary" plain :icon="Plus" @click="editModel(provider.id)">添加模型</el-button></div>
        </div>
        <el-table :data="provider.models" class="mt-4 w-full">
          <el-table-column prop="displayName" label="显示名称" /><el-table-column prop="modelName" label="模型标识" />
          <el-table-column label="状态" width="150"><template #default="{ row }"><el-tag :type="row.enabled ? 'success' : 'info'">{{ row.enabled ? '启用' : '停用' }}</el-tag><el-tag v-if="row.isDefault" class="ml-1">默认</el-tag></template></el-table-column>
          <el-table-column label="操作" width="150"><template #default="{ row }"><el-button link type="primary" @click="editModel(provider.id, row)">编辑</el-button><el-button link :loading="testingModelId === row.id" @click="testModel(provider.id, row.id)">测试</el-button></template></el-table-column>
        </el-table>
      </section>
    </main>

    <el-dialog v-model="providerDialog" :title="editingProviderId ? '编辑服务商' : '添加服务商'" width="min(92vw, 520px)">
      <el-form label-position="top">
        <el-form-item label="名称"><el-input v-model="providerForm.name" /></el-form-item>
        <el-form-item label="类型"><el-select v-model="providerForm.providerType" class="w-full"><el-option label="OpenAI-compatible" value="OPENAI_COMPATIBLE" /><el-option label="Ollama" value="OLLAMA" /></el-select></el-form-item>
        <el-form-item label="Base URL"><el-input v-model="providerForm.baseUrl" placeholder="https://api.example.com/v1" /></el-form-item>
        <el-form-item label="API Key"><el-input v-model="providerForm.apiKey" type="password" show-password :placeholder="editingProviderId ? '留空表示不修改' : 'Ollama 可留空'" /></el-form-item>
        <el-switch v-model="providerForm.enabled" active-text="启用" />
      </el-form>
      <template #footer><el-button @click="providerDialog = false">取消</el-button><el-button type="primary" :loading="saving" @click="saveProvider">保存</el-button></template>
    </el-dialog>

    <el-dialog v-model="modelDialog" :title="editingModelId ? '编辑模型' : '添加模型'" width="min(92vw, 560px)">
      <el-form label-position="top">
        <div class="grid gap-3 sm:grid-cols-2"><el-form-item label="模型标识"><el-input v-model="modelForm.modelName" /></el-form-item><el-form-item label="显示名称"><el-input v-model="modelForm.displayName" /></el-form-item></div>
        <div class="grid gap-3 sm:grid-cols-2"><el-form-item label="温度"><el-input-number v-model="modelForm.temperature" :min="0" :max="2" :step="0.1" /></el-form-item><el-form-item label="最大输出 Token"><el-input-number v-model="modelForm.maxOutputTokens" :min="1" /></el-form-item></div>
        <div class="grid gap-3 sm:grid-cols-2"><el-form-item label="连接超时（秒）"><el-input-number v-model="modelForm.connectTimeoutSeconds" :min="1" :max="300" /></el-form-item><el-form-item label="读取超时（秒）"><el-input-number v-model="modelForm.readTimeoutSeconds" :min="1" :max="1800" /></el-form-item></div>
        <div class="flex gap-6"><el-switch v-model="modelForm.enabled" active-text="启用" /><el-switch v-model="modelForm.isDefault" active-text="设为默认" /></div>
      </el-form>
      <template #footer><el-button @click="modelDialog = false">取消</el-button><el-button type="primary" :loading="saving" @click="saveModel">保存</el-button></template>
    </el-dialog>
  </div>
</template>
