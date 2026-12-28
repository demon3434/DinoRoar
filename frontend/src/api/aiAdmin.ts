/**
 * 管理端写作伙伴（AI 服务）配置、账号白名单、历史静默补跑与脱敏运维看板 API 客户端。
 */
import apiClient from './client'
import type { JsonOutputMode, ThinkingMode } from './aiModelProfiles'

export type { JsonOutputMode, ThinkingMode }

export type StyleLevel = 'L1_ENLIGHTEN' | 'L2_GUIDED' | 'L3_TEEN' | 'L4_MATURE'
export type BackfillScope =
  | 'all'
  | 'recent_days'
  | 'outdated_index'
  | 'unanalyzed_photos'
  | 'all_photos'
  | 'force_all'
export type TemplateMode = 'fixed' | 'random'
export type BackfillTemplateMode = 'preserve' | 'random' | 'fixed'
export type PhotoPlayMode = 'voice' | 'detective' | 'encyclopedia' | 'mini_story'
export type PhotoPlayBackfillMode = 'missing_only' | 'force_all'

export interface AiStylePresetDto {
  code: StyleLevel
  name: string
  target_grade: string
  tone_summary: string
  sample_preview: string
}

export interface AiUserPolicyItemDto {
  user_id: number
  username: string
  nickname: string | null
  is_enabled: boolean
  style_level_override: StyleLevel | null
  effective_style_level: StyleLevel
  template_mode_override?: TemplateMode | null
  template_id_override?: number | null
  child_last_template_mode?: TemplateMode | null
  child_last_template_id?: number | null
  child_last_template_badge?: string
}

export interface AiServiceConfigResponse {
  enabled: boolean
  companion_name: string
  base_url: string
  has_api_key: boolean
  api_key_masked: string
  model_name: string
  image_analysis_enabled: boolean
  max_vision_images?: number
  default_style_level: StyleLevel
  default_template_mode?: TemplateMode
  default_template_id?: number | null
  allow_child_template_switch?: boolean
  read_reward_energy: number
  read_min_seconds: number
  read_daily_limit: number
  max_concurrency: number
  normal_cooldown_seconds: number
  backfill_cooldown_seconds: number
  offline_probe_interval_seconds: number
  max_tokens: number
  request_timeout_seconds: number
  max_queued_photo_play_logs?: number
  backfill_paused: boolean
  auto_photo_play_on_diary?: boolean
  auto_photo_play_modes?: PhotoPlayMode[]
  auto_photo_play_skip_comfort?: boolean
  photo_backfill_paused?: boolean
  active_profile_key?: string
  thinking_mode?: ThinkingMode
  use_json_format?: boolean
  json_output_mode?: JsonOutputMode
  temperature_min?: number | null
  extra_body?: Record<string, any>
  updated_at: string | null
  style_presets: AiStylePresetDto[]
  user_policies: AiUserPolicyItemDto[]
}

export interface AiServiceConfigUpdateRequest {
  enabled?: boolean
  companion_name?: string
  base_url?: string
  api_key?: string
  clear_api_key?: boolean
  model_name?: string
  image_analysis_enabled?: boolean
  max_vision_images?: number
  default_style_level?: StyleLevel
  default_template_mode?: TemplateMode
  default_template_id?: number | null
  allow_child_template_switch?: boolean
  read_reward_energy?: number
  read_min_seconds?: number
  read_daily_limit?: number
  max_concurrency?: number
  normal_cooldown_seconds?: number
  backfill_cooldown_seconds?: number
  offline_probe_interval_seconds?: number
  max_tokens?: number
  request_timeout_seconds?: number
  max_queued_photo_play_logs?: number
  auto_photo_play_on_diary?: boolean
  auto_photo_play_modes?: PhotoPlayMode[]
  auto_photo_play_skip_comfort?: boolean
  thinking_mode?: ThinkingMode
  use_json_format?: boolean
  json_output_mode?: JsonOutputMode
  temperature_min?: number | null
  extra_body?: Record<string, any>
}

export interface AiUserPolicyUpdateItem {
  user_id: number
  is_enabled: boolean
  style_level_override: StyleLevel | null
  template_mode_override?: TemplateMode | null
  template_id_override?: number | null
}

export interface AiConnectionTestRequest {
  base_url?: string
  api_key?: string
  model_name?: string
  timeout_seconds?: number
  thinking_mode?: ThinkingMode
  use_json_format?: boolean
  json_output_mode?: JsonOutputMode
  temperature_min?: number | null
  extra_body?: Record<string, any>
}

export interface AiConnectionTestResponse {
  health_online: boolean
  model_loaded: boolean
  detected_model: string | null
  supports_images: boolean | null
  api_key_required: boolean | null
  chat_ok: boolean
  latency_ms: number
  is_truncated: boolean
  message: string
  error_category: string | null
}

export interface AiBackfillStartRequest {
  scope: BackfillScope
  days?: number | null
  user_ids?: number[]
  template_mode?: BackfillTemplateMode
  template_id?: number | null
  clear_photo_plays?: boolean
}

export interface AiBackfillActionResponse {
  enqueued_count: number
  skipped_count: number
  backfill_paused: boolean
  cleared_photo_plays_count?: number
  cancelled_count?: number
  message: string
}

export interface AiRecentDurationPointDto {
  created_at: string
  duration_ms: number
  success: boolean
  task_type: string
  is_truncated: boolean
  error_category?: string | null
}

export interface AiTemplateHealth7dItemDto {
  template_id: number
  template_name: string
  total_calls: number
  failed_count: number
  truncated_count: number
  timeout_count: number
  failure_rate: number
  avg_completion_tokens: number
  avg_duration_ms: number
}

export interface AiPhotoPlayMetricsDto {
  total_photo_count: number
  total_slot_count: number
  cached_slot_count: number
  coverage_rate: number
  queue_pending: number
  queue_running: number
  queue_sleeping: number
  child_manual_active: number
  auto_diary_active: number
  admin_backfill_active: number
  admin_backfill_running: number
  photo_backfill_paused: boolean
}

export interface AiPhotoPlayBackfillStartRequest {
  mode: PhotoPlayBackfillMode
  play_modes: PhotoPlayMode[]
  days?: number | null
  user_ids?: number[]
  log_uuid?: string | null
  template_mode: BackfillTemplateMode
  template_id?: number | null
  skip_comfort: boolean
}

export interface AiPhotoPlayBackfillActionResponse {
  enqueued_count: number
  skipped_cached_count: number
  skipped_active_count: number
  skipped_comfort_count: number
  photo_count: number
  cancelled_count: number
  photo_backfill_paused: boolean
  message: string
}

export interface AiMetricsDashboardResponse {
  host_online: boolean
  host_loaded: boolean
  host_model: string | null
  host_error: string | null
  analyzed_diary_count: number
  enabled_child_diary_count: number
  coverage_rate: number
  queue_pending: number
  queue_running: number
  queue_sleeping: number
  queue_paused: number
  queue_failed: number
  backfill_paused: boolean
  daily_avg_7d: number
  daily_avg_30d: number
  avg_duration_ms: number
  p95_duration_ms: number
  recent_durations: AiRecentDurationPointDto[]
  avg_prompt_tokens: number
  avg_completion_tokens: number
  avg_reasoning_tokens: number
  truncated_alert_count: number
  offline_sleep_count: number
  request_success_rate: number
  error_category_counts: Record<string, number>
  read_feedback_count: number
  total_feedback_count: number
  read_rate: number
  material_search_count: number
  material_search_7d_count: number
  photo_play_count: number
  photo_play_7d_count: number
  comfort_letter_count: number
  photo_diary_count?: number
  photo_analyzed_diary_count?: number
  admin_backfill_active_count?: number
  admin_backfill_running_count?: number
  upgraded_index_count: number
  outdated_index_count: number
  finalized_diary_count: number
  reanalyzed_diary_count: number
  in_queue_diary_count: number
  running_task_source: string | null
  running_elapsed_seconds: number
  recent_1h_truncated_count?: number
  recent_1h_timeout_count?: number
  recent_24h_retry_error_count?: number
  template_health_7d?: AiTemplateHealth7dItemDto[]
  photo_play_metrics?: AiPhotoPlayMetricsDto | null
}

const LONG_TEST_TIMEOUT_MS = 130_000

export async function fetchAdminAiConfig(
  silentError = false
): Promise<AiServiceConfigResponse> {
  return (await apiClient.get('/api/admin/ai/config', { silentError })) as any
}

export async function updateAdminAiConfig(
  payload: AiServiceConfigUpdateRequest
): Promise<AiServiceConfigResponse> {
  return (await apiClient.put('/api/admin/ai/config', payload)) as any
}

export async function updateAdminAiPolicies(
  policies: AiUserPolicyUpdateItem[]
): Promise<AiUserPolicyItemDto[]> {
  return (await apiClient.put('/api/admin/ai/policies', { policies })) as any
}

export async function testAdminAiConnection(
  payload: AiConnectionTestRequest = {}
): Promise<AiConnectionTestResponse> {
  return (await apiClient.post('/api/admin/ai/test-connection', payload, {
    timeout: LONG_TEST_TIMEOUT_MS
  })) as any
}

export async function fetchAdminAiMetrics(
  silentError = false
): Promise<AiMetricsDashboardResponse> {
  return (await apiClient.get('/api/admin/ai/metrics', { silentError })) as any
}

export async function startAdminAiBackfill(
  payload: AiBackfillStartRequest
): Promise<AiBackfillActionResponse> {
  return (await apiClient.post('/api/admin/ai/backfill/start', payload)) as any
}

export async function pauseAdminAiBackfill(): Promise<AiBackfillActionResponse> {
  return (await apiClient.post('/api/admin/ai/backfill/pause')) as any
}

export async function resumeAdminAiBackfill(): Promise<AiBackfillActionResponse> {
  return (await apiClient.post('/api/admin/ai/backfill/resume')) as any
}

export async function cancelAdminAiBackfill(): Promise<AiBackfillActionResponse> {
  return (await apiClient.post('/api/admin/ai/backfill/cancel')) as any
}

export async function startAdminPhotoPlayBackfill(
  payload: AiPhotoPlayBackfillStartRequest
): Promise<AiPhotoPlayBackfillActionResponse> {
  return (await apiClient.post('/api/admin/ai/photo-plays/backfill/start', payload)) as any
}

export async function pauseAdminPhotoPlayBackfill(): Promise<AiPhotoPlayBackfillActionResponse> {
  return (await apiClient.post('/api/admin/ai/photo-plays/backfill/pause')) as any
}

export async function resumeAdminPhotoPlayBackfill(): Promise<AiPhotoPlayBackfillActionResponse> {
  return (await apiClient.post('/api/admin/ai/photo-plays/backfill/resume')) as any
}

export async function cancelAdminPhotoPlayBackfill(): Promise<AiPhotoPlayBackfillActionResponse> {
  return (await apiClient.post('/api/admin/ai/photo-plays/backfill/cancel')) as any
}

