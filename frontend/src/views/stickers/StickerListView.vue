<script setup lang="ts">
import { ref, computed, watch, onMounted } from 'vue'
import apiClient from '@/api/client'
import type { AssetCollectionItem } from '@/api/collections'
import {
  fetchStickerSeriesSummary,
  type StickerItem,
  type StickerSeriesDetail,
  type StickerSeriesSummary
} from '@/api/assetAdmin'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useZipExportImport } from '@/composables/useZipExportImport'
import { useCollectionDrilldown } from '@/composables/useCollectionDrilldown'
import { useAssetAdminLoader } from '@/composables/useAssetAdminLoader'
import AssetSeriesHeader from '@/components/common/AssetSeriesHeader.vue'
import CollectionFolderGrid from '@/components/common/CollectionFolderGrid.vue'
import CollectionBreadcrumbBar from '@/components/common/CollectionBreadcrumbBar.vue'
import MoveToCollectionModal from '@/components/common/MoveToCollectionModal.vue'
import SeriesEditModal, { type EditableSeriesItem } from '@/components/common/SeriesEditModal.vue'
import UploadTransferOverlay from '@/components/common/UploadTransferOverlay.vue'
import StickerImportModal from './components/StickerImportModal.vue'
import StickerUploadCropModal from './components/StickerUploadCropModal.vue'
import StickerDetailModal from './components/StickerDetailModal.vue'
import StickerSeriesCard from './components/StickerSeriesCard.vue'
import StickerAddSeriesModal from './components/StickerAddSeriesModal.vue'

const collections = ref<AssetCollectionItem[]>([])
const activeSeriesList = ref<StickerSeriesSummary[]>([])
const searchKeyword = ref('')
const currentDetailSeries = ref<StickerSeriesDetail | null>(null)
const isDetailModalOpen = ref(false)
const isAddSeriesModalOpen = ref(false)
const isAddStickerModalOpen = ref(false)
const editingSticker = ref<StickerItem | null>(null)
const isEditSeriesModalOpen = ref(false)
const editingSeriesTarget = ref<EditableSeriesItem | null>(null)

const visibleCollections = computed(() =>
  collections.value.filter((col) => (col.sticker_series_count || 0) > 0)
)
let resolveViewMode = (): 'SEARCH' | 'SERIES' | 'COLLECTIONS' => 'COLLECTIONS'
let resolveVisibleSeries = (): StickerSeriesSummary[] => activeSeriesList.value

const {
  isExportMode,
  selectedExportSeriesIds,
  selectedExportCollectionIds,
  importZipInputRef,
  isImportPreviewModalOpen,
  importTempToken,
  importZipFileName,
  importSeriesList,
  importSpecVersion,
  importPackCollections,
  transferOpen,
  transferMode,
  transferTitle,
  transferSubtitle,
  transferProgress,
  transferLoadedBytes,
  transferTotalBytes,
  toggleExportMode,
  toggleExportSelect,
  toggleExportCollection,
  toggleSelectAllExport,
  handleExportSubmit,
  triggerImportZipFile,
  handleImportZipFileSelect
} = useZipExportImport<StickerSeriesSummary, any>({
  assetKind: 'sticker',
  getVisibleSeries: () => resolveVisibleSeries(),
  getVisibleCollectionIds: () => visibleCollections.value.map((c) => c.id),
  isCollectionLayer: () => resolveViewMode() === 'COLLECTIONS',
  exportPrepareUrl: '/api/stickers/admin/export/prepare',
  importPreviewUrl: '/api/stickers/admin/import/preview',
  emptyExportTip: '请至少选择一个需要导出的主题合集或系列！',
  exportSuccessTip: '贴纸包已成功生成，已开始浏览器下载！',
  parsingTip: '正在上传并解析贴纸包...'
})

const {
  activeCollectionId,
  activeCollection,
  viewMode,
  searching,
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
} = useCollectionDrilldown<StickerSeriesSummary>({
  collections: visibleCollections,
  activeSeriesList,
  searchKeyword,
  isExportMode,
  onSearchRemote: (kw) => fetchStickerSeriesSummary({ q: kw }),
  onSeriesReorder: async (orderedIds) => {
    await apiClient.post('/api/stickers/admin/series/reorder', { ordered_ids: orderedIds })
    if (activeCollectionId.value !== null) {
      cache.setSeriesSummaryCache('STICKER', activeCollectionId.value, activeSeriesList.value)
    }
    showToast('合集内系列排序更新成功！', 'success')
  }
})
resolveViewMode = () => viewMode.value
resolveVisibleSeries = () => displayedSeries.value

const {
  cache,
  loadingCollections,
  loadingSeries,
  loadingDetail,
  loadCollections,
  loadActiveCollectionSeries,
  refreshSeriesDetail,
  refreshAffectedAfterItemChange,
  invalidateAndReloadAll
} = useAssetAdminLoader<StickerSeriesSummary, StickerSeriesDetail>({
  kind: 'STICKER',
  getActiveCollectionId: () => activeCollectionId.value,
  isDetailModalOpen: () => isDetailModalOpen.value,
  ensureValidActiveCollection,
  currentDetailSeries,
  collections,
  activeSeriesList
})

const collectionDefaultSeriesSort = computed(() => {
  if (activeCollectionId.value !== null && activeSeriesList.value.length > 0) {
    return activeSeriesList.value.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0) + 1
  }
  return (activeCollection.value?.sticker_series_count || 0) + 1
})
const selectedExportCount = computed(() =>
  viewMode.value === 'COLLECTIONS'
    ? selectedExportCollectionIds.value.length
    : selectedExportSeriesIds.value.length
)
const allVisibleExportSelected = computed(() =>
  viewMode.value === 'COLLECTIONS'
    ? visibleCollections.value.length > 0 &&
      visibleCollections.value.every((c) => selectedExportCollectionIds.value.includes(c.id))
    : displayedSeries.value.length > 0 &&
      displayedSeries.value.every((s) => selectedExportSeriesIds.value.includes(s.id))
)
const defaultStickerSort = computed(() => {
  const stickers = currentDetailSeries.value?.stickers || []
  return stickers.length === 0
    ? 1
    : stickers.reduce((max, s) => Math.max(max, Number(s.sort_order) || 0), 0) + 1
})

watch(activeCollectionId, (colId) => {
  if (colId !== null) loadActiveCollectionSeries(colId)
  else activeSeriesList.value = []
})

function openDetailModal(series: StickerSeriesSummary) {
  if (isExportMode.value) return toggleExportSelect(series.id)
  currentDetailSeries.value = {
    id: series.id,
    collection_id: series.collection_id,
    collection_name: series.collection_name,
    name: series.name,
    sort_order: series.sort_order,
    is_active: series.is_active,
    stickers: []
  }
  isDetailModalOpen.value = true
  refreshSeriesDetail(series.id)
}

function openEditSeriesModal(series: StickerSeriesSummary) {
  editingSeriesTarget.value = {
    id: series.id,
    collection_id: series.collection_id,
    name: series.name,
    sort_order: series.sort_order,
    is_active: series.is_active
  }
  isEditSeriesModalOpen.value = true
}

async function handleSeriesEdited(info: {
  moved: boolean
  oldCollectionId: number | null
  targetCollectionId: number
  seriesId: number
}) {
  const invalidCols = [info.targetCollectionId]
  if (info.oldCollectionId != null) invalidCols.push(info.oldCollectionId)
  cache.invalidateCollectionSeries('STICKER', invalidCols)
  cache.invalidateSeriesDetail('STICKER', info.seriesId)
  cache.invalidateCollections()
  await loadCollections(true)
  if (activeCollectionId.value !== null) await loadActiveCollectionSeries(activeCollectionId.value, true)
  if (viewMode.value === 'SEARCH') await rerunSearch()
}

async function handleToggleSeriesActive(e: Event, series: StickerSeriesSummary) {
  e.stopPropagation()
  try {
    const res: any = await apiClient.post(`/api/stickers/admin/series/${series.id}/toggle-active`, {
      is_active: !series.is_active
    })
    series.is_active = res.is_active
    cache.invalidateSeriesDetail('STICKER', series.id)
    if (series.collection_id != null) cache.invalidateCollectionSeries('STICKER', series.collection_id)
    showToast(series.is_active ? `已启用「${series.name}」` : `已停用「${series.name}」`, 'info')
  } catch {}
}

async function handleToggleStickerActive(sticker: StickerItem) {
  try {
    const res: any = await apiClient.post(`/api/stickers/admin/stickers/${sticker.id}/toggle-active`, {
      is_active: sticker.is_active === false
    })
    sticker.is_active = res.is_active
    if (currentDetailSeries.value) {
      cache.invalidateSeriesDetail('STICKER', currentDetailSeries.value.id)
      if (currentDetailSeries.value.collection_id != null) {
        cache.invalidateCollectionSeries('STICKER', currentDetailSeries.value.collection_id)
      }
    }
    showToast(sticker.is_active ? `已启用贴纸「${sticker.name}」` : `已停用贴纸「${sticker.name}」`, 'info')
  } catch {}
}

async function promptDeleteSeries(e: Event, series: StickerSeriesSummary) {
  e.stopPropagation()
  if (series.name === '3D恐龙' || series.id === 1) {
    return showToast('系统内置贴纸系列不可删除，但可以停用', 'warning')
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
    cache.invalidateSeriesDetail('STICKER', series.id)
    if (series.collection_id != null) cache.invalidateCollectionSeries('STICKER', series.collection_id)
    cache.invalidateCollections()
    await loadCollections(true)
    if (activeCollectionId.value !== null) await loadActiveCollectionSeries(activeCollectionId.value, true)
    if (viewMode.value === 'SEARCH') await rerunSearch()
  } catch {}
}

async function promptDeleteSingleSticker(sticker: StickerItem) {
  if (currentDetailSeries.value?.name === '3D恐龙' || currentDetailSeries.value?.id === 1) {
    return showToast('系统内置贴纸不可删除，但可以停用', 'warning')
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
    if (currentDetailSeries.value) {
      await refreshAffectedAfterItemChange(
        currentDetailSeries.value.id,
        currentDetailSeries.value.collection_id
      )
    }
  } catch {}
}

async function handleCreateSeries(data: { collection_id: number; name: string; sort_order: number }) {
  try {
    await apiClient.post('/api/stickers/admin/series', data)
    showToast('贴纸系列创建成功！', 'success')
    isAddSeriesModalOpen.value = false
    cache.invalidateCollectionSeries('STICKER', data.collection_id)
    cache.invalidateCollections()
    await loadCollections(true)
    enterCollection(data.collection_id)
    await loadActiveCollectionSeries(data.collection_id, true)
  } catch {}
}

async function handleMovedCollections() {
  isBatchMoveMode.value = false
  selectedMoveSeriesIds.value = []
  await invalidateAndReloadAll()
  if (viewMode.value === 'SEARCH') await rerunSearch()
}

onMounted(async () => {
  await loadCollections()
  if (activeCollectionId.value !== null) loadActiveCollectionSeries(activeCollectionId.value)
})
</script>

<template>
  <div class="content-container">
    <input ref="importZipInputRef" type="file" accept=".zip" style="display: none;" @change="handleImportZipFileSelect" />
    <AssetSeriesHeader
      title="🦄 贴纸管理"
      import-label="📥 导入贴纸包"
      v-model:search-keyword="searchKeyword"
      :is-export-mode="isExportMode"
      :selected-export-count="selectedExportCount"
      :all-export-selected="allVisibleExportSelected"
      @trigger-import="triggerImportZipFile"
      @toggle-export-mode="toggleExportMode"
      @toggle-select-all-export="toggleSelectAllExport"
      @submit-export="handleExportSubmit"
      @create-series="isAddSeriesModalOpen = true"
    />

    <div v-if="loadingCollections" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <div class="spinner" style="margin: 0 auto 12px;"></div>
      加载主题合集中...
    </div>

    <template v-else-if="viewMode === 'COLLECTIONS'">
      <CollectionFolderGrid
        v-if="visibleCollections.length > 0"
        :collections="visibleCollections"
        asset-type="STICKER"
        :is-export-mode="isExportMode"
        :selected-export-collection-ids="selectedExportCollectionIds"
        @enter="enterCollection"
        @toggle-collection-export="toggleExportCollection"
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
        {{ searching ? '🔍 正在穿透搜索贴纸系列...' : `🔍 穿透搜索命中 ${displayedSeries.length} 个贴纸系列（清空搜索词返回合集视角）` }}
      </div>

      <div v-if="loadingSeries || searching" style="text-align: center; padding: 60px; color: var(--text-muted);">
        <div class="spinner" style="margin: 0 auto 12px;"></div>
        {{ searching ? '搜索贴纸系列中...' : '加载该合集贴纸系列中...' }}
      </div>

      <div v-else-if="displayedSeries.length === 0" style="text-align: center; padding: 60px; color: var(--text-muted);">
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
      :loading="loadingDetail"
      @open-add-sticker="editingSticker = null; isAddStickerModalOpen = true"
      @open-edit-sticker="(s) => { editingSticker = s; isAddStickerModalOpen = true }"
      @toggle-sticker-active="handleToggleStickerActive"
      @prompt-delete-single="promptDeleteSingleSticker"
      @reorder-success="currentDetailSeries && refreshAffectedAfterItemChange(currentDetailSeries.id, currentDetailSeries.collection_id)"
      @batch-delete-success="currentDetailSeries && refreshAffectedAfterItemChange(currentDetailSeries.id, currentDetailSeries.collection_id)"
    />
    <StickerAddSeriesModal v-model="isAddSeriesModalOpen" :collections="collections" :default-collection-id="activeCollectionId" :default-sort-order="collectionDefaultSeriesSort" @confirm="handleCreateSeries" />
    <SeriesEditModal v-model:open="isEditSeriesModalOpen" asset-type="STICKER" :series="editingSeriesTarget" :collections="collections" @saved="handleSeriesEdited" />
    <StickerUploadCropModal :open="isAddStickerModalOpen" :series-id="currentDetailSeries?.id || null" :series-name="currentDetailSeries?.name" :default-sort-order="defaultStickerSort" :editing-sticker="editingSticker" @update:open="(val) => { isAddStickerModalOpen = val; if (!val) editingSticker = null }" @saved="currentDetailSeries && refreshAffectedAfterItemChange(currentDetailSeries.id, currentDetailSeries.collection_id)" />
    <StickerImportModal v-model:open="isImportPreviewModalOpen" :zip-file-name="importZipFileName" :temp-token="importTempToken" :series-list="importSeriesList" :spec-version="importSpecVersion" :pack-collections="importPackCollections" :existing-collections="collections" :default-collection-id="activeCollectionId" @import-success="invalidateAndReloadAll()" />
    <MoveToCollectionModal v-model:open="isMoveModalOpen" asset-type="STICKER" :series-ids="movingSeriesIds" :collections="collections" :current-collection-id="activeCollectionId" @moved="handleMovedCollections" />
    <UploadTransferOverlay :open="transferOpen" :mode="transferMode" :title="transferTitle" :subtitle="transferSubtitle" :progress="transferProgress" :loaded-bytes="transferLoadedBytes" :total-bytes="transferTotalBytes" />
  </div>
</template>
