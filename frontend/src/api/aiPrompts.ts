/**
 * 管理端「📝 提示词与模板」工坊 API 客户端。
 */
import apiClient from './client'

export type PromptSource = 'builtin' | 'file' | 'db'
export type TemplateMode = 'fixed' | 'random'

export interface AiBasePromptItemDto {
  prompt_key: string
  title: string
  used_in: string
  required_placeholders: string[]
  editable: boolean
  source: PromptSource
  content: string
  default_content: string
  default_temperature: number | null
  temperature: number | null
}

export interface AiBasePromptListResponse {
  items: AiBasePromptItemDto[]
}

export interface AiPromptTemplateDto {
  id: number
  template_key: string
  name: string
  badge_emoji: string
  badge_label: string
  badge_display: string
  category: string
  category_icon?: string
  category_desc?: string
  author_intro: string
  core_persona: string
  diary_style_rule: string
  photo_style_rule: string
  comfort_guardrail: string
  sample_preview: string
  avoid_words: string
  temp_diary: number
  temp_photo: number
  temp_photo_refresh: number
  is_builtin: boolean
  is_enabled: boolean
  sort_order: number
  created_at: string
  updated_at: string
}

export interface AiPromptTemplatePayload {
  name: string
  badge_emoji: string
  badge_label: string
  category: string
  author_intro: string
  core_persona: string
  diary_style_rule: string
  photo_style_rule: string
  comfort_guardrail: string
  sample_preview: string
  avoid_words: string
  temp_diary: number
  temp_photo: number
  temp_photo_refresh: number
  is_enabled: boolean
  sort_order: number
}

export async function fetchAdminBasePrompts(): Promise<AiBasePromptListResponse> {
  return (await apiClient.get('/api/admin/ai/prompts')) as any
}

export async function updateAdminBasePrompt(
  promptKey: string,
  payload: { content: string; temperature_override?: number | null }
): Promise<AiBasePromptItemDto> {
  return (await apiClient.put(`/api/admin/ai/prompts/${encodeURIComponent(promptKey)}`, payload)) as any
}

export async function resetAdminBasePrompt(promptKey: string): Promise<AiBasePromptItemDto> {
  return (await apiClient.delete(`/api/admin/ai/prompts/${encodeURIComponent(promptKey)}`)) as any
}

export async function fetchAdminTemplates(silentError = false): Promise<AiPromptTemplateDto[]> {
  return (await apiClient.get('/api/admin/ai/templates', { silentError })) as any
}

export async function createAdminTemplate(
  payload: AiPromptTemplatePayload
): Promise<AiPromptTemplateDto> {
  return (await apiClient.post('/api/admin/ai/templates', payload)) as any
}

export async function updateAdminTemplate(
  id: number,
  payload: Partial<AiPromptTemplatePayload>
): Promise<AiPromptTemplateDto> {
  return (await apiClient.put(`/api/admin/ai/templates/${id}`, payload)) as any
}

export async function cloneAdminTemplate(
  id: number,
  newName?: string
): Promise<AiPromptTemplateDto> {
  return (await apiClient.post(`/api/admin/ai/templates/${id}/clone`, {
    new_name: newName || undefined
  })) as any
}

export async function resetAdminTemplate(id: number): Promise<AiPromptTemplateDto> {
  return (await apiClient.post(`/api/admin/ai/templates/${id}/reset`)) as any
}

export async function deleteAdminTemplate(id: number): Promise<{ deleted: boolean; id: number; name: string }> {
  return (await apiClient.delete(`/api/admin/ai/templates/${id}`)) as any
}

