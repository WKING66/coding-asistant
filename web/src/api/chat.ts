import { request } from './http'
import { postEventStream } from './stream'

export interface ConversationSummary {
  id: number
  modelId: number
  title: string
  updatedAt: string
}

export interface ChatMessage {
  id?: number
  role: 'USER' | 'ASSISTANT'
  content: string
  status: 'GENERATING' | 'COMPLETED' | 'FAILED' | 'CANCELLED'
  errorMessage?: string
  createdAt?: string
}

export interface ConversationDetail {
  id: number
  modelId: number
  title: string
  messages: ChatMessage[]
}

export interface ChatStreamEvent {
  conversationId?: number
  userMessageId?: number
  assistantMessageId?: number
  messageId?: number
  model?: string
  content?: string
  message?: string
}

// 组件只消费具名事件，鉴权、请求和分块 SSE 解析统一留在 API 层。
export const chatApi = {
  conversations: () => request<ConversationSummary[]>('/conversations'),
  conversation: (id: number) => request<ConversationDetail>(`/conversations/${id}`),
  stream: (
    input: { conversationId?: number; modelId: number; content: string },
    onEvent: (name: string, data: ChatStreamEvent) => void,
    signal: AbortSignal,
  ) => postEventStream('/conversations/stream', input, {
    onEvent: (event) => onEvent(event.event || 'message', JSON.parse(event.data) as ChatStreamEvent),
  }, signal),
}
