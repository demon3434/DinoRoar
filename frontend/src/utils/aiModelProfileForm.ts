/**
 * 管理端模型配置模板表单工具：
 * 集中托管 16 项模型参数草稿构建、校验、主机提取、多字段搜索匹配、JSON 导入校验与脱敏导出下载。
 */
import type { AiServiceConfigResponse } from '@/api/aiAdmin'
import type { AiModelProfileDto, JsonOutputMode, ThinkingMode } from '@/api/aiModelProfiles'
import { triggerBlobDownload } from '@/utils/download'

export const RESERVED_EXTRA_BODY_KEYS = new Set(['model', 'messages', 'stream'])
export const MAX_PROFILE_TAGS = 8
export const MAX_PROFILE_TAG_LEN = 16

export const THINKING_LABELS: Record<ThinkingMode, string> = {
  default: '默认（跟随服务端）',
  low: '低思考（low）',
  off: '关闭思考（off）'
}

export const THINKING_SHORT: Record<ThinkingMode, string> = {
  default: '默认思考',
  low: '低思考',
  off: '关思考'
}

export const JSON_OUTPUT_LABELS: Record<JsonOutputMode, string> = {
  off: '关闭（仅靠提示词约束）',
  json_object: '基础 JSON 对象（json_object）',
  json_schema: '严格 JSON Schema（含上限，推荐裸 llama-server / Qwen3.8）'
}

export const JSON_OUTPUT_SHORT: Record<JsonOutputMode, string> = {
  off: '',
  json_object: 'JSON对象',
  json_schema: 'Schema约束'
}

export function resolveJsonOutputMode(rawMode?: string | null, rawUseJson?: boolean | null): JsonOutputMode {
  const m = String(rawMode || '').trim().toLowerCase()
  if (m === 'off' || m === 'json_object' || m === 'json_schema') return m
  return rawUseJson ? 'json_object' : 'off'
}

export interface AiModelProfileDraft {
  profile_key: string
  profile_name: string
  description: string
  pinned: boolean
  tags_str: string
  base_url: string
  model_name: string
  api_key: string
  clear_api_key: boolean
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
  json_output_mode: JsonOutputMode
  temperature_min_str: string
  extra_body_str: string
}

export function createDefaultDraft(): AiModelProfileDraft {
  return {
    profile_key: '',
    profile_name: '',
    description: '',
    pinned: false,
    tags_str: '',
    base_url: '',
    model_name: '',
    api_key: '',
    clear_api_key: false,
    image_analysis_enabled: true,
    max_vision_images: 4,
    max_tokens: 6144,
    request_timeout_seconds: 180,
    max_concurrency: 1,
    normal_cooldown_seconds: 5,
    backfill_cooldown_seconds: 20,
    offline_probe_interval_seconds: 180,
    thinking_mode: 'default',
    use_json_format: false,
    json_output_mode: 'off',
    temperature_min_str: '',
    extra_body_str: '{}'
  }
}

function formatExtraObj(obj?: Record<string, any> | null): string {
  if (!obj || typeof obj !== 'object' || Object.keys(obj).length === 0) return '{}'
  return JSON.stringify(obj, null, 2)
}

export function draftFromProfile(item: AiModelProfileDto, isClone = false): AiModelProfileDraft {
  return {
    profile_key: isClone ? `${item.profile_key}-copy` : item.profile_key,
    profile_name: isClone ? `${item.profile_name}（副本）`.slice(0, 60) : item.profile_name,
    description: item.description || '',
    pinned: isClone ? false : Boolean(item.pinned),
    tags_str: (item.tags || []).join(', '),
    base_url: item.base_url || '',
    model_name: item.model_name || '',
    api_key: '',
    clear_api_key: false,
    image_analysis_enabled: Boolean(item.image_analysis_enabled),
    max_vision_images: item.max_vision_images ?? 4,
    max_tokens: item.max_tokens ?? 6144,
    request_timeout_seconds: item.request_timeout_seconds ?? 180,
    max_concurrency: item.max_concurrency ?? 1,
    normal_cooldown_seconds: item.normal_cooldown_seconds ?? 5,
    backfill_cooldown_seconds: item.backfill_cooldown_seconds ?? 20,
    offline_probe_interval_seconds: item.offline_probe_interval_seconds ?? 180,
    thinking_mode: item.thinking_mode || 'default',
    use_json_format: resolveJsonOutputMode(item.json_output_mode, item.use_json_format) !== 'off',
    json_output_mode: resolveJsonOutputMode(item.json_output_mode, item.use_json_format),
    temperature_min_str:
      item.temperature_min !== null && item.temperature_min !== undefined ? String(item.temperature_min) : '',
    extra_body_str: formatExtraObj(item.extra_body)
  }
}

export function draftFromConfig(cfg: AiServiceConfigResponse): AiModelProfileDraft {
  return {
    profile_key: '',
    profile_name: cfg.model_name ? `${cfg.model_name}（当前运行态）`.slice(0, 60) : '',
    description: '',
    pinned: false,
    tags_str: '',
    base_url: cfg.base_url || '',
    model_name: cfg.model_name || '',
    api_key: '',
    clear_api_key: false,
    image_analysis_enabled: Boolean(cfg.image_analysis_enabled),
    max_vision_images: cfg.max_vision_images ?? 4,
    max_tokens: cfg.max_tokens ?? 6144,
    request_timeout_seconds: cfg.request_timeout_seconds ?? 180,
    max_concurrency: cfg.max_concurrency ?? 1,
    normal_cooldown_seconds: cfg.normal_cooldown_seconds ?? 5,
    backfill_cooldown_seconds: cfg.backfill_cooldown_seconds ?? 20,
    offline_probe_interval_seconds: cfg.offline_probe_interval_seconds ?? 180,
    thinking_mode: cfg.thinking_mode || 'default',
    use_json_format: resolveJsonOutputMode(cfg.json_output_mode, cfg.use_json_format) !== 'off',
    json_output_mode: resolveJsonOutputMode(cfg.json_output_mode, cfg.use_json_format),
    temperature_min_str:
      cfg.temperature_min !== null && cfg.temperature_min !== undefined ? String(cfg.temperature_min) : '',
    extra_body_str: formatExtraObj(cfg.extra_body)
  }
}

export function parseTagsInput(raw: string): string[] {
  const parts = String(raw || '').split(/[,，\s]+/)
  const out: string[] = []
  const seen = new Set<string>()
  for (const p of parts) {
    const t = p.trim().slice(0, MAX_PROFILE_TAG_LEN)
    if (!t) continue
    const low = t.toLowerCase()
    if (seen.has(low)) continue
    seen.add(low)
    out.push(t)
    if (out.length >= MAX_PROFILE_TAGS) break
  }
  return out
}

export function parseTempMinInput(rawStr: string): number | null {
  const raw = String(rawStr || '').trim()
  if (!raw) return null
  const num = Number(raw)
  if (!Number.isFinite(num) || num < 0 || num > 1.5) {
    throw new Error('温度下限须为 0 ~ 1.5 之间的数字（留空表示不限制）')
  }
  return num
}

export function parseExtraBodyInput(rawStr: string): Record<string, any> {
  const raw = String(rawStr || '').trim()
  if (!raw) return {}
  let parsed: any
  try {
    parsed = JSON.parse(raw)
  } catch {
    throw new Error('扩展参数 extra_body 不是合法的 JSON 对象')
  }
  if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
    throw new Error('扩展参数 extra_body 必须是 JSON 对象（例如 {"presence_penalty": 1.0}）')
  }
  const bad = Object.keys(parsed).filter((k) => RESERVED_EXTRA_BODY_KEYS.has(k))
  if (bad.length > 0) {
    throw new Error(`extra_body 禁止包含保留键：${bad.join(', ')}`)
  }
  if (JSON.stringify(parsed).length > 4096) {
    throw new Error('扩展参数 extra_body 长度不能超过 4096 字符')
  }
  return parsed
}

export function formatExtraBodyJson(rawStr: string): string {
  const obj = parseExtraBodyInput(rawStr)
  return Object.keys(obj).length > 0 ? JSON.stringify(obj, null, 2) : '{}'
}

function clampIntField(val: number, fallback: number, min: number, max: number, label: string): number {
  const num = Number(val)
  if (!Number.isFinite(num)) {
    throw new Error(`${label}须为有效数字`)
  }
  if (num < min || num > max) {
    throw new Error(`${label}须在 ${min} ~ ${max} 之间`)
  }
  return Math.round(num ?? fallback)
}

export function buildModelFieldsFromDraft(draft: AiModelProfileDraft) {
  const tMin = parseTempMinInput(draft.temperature_min_str)
  const eBody = parseExtraBodyInput(draft.extra_body_str)
  return {
    base_url: draft.base_url.trim().replace(/\/+$/, ''),
    model_name: draft.model_name.trim(),
    image_analysis_enabled: Boolean(draft.image_analysis_enabled),
    max_vision_images: clampIntField(draft.max_vision_images, 4, 1, 6, '单篇最多送图张数'),
    max_tokens: clampIntField(draft.max_tokens, 6144, 512, 16384, '最大输出 Tokens'),
    request_timeout_seconds: clampIntField(draft.request_timeout_seconds, 180, 10, 600, '单次请求超时'),
    max_concurrency: clampIntField(draft.max_concurrency, 1, 1, 4, '最大并发数'),
    normal_cooldown_seconds: clampIntField(draft.normal_cooldown_seconds, 5, 0, 300, '常规冷却间隔'),
    backfill_cooldown_seconds: clampIntField(draft.backfill_cooldown_seconds, 20, 0, 600, '补跑冷却间隔'),
    offline_probe_interval_seconds: clampIntField(draft.offline_probe_interval_seconds, 180, 15, 3600, '离线探测周期'),
    thinking_mode: draft.thinking_mode,
    json_output_mode: resolveJsonOutputMode(draft.json_output_mode, draft.use_json_format),
    use_json_format: resolveJsonOutputMode(draft.json_output_mode, draft.use_json_format) !== 'off',
    temperature_min: tMin,
    extra_body: eBody,
    pinned: Boolean(draft.pinned),
    tags: parseTagsInput(draft.tags_str)
  }
}

export function extractProfileHost(baseUrl: string): { host: string; hostPort: string } {
  const raw = String(baseUrl || '').trim()
  if (!raw) return { host: '', hostPort: '' }
  try {
    const u = new URL(raw)
    return { host: u.hostname || '', hostPort: u.host || u.hostname || '' }
  } catch {
    const m = raw.replace(/^https?:\/\//i, '').split('/')[0] || ''
    return { host: m.split(':')[0] || '', hostPort: m }
  }
}

export function matchesProfileQuery(item: AiModelProfileDto, query: string): boolean {
  const q = String(query || '').trim().toLowerCase()
  if (!q) return true
  const hay = [
    item.profile_name,
    item.profile_key,
    item.filename,
    item.model_name,
    item.base_url,
    item.description,
    ...(item.tags || [])
  ]
    .filter(Boolean)
    .join(' ')
    .toLowerCase()
  return hay.includes(q)
}

export interface ImportedProfileResult {
  draft: AiModelProfileDraft
  importedKeyProvided: boolean
  warnings: string[]
}

function asBoundedInt(val: any, fallback: number, min: number, max: number): number {
  const n = Number(val)
  if (!Number.isFinite(n)) return fallback
  return Math.max(min, Math.min(max, Math.round(n)))
}

export function parseImportedProfileJson(text: string): ImportedProfileResult {
  const trimmed = String(text || '').trim()
  if (!trimmed) throw new Error('请先选择 JSON 文件或粘贴模板内容')
  let raw: any
  try {
    raw = JSON.parse(trimmed)
  } catch {
    throw new Error('JSON 解析失败，请检查括号、引号与逗号格式')
  }
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) {
    throw new Error('模板根节点必须是 JSON 对象')
  }

  const draft = createDefaultDraft()
  const warnings: string[] = []
  const rawKey = typeof raw.profile_key === 'string' ? raw.profile_key.trim().replace(/\.json$/i, '') : ''
  draft.profile_key = rawKey.slice(0, 80)
  draft.profile_name = typeof raw.profile_name === 'string' ? raw.profile_name.trim().slice(0, 60) : draft.profile_key
  draft.description = typeof raw.description === 'string' ? raw.description.trim().slice(0, 240) : ''
  draft.pinned = Boolean(raw.pinned)
  if (Array.isArray(raw.tags)) {
    draft.tags_str = parseTagsInput(raw.tags.join(',')).join(', ')
  } else if (typeof raw.tags === 'string') {
    draft.tags_str = parseTagsInput(raw.tags).join(', ')
  }
  draft.base_url = typeof raw.base_url === 'string' ? raw.base_url.trim().replace(/\/+$/, '') : ''
  draft.model_name = typeof raw.model_name === 'string' ? raw.model_name.trim() : ''

  let importedKeyProvided = false
  if (typeof raw.api_key === 'string' && raw.api_key.trim()) {
    draft.api_key = raw.api_key.trim()
    importedKeyProvided = true
    warnings.push('检测到导入 JSON 含 API Key，已安全填入密码框（可试连或清空后保存）')
  }

  draft.image_analysis_enabled = Boolean(raw.image_analysis_enabled)
  draft.max_vision_images = asBoundedInt(raw.max_vision_images, 4, 1, 6)
  draft.max_tokens = asBoundedInt(raw.max_tokens, 6144, 512, 16384)
  draft.request_timeout_seconds = asBoundedInt(raw.request_timeout_seconds, 180, 10, 600)
  draft.max_concurrency = asBoundedInt(raw.max_concurrency, 1, 1, 4)
  draft.normal_cooldown_seconds = asBoundedInt(raw.normal_cooldown_seconds, 5, 0, 300)
  draft.backfill_cooldown_seconds = asBoundedInt(raw.backfill_cooldown_seconds, 20, 0, 600)
  draft.offline_probe_interval_seconds = asBoundedInt(raw.offline_probe_interval_seconds, 180, 15, 3600)

  const tm = String(raw.thinking_mode || 'default')
  draft.thinking_mode = tm === 'low' || tm === 'off' ? tm : 'default'
  draft.json_output_mode = resolveJsonOutputMode(raw.json_output_mode, Boolean(raw.use_json_format))
  draft.use_json_format = draft.json_output_mode !== 'off'

  if (raw.temperature_min !== null && raw.temperature_min !== undefined && raw.temperature_min !== '') {
    const t = Number(raw.temperature_min)
    if (Number.isFinite(t) && t >= 0 && t <= 1.5) draft.temperature_min_str = String(t)
    else warnings.push('temperature_min 超出 0~1.5 范围，已忽略')
  }

  if (raw.extra_body !== undefined && raw.extra_body !== null) {
    if (typeof raw.extra_body === 'object' && !Array.isArray(raw.extra_body)) {
      const cleaned: Record<string, any> = {}
      const skipped: string[] = []
      for (const [k, v] of Object.entries(raw.extra_body)) {
        if (RESERVED_EXTRA_BODY_KEYS.has(k)) skipped.push(k)
        else cleaned[k] = v
      }
      draft.extra_body_str = formatExtraObj(cleaned)
      if (skipped.length > 0) warnings.push(`已剔除 extra_body 保留键：${skipped.join(', ')}`)
    } else {
      warnings.push('extra_body 不是 JSON 对象，已重置为 {}')
    }
  }

  return { draft, importedKeyProvided, warnings }
}

/** 导出严格脱敏的 JSON 模板文件（api_key 强制置空）。 */
export function exportProfileSanitizedJson(item: AiModelProfileDto): void {
  const payload = {
    schema_version: 1,
    profile_key: item.profile_key,
    profile_name: item.profile_name,
    description: item.description || '',
    pinned: Boolean(item.pinned),
    tags: item.tags || [],
    base_url: item.base_url || '',
    api_key: '',
    model_name: item.model_name || '',
    image_analysis_enabled: Boolean(item.image_analysis_enabled),
    max_vision_images: item.max_vision_images ?? 4,
    max_tokens: item.max_tokens ?? 6144,
    request_timeout_seconds: item.request_timeout_seconds ?? 180,
    max_concurrency: item.max_concurrency ?? 1,
    normal_cooldown_seconds: item.normal_cooldown_seconds ?? 5,
    backfill_cooldown_seconds: item.backfill_cooldown_seconds ?? 20,
    offline_probe_interval_seconds: item.offline_probe_interval_seconds ?? 180,
    thinking_mode: item.thinking_mode || 'default',
    json_output_mode: resolveJsonOutputMode(item.json_output_mode, item.use_json_format),
    use_json_format: resolveJsonOutputMode(item.json_output_mode, item.use_json_format) !== 'off',
    temperature_min: item.temperature_min ?? null,
    extra_body: item.extra_body || {}
  }
  triggerBlobDownload(
    JSON.stringify(payload, null, 2) + '\n',
    `${item.profile_key}.json`,
    'application/json;charset=utf-8'
  )
}

