import { request } from './http'

export interface CodeExecutionResult {
  id?: number
  messageId: number
  codeBlockIndex: number
  language?: 'java' | 'python' | 'javascript'
  status: 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'TIMED_OUT'
  stdout?: string
  stderr?: string
  exitCode?: number
  durationMs?: number
  timedOut: boolean
  createdAt?: string
  finishedAt?: string
}

export const executionsApi = {
  execute: (messageId: number, codeBlockIndex: number) => request<CodeExecutionResult>('/code-executions', {
    method: 'POST',
    body: JSON.stringify({ messageId, codeBlockIndex }),
  }),
  get: (id: number) => request<CodeExecutionResult>(`/code-executions/${id}`),
  conversation: (conversationId: number) => request<CodeExecutionResult[]>(`/code-executions?conversationId=${conversationId}`),
}
