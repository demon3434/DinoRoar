<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import apiClient from '@/api/client'
import { fetchAdminCollections, type AssetCollectionItem } from '@/api/collections'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useZipExportImport } from '@/composables/useZipExportImport'
import { useCollectionDrilldown } from '@/composables/useCollectionDrilldown'
import AssetSeriesHeader from '@/components/common/AssetSeriesHeader.vue'
import CollectionFolderGrid from '@/components/common/CollectionFolderGrid.vue'
import CollectionBreadcrumbBar from '@/components/common/CollectionBreadcrumbBar.vue'
import MoveToCollectionModal from '@/components/common/MoveToCollectionModal.vue'
import SeriesEditModal, { type EditableSeriesItem } from '@/components/common/SeriesEditModal.vue'
import StickerImportModal from './components/StickerImportModal.vue'
import StickerUploadCropModal from './components/StickerUploadCropModal.vue'
import StickerDetailModal from './components/StickerDetailModal.vue'
import StickerSeriesCard from './components/StickerSeriesCard.vue'
import StickerAddSeriesModal from './components/StickerAddSeriesModal.vue'

interface StickerItem {
  id: number
  name: string
  image_url: string
  exchange_price?: number
  sort_order?: number
  is_active?: boolean
}

interface StickerSeries {
  id: number
  collection_id?: number | null
  collection_name?: string | null
  name: string
  sort_order: number
  is_active: boolean
  stickers: StickerItem[]
}

const collections = ref<AssetCollectionItem[]>([])
const seriesList = ref<StickerSeries[]>([])
const loading = ref(false)
const searchKeyword = ref('')
const currentDetailSeries = ref<StickerSeries | null>(null)
const isDetailModalOpen = ref(false)
const isAddSeriesModalOpen = ref(false)
const isAddStickerModalOpen = ref(false)
const editingSticker = ref<StickerItem | null>(null)
const isEditSeriesModalOpen = ref(false)
const editingSeriesTarget = ref<EditableSeriesItem | null>(null)

const visibleCollections = computed(() =>
  collections.value.filter((col) => seriesList.value.some((s) => s.collection_id === col.id))
)

let resolveVisibleSeries = (): StickerSeries[] => seriesList.value

const {
  isExportMode,
  selectedExportSeriesIds,
  importZipInputRef,
  isImportPreviewModalOpen,
  importTempToken,
  importZipFileName,
  importSeriesList,
  importSpecVersion,
  importPackCollections,
  toggleExportMode,
  toggleExportSelect,
  toggleExportSelectBatch,
  toggleSelectAllExport,
  handleExportSubmit,
  triggerImportZipFile,
  handleImportZipFileSelect
} = useZipExportImport<StickerSeries, any>({
  getVisibleSeries: () => resolveVisibleSeries(),
  exportUrl: '/api/stickers/admin/export',
  importPreviewUrl: '/api/stickers/admin/import/preview',
  exportFilePrefix: 'dinoroar_stickers_export',
  emptyExportTip: '请至少选择一个需要导出的系列！',
  exportSuccessTip: '贴纸包已成功生成并下载！',
  parsingTip: '正在解析贴纸包，请稍候...'
})

const {
  activeCollectionId,
  activeCollection,
  viewMode,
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
} = useCollectionDrilldown<StickerSeries>({
  collections: visibleCollections,
  seriesList,
  searchKeyword,
  isExportMode,
  getChildNames: (s) => (s.stickers || []).map((stk) => stk.name),
  onSeriesReorder: async (orderedIds) => {
    await apiClient.post('/api/stickers/admin/series/reorder', { ordered_ids: orderedIds })
    showToast('合集内系列排序更新成功！', 'success')
  }
})
resolveVisibleSeries = () => displayedSeries.value

const collectionDefaultSeriesSort = computed(() => {
  const list = activeCollectionId.value !== null ? displayedSeries.value : seriesList.value
  if (list.length === 0) return 1
  return list.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0) + 1
})

const allVisibleExportSelected = computed(
  () =>
    displayedSeries.value.length > 0 &&
    displayedSeries.value.every((s) => selectedExportSeriesIds.value.includes(s.id))
)

const defaultStickerSort = computed(() => {
  const stickers = currentDetailSeries.value?.stickers || []
  if (stickers.length === 0) return 1
  const maxSort = stickers.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0)
  return maxSort + 1
})

async function loadData() {
  loading.value = true
  try {
    const [colRes, serRes]: any[] = await Promise.all([
      fetchAdminCollections(),
      apiClient.get('/api/stickers/config?for_admin=true')
    ])
    collections.value = colRes || []
    seriesList.value = serRes || []
    ensureValidActiveCollection()
    if (currentDetailSeries.value) {
      const refreshed = seriesList.value.find((s) => s.id === currentDetailSeries.value!.id)
      if (refreshed) currentDetailSeries.value = refreshed
    }
  } catch {
    // 全局拦截器统一处理提示
  } finally {
    loading.value = false
  }
}

function openDetailModal(series: StickerSeries) {
  if (isExportMode.value) {
    toggleExportSelect(series.id)
    return
  }
  currentDetailSeries.value = series
  isDetailModalOpen.value = true
}

function openEditSeriesModal(series: StickerSeries) {
  editingSeriesTarget.value = {
    id: series.id,
    collection_id: series.collection_id,
    name: series.name,
    sort_order: series.sort_order,
    is_active: series.is_active
  }
  isEditSeriesModalOpen.value = true
}

async function handleToggleSeriesActive(e: Event, series: StickerSeries) {
  e.stopPropagation()
  try {
    const res: any = await apiClient.post(`/api/stickers/admin/series/${series.id}/toggle-active`, {
      is_active: !series.is_active
    })
    series.is_active = res.is_active
    showToast(series.is_active ? `已启用「${series.name}」` : `已停用「${series.name}」`, 'info')
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function handleToggleStickerActive(sticker: StickerItem) {
  const nextActive = sticker.is_active === false
  try {
    const res: any = await apiClient.post(`/api/stickers/admin/stickers/${sticker.id}/toggle-active`, {
      is_active: nextActive
    })
    sticker.is_active = res.is_active
    showToast(sticker.is_active ? `已启用贴纸「${sticker.name}」` : `已停用贴纸「${sticker.name}」`, 'info')
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function promptDeleteSeries(e: Event, series: StickerSeries) {
  e.stopPropagation()
  if (series.name === '3D恐龙' || series.id === 1) {
    showToast('系统内置贴纸系列不可删除，但可以停用', 'warning')
    return
  }
  const confirmed = await showConfirm({
    title: '删除贴纸系列确认',
    message: `确定要删除系列「${series.name}」吗？系列下的所有贴纸将被彻底清除！`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!confirmed) return
  try {
    await apiClient.delete(`/api/stickers/admin/series/${series.id}`)
    showToast(`已删除系列「${series.name}」`, 'success')
    await loadData()
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function promptDeleteSingleSticker(sticker: StickerItem) {
  if (currentDetailSeries.value?.name === '3D恐龙' || currentDetailSeries.value?.id === 1) {
    showToast('系统内置贴纸不可删除，但可以停用', 'warning')
    return
  }
  const confirmed = await showConfirm({
    title: '删除贴纸确认',
    message: `确定要删除贴纸「${sticker.name}」吗？`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!confirmed) return
  try {
    await apiClient.delete(`/api/stickers/admin/stickers/${sticker.id}`)
    showToast(`已删除贴纸「${sticker.name}」`, 'success')
    await loadData()
  } catch {
    // 全局拦截器统一处理提示
  }
}

async function handleCreateSeries(data: { collection_id: number; name: string; sort_order: number }) {
  try {
    await apiClient.post('/api/stickers/admin/series', data)
    showToast('贴纸系列创建成功！', 'success')
    isAddSeriesModalOpen.value = false
    await loadData()
    enterCollection(data.collection_id)
  } catch {
    // 全局拦截器统一处理提示
  }
}

onMounted(() => {
  loadData()
})
</script>

<template>
  <div class="content-container">
    <input
      ref="importZipInputRef"
      type="file"
      accept=".zip"
      style="display: none;"
      @change="handleImportZipFileSelect"
    />

    <AssetSeriesHeader
      title="🦄 贴纸管理"
      import-label="📥 导入贴纸包"
      v-model:search-keyword="searchKeyword"
      :is-export-mode="isExportMode"
      :selected-export-count="selectedExportSeriesIds.length"
      :all-export-selected="allVisibleExportSelected"
      @trigger-import="triggerImportZipFile"
      @toggle-export-mode="toggleExportMode"
      @toggle-select-all-export="toggleSelectAllExport"
      @submit-export="handleExportSubmit"
      @create-series="isAddSeriesModalOpen = true"
    />

    <div v-if="loading" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <div class="spinner" style="margin: 0 auto 12px;"></div>
      加载主题合集与贴纸系列中...
    </div>

    <template v-else-if="viewMode === 'COLLECTIONS'">
      <CollectionFolderGrid
        v-if="visibleCollections.length > 0"
        :collections="visibleCollections"
        :all-series="seriesList"
        asset-type="STICKER"
        :is-export-mode="isExportMode"
        :selected-export-series-ids="selectedExportSeriesIds"
        @enter="enterCollection"
        @toggle-collection-export="toggleExportSelectBatch"
      />
      <div v-else style="text-align: center; padding: 60px; color: var(--text-muted);">
        当前尚无包含贴纸系列的主题合集，可点击右上角「+ 新建系列」选择归属合集创建
      </div>
    </template>

    <template v-else>
      <CollectionBreadcrumbBar
        v-if="viewMode === 'SERIES'"
        :collections="visibleCollections"
        :active-collection="activeCollection"
        :series-count="displayedSeries.length"
        :is-batch-move-mode="isBatchMoveMode"
        :selected-move-count="selectedMoveSeriesIds.length"
        :is-export-mode="isExportMode"
        asset-type="STICKER"
        @back="exitToCollections"
        @switch-collection="enterCollection"
        @toggle-batch-move="toggleBatchMoveMode"
        @open-batch-move="openMoveModalFor(selectedMoveSeriesIds)"
      />
      <div v-else style="margin-bottom: 14px; font-size: 0.85rem; color: var(--text-muted); font-weight: 700;">
        🔍 穿透搜索命中 {{ displayedSeries.length }} 个贴纸系列（清空搜索词返回合集视角）
      </div>

      <div v-if="displayedSeries.length === 0" style="text-align: center; padding: 60px; color: var(--text-muted);">
        <span style="font-size: 2.5rem; display: block; margin-bottom: 12px; opacity: 0.6;">📂</span>
        {{ viewMode === 'SERIES' ? '该主题合集下暂无贴纸系列，可点击右上角新建或导入' : '未搜索到匹配的贴纸系列' }}
      </div>

      <div v-else class="folder-grid">
        <StickerSeriesCard
          v-for="series in displayedSeries"
          :key="series.id"
          :series="series"
          :is-export-mode="isExportMode"
          :is-selected-for-export="selectedExportSeriesIds.includes(series.id)"
          :is-batch-move-mode="isBatchMoveMode"
          :is-selected-for-move="selectedMoveSeriesIds.includes(series.id)"
          :collection-badge-name="viewMode === 'SEARCH' ? (series.collection_name || `#${series.collection_id}`) : null"
          @click="openDetailModal(series)"
          @toggle-active="handleToggleSeriesActive($event, series)"
          @move-collection="openMoveModalFor([series.id])"
          @toggle-move-select="toggleMoveSelect(series.id)"
          @delete="promptDeleteSeries($event, series)"
          @edit-series="openEditSeriesModal"
          @toggle-export="toggleExportSelect(series.id)"
          @dragstart="seriesDrag.handleDragStart($event, series)"
          @dragover="seriesDrag.handleDragOver"
          @dragenter="seriesDrag.handleDragEnter"
          @dragleave="seriesDrag.handleDragLeave"
          @drop="seriesDrag.handleDrop($event, series)"
          @dragend="seriesDrag.handleDragEnd"
        />
      </div>
    </template>

    <StickerDetailModal
      v-model:open="isDetailModalOpen"
      :series="currentDetailSeries"
      @open-add-sticker="editingSticker = null; isAddStickerModalOpen = true"
      @open-edit-sticker="(s) => { editingSticker = s; isAddStickerModalOpen = true }"
      @toggle-sticker-active="handleToggleStickerActive"
      @prompt-delete-single="promptDeleteSingleSticker"
      @reorder-success="loadData"
      @batch-delete-success="loadData"
    />

    <StickerAddSeriesModal
      v-model="isAddSeriesModalOpen"
      :collections="collections"
      :all-series="seriesList"
      :default-collection-id="activeCollectionId"
      :default-sort-order="collectionDefaultSeriesSort"
      @confirm="handleCreateSeries"
    />

    <SeriesEditModal
      v-model:open="isEditSeriesModalOpen"
      asset-type="STICKER"
      :series="editingSeriesTarget"
      :collections="collections"
      :all-series="seriesList"
      @saved="loadData"
    />

    <StickerUploadCropModal
      :open="isAddStickerModalOpen"
      :series-id="currentDetailSeries?.id || null"
      :series-name="currentDetailSeries?.name"
      :default-sort-order="defaultStickerSort"
      :editing-sticker="editingSticker"
      @update:open="(val) => { isAddStickerModalOpen = val; if (!val) editingSticker = null }"
      @saved="loadData"
    />

    <StickerImportModal
      v-model:open="isImportPreviewModalOpen"
      :zip-file-name="importZipFileName"
      :temp-token="importTempToken"
      :series-list="importSeriesList"
      :spec-version="importSpecVersion"
      :pack-collections="importPackCollections"
      :existing-collections="collections"
      :default-collection-id="activeCollectionId"
      @import-success="loadData"
    />

    <MoveToCollectionModal
      v-model:open="isMoveModalOpen"
      asset-type="STICKER"
      :series-ids="movingSeriesIds"
      :collections="collections"
      :current-collection-id="activeCollectionId"
      @moved="isBatchMoveMode = false; selectedMoveSeriesIds = []; loadData()"
    />
  </div>
</template>
