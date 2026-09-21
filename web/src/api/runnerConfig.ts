import { request } from './http'

export interface RunnerLimits {
  executionTimeoutSeconds: number
  maxOutputBytes: number
  maxConcurrent: number
  cpuCores: number
  memoryMb: number
  pids: number
  tmpfsSizeMb: number
  runtime: string
}

export interface RunnerLanguage {
  id: string
  image: string
  file: string
  command: string
  aliases: string[]
}

export interface RunnerExecutionConfig {
  limits: RunnerLimits
  imagePolicy: 'none' | 'check' | 'pull'
  languages: RunnerLanguage[]
}

export interface RunnerConfigView {
  config: RunnerExecutionConfig
  /** false 表示还没有保存过，展示的是服务端内置默认值。 */
  fromDatabase: boolean
  updatedAt?: string
}

export const runnerConfigApi = {
  get: () => request<RunnerConfigView>('/admin/runner-config'),
  save: (config: RunnerExecutionConfig) =>
    request<RunnerConfigView>('/admin/runner-config', { method: 'PUT', body: JSON.stringify(config) }),
}
