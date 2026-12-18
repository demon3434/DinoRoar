import apiClient from './client'

export interface AssetCollectionItem {
  id: number
  name: string
  description?: string | null
  cover_image_url?: string | null
  sort_order: number
  is_active: boolean
  is_deleted?: boolean
  created_at?: string
  sticker_series_count: number
  sticker_count: number
  canvas_series_count: number
  canvas_set_count: number
  has_active_promo?: boolean
}

export async function fetchAdminCollections(): Promise<AssetCollectionItem[]> {
  return (await apiClient.get('/api/admin/collections')) || []
}

export async function createAdminCollection(formData: FormData): Promise<AssetCollectionItem> {
  return await apiClient.post('/api/admin/collections', formData, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

export async function updateAdminCollection(
  id: number,
  formData: FormData
): Promise<AssetCollectionItem> {
  return await apiClient.put(`/api/admin/collections/${id}`, formData, {
    headers: { 'Content-Type': 'multipart/form-data' }
  })
}

export async function reorderAdminCollections(orderedIds: number[]): Promise<void> {
  await apiClient.post('/api/admin/collections/reorder', { ordered_ids: orderedIds })
}

export async function toggleAdminCollectionActive(
  id: number,
  isActive: boolean
): Promise<AssetCollectionItem> {
  return await apiClient.post(`/api/admin/collections/${id}/toggle-active`, { is_active: isActive })
}

export async function deleteAdminCollection(id: number): Promise<void> {
  await apiClient.delete(`/api/admin/collections/${id}`)
}

export async function moveAssetSeriesToCollection(
  assetKind: 'STICKER' | 'CANVAS_SET',
  seriesIds: number[],
  targetCollectionId: number
): Promise<void> {
  const prefix = assetKind === 'STICKER' ? '/api/stickers' : '/api/canvases'
  if (seriesIds.length === 1) {
    await apiClient.post(`${prefix}/admin/series/${seriesIds[0]}/move-collection`, {
      target_collection_id: targetCollectionId
    })
    return
  }
  await apiClient.post(`${prefix}/admin/series/batch-move-collection`, {
    series_ids: seriesIds,
    target_collection_id: targetCollectionId
  })
}

