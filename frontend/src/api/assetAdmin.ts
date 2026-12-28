import apiClient from './client'

export interface StickerPreviewItem {
  id: number
  name: string
  image_url: string
  is_active: boolean
}

export interface StickerSeriesSummary {
  id: number
  collection_id?: number | null
  collection_name?: string | null
  collection_sort_order?: number
  collection_is_active?: boolean
  name: string
  sort_order: number
  is_active: boolean
  is_deleted?: boolean
  created_at?: string
  item_count: number
  previews: StickerPreviewItem[]
}

export interface StickerItem {
  id: number
  series_id?: number | null
  name: string
  image_url: string
  description?: string | null
  exchange_price?: number
  original_price?: number | null
  sort_order?: number
  is_active?: boolean
}

export interface StickerSeriesDetail {
  id: number
  collection_id?: number | null
  collection_name?: string | null
  collection_sort_order?: number
  collection_is_active?: boolean
  collection_cover_image_url?: string | null
  name: string
  sort_order: number
  is_active: boolean
  stickers: StickerItem[]
}

export interface CanvasSetPreviewItem {
  set_id: number
  name: string
  instance_id: number
  aspect_ratio: string
  image_url: string
}

export interface CanvasSeriesSummary {
  id: number
  collection_id?: number | null
  collection_name?: string | null
  collection_sort_order?: number
  collection_is_active?: boolean
  name: string
  sort_order: number
  is_active: boolean
  is_deleted?: boolean
  created_at?: string
  item_count: number
  has_builtin_set: boolean
  previews: CanvasSetPreviewItem[]
}

export interface CanvasInstance {
  id: number
  canvas_set_id?: number
  set_id?: number
  aspect_ratio: string
  image_url: string
  width?: number
  height?: number
  is_active?: boolean
  is_deleted?: boolean
}

export interface CanvasSet {
  id: number
  series_id: number
  name: string
  description?: string
  exchange_price: number
  original_price?: number | null
  sort_order: number
  is_active: boolean
  instances: CanvasInstance[]
}

export interface CanvasSeriesDetail {
  id: number
  collection_id?: number | null
  collection_name?: string | null
  collection_sort_order?: number
  collection_is_active?: boolean
  collection_cover_image_url?: string | null
  name: string
  sort_order: number
  is_active: boolean
  sets: CanvasSet[]
}

export type AssetAdminKind = 'STICKER' | 'CANVAS_SET'

function buildSummaryParams(params?: { collectionId?: number | null; q?: string }): string {
  const qs = new URLSearchParams()
  if (params?.collectionId != null) qs.set('collection_id', String(params.collectionId))
  const kw = params?.q?.trim()
  if (kw) qs.set('q', kw)
  const str = qs.toString()
  return str ? `?${str}` : ''
}

export async function fetchStickerSeriesSummary(params?: {
  collectionId?: number | null
  q?: string
}): Promise<StickerSeriesSummary[]> {
  return (await apiClient.get(`/api/stickers/admin/series-summary${buildSummaryParams(params)}`)) || []
}

export async function fetchStickerSeriesDetail(seriesId: number): Promise<StickerSeriesDetail> {
  return await apiClient.get(`/api/stickers/admin/series/${seriesId}/detail`)
}

export async function fetchCanvasSeriesSummary(params?: {
  collectionId?: number | null
  q?: string
}): Promise<CanvasSeriesSummary[]> {
  return (await apiClient.get(`/api/canvases/admin/series-summary${buildSummaryParams(params)}`)) || []
}

export async function fetchCanvasSeriesDetail(seriesId: number): Promise<CanvasSeriesDetail> {
  return await apiClient.get(`/api/canvases/admin/series/${seriesId}/detail`)
}

