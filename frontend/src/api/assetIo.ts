import apiClient from './client'

export type AssetIoKind = 'sticker' | 'canvas' | 'collection'

export interface AssetIoConfig {
  sticker_import_max_mb: number
  sticker_export_max_mb: number
  canvas_import_max_mb: number
  canvas_export_max_mb: number
  collection_import_max_mb: number
  collection_export_max_mb: number
  updated_at?: string | null
  defaults: Record<string, number>
  min_import_mb: number
  min_export_mb: number
  max_limit_mb: number
}

export interface AssetIoConfigUpdatePayload {
  sticker_import_max_mb: number
  sticker_export_max_mb: number
  canvas_import_max_mb: number
  canvas_export_max_mb: number
  collection_import_max_mb: number
  collection_export_max_mb: number
}

export interface CollectionBundleExportRequest {
  collection_ids: number[]
  include_stickers: boolean
  include_canvases: boolean
}

export interface CollectionBundleEstimateResponse {
  collection_count: number
  sticker_series_count: number
  sticker_count: number
  canvas_series_count: number
  canvas_set_count: number
  file_count: number
  estimated_bytes: number
  limit_bytes: number | null
  limit_mb: number
  limit_kind: AssetIoKind
  pack_mode: 'collection_bundle' | 'stickers' | 'canvases'
  exceeds_limit: boolean
}

export interface ExportPrepareResponse {
  ticket: string
  filename: string
  size_bytes: number
  download_url: string
  pack_mode: 'collection_bundle' | 'stickers' | 'canvases'
  estimated_bytes: number
}

export interface CollectionBundleImportPreviewResponse {
  temp_token: string
  pack_type: 'collection_bundle' | 'stickers' | 'canvases'
  spec_version: string
  collections: any[]
  sticker_series_list: any[]
  canvas_series_list: any[]
}

export interface CollectionBundleImportConfirmPayload {
  temp_token: string
  selected_sticker_series_names: string[]
  selected_canvas_series_names: string[]
  selected_canvas_sets_map?: Record<string, string[]>
  conflict_resolution: 'rename' | 'merge' | 'skip'
  target_collection_id?: number | null
  new_collection_name?: string | null
  new_collection_description?: string | null
  use_pack_collections: boolean
}

export const LONG_EXPORT_TIMEOUT_MS = 600_000 // 10 分钟
export const LONG_CONFIRM_TIMEOUT_MS = 300_000 // 5 分钟

export function getImportLimitMbByKind(config: AssetIoConfig, kind: AssetIoKind): number {
  if (kind === 'sticker') return config.sticker_import_max_mb
  if (kind === 'canvas') return config.canvas_import_max_mb
  return config.collection_import_max_mb
}

export async function fetchAssetIoConfig(silentError = false): Promise<AssetIoConfig> {
  return (await apiClient.get('/api/admin/asset-io/config', { silentError })) as any
}

export async function updateAssetIoConfig(
  payload: AssetIoConfigUpdatePayload
): Promise<AssetIoConfig> {
  return (await apiClient.put('/api/admin/asset-io/config', payload)) as any
}

export async function resetAssetIoConfig(): Promise<AssetIoConfig> {
  return (await apiClient.post('/api/admin/asset-io/config/reset')) as any
}

export async function estimateCollectionBundleExport(
  payload: CollectionBundleExportRequest,
  silentError = true
): Promise<CollectionBundleEstimateResponse> {
  return (await apiClient.post('/api/admin/collections/export/estimate', payload, {
    silentError,
    timeout: 60_000
  })) as any
}

export async function prepareCollectionBundleExport(
  payload: CollectionBundleExportRequest
): Promise<ExportPrepareResponse> {
  return (await apiClient.post('/api/admin/collections/export/prepare', payload, {
    timeout: LONG_EXPORT_TIMEOUT_MS
  })) as any
}

export async function previewCollectionBundleImport(
  file: File,
  onProgress?: (loaded: number, total: number) => void
): Promise<CollectionBundleImportPreviewResponse> {
  const formData = new FormData()
  formData.append('file', file)
  return (await apiClient.post('/api/admin/collections/import/preview', formData, {
    headers: { 'Content-Type': 'multipart/form-data' },
    timeout: 0,
    onUploadProgress: (evt) => {
      if (onProgress) {
        onProgress(evt.loaded, evt.total || file.size)
      }
    }
  })) as any
}

export async function cancelCollectionBundleImport(tempToken: string): Promise<void> {
  await apiClient.post('/api/admin/collections/import/cancel', { temp_token: tempToken })
}

export async function confirmCollectionBundleImport(
  payload: CollectionBundleImportConfirmPayload
): Promise<any> {
  return await apiClient.post('/api/admin/collections/import/confirm', payload, {
    timeout: LONG_CONFIRM_TIMEOUT_MS
  })
}

