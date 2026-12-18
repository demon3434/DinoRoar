import { ref, computed, watch, type Ref } from 'vue'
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
  seriesList: Ref<TSeries[]>
  searchKeyword: Ref<string>
  isExportMode: Ref<boolean>
  getChildNames: (series: TSeries) => string[]
  onSeriesReorder: (orderedIds: number[]) => Promise<void>
}

/**
 * 贴纸/画布管理端通用的二级主题合集下钻、穿透搜索、合集与系列分域拖拽及批量移动状态控制。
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

  function syncCollectionFromRoute() {
    const raw = route.query.collectionId
    if (typeof raw === 'string' && /^\d+$/.test(raw)) {
      activeCollectionId.value = Number(raw)
    } else {
      activeCollectionId.value = null
    }
  }

  watch(() => route.query.collectionId, syncCollectionFromRoute, { immediate: true })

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
    return options.seriesList.value
      .filter((s) => s.collection_id === activeCollectionId.value)
      .slice()
      .sort((a, b) => (a.sort_order - b.sort_order) || (a.id - b.id))
  })

  const passThroughSearchResults = computed<TSeries[]>(() => {
    const kw = options.searchKeyword.value.trim().toLowerCase()
    if (!kw) return []
    const colNameById = new Map(options.collections.value.map((c) => [c.id, c.name]))
    return options.seriesList.value.filter((s) => {
      const colName = (s.collection_name || colNameById.get(s.collection_id || -1) || '').toLowerCase()
      return (
        colName.includes(kw) ||
        s.name.toLowerCase().includes(kw) ||
        options.getChildNames(s).some((child) => child.toLowerCase().includes(kw))
      )
    })
  })

  const displayedSeries = computed<TSeries[]>(() => {
    if (viewMode.value === 'SEARCH') return passThroughSearchResults.value
    if (viewMode.value === 'SERIES') return seriesInActiveCollection.value
    return options.seriesList.value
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

  // 合集第 1 层禁止调整合集排序（合集排序统一收口至「主题合集管理」）
  // 第 2 层合集内系列拖拽排序（严禁混入其他合集系列）
  const seriesDrag = useDragReorder<TSeries>({
    getList: () => seriesInActiveCollection.value,
    setList: (nextInCol) => {
      const otherSeries = options.seriesList.value.filter(
        (s) => s.collection_id !== activeCollectionId.value
      )
      nextInCol.forEach((s, idx) => {
        s.sort_order = idx + 1
      })
      options.seriesList.value = [...otherSeries, ...nextInCol]
    },
    itemSelector: '.folder-card',
    isDisabled: () =>
      options.isExportMode.value || isBatchMoveMode.value || viewMode.value !== 'SERIES',
    onReorder: async (orderedIds) => {
      await options.onSeriesReorder(orderedIds)
    }
  })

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
    seriesInActiveCollection,
    displayedSeries,
    isBatchMoveMode,
    selectedMoveSeriesIds,
    isMoveModalOpen,
    movingSeriesIds,
    enterCollection,
    exitToCollections,
    ensureValidActiveCollection,
    toggleBatchMoveMode,
    toggleMoveSelect,
    openMoveModalFor,
    seriesDrag
  }
}

