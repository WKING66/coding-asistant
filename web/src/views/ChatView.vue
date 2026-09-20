<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowDown, Close, Delete, Edit, EditPen, Key, Menu, Promotion, RefreshRight, Setting, SwitchButton } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import MarkdownIt from 'markdown-it'
import DOMPurify from 'dompurify'
import hljs from 'highlight.js/lib/core'
import java from 'highlight.js/lib/languages/java'
import python from 'highlight.js/lib/languages/python'
import javascript from 'highlight.js/lib/languages/javascript'
import 'highlight.js/styles/github-dark.css'
import { ApiError } from '@/api/http'
import { chatApi, type ChatMessage, type ConversationSummary } from '@/api/chat'
import { executionsApi, type CodeExecutionResult } from '@/api/executions'
import { modelsApi, type AvailableModel } from '@/api/models'
import { useAuthStore } from '@/stores/auth'
import { createSmoothTextWriter } from '@/utils/smoothText'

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
const defaultFence = markdown.renderer.rules.fence!
markdown.renderer.rules.fence = (tokens, index, options, env, renderer) => {
  const language = (tokens[index].info.trim().split(/\s+/)[0] || 'text').toLowerCase()
  const canRun = ['java', 'python', 'javascript', 'js'].includes(language)
  const state = env as { codeBlockIndex?: number }
  const codeBlockIndex = state.codeBlockIndex ?? 0
  state.codeBlockIndex = codeBlockIndex + 1
  // 工具栏不嵌入代码内容，复制时再从清洗后的 code 节点读取纯文本。
  const runButton = canRun ? '<button type="button" data-code-action="run">运行</button>' : ''
  return `<div class="code-block" data-code-index="${codeBlockIndex}"><div class="code-toolbar"><span>${escapeHtml(language)}</span><div><button type="button" data-code-action="copy">复制</button>${runButton}</div></div>${defaultFence(tokens, index, options, env, renderer)}</div>`
}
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
const accountOpen = ref(false)
const loggingOut = ref(false)
const autoFollow = ref(true)
const executionResults = ref<Record<string, CodeExecutionResult>>({})
const messageArea = ref<HTMLElement>()
let abortController: AbortController | undefined

const selectedModel = computed(() => models.value.find((model) => model.id === selectedModelId.value))
const render = (content: string) => DOMPurify.sanitize(markdown.render(content, { codeBlockIndex: 0 }))

async function handleMessageClick(event: MouseEvent) {
  const button = (event.target as Element).closest<HTMLButtonElement>('[data-code-action]')
  if (!button) return
  if (button.dataset.codeAction === 'run') {
    const block = button.closest<HTMLElement>('.code-block')
    const article = button.closest<HTMLElement>('[data-message-id]')
    const messageId = Number(article?.dataset.messageId)
    const codeBlockIndex = Number(block?.dataset.codeIndex)
    if (!messageId || !Number.isInteger(codeBlockIndex)) return
    if (messages.value.find((message) => message.id === messageId)?.status !== 'COMPLETED') {
      ElMessage.warning('请等待当前回复生成完成')
      return
    }
    const key = `${messageId}:${codeBlockIndex}`
    if (executionResults.value[key]?.status === 'RUNNING') return
    executionResults.value[key] = { messageId, codeBlockIndex, status: 'RUNNING', timedOut: false }
    try {
      executionResults.value[key] = await executionsApi.execute(messageId, codeBlockIndex)
    } catch (error) {
      executionResults.value[key] = {
        messageId,
        codeBlockIndex,
        status: 'FAILED',
        timedOut: false,
        stderr: error instanceof Error ? error.message : '运行失败',
      }
    }
    return
  }
  const code = button.closest('.code-block')?.querySelector('code')?.textContent
  if (!code) return
  try {
    await navigator.clipboard.writeText(code)
    ElMessage.success('代码已复制')
  } catch {
    ElMessage.error('复制失败，请检查浏览器剪贴板权限')
  }
}

async function loadConversations() {
  conversations.value = await chatApi.conversations()
}

async function loadConversation(id?: number) {
  currentConversationId.value = id
  executionResults.value = {}
  if (!id) {
    messages.value = []
    return
  }
  const [conversation, executions] = await Promise.all([
    chatApi.conversation(id),
    executionsApi.conversation(id),
  ])
  messages.value = conversation.messages
  // 同一代码块可多次运行，会话页刷新后展示最新一次结果。
  executionResults.value = Object.fromEntries(executions.map((execution) => [
    `${execution.messageId}:${execution.codeBlockIndex}`,
    execution,
  ]))
  selectedModelId.value = conversation.modelId
  await scrollToBottom()
}

function executionsFor(messageId?: number) {
  if (!messageId) return []
  return Object.values(executionResults.value).filter((result) => result.messageId === messageId)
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

async function consumeReply(
  assistant: ChatMessage,
  start: (onEvent: Parameters<typeof chatApi.stream>[1], signal: AbortSignal) => Promise<void>,
): Promise<boolean> {
  generating.value = true
  const controller = new AbortController()
  abortController = controller
  let receivedMeta = false
  let terminalStatus: ChatMessage['status'] | undefined
  let terminalError: string | undefined
  const writer = createSmoothTextWriter((content) => {
    assistant.content += content
    void scrollToBottom()
  })
  await scrollToBottom(true)

  try {
    await start((event, data) => {
        // meta 建立本地消息与数据库记录的对应关系，delta 只追加服务端返回的原始增量。
        if (event === 'meta') {
          receivedMeta = true
          currentConversationId.value = data.conversationId
          assistant.id = data.assistantMessageId
        } else if (event === 'delta') {
          writer.append(data.content ?? '')
        } else if (event === 'done') {
          terminalStatus = 'COMPLETED'
        } else if (event === 'error') {
          terminalStatus = 'FAILED'
          terminalError = data.message
        }
      }, controller.signal)
    await writer.flush()
    terminalStatus ??= 'FAILED'
    terminalError ??= terminalStatus === 'FAILED' ? '连接提前结束，请重试' : undefined
    if (currentConversationId.value) await router.replace(`/chat/${currentConversationId.value}`)
    await loadConversations()
  } catch (error) {
    terminalStatus = controller.signal.aborted ? 'CANCELLED' : 'FAILED'
    if (terminalStatus === 'FAILED') terminalError = error instanceof Error ? error.message : '生成失败'
  } finally {
    await writer.flush()
    assistant.status = terminalStatus ?? 'FAILED'
    assistant.errorMessage = terminalError
    await scrollToBottom()
    generating.value = false
    abortController = undefined
  }
  return receivedMeta
}

async function send() {
  const content = draft.value.trim()
  const modelId = selectedModelId.value
  if (!content || !modelId || generating.value) return
  draft.value = ''
  messages.value.push({ role: 'USER', content, status: 'COMPLETED' })
  messages.value.push({ role: 'ASSISTANT', content: '', status: 'GENERATING' })
  // 必须使用数组返回的响应式代理；继续修改 push 前的原始对象会导致内容结束时才一次性重绘。
  const assistant = messages.value[messages.value.length - 1]
  autoFollow.value = true
  await scrollToBottom(true)
  await consumeReply(assistant, (onEvent, signal) => chatApi.stream({
    conversationId: currentConversationId.value,
    modelId,
    content,
  }, onEvent, signal))
}

async function regenerate() {
  const conversationId = currentConversationId.value
  const assistant = messages.value.at(-1)
  if (!conversationId || !assistant || assistant.role !== 'ASSISTANT' || generating.value) return
  const previous = { content: assistant.content, status: assistant.status, errorMessage: assistant.errorMessage }
  assistant.content = ''
  assistant.status = 'GENERATING'
  assistant.errorMessage = undefined
  const started = await consumeReply(assistant, (onEvent, signal) => chatApi.regenerate(conversationId, onEvent, signal))
  // 服务端未发出 meta 说明原回复尚未被覆盖，前端同步恢复原显示。
  if (!started) Object.assign(assistant, previous)
}

async function renameConversation(conversation: ConversationSummary) {
  try {
    const { value } = await ElMessageBox.prompt('请输入新标题', '重命名会话', {
      inputValue: conversation.title,
      inputValidator: (value) => value.trim().length > 0 && value.length <= 255 || '标题长度应为 1–255 个字符',
    })
    await chatApi.rename(conversation.id, value.trim())
    await loadConversations()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error instanceof Error ? error.message : '重命名失败')
  }
}

async function deleteConversation(conversation: ConversationSummary) {
  try {
    await ElMessageBox.confirm(`确定删除“${conversation.title}”及其全部消息吗？`, '删除会话', { type: 'warning' })
    await chatApi.remove(conversation.id)
    if (conversation.id === currentConversationId.value) await router.push('/chat')
    await loadConversations()
  } catch (error) {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error instanceof Error ? error.message : '删除失败')
  }
}

function stop() {
  abortController?.abort()
}

async function logout() {
  if (loggingOut.value) return
  loggingOut.value = true
  try {
    await auth.logout()
    ElMessage.success('已退出登录')
    await router.replace('/login')
  } finally {
    loggingOut.value = false
  }
}

async function openPasswordPage() {
  accountOpen.value = false
  await router.push('/change-password')
}

async function newConversation() {
  if (generating.value) stop()
  sidebarOpen.value = false
  await router.push('/chat')
}

async function selectConversation(id: number) {
  sidebarOpen.value = false
  await router.push(`/chat/${id}`)
}

function handleMessageScroll() {
  const element = messageArea.value
  if (!element) return
  // 内容增长也会触发 scroll；这里只恢复跟随，不把程序滚动误判成用户向上浏览。
  if (element.scrollHeight - element.scrollTop - element.clientHeight < 120) autoFollow.value = true
}

function pauseAutoFollow(event: WheelEvent) {
  if (event.deltaY < 0) autoFollow.value = false
}

async function scrollToBottom(force = false) {
  if (!force && !autoFollow.value) return
  await nextTick()
  const element = messageArea.value
  if (!element) return
  element.scrollTop = element.scrollHeight
  autoFollow.value = true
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
        <div v-for="conversation in conversations" :key="conversation.id" class="group flex items-center rounded-lg hover:bg-black/5 dark:hover:bg-white/5" :class="conversation.id === currentConversationId ? 'bg-black/5 dark:bg-white/10' : ''">
          <button class="min-w-0 flex-1 truncate px-3 py-2 text-left text-sm" @click="selectConversation(conversation.id)">{{ conversation.title }}</button>
          <el-button class="md:invisible md:group-hover:visible" text size="small" :icon="Edit" aria-label="重命名会话" @click.stop="renameConversation(conversation)" />
          <el-button class="!ml-0 md:invisible md:group-hover:visible" text size="small" :icon="Delete" aria-label="删除会话" @click.stop="deleteConversation(conversation)" />
        </div>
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
        <button class="ml-auto flex min-w-0 items-center gap-2 rounded-xl px-2 py-1.5 text-left hover:bg-black/5 dark:hover:bg-white/5" aria-label="打开用户中心" @click="accountOpen = true">
          <span class="grid h-8 w-8 shrink-0 place-items-center rounded-full bg-zinc-900 text-xs font-semibold text-white dark:bg-zinc-100 dark:text-zinc-900">{{ auth.user?.email?.charAt(0).toUpperCase() || 'U' }}</span>
          <span class="hidden max-w-44 truncate text-sm sm:block">{{ auth.user?.email }}</span>
        </button>
      </header>

      <div class="relative min-h-0 flex-1">
        <section ref="messageArea" class="h-full overflow-y-auto px-5 py-8" @click="handleMessageClick" @scroll.passive="handleMessageScroll" @wheel.passive="pauseAutoFollow" @touchstart.passive="autoFollow = false">
          <div v-if="!messages.length" class="mx-auto mt-[18vh] max-w-xl text-center">
            <div class="mx-auto mb-5 grid h-12 w-12 place-items-center rounded-2xl bg-zinc-900 font-mono text-white shadow-sm dark:bg-white dark:text-zinc-900">&gt;_</div>
            <h1 class="text-3xl font-semibold tracking-tight">今天想写点什么？</h1>
            <p class="mt-3 text-sm leading-6 text-[var(--app-muted)]">询问代码、调试思路或实现方案。AI 输出将实时显示。</p>
          </div>
          <div v-else class="mx-auto max-w-3xl space-y-7 pb-3">
            <article v-for="(message, index) in messages" :key="message.id ?? index" :data-message-id="message.id" :class="message.role === 'USER' ? 'flex justify-end' : ''">
              <div v-if="message.role === 'USER'" class="max-w-[85%] whitespace-pre-wrap rounded-3xl bg-black/5 px-4 py-3 text-sm leading-6 dark:bg-white/10">{{ message.content }}</div>
              <div v-else class="min-w-0 w-full">
                <div v-if="message.content && message.status === 'GENERATING'" class="prose streaming-markdown max-w-none" v-html="render(message.content)" />
                <div v-else-if="message.content" class="prose prose-sm max-w-none dark:prose-invert" v-html="render(message.content)" />
              <div v-for="execution in executionsFor(message.id)" :key="execution.codeBlockIndex" class="mt-3 overflow-hidden rounded-xl border border-[var(--app-border)] bg-[var(--app-surface)] text-xs">
                <div class="flex items-center justify-between border-b border-[var(--app-border)] px-3 py-2">
                  <span>代码块 {{ execution.codeBlockIndex + 1 }} · {{ execution.language || '准备运行' }}</span>
                  <span :class="execution.status === 'SUCCEEDED' ? 'text-green-600' : execution.status === 'RUNNING' ? 'text-[var(--app-muted)]' : 'text-red-500'">
                    {{ execution.status === 'RUNNING' ? '运行中…' : execution.status }}<template v-if="execution.durationMs != null"> · {{ execution.durationMs }}ms</template>
                  </span>
                </div>
                <pre v-if="execution.stdout" class="max-h-72 overflow-auto whitespace-pre-wrap p-3 text-green-700 dark:text-green-300">{{ execution.stdout }}</pre>
                <pre v-if="execution.stderr" class="max-h-72 overflow-auto whitespace-pre-wrap border-t border-[var(--app-border)] p-3 text-red-600 dark:text-red-300">{{ execution.stderr }}</pre>
                <div v-if="execution.status === 'SUCCEEDED' && !execution.stdout && !execution.stderr" class="p-3 text-[var(--app-muted)]">运行完成，无输出</div>
              </div>
              <span v-if="!message.content && message.status === 'GENERATING'" class="text-sm text-[var(--app-muted)]">正在思考…</span>
              <p v-if="message.status === 'FAILED'" class="mt-2 text-sm text-red-500">{{ message.errorMessage || '生成失败' }}</p>
              <p v-if="message.status === 'CANCELLED'" class="mt-2 text-xs text-[var(--app-muted)]">已停止生成</p>
              <el-button v-if="index === messages.length - 1 && message.status !== 'GENERATING'" class="mt-2" text size="small" :icon="RefreshRight" :disabled="generating" @click="regenerate">重新生成</el-button>
              </div>
            </article>
          </div>
        </section>
        <el-button v-if="!autoFollow" class="!absolute bottom-4 left-1/2 !-translate-x-1/2 shadow-md" round :icon="ArrowDown" @click="scrollToBottom(true)">回到底部</el-button>
      </div>

      <footer class="mx-auto w-full max-w-3xl px-4 pb-5">
        <div class="flex items-end gap-2 rounded-3xl border border-[var(--app-border)] bg-[var(--app-surface)] p-3 shadow-sm">
          <textarea v-model="draft" class="max-h-48 min-h-12 flex-1 resize-none bg-transparent px-2 py-2 outline-none" placeholder="给 AI 编程助手发送消息" rows="1" @keydown.enter.exact.prevent="send" />
          <el-button v-if="generating" circle :icon="Close" aria-label="停止生成" @click="stop" />
          <el-button v-else type="primary" circle :icon="Promotion" :disabled="!draft.trim() || !selectedModel" aria-label="发送" @click="send" />
        </div>
        <p class="mt-2 text-center text-xs text-[var(--app-muted)]">AI 可能会犯错，请检查生成的代码。</p>
      </footer>
    </main>

    <el-drawer v-model="accountOpen" title="用户中心" size="min(92vw, 380px)">
      <div class="flex h-full flex-col">
        <div class="rounded-2xl border border-[var(--app-border)] bg-black/[0.025] p-5 dark:bg-white/5">
          <div class="grid h-14 w-14 place-items-center rounded-full bg-zinc-900 text-lg font-semibold text-white dark:bg-white dark:text-zinc-900">{{ auth.user?.email?.charAt(0).toUpperCase() || 'U' }}</div>
          <p class="mt-4 break-all font-medium">{{ auth.user?.email }}</p>
          <div class="mt-3 flex gap-2 text-xs">
            <span class="rounded-full bg-blue-500/10 px-2.5 py-1 text-blue-600 dark:text-blue-300">{{ auth.isAdmin ? '管理员' : '普通用户' }}</span>
            <span class="rounded-full bg-black/5 px-2.5 py-1 text-[var(--app-muted)] dark:bg-white/10">ID {{ auth.user?.id }}</span>
          </div>
        </div>

        <div class="mt-6 space-y-2">
          <button class="flex w-full items-center gap-3 rounded-xl px-3 py-3 text-left text-sm hover:bg-black/5 dark:hover:bg-white/5" @click="openPasswordPage"><el-icon><Key /></el-icon>修改密码</button>
          <router-link v-if="auth.isAdmin" class="flex items-center gap-3 rounded-xl px-3 py-3 text-sm hover:bg-black/5 dark:hover:bg-white/5" to="/admin/users" @click="accountOpen = false"><el-icon><Setting /></el-icon>管理后台</router-link>
        </div>

        <button class="mt-auto flex w-full items-center justify-center gap-2 rounded-xl border border-red-200 px-4 py-3 text-sm text-red-600 hover:bg-red-50 disabled:opacity-60 dark:border-red-900 dark:hover:bg-red-950/30" :disabled="loggingOut" @click="logout">
          <el-icon><SwitchButton /></el-icon>{{ loggingOut ? '正在退出…' : '退出登录' }}
        </button>
      </div>
    </el-drawer>
  </div>
</template>

<style scoped>
:deep(.prose) { color: var(--app-text); font-size: 0.9375rem; line-height: 1.75; overflow-wrap: anywhere; }
:deep(.prose > :first-child) { margin-top: 0; }
:deep(.prose > :last-child) { margin-bottom: 0; }
:deep(.prose h1), :deep(.prose h2), :deep(.prose h3), :deep(.prose h4) { margin: 1.65rem 0 0.7rem; color: var(--app-text); font-weight: 650; line-height: 1.35; letter-spacing: -0.015em; }
:deep(.prose h1) { padding-bottom: 0.55rem; border-bottom: 1px solid var(--app-border); font-size: 1.45rem; }
:deep(.prose h2) { font-size: 1.2rem; }
:deep(.prose h3) { font-size: 1.05rem; }
:deep(.prose h4) { font-size: 0.95rem; }
:deep(.prose p) { margin: 0.8rem 0; }
:deep(.prose strong) { color: var(--app-text); font-weight: 650; }
:deep(.prose a) { color: var(--app-accent); text-decoration: underline; text-decoration-color: color-mix(in srgb, var(--app-accent) 35%, transparent); text-underline-offset: 0.2em; }
:deep(.prose a:hover) { text-decoration-color: currentColor; }
:deep(.prose ul), :deep(.prose ol) { margin: 0.8rem 0; padding-left: 1.55rem; }
:deep(.prose ul) { list-style: disc; }
:deep(.prose ol) { list-style: decimal; }
:deep(.prose li) { margin: 0.3rem 0; padding-left: 0.15rem; }
:deep(.prose li::marker) { color: var(--app-muted); }
:deep(.prose blockquote) { margin: 1rem 0; border-left: 3px solid var(--app-accent); border-radius: 0 0.5rem 0.5rem 0; background: color-mix(in srgb, var(--app-accent) 6%, transparent); padding: 0.65rem 1rem; color: var(--app-muted); }
:deep(.prose blockquote p) { margin: 0; }
:deep(.prose hr) { margin: 1.6rem 0; border: 0; border-top: 1px solid var(--app-border); }
:deep(.prose table) { display: block; width: 100%; margin: 1rem 0; overflow-x: auto; border-spacing: 0; border-collapse: collapse; font-size: 0.875rem; }
:deep(.prose th), :deep(.prose td) { min-width: 8rem; border: 1px solid var(--app-border); padding: 0.55rem 0.75rem; text-align: left; }
:deep(.prose th) { background: color-mix(in srgb, var(--app-text) 5%, transparent); font-weight: 650; }
:deep(.prose tr:nth-child(even) td) { background: color-mix(in srgb, var(--app-text) 2.5%, transparent); }
:deep(.prose pre) { overflow-x: auto; padding: 1rem; background: #0d1117; color: #e6edf3; font-size: 0.82rem; line-height: 1.65; tab-size: 2; }
:deep(.prose .code-block) { margin: 1rem 0; overflow: hidden; border: 1px solid #27272a; border-radius: 0.8rem; background: #0d1117; box-shadow: 0 8px 24px rgb(0 0 0 / 8%); }
:deep(.prose .code-block pre) { margin: 0; border-radius: 0; }
:deep(.prose .code-toolbar) { display: flex; align-items: center; justify-content: space-between; border-bottom: 1px solid #27272a; padding: 0.5rem 0.75rem; background: #18181b; color: #a1a1aa; font-size: 0.72rem; }
:deep(.prose .code-toolbar > span) { font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace; text-transform: lowercase; }
:deep(.prose .code-toolbar button) { margin-left: 0.35rem; border-radius: 0.35rem; padding: 0.2rem 0.5rem; color: #d4d4d8; transition: background-color 0.15s, color 0.15s; }
:deep(.prose .code-toolbar button:hover) { background: #3f3f46; color: white; }
:deep(.prose code:not(pre code)) { border: 1px solid color-mix(in srgb, var(--app-text) 10%, transparent); border-radius: 0.35rem; background: color-mix(in srgb, var(--app-text) 6%, transparent); padding: 0.12rem 0.35rem; color: color-mix(in srgb, var(--app-text) 86%, var(--app-accent)); font-size: 0.87em; }
.streaming-markdown :deep(> :last-child)::after { display: inline-block; width: 0.5rem; height: 1.05rem; margin-left: 0.15rem; vertical-align: -0.15rem; border-radius: 0.15rem; background: var(--app-accent); animation: blink 0.8s steps(2, start) infinite; content: ''; }
@keyframes blink { 50% { opacity: 0; } }
</style>
