import apiClient from './client'

export interface EngineTypeOption {
  value: string
  label: string
}

export interface AdminSttModelItem {
  id: string
  name: string
  version: string
  engine_type: string
  badge: string
  description: string
  archive_name: string
  approx_size_mb: number
  size_bytes: number
  sha256: string
  recommended: boolean
  available_on_server: boolean
  status: 'ready' | 'downloading' | 'failed' | 'missing' | string
  download_progress: number
  error_message: string
  download_path: string
  file_updated_at: string
  required_files: string[]
  min_total_onnx_bytes: number
  file_mirror_bases: string[]
  fallback_tar_bz2_urls: string[]
  prefer_tar_first: boolean
}

export interface AdminSttModelsResponse {
  models: AdminSttModelItem[]
  manifest_urls: string[]
  supported_engine_types: EngineTypeOption[]
}

export interface SttModelFormPayload {
  id: string
  name: string
  version: string
  engine_type: string
  badge: string
  description: string
  approx_size_mb: number
  recommended: boolean
  required_files: string[]
  min_total_onnx_bytes: number
  file_mirror_bases: string[]
  fallback_tar_bz2_urls: string[]
  prefer_tar_first: boolean
}

export interface ManifestDiffItem {
  id: string
  diff_type: 'added' | 'updated' | 'unchanged'
  changed_fields: string[]
  local_version: string
  remote_version: string
  remote_model: SttModelFormPayload & { archive_name?: string }
}

export interface ManifestCheckResponse {
  source_url: string
  manifest_updated_at: string
  schema_version: number
  added_count: number
  updated_count: number
  items: ManifestDiffItem[]
}

export function fetchAdminSttModels(silentError = false): Promise<AdminSttModelsResponse> {
  return apiClient.get('/api/stt/admin/models', { silentError }) as any
}

export function createAdminSttModel(payload: SttModelFormPayload, autoDownload = true) {
  return apiClient.post(`/api/stt/admin/models?auto_download=${autoDownload}`, payload) as Promise<any>
}

export function updateAdminSttModel(modelId: string, payload: SttModelFormPayload, redownload = false) {
  return apiClient.put(`/api/stt/admin/models/${encodeURIComponent(modelId)}?redownload=${redownload}`, payload) as Promise<any>
}

export function deleteAdminSttModel(modelId: string, removeCache = true) {
  return apiClient.delete(`/api/stt/admin/models/${encodeURIComponent(modelId)}?remove_cache=${removeCache}`) as Promise<any>
}

export function redownloadAdminSttModel(modelId: string) {
  return apiClient.post(`/api/stt/admin/models/${encodeURIComponent(modelId)}/redownload`) as Promise<any>
}

export function clearAdminSttModelCache(modelId: string) {
  return apiClient.delete(`/api/stt/admin/models/${encodeURIComponent(modelId)}/cache`) as Promise<any>
}

export function resetDefaultSttModels() {
  return apiClient.post('/api/stt/admin/models/reset-defaults') as Promise<any>
}

export function uploadAdminSttModelZip(
  modelId: string,
  file: File,
  onProgress?: (percent: number) => void
) {
  const formData = new FormData()
  formData.append('file', file)
  return apiClient.post(`/api/stt/admin/models/${encodeURIComponent(modelId)}/upload`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 10 * 60 * 1000,
    onUploadProgress: (evt) => {
      if (evt.total && onProgress) {
        onProgress(Math.min(99, Math.round((evt.loaded * 100) / evt.total)))
      }
    }
  }) as Promise<any>
}

export function updateManifestUrls(manifestUrls: string[]) {
  return apiClient.put('/api/stt/admin/manifest-urls', { manifest_urls: manifestUrls }) as Promise<any>
}

export function checkRemoteManifest(customUrl?: string): Promise<ManifestCheckResponse> {
  return apiClient.post('/api/stt/admin/manifest/check', { custom_url: customUrl || null }) as any
}

export function applyRemoteManifest(models: any[], triggerDownload = true) {
  return apiClient.post('/api/stt/admin/manifest/apply', {
    models,
    trigger_download: triggerDownload
  }) as Promise<any>
}

