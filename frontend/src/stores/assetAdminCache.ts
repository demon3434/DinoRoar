import { shallowRef } from 'vue'
import { defineStore } from 'pinia'
import { fetchAdminCollections, type AssetCollectionItem } from '@/api/collections'
import {
  fetchCanvasSeriesDetail,
  fetchCanvasSeriesSummary,
  fetchStickerSeriesDetail,
  fetchStickerSeriesSummary,
  type AssetAdminKind,
  type CanvasSeriesDetail,
  type CanvasSeriesSummary,
  type StickerSeriesDetail,
  type StickerSeriesSummary
} from '@/api/assetAdmin'

interface CacheEntry<T> {
  data: T
  loadedAt: number
}

const CACHE_TTL_MS = 60_000

/**
 * 管理端主题合集、合集内系列摘要与单系列详情的分桶短缓存仓库（shallowRef 避免深层代理大数组）。
 * 支持 TTL 60s、回访“先返缓存再静默校准”、requestSeq 丢弃过期响应与按操作范围精准失效。
 */
export const useAssetAdminCacheStore = defineStore('assetAdminCache', () => {
  const collections = shallowRef<AssetCollectionItem[]>([])
  const collectionsLoadedAt = shallowRef(0)

  const stickerSeriesByCol = new Map<number, CacheEntry<StickerSeriesSummary[]>>()
  const canvasSeriesByCol = new Map<number, CacheEntry<CanvasSeriesSummary[]>>()
  const stickerDetailBySeries = new Map<number, CacheEntry<StickerSeriesDetail>>()
  const canvasDetailBySeries = new Map<number, CacheEntry<CanvasSeriesDetail>>()

  let collectionsSeq = 0
  let collectionsPromise: Promise<AssetCollectionItem[]> | null = null
  const seriesSeqMap = new Map<string, number>()
  const detailSeqMap = new Map<string, number>()

  function isFresh(loadedAt: number): boolean {
    return loadedAt > 0 && Date.now() - loadedAt < CACHE_TTL_MS
  }

  function nextSeq(map: Map<string, number>, key: string): number {
    const seq = (map.get(key) || 0) + 1
    map.set(key, seq)
    return seq
  }

  function getCachedCollections(): AssetCollectionItem[] | null {
    return collectionsLoadedAt.value > 0 ? collections.value : null
  }

  async function refreshCollections(): Promise<AssetCollectionItem[]> {
    if (collectionsPromise) return collectionsPromise
    const seq = ++collectionsSeq
    collectionsPromise = fetchAdminCollections()
      .then((rows) => {
        if (seq === collectionsSeq) {
          collections.value = rows || []
          collectionsLoadedAt.value = Date.now()
        }
        return collections.value
      })
      .finally(() => {
        collectionsPromise = null
      })
    return collectionsPromise
  }

  /**
   * 获取合集列表：
   * - 有缓存且未强制刷新时立即返回缓存（若已过 TTL 则后台静默刷新并触发 onUpdated）；
   * - 无缓存时等待网络返回。
   */
  async function ensureCollections(options?: {
    force?: boolean
    silentRefresh?: boolean
    onUpdated?: (rows: AssetCollectionItem[]) => void
  }): Promise<AssetCollectionItem[]> {
    const hasCache = collectionsLoadedAt.value > 0
    if (hasCache && !options?.force) {
      if (!isFresh(collectionsLoadedAt.value) || options?.silentRefresh) {
        refreshCollections()
          .then((rows) => options?.onUpdated?.(rows))
          .catch(() => {})
      }
      return collections.value
    }
    const rows = await refreshCollections()
    options?.onUpdated?.(rows)
    return rows
  }

  function getCachedSeriesSummary<T>(kind: AssetAdminKind, collectionId: number): T[] | null {
    const map = kind === 'STICKER' ? stickerSeriesByCol : canvasSeriesByCol
    const entry = map.get(collectionId)
    return entry ? (entry.data as unknown as T[]) : null
  }

  async function loadSeriesSummary<T extends StickerSeriesSummary | CanvasSeriesSummary>(
    kind: AssetAdminKind,
    collectionId: number,
    options?: {
      force?: boolean
      onUpdated?: (rows: T[]) => void
    }
  ): Promise<T[]> {
    const map = (kind === 'STICKER' ? stickerSeriesByCol : canvasSeriesByCol) as Map<
      number,
      CacheEntry<T[]>
    >
    const key = `${kind}:${collectionId}`
    const cached = map.get(collectionId)

    const fetchFresh = async (): Promise<T[]> => {
      const seq = nextSeq(seriesSeqMap, key)
      const data = (
        kind === 'STICKER'
          ? await fetchStickerSeriesSummary({ collectionId })
          : await fetchCanvasSeriesSummary({ collectionId })
      ) as T[]
      if (seq === seriesSeqMap.get(key)) {
        map.set(collectionId, { data, loadedAt: Date.now() })
        options?.onUpdated?.(data)
      }
      return data
    }

    if (cached && !options?.force) {
      if (!isFresh(cached.loadedAt)) {
        fetchFresh().catch(() => {})
      }
      return cached.data
    }
    return await fetchFresh()
  }

  function setSeriesSummaryCache<T extends StickerSeriesSummary | CanvasSeriesSummary>(
    kind: AssetAdminKind,
    collectionId: number,
    rows: T[]
  ): void {
    const map = (kind === 'STICKER' ? stickerSeriesByCol : canvasSeriesByCol) as Map<
      number,
      CacheEntry<T[]>
    >
    map.set(collectionId, { data: rows, loadedAt: Date.now() })
  }

  function getCachedSeriesDetail<T>(kind: AssetAdminKind, seriesId: number): T | null {
    const map = kind === 'STICKER' ? stickerDetailBySeries : canvasDetailBySeries
    const entry = map.get(seriesId)
    return entry ? (entry.data as unknown as T) : null
  }

  async function loadSeriesDetail<T extends StickerSeriesDetail | CanvasSeriesDetail>(
    kind: AssetAdminKind,
    seriesId: number,
    options?: {
      force?: boolean
      onUpdated?: (detail: T) => void
    }
  ): Promise<T> {
    const map = (kind === 'STICKER' ? stickerDetailBySeries : canvasDetailBySeries) as Map<
      number,
      CacheEntry<T>
    >
    const key = `${kind}:${seriesId}`
    const cached = map.get(seriesId)

    const fetchFresh = async (): Promise<T> => {
      const seq = nextSeq(detailSeqMap, key)
      const data = (
        kind === 'STICKER'
          ? await fetchStickerSeriesDetail(seriesId)
          : await fetchCanvasSeriesDetail(seriesId)
      ) as T
      if (seq === detailSeqMap.get(key)) {
        map.set(seriesId, { data, loadedAt: Date.now() })
        options?.onUpdated?.(data)
      }
      return data
    }

    if (cached && !options?.force) {
      if (!isFresh(cached.loadedAt)) {
        fetchFresh().catch(() => {})
      }
      return cached.data
    }
    return await fetchFresh()
  }

  function invalidateCollections(): void {
    collectionsLoadedAt.value = 0
  }

  function invalidateCollectionSeries(kind: AssetAdminKind, collectionIds: number | number[]): void {
    const map = kind === 'STICKER' ? stickerSeriesByCol : canvasSeriesByCol
    const ids = Array.isArray(collectionIds) ? collectionIds : [collectionIds]
    for (const cid of ids) {
      map.delete(cid)
    }
  }

  function invalidateSeriesDetail(kind: AssetAdminKind, seriesId: number): void {
    const map = kind === 'STICKER' ? stickerDetailBySeries : canvasDetailBySeries
    map.delete(seriesId)
  }

  function invalidateAll(kind?: AssetAdminKind): void {
    collectionsLoadedAt.value = 0
    if (!kind || kind === 'STICKER') {
      stickerSeriesByCol.clear()
      stickerDetailBySeries.clear()
    }
    if (!kind || kind === 'CANVAS_SET') {
      canvasSeriesByCol.clear()
      canvasDetailBySeries.clear()
    }
  }

  return {
    collections,
    collectionsLoadedAt,
    getCachedCollections,
    ensureCollections,
    getCachedSeriesSummary,
    loadSeriesSummary,
    setSeriesSummaryCache,
    getCachedSeriesDetail,
    loadSeriesDetail,
    invalidateCollections,
    invalidateCollectionSeries,
    invalidateSeriesDetail,
    invalidateAll
  }
})

