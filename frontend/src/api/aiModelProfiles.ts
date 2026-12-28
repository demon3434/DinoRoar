/**
 * 管理端服务器多模型配置模板库（独立 JSON 文件）API 客户端。
 * 全部列表、编辑、差异与运行态响应仅暴露脱敏 API Key 掩码，严禁下发明文密钥。
 */
import apiClient from './client'
import type { AiConnectionTestResponse, AiServiceConfigResponse } from './aiAdmin'

export type ThinkingMode = 'default' | 'low' | 'off'
export type JsonOutputMode = 'off' | 'json_object' | 'json_schema'
export type SwitchMode = 'strict' | 'queue'

export interface AiActiveModelCallDto {
  purpose: string
  label: string
  model_name: string
  elapsed_seconds: number
}

export interface AiPendingModelSwitchDto {
  target_profile_key: string
  target_profile_name: string
  target_filename: string
  requested_at: string
  wait_seconds: number
}

export interface AiModelRuntimeStatusResponse {
  busy: boolean
  active_call_count: number
  running_task_count: number
  active_calls: AiActiveModelCallDto[]
  pending_switch: AiPendingModelSwitchDto | null
  active_profile_key: string
}

export interface AiPendingSwitchCancelResponse {
  cancelled: boolean
  message: string
  runtime_status: AiModelRuntimeStatusResponse
}

export interface AiModelProfileDiffItem {
  field: string
  label: string
  profile_value: string
  runtime_value: string
}

export interface AiModelProfileDto {
  profile_key: string
  filename: string
  profile_name: string
  description: string
  pinned: boolean
  tags: string[]
  base_url: string
  has_api_key: boolean
  api_key_masked: string
  model_name: string
  image_analysis_enabled: boolean
  max_vision_images: number
  max_tokens: number
  request_timeout_seconds: number
  max_concurrency: number
  normal_cooldown_seconds: number
  backfill_cooldown_seconds: number
  offline_probe_interval_seconds: number
  thinking_mode: ThinkingMode
  use_json_format: boolean
  json_output_mode?: JsonOutputMode
  temperature_min: number | null
  extra_body: Record<string, any>
  updated_at: string | null
  is_active: boolean
  pending_switch_queued?: boolean
  corrupted: boolean
  parse_error: string | null
}

export interface AiModelProfileListResponse {
  storage_hint: string
  active_profile_key: string
  active_profile_modified: boolean
  active_profile_diff: AiModelProfileDiffItem[]
  runtime_status?: AiModelRuntimeStatusResponse | null
  items: AiModelProfileDto[]
}

export interface AiModelProfileSavePayload {
  profile_key: string
  profile_name: string
  description?: string
  pinned?: boolean
  tags?: string[]
  overwrite?: boolean
  from_current_config?: boolean
  inherit_current_api_key?: boolean
  copy_api_key_from?: string
  apply_immediately?: boolean
  apply_mode?: SwitchMode
  base_url?: string
  api_key?: string
  clear_api_key?: boolean
  model_name?: string
  image_analysis_enabled?: boolean
  max_vision_images?: number
  max_tokens?: number
  request_timeout_seconds?: number
  max_concurrency?: number
  normal_cooldown_seconds?: number
  backfill_cooldown_seconds?: number
  offline_probe_interval_seconds?: number
  thinking_mode?: ThinkingMode
  use_json_format?: boolean
  json_output_mode?: JsonOutputMode
  temperature_min?: number | null
  extra_body?: Record<string, any>
}

export interface AiModelProfileUpdatePayload {
  new_profile_key?: string
  profile_name?: string
  description?: string
  pinned?: boolean
  tags?: string[]
  apply_immediately?: boolean
  apply_mode?: SwitchMode
  base_url?: string
  api_key?: string
  clear_api_key?: boolean
  model_name?: string
  image_analysis_enabled?: boolean
  max_vision_images?: number
  max_tokens?: number
  request_timeout_seconds?: number
  max_concurrency?: number
  normal_cooldown_seconds?: number
  backfill_cooldown_seconds?: number
  offline_probe_interval_seconds?: number
  thinking_mode?: ThinkingMode
  use_json_format?: boolean
  json_output_mode?: JsonOutputMode
  temperature_min?: number | null
  extra_body?: Record<string, any>
}

export interface AiModelProfileDraftTestPayload {
  base_url: string
  model_name: string
  api_key?: string
  clear_api_key?: boolean
  source_profile_key?: string
  timeout_seconds?: number
  thinking_mode: ThinkingMode
  use_json_format: boolean
  json_output_mode?: JsonOutputMode
  temperature_min: number | null
  extra_body: Record<string, any>
}

export interface AiModelProfileActivateResponse {
  profile_key: string
  profile_name: string
  message: string
  switch_status: 'applied' | 'queued'
  pending_switch: AiPendingModelSwitchDto | null
  config: AiServiceConfigResponse
}

export interface AiModelProfileDeleteResponse {
  deleted: boolean
  profile_key: string
  filename: string
  cleared_active: boolean
}

const PROFILE_TEST_TIMEOUT_MS = 130_000

export async function fetchAdminAiModelProfiles(
  silentError = false
): Promise<AiModelProfileListResponse> {
  return (await apiClient.get('/api/admin/ai/model-profiles', { silentError })) as any
}

export async function fetchAdminAiModelRuntimeStatus(
  silentError = false
): Promise<AiModelRuntimeStatusResponse> {
  return (await apiClient.get('/api/admin/ai/model-profiles/runtime-status', { silentError })) as any
}

export async function cancelAdminAiPendingSwitch(): Promise<AiPendingSwitchCancelResponse> {
  return (await apiClient.delete('/api/admin/ai/model-profiles/pending-switch')) as any
}

export async function saveAdminAiModelProfile(
  payload: AiModelProfileSavePayload,
  silentError = false
): Promise<AiModelProfileDto> {
  return (await apiClient.post('/api/admin/ai/model-profiles', payload, { silentError })) as any
}

export async function updateAdminAiModelProfile(
  profileKey: string,
  payload: AiModelProfileUpdatePayload,
  silentError = false
): Promise<AiModelProfileDto> {
  return (await apiClient.put(
    `/api/admin/ai/model-profiles/${encodeURIComponent(profileKey)}`,
    payload,
    { silentError }
  )) as any
}

export async function setAdminAiModelProfilePin(
  profileKey: string,
  pinned: boolean
): Promise<AiModelProfileDto> {
  return (await apiClient.patch(
    `/api/admin/ai/model-profiles/${encodeURIComponent(profileKey)}/pin`,
    { pinned }
  )) as any
}

export async function activateAdminAiModelProfile(
  profileKey: string,
  switchMode: SwitchMode = 'strict',
  silentError = false
): Promise<AiModelProfileActivateResponse> {
  return (await apiClient.post(
    `/api/admin/ai/model-profiles/${encodeURIComponent(profileKey)}/activate`,
    { switch_mode: switchMode },
    { silentError }
  )) as any
}

export async function testAdminAiModelProfile(
  profileKey: string,
  timeoutSeconds = 30
): Promise<AiConnectionTestResponse> {
  return (await apiClient.post(
    `/api/admin/ai/model-profiles/${encodeURIComponent(profileKey)}/test`,
    { timeout_seconds: timeoutSeconds },
    { timeout: PROFILE_TEST_TIMEOUT_MS }
  )) as any
}

export async function testAdminAiModelProfileDraft(
  payload: AiModelProfileDraftTestPayload
): Promise<AiConnectionTestResponse> {
  return (await apiClient.post('/api/admin/ai/model-profiles/test-draft', payload, {
    timeout: PROFILE_TEST_TIMEOUT_MS
  })) as any
}

export async function deleteAdminAiModelProfile(
  profileKey: string
): Promise<AiModelProfileDeleteResponse> {
  return (await apiClient.delete(
    `/api/admin/ai/model-profiles/${encodeURIComponent(profileKey)}`
  )) as any
}
