<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { Close, EditPen, Menu, Promotion } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'
import hljs from 'highlight.js/lib/core'
import java from 'highlight.js/lib/languages/java'
import python from 'highlight.js/lib/languages/python'
import javascript from 'highlight.js/lib/languages/javascript'
import 'highlight.js/styles/github-dark.css'
import { ApiError } from '@/api/http'
import { chatApi, type ChatMessage, type ConversationSummary } from '@/api/chat'
import { modelsApi, type AvailableModel } from '@/api/models'
import { useAuthStore } from '@/stores/auth'

hljs.registerLanguage('java', java)
hljs.registerLanguage('python', python)
hljs.registerLanguage('javascript', javascript)
hljs.registerLanguage('js', javascript)

// 仅注册首版允许展示和运行的三种语言；渲染结果必须再经过 DOMPurify。
const escapeHtml = new MarkdownIt().utils.escapeHtml
const markdown: MarkdownIt = new MarkdownIt({
  breaks: true,
  linkify: true,
  highlight: (code, language) => language && hljs.getLanguage(language)
    ? hljs.highlight(code, { language }).value
    : escapeHtml(code),
})
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const draft = ref('')
const sidebarOpen = ref(false)
const conversations = ref<ConversationSummary[]>([])
const messages = ref<ChatMessage[]>([])
const models = ref<AvailableModel[]>([])
const selectedModelId = ref<number>()
const currentConversationId = ref<number>()
const generating = ref(false)
const messageArea = ref<HTMLElement>()
let abortController: AbortController | undefined

const selectedModel = computed(() => models.value.find((model) => model.id === selectedModelId.value))
const render = (content: string) => DOMPurify.sanitize(markdown.render(content))

async function loadConversations() {
  conversations.value = await chatApi.conversations()
}

async function loadConversation(id?: number) {
  currentConversationId.value = id
  if (!id) {
    messages.value = []
    return
  }
  const conversation = await chatApi.conversation(id)
  messages.value = conversation.messages
  selectedModelId.value = conversation.modelId
  await scrollToBottom()
}

async function initialize() {
  try {
    const [availableModels] = await Promise.all([modelsApi.available(), loadConversations()])
    models.value = availableModels
    selectedModelId.value = availableModels.find((model) => model.isDefault)?.id ?? availableModels[0]?.id
    await loadConversation(Number(route.params.conversationId) || undefined)
  } catch (error) {
    ElMessage.error(error instanceof ApiError ? error.message : '聊天数据加载失败')
  }
}

async function send() {
  const content = draft.value.trim()
  if (!content || !selectedModelId.value || generating.value) return
  draft.value = ''
  messages.value.push({ role: 'USER', content, status: 'COMPLETED' })
  const assistant: ChatMessage = { role: 'ASSISTANT', content: '', status: 'GENERATING' }
  messages.value.push(assistant)
  generating.value = true
  abortController = new AbortController()
  await scrollToBottom()

  try {
    await chatApi.stream({ conversationId: currentConversationId.value, modelId: selectedModelId.value, content },
      (event, data) => {
        // meta 建立本地消息与数据库记录的对应关系，delta 只追加服务端返回的原始增量。
        if (event === 'meta') {
          currentConversationId.value = data.conversationId
          assistant.id = data.assistantMessageId
        } else if (event === 'delta') {
          assistant.content += data.content ?? ''
          void scrollToBottom()
        } else if (event === 'done') {
          assistant.status = 'COMPLETED'
        } else if (event === 'error') {
          assistant.status = 'FAILED'
          assistant.errorMessage = data.message
        }
      }, abortController.signal)
    if (currentConversationId.value) await router.replace(`/chat/${currentConversationId.value}`)
    await loadConversations()
  } catch (error) {
    if (abortController.signal.aborted) assistant.status = 'CANCELLED'
    else {
      assistant.status = 'FAILED'
      assistant.errorMessage = error instanceof Error ? error.message : '生成失败'
    }
  } finally {
    generating.value = false
    abortController = undefined
  }
}

function stop() {
  abortController?.abort()
}

async function newConversation() {
  if (generating.value) stop()
  await router.push('/chat')
}

async function scrollToBottom() {
  await nextTick()
  messageArea.value?.scrollTo({ top: messageArea.value.scrollHeight })
}

watch(() => route.params.conversationId, (value) => {
  const id = Number(value) || undefined
  if (id !== currentConversationId.value) void loadConversation(id)
})
onMounted(initialize)
</script>

<template>
  <div class="flex h-screen overflow-hidden bg-[var(--app-bg)]">
    <aside class="fixed inset-y-0 left-0 z-20 flex w-72 flex-col border-r border-[var(--app-border)] bg-[var(--app-sidebar)] p-3 transition-transform md:static md:translate-x-0" :class="sidebarOpen ? 'translate-x-0' : '-translate-x-full'">
      <button class="flex items-center gap-3 rounded-xl border border-[var(--app-border)] px-3 py-2.5 text-left hover:bg-black/5 dark:hover:bg-white/5" @click="newConversation">
        <el-icon><EditPen /></el-icon><span class="text-sm font-medium">新建对话</span>
      </button>
      <div class="mt-6 px-2 text-xs font-medium text-[var(--app-muted)]">最近对话</div>
      <div class="mt-2 flex-1 space-y-1 overflow-y-auto">
        <button v-for="conversation in conversations" :key="conversation.id" class="block w-full truncate rounded-lg px-3 py-2 text-left text-sm hover:bg-black/5 dark:hover:bg-white/5" :class="conversation.id === currentConversationId ? 'bg-black/5 dark:bg-white/10' : ''" @click="router.push(`/chat/${conversation.id}`)">
          {{ conversation.title }}
        </button>
        <div v-if="!conversations.length" class="py-10 text-center text-sm text-[var(--app-muted)]">暂无会话</div>
      </div>
      <router-link v-if="auth.isAdmin" class="rounded-lg px-3 py-2 text-sm hover:bg-black/5 dark:hover:bg-white/5" to="/admin/users">管理后台</router-link>
    </aside>

    <main class="flex min-w-0 flex-1 flex-col">
      <header class="flex h-14 items-center gap-3 border-b border-[var(--app-border)] px-4">
        <el-button class="md:hidden" text :icon="Menu" @click="sidebarOpen = !sidebarOpen" />
        <el-select v-model="selectedModelId" class="w-64" :placeholder="models.length ? '选择模型' : '暂无可用模型'" :disabled="generating">
          <el-option v-for="model in models" :key="model.id" :value="model.id" :label="`${model.displayName} · ${model.providerName}`" />
        </el-select>
      </header>

      <section ref="messageArea" class="flex-1 overflow-y-auto px-5 py-8">
        <div v-if="!messages.length" class="mx-auto mt-[18vh] max-w-xl text-center">
          <h1 class="text-3xl font-semibold tracking-tight">今天想写点什么？</h1>
          <p class="mt-3 text-sm leading-6 text-[var(--app-muted)]">询问代码、调试思路或实现方案。AI 输出将实时显示。</p>
        </div>
        <div v-else class="mx-auto max-w-3xl space-y-7">
          <article v-for="(message, index) in messages" :key="message.id ?? index" :class="message.role === 'USER' ? 'flex justify-end' : ''">
            <div v-if="message.role === 'USER'" class="max-w-[85%] whitespace-pre-wrap rounded-3xl bg-black/5 px-4 py-3 text-sm dark:bg-white/10">{{ message.content }}</div>
            <div v-else class="min-w-0 w-full">
              <div v-if="message.content" class="prose prose-sm max-w-none dark:prose-invert" v-html="render(message.content)" />
              <span v-else-if="message.status === 'GENERATING'" class="text-sm text-[var(--app-muted)]">正在思考…</span>
              <p v-if="message.status === 'FAILED'" class="mt-2 text-sm text-red-500">{{ message.errorMessage || '生成失败' }}</p>
              <p v-if="message.status === 'CANCELLED'" class="mt-2 text-xs text-[var(--app-muted)]">已停止生成</p>
            </div>
          </article>
        </div>
      </section>

      <footer class="mx-auto w-full max-w-3xl px-4 pb-5">
        <div class="flex items-end gap-2 rounded-3xl border border-[var(--app-border)] bg-[var(--app-surface)] p-3 shadow-sm">
          <textarea v-model="draft" class="max-h-48 min-h-12 flex-1 resize-none bg-transparent px-2 py-2 outline-none" placeholder="给 AI 编程助手发送消息" rows="1" @keydown.enter.exact.prevent="send" />
          <el-button v-if="generating" circle :icon="Close" aria-label="停止生成" @click="stop" />
          <el-button v-else type="primary" circle :icon="Promotion" :disabled="!draft.trim() || !selectedModel" aria-label="发送" @click="send" />
        </div>
        <p class="mt-2 text-center text-xs text-[var(--app-muted)]">AI 可能会犯错，请检查生成的代码。</p>
      </footer>
    </main>
  </div>
</template>

<style scoped>
:deep(.prose pre) { overflow-x: auto; border-radius: 0.75rem; padding: 1rem; background: #0d1117; color: #e6edf3; }
:deep(.prose code:not(pre code)) { border-radius: 0.3rem; background: color-mix(in srgb, currentColor 9%, transparent); padding: 0.15rem 0.35rem; }
:deep(.prose p) { margin: 0.7rem 0; line-height: 1.75; }
</style>
