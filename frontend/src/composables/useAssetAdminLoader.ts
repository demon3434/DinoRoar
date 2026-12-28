import { ref, type Ref } from 'vue'
import type { AssetCollectionItem } from '@/api/collections'
import type { AssetAdminKind } from '@/api/assetAdmin'
import { useAssetAdminCacheStore } from '@/stores/assetAdminCache'

export interface AssetAdminLoaderOptions<TSummary, TDetail extends { id: number; collection_id?: number | null }> {
  kind: AssetAdminKind
  getActiveCollectionId: () => number | null
  isDetailModalOpen: () => boolean
  ensureValidActiveCollection: () => void
  onCollectionChanged?: () => void
  currentDetailSeries: Ref<TDetail | null>
  collections: Ref<AssetCollectionItem[]>
  activeSeriesList: Ref<TSummary[]>
}

/**
 * 贴纸/画布管理端共用的三层按需加载与局部刷新控制器（复用 Pinia 分桶缓存 store）。
 * 抽离自 StickerListView 与 CanvasListView，确保两页均严格低于 500 行上限。
 */
export function useAssetAdminLoader<
  TSummary extends { id: number; collection_id?: number | null; name: string; sort_order: number; is_active: boolean },
  TDetail extends { id: number; collection_id?: number | null }
>(options: AssetAdminLoaderOptions<TSummary, TDetail>) {
  const cache = useAssetAdminCacheStore()
  const loadingCollections = ref(false)
  const loadingSeries = ref(false)
  const loadingDetail = ref(false)

  async function loadCollections(force = false) {
    const cached = cache.getCachedCollections()
    if (cached && !force) {
      options.collections.value = cached
      loadingCollections.value = false
      options.ensureValidActiveCollection()
      cache
        .ensureCollections({
          silentRefresh: true,
          onUpdated: (rows) => {
            options.collections.value = rows
            options.ensureValidActiveCollection()
          }
        })
        .catch(() => {})
      return
    }
    loadingCollections.value = !cached
    try {
      options.collections.value = await cache.ensureCollections({ force })
      options.ensureValidActiveCollection()
    } catch {
      // 全局拦截器统一处理提示
    } finally {
      loadingCollections.value = false
    }
  }

  async function loadActiveCollectionSeries(colId: number, force = false) {
    const cached = cache.getCachedSeriesSummary<TSummary>(options.kind, colId)
    if (cached && !force) {
      options.activeSeriesList.value = cached
      loadingSeries.value = false
      cache
        .loadSeriesSummary<any>(options.kind, colId, {
          onUpdated: (rows) => {
            if (options.getActiveCollectionId() === colId) options.activeSeriesList.value = rows
          }
        })
        .catch(() => {})
      return
    }
    loadingSeries.value = !cached
    try {
      const rows = (await cache.loadSeriesSummary<any>(options.kind, colId, { force })) as TSummary[]
      if (options.getActiveCollectionId() === colId) options.activeSeriesList.value = rows
    } catch {
      if (options.getActiveCollectionId() === colId && !cached) options.activeSeriesList.value = []
    } finally {
      if (options.getActiveCollectionId() === colId) loadingSeries.value = false
    }
  }

  async function refreshSeriesDetail(seriesId: number, force = false) {
    const cached = cache.getCachedSeriesDetail<TDetail>(options.kind, seriesId)
    if (cached && !force) {
      options.currentDetailSeries.value = cached
      loadingDetail.value = false
      cache
        .loadSeriesDetail<any>(options.kind, seriesId, {
          onUpdated: (d) => {
            if (options.currentDetailSeries.value?.id === seriesId) {
              options.currentDetailSeries.value = d
            }
          }
        })
        .catch(() => {})
      return
    }
    loadingDetail.value = !cached
    try {
      const detail = (await cache.loadSeriesDetail<any>(options.kind, seriesId, { force })) as TDetail
      if (options.currentDetailSeries.value?.id === seriesId || options.isDetailModalOpen()) {
        options.currentDetailSeries.value = detail
      }
    } catch {
      // 全局拦截器统一处理提示
    } finally {
      loadingDetail.value = false
    }
  }

  async function refreshAffectedAfterItemChange(seriesId: number, colId?: number | null) {
    cache.invalidateSeriesDetail(options.kind, seriesId)
    cache.invalidateCollections()
    const targetColId =
      colId ?? options.currentDetailSeries.value?.collection_id ?? options.getActiveCollectionId()
    if (targetColId != null) cache.invalidateCollectionSeries(options.kind, targetColId)
    const activeCol = options.getActiveCollectionId()
    await Promise.all([
      options.isDetailModalOpen() ? refreshSeriesDetail(seriesId, true) : Promise.resolve(),
      activeCol !== null ? loadActiveCollectionSeries(activeCol, true) : Promise.resolve(),
      loadCollections(true)
    ])
  }

  async function invalidateAndReloadAll(targetColId?: number | null) {
    cache.invalidateAll(options.kind)
    await loadCollections(true)
    const colId = targetColId ?? options.getActiveCollectionId()
    if (colId !== null) await loadActiveCollectionSeries(colId, true)
  }

  return {
    cache,
    loadingCollections,
    loadingSeries,
    loadingDetail,
    loadCollections,
    loadActiveCollectionSeries,
    refreshSeriesDetail,
    refreshAffectedAfterItemChange,
    invalidateAndReloadAll
  }
}

