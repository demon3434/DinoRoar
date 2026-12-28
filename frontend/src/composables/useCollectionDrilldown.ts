import { ref, computed, watch, onBeforeUnmount, type Ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import type { AssetCollectionItem } from '@/api/collections'
import { useDragReorder } from '@/composables/useDragReorder'
import { showToast } from '@/utils/toast'

export interface DrilldownSeriesBase {
  id: number
  collection_id?: number | null
  collection_name?: string | null
  name: string
  sort_order: number
  is_active: boolean
}

export interface CollectionDrilldownOptions<TSeries extends DrilldownSeriesBase> {
  collections: Ref<AssetCollectionItem[]>
  /** 当前合集已加载的系列摘要列表（按需单合集加载） */
  activeSeriesList: Ref<TSeries[]>
  searchKeyword: Ref<string>
  isExportMode: Ref<boolean>
  /** 服务端穿透搜索回调（由调用方结合 250ms 防抖与 requestSeq 实现） */
  onSearchRemote: (keyword: string) => Promise<TSeries[]>
  onSeriesReorder: (orderedIds: number[]) => Promise<void>
}

/**
 * 贴纸/画布管理端通用的二级主题合集按需下钻、250ms 防抖服务端穿透搜索、
 * 合集内拖拽排序及批量移动状态控制（已彻底解耦全量 seriesList）。
 */
export function useCollectionDrilldown<TSeries extends DrilldownSeriesBase>(
  options: CollectionDrilldownOptions<TSeries>
) {
  const route = useRoute()
  const router = useRouter()

  const activeCollectionId = ref<number | null>(null)
  const isBatchMoveMode = ref(false)
  const selectedMoveSeriesIds = ref<number[]>([])
  const isMoveModalOpen = ref(false)
  const movingSeriesIds = ref<number[]>([])

  const searchResults = ref<TSeries[]>([]) as Ref<TSeries[]>
  const searching = ref(false)
  let searchTimer: ReturnType<typeof setTimeout> | null = null
  let searchSeq = 0

  function syncCollectionFromRoute() {
    const raw = route.query.collectionId
    if (typeof raw === 'string' && /^\d+$/.test(raw)) {
      activeCollectionId.value = Number(raw)
    } else {
      activeCollectionId.value = null
    }
  }

  watch(() => route.query.collectionId, syncCollectionFromRoute, { immediate: true })

  watch(
    () => options.searchKeyword.value,
    (rawKw) => {
      if (searchTimer) {
        clearTimeout(searchTimer)
        searchTimer = null
      }
      const kw = rawKw.trim()
      if (!kw) {
        searchSeq += 1
        searchResults.value = []
        searching.value = false
        return
      }
      searching.value = true
      const seq = ++searchSeq
      searchTimer = setTimeout(async () => {
        try {
          const rows = await options.onSearchRemote(kw)
          if (seq === searchSeq) {
            searchResults.value = rows || []
          }
        } catch {
          if (seq === searchSeq) {
            searchResults.value = []
          }
        } finally {
          if (seq === searchSeq) {
            searching.value = false
          }
        }
      }, 250)
    }
  )

  onBeforeUnmount(() => {
    if (searchTimer) {
      clearTimeout(searchTimer)
      searchTimer = null
    }
  })

  const activeCollection = computed<AssetCollectionItem | null>(() => {
    if (activeCollectionId.value === null) return null
    return options.collections.value.find((c) => c.id === activeCollectionId.value) || null
  })

  const viewMode = computed<'SEARCH' | 'SERIES' | 'COLLECTIONS'>(() => {
    if (options.searchKeyword.value.trim().length > 0) return 'SEARCH'
    if (activeCollectionId.value !== null) return 'SERIES'
    return 'COLLECTIONS'
  })

  const seriesInActiveCollection = computed<TSeries[]>(() => {
    if (activeCollectionId.value === null) return []
    return options.activeSeriesList.value
      .slice()
      .sort((a, b) => (a.sort_order - b.sort_order) || (a.id - b.id))
  })

  const displayedSeries = computed<TSeries[]>(() => {
    if (viewMode.value === 'SEARCH') return searchResults.value
    if (viewMode.value === 'SERIES') return seriesInActiveCollection.value
    return []
  })

  function enterCollection(collectionId: number) {
    activeCollectionId.value = collectionId
    isBatchMoveMode.value = false
    selectedMoveSeriesIds.value = []
    router.replace({ query: { ...route.query, collectionId: String(collectionId) } })
  }

  function exitToCollections() {
    activeCollectionId.value = null
    isBatchMoveMode.value = false
    selectedMoveSeriesIds.value = []
    const nextQuery = { ...route.query }
    delete nextQuery.collectionId
    router.replace({ query: nextQuery })
  }

  function toggleBatchMoveMode() {
    isBatchMoveMode.value = !isBatchMoveMode.value
    selectedMoveSeriesIds.value = []
  }

  function toggleMoveSelect(seriesId: number) {
    if (selectedMoveSeriesIds.value.includes(seriesId)) {
      selectedMoveSeriesIds.value = selectedMoveSeriesIds.value.filter((id) => id !== seriesId)
    } else {
      selectedMoveSeriesIds.value.push(seriesId)
    }
  }

  function openMoveModalFor(seriesIds: number[]) {
    if (seriesIds.length === 0) {
      showToast('请先勾选至少一个系列！', 'warning')
      return
    }
    movingSeriesIds.value = [...seriesIds]
    isMoveModalOpen.value = true
  }

  // 仅支持合集内系列拖拽排序
  const seriesDrag = useDragReorder<TSeries>({
    getList: () => seriesInActiveCollection.value,
    setList: (nextInCol) => {
      nextInCol.forEach((s, idx) => {
        s.sort_order = idx + 1
      })
      options.activeSeriesList.value = nextInCol
    },
    itemSelector: '.folder-card',
    isDisabled: () =>
      options.isExportMode.value || isBatchMoveMode.value || viewMode.value !== 'SERIES',
    onReorder: async (orderedIds) => {
      await options.onSeriesReorder(orderedIds)
    }
  })

  async function rerunSearch() {
    const kw = options.searchKeyword.value.trim()
    if (!kw) return
    const seq = ++searchSeq
    searching.value = true
    try {
      const rows = await options.onSearchRemote(kw)
      if (seq === searchSeq) {
        searchResults.value = rows || []
      }
    } catch {
      if (seq === searchSeq) {
        searchResults.value = []
      }
    } finally {
      if (seq === searchSeq) {
        searching.value = false
      }
    }
  }

  function ensureValidActiveCollection() {
    if (
      activeCollectionId.value !== null &&
      !options.collections.value.some((c) => c.id === activeCollectionId.value)
    ) {
      exitToCollections()
    }
  }

  return {
    activeCollectionId,
    activeCollection,
    viewMode,
    searching,
    searchResults,
    seriesInActiveCollection,
    displayedSeries,
    isBatchMoveMode,
    selectedMoveSeriesIds,
    isMoveModalOpen,
    movingSeriesIds,
    enterCollection,
    exitToCollections,
    ensureValidActiveCollection,
    rerunSearch,
    toggleBatchMoveMode,
    toggleMoveSelect,
    openMoveModalFor,
    seriesDrag
  }
}
