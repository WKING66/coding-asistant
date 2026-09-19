import { request } from './http'

export interface ModelConfig {
  id: number
  providerId: number
  modelName: string
  displayName: string
  temperature?: number
  maxOutputTokens?: number
  connectTimeoutSeconds: number
  readTimeoutSeconds: number
  enabled: boolean
  isDefault: boolean
}

export interface ModelProvider {
  id: number
  name: string
  providerType: 'OPENAI_COMPATIBLE' | 'OLLAMA'
  baseUrl: string
  apiKeyConfigured: boolean
  enabled: boolean
  models: ModelConfig[]
}

export interface AvailableModel {
  id: number
  displayName: string
  providerName: string
  isDefault: boolean
}

export interface ConnectionTest {
  durationMs: number
  reply: string
}

export type ProviderInput = Pick<ModelProvider, 'name' | 'providerType' | 'baseUrl' | 'enabled'> & { apiKey?: string }
export type ModelInput = Omit<ModelConfig, 'id' | 'providerId'>

export const modelsApi = {
  available: () => request<AvailableModel[]>('/models'),
  providers: () => request<ModelProvider[]>('/admin/model-providers'),
  saveProvider: (id: number | null, input: ProviderInput) => request<ModelProvider>(
    id ? `/admin/model-providers/${id}` : '/admin/model-providers',
    { method: id ? 'PUT' : 'POST', body: JSON.stringify(input) },
  ),
  saveModel: (providerId: number, id: number | null, input: ModelInput) => request<ModelConfig>(
    `/admin/model-providers/${providerId}/models${id ? `/${id}` : ''}`,
    { method: id ? 'PUT' : 'POST', body: JSON.stringify(input) },
  ),
  testModel: (providerId: number, id: number) => request<ConnectionTest>(
    `/admin/model-providers/${providerId}/models/${id}/test`,
    { method: 'POST' },
  ),
}
