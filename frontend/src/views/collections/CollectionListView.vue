<script setup lang="ts">
import { ref, computed, watch, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useDragReorder } from '@/composables/useDragReorder'
import { triggerNativeUrlDownload } from '@/utils/download'
import { formatFileSize } from '@/utils/format'
import {
  estimateCollectionBundleExport,
  fetchAssetIoConfig,
  prepareCollectionBundleExport,
  previewCollectionBundleImport,
  type CollectionBundleEstimateResponse
} from '@/api/assetIo'
import {
  reorderAdminCollections,
  toggleAdminCollectionActive,
  deleteAdminCollection,
  type AssetCollectionItem
} from '@/api/collections'
import { useAssetAdminCacheStore } from '@/stores/assetAdminCache'
import UploadTransferOverlay from '@/components/common/UploadTransferOverlay.vue'
import CollectionCard from './components/CollectionCard.vue'
import CollectionFormModal from './components/CollectionFormModal.vue'
import CollectionExportToolbar from './components/CollectionExportToolbar.vue'
import CollectionBundleImportModal from './components/CollectionBundleImportModal.vue'

const router = useRouter()
const cache = useAssetAdminCacheStore()
const collections = ref<AssetCollectionItem[]>([])
const loading = ref(false)
const searchKeyword = ref('')
const isModalOpen = ref(false)
const editingCollection = ref<AssetCollectionItem | null>(null)

// 导出模式与异步非阻塞体积估算状态
const isExportMode = ref(false)
const includeStickers = ref(true)
const includeCanvases = ref(true)
const selectedExportIds = ref<number[]>([])
const exportEstimate = ref<CollectionBundleEstimateResponse | null>(null)
const estimating = ref(false)
const estimateSlow = ref(false)
let estimateSeq = 0
let estimateTimer: ReturnType<typeof setTimeout> | null = null
let slowTimer: ReturnType<typeof setTimeout> | null = null

// 导入综合包与传输进度浮层状态
const importInputRef = ref<HTMLInputElement | null>(null)
const isImportModalOpen = ref(false)
const importTempToken = ref('')
const importZipFileName = ref('')
const importPackType = ref<'collection_bundle' | 'stickers' | 'canvases'>('collection_bundle')
const importSpecVersion = ref('2.0')
const importPackCollections = ref<any[]>([])
const importStickerSeriesList = ref<any[]>([])
const importCanvasSeriesList = ref<any[]>([])

const transferOpen = ref(false)
const transferMode = ref<'upload' | 'pack'>('upload')
const transferTitle = ref('')
const transferSubtitle = ref('')
const transferProgress = ref(0)
const transferLoadedBytes = ref(0)
const transferTotalBytes = ref(0)

const filteredCollections = computed(() => {
  const kw = searchKeyword.value.trim().toLowerCase()
  if (!kw) return collections.value
  return collections.value.filter(
    (c) =>
      c.name.toLowerCase().includes(kw) ||
      (c.description || '').toLowerCase().includes(kw) ||
      String(c.id).includes(kw)
  )
})

const defaultSortOrder = computed(() => {
  if (collections.value.length === 0) return 1
  return collections.value.reduce((m, c) => Math.max(m, Number(c.sort_order) || 0), 0) + 1
})

function isExportSelectable(col: AssetCollectionItem): boolean {
  const stCount = includeStickers.value ? col.sticker_series_count || 0 : 0
  const cvCount = includeCanvases.value ? col.canvas_series_count || 0 : 0
  return stCount + cvCount > 0
}

function getExportDisabledReason(col: AssetCollectionItem): string {
  const total = (col.sticker_series_count || 0) + (col.canvas_series_count || 0)
  if (total === 0) return '0 系列不可导出'
  if (includeStickers.value && !includeCanvases.value) return '无贴纸系列'
  if (includeCanvases.value && !includeStickers.value) return '无画布系列'
  return '不可导出'
}

const selectableVisibleIds = computed(() =>
  filteredCollections.value.filter(isExportSelectable).map((c) => c.id)
)

const allSelectableSelected = computed(
  () =>
    selectableVisibleIds.value.length > 0 &&
    selectableVisibleIds.value.every((id) => selectedExportIds.value.includes(id))
)

function clearEstimateTimers() {
  if (estimateTimer) clearTimeout(estimateTimer)
  if (slowTimer) clearTimeout(slowTimer)
  estimateTimer = null
  slowTimer = null
}

function scheduleEstimate() {
  clearEstimateTimers()
  estimateSeq += 1
  const currentSeq = estimateSeq
  exportEstimate.value = null
  estimateSlow.value = false

  if (!isExportMode.value || selectedExportIds.value.length === 0) {
    estimating.value = false
    return
  }

  estimating.value = true
  estimateTimer = setTimeout(async () => {
    slowTimer = setTimeout(() => {
      if (currentSeq === estimateSeq && estimating.value) {
        estimateSlow.value = true
      }
    }, 1500)
    try {
      const res = await estimateCollectionBundleExport(
        {
          collection_ids: [...selectedExportIds.value],
          include_stickers: includeStickers.value,
          include_canvases: includeCanvases.value
        },
        true
      )
      if (currentSeq === estimateSeq) {
        exportEstimate.value = res
      }
    } catch {
      // 非阻塞降级：估算失败不弹窗干扰，确认导出时再做校验
    } finally {
      if (currentSeq === estimateSeq) {
        estimating.value = false
        estimateSlow.value = false
        if (slowTimer) clearTimeout(slowTimer)
      }
    }
  }, 250)
}

watch([isExportMode, selectedExportIds, includeStickers, includeCanvases], scheduleEstimate, {
  deep: true
})

function toggleExportMode() {
  isExportMode.value = !isExportMode.value
  selectedExportIds.value = []
  if (isExportMode.value) {
    includeStickers.value = true
    includeCanvases.value = true
  }
}

function pruneInvalidSelections() {
  const validSet = new Set(collections.value.filter(isExportSelectable).map((c) => c.id))
  selectedExportIds.value = selectedExportIds.value.filter((id) => validSet.has(id))
}

function handleToggleStickers() {
  if (includeStickers.value && !includeCanvases.value) {
    showToast('至少需要勾选「贴纸」或「画布」其中一个品类！', 'warning')
    return
  }
  includeStickers.value = !includeStickers.value
  pruneInvalidSelections()
}

function handleToggleCanvases() {
  if (includeCanvases.value && !includeStickers.value) {
    showToast('至少需要勾选「贴纸」或「画布」其中一个品类！', 'warning')
    return
  }
  includeCanvases.value = !includeCanvases.value
  pruneInvalidSelections()
}

function handleToggleExportCol(col: AssetCollectionItem) {
  if (!isExportSelectable(col)) return
  if (selectedExportIds.value.includes(col.id)) {
    selectedExportIds.value = selectedExportIds.value.filter((id) => id !== col.id)
  } else {
    selectedExportIds.value.push(col.id)
  }
}

function handleToggleSelectAll() {
  const targetIds = selectableVisibleIds.value
  if (targetIds.length === 0) return
  if (allSelectableSelected.value) {
    const dropSet = new Set(targetIds)
    selectedExportIds.value = selectedExportIds.value.filter((id) => !dropSet.has(id))
  } else {
    const merged = new Set([...selectedExportIds.value, ...targetIds])
    selectedExportIds.value = Array.from(merged)
  }
}

async function handleSubmitExport() {
  if (selectedExportIds.value.length === 0) {
    showToast('请至少选择一个需要导出的主题合集！', 'warning')
    return
  }
  if (exportEstimate.value?.exceeds_limit) {
    const limitText =
      exportEstimate.value.limit_mb === 0
        ? '不限制'
        : `${exportEstimate.value.limit_mb} MB`
    showToast(
      `预计体积约 ${formatFileSize(exportEstimate.value.estimated_bytes)}，超过当前上限 ${limitText}。请减少勾选或前往「系统维护」调高上限（填 0 不限制）。`,
      'warning'
    )
    return
  }

  transferMode.value = 'pack'
  transferTitle.value = '📦 正在校验体积并打包主题导出包...'
  transferSubtitle.value = exportEstimate.value
    ? `预计原始素材约 ${formatFileSize(exportEstimate.value.estimated_bytes)}，完成后将由浏览器原生下载落盘...`
    : '正在服务端核算预估体积并按原文件直存打包，请稍候...'
  transferProgress.value = 0
  transferOpen.value = true

  try {
    const res = await prepareCollectionBundleExport({
      collection_ids: [...selectedExportIds.value],
      include_stickers: includeStickers.value,
      include_canvases: includeCanvases.value
    })
    triggerNativeUrlDownload(res.download_url, res.filename)
    showToast(`导出包已生成（${formatFileSize(res.size_bytes)}），已开始浏览器下载！`, 'success')
    isExportMode.value = false
    selectedExportIds.value = []
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    transferOpen.value = false
  }
}

function triggerImportBundle() {
  if (importInputRef.value) {
    importInputRef.value.value = ''
    importInputRef.value.click()
  }
}

async function handleImportFileChange(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  if (!file.name.toLowerCase().endsWith('.zip')) {
    showToast('请上传标准的 .zip 格式主题合集包或资源包！', 'warning')
    return
  }

  try {
    const cfg = await fetchAssetIoConfig(true)
    const limitMb = cfg.collection_import_max_mb
    if (file.size > limitMb * 1024 * 1024) {
      showToast(
        `所选文件大小 ${formatFileSize(file.size)}，超过当前主题包导入上限 ${limitMb} MB。请前往「系统维护」调高上限！`,
        'warning'
      )
      return
    }
  } catch {
    // 忽略预检拉取失败，交给后端流式校验
  }

  transferMode.value = 'upload'
  transferTitle.value = '📤 正在上传并解析主题包...'
  transferSubtitle.value = ''
  transferProgress.value = 0
  transferLoadedBytes.value = 0
  transferTotalBytes.value = file.size
  transferOpen.value = true

  try {
    const res = await previewCollectionBundleImport(file, (loaded, total) => {
      transferLoadedBytes.value = loaded
      transferTotalBytes.value = total
      transferProgress.value = total > 0 ? Math.min(100, Math.round((loaded / total) * 100)) : 0
    })
    importTempToken.value = res.temp_token
    importZipFileName.value = file.name
    importPackType.value = res.pack_type
    importSpecVersion.value = res.spec_version || '2.0'
    importPackCollections.value = res.collections || []
    importStickerSeriesList.value = res.sticker_series_list || []
    importCanvasSeriesList.value = res.canvas_series_list || []
    isImportModalOpen.value = true
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    transferOpen.value = false
  }
}

const {
  handleDragStart,
  handleDragOver,
  handleDragEnter,
  handleDragLeave,
  handleDrop,
  handleDragEnd
} = useDragReorder<AssetCollectionItem>({
  getList: () => collections.value,
  setList: (next) => { collections.value = next },
  itemSelector: '.collection-card',
  isDisabled: () => isExportMode.value || searchKeyword.value.trim().length > 0,
  onReorder: async (orderedIds) => {
    await reorderAdminCollections(orderedIds)
    collections.value.forEach((c, idx) => { c.sort_order = idx + 1 })
    cache.invalidateAll()
    showToast('主题合集全局排序已更新！', 'success')
  }
})

async function loadData(force = false) {
  const cached = cache.getCachedCollections()
  if (cached && !force) {
    collections.value = cached
    loading.value = false
    cache.ensureCollections({ silentRefresh: true, onUpdated: (rows) => { collections.value = rows } }).catch(() => {})
    return
  }
  loading.value = !cached
  try {
    collections.value = await cache.ensureCollections({ force })
  } catch {
    // 全局拦截器统一提示
  } finally {
    loading.value = false
  }
}

async function handleCollectionSaved() {
  cache.invalidateAll()
  await loadData(true)
}

async function handleToggleActive(col: AssetCollectionItem) {
  const nextActive = !col.is_active
  if (!nextActive) {
    const ok = await showConfirm({
      title: '停用主题合集确认',
      message: `确定要停用主题合集「${col.name}」吗？停用后，该合集下所有贴纸与画布将立即从商城下架（已购用户仍保留历史使用权）。`,
      confirmText: '确认停用',
      type: 'warning'
    })
    if (!ok) return
  }
  try {
    const updated = await toggleAdminCollectionActive(col.id, nextActive)
    col.is_active = updated.is_active
    cache.invalidateAll()
    showToast(updated.is_active ? `已重新启用「${col.name}」` : `已停用「${col.name}」`, 'info')
  } catch {}
}

async function handleDelete(col: AssetCollectionItem) {
  const totalSeries = (col.sticker_series_count || 0) + (col.canvas_series_count || 0)
  if (totalSeries > 0) {
    return showToast(`合集「${col.name}」下仍有 ${totalSeries} 个系列，请先迁移或删除后再删除！`, 'warning')
  }
  const ok = await showConfirm({
    title: '删除空主题合集确认',
    message: `确定要删除主题合集「${col.name}」吗？此操作不可撤销。`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!ok) return
  try {
    await deleteAdminCollection(col.id)
    showToast(`已删除主题合集「${col.name}」`, 'success')
    cache.invalidateAll()
    await loadData(true)
  } catch {}
}

function jumpToStickers(col: AssetCollectionItem) {
  router.push({ path: '/admin/stickers', query: { collectionId: String(col.id) } })
}

function jumpToCanvases(col: AssetCollectionItem) {
  router.push({ path: '/admin/canvases', query: { collectionId: String(col.id) } })
}

onMounted(() => loadData())
onBeforeUnmount(() => clearEstimateTimers())
</script>

<template>
  <div class="content-container">
    <input ref="importInputRef" type="file" accept=".zip" style="display: none;" @change="handleImportFileChange" />

    <header class="asset-series-header" style="display: flex; justify-content: space-between; align-items: center; gap: 16px; flex-wrap: wrap; margin-bottom: 18px;">
      <div>
        <h2 style="font-size: 1.4rem; font-weight: 800; margin: 0; color: var(--text-main);">📚 主题合集管理</h2>
        <p style="margin: 4px 0 0; font-size: 0.82rem; color: var(--text-muted);">
          统筹贴纸与画布共用的顶层主题合集（支持按主题导出综合包、4:3 封面裁切与全局拖拽排序）
        </p>
      </div>

      <div style="display: flex; gap: 10px; align-items: center; flex-wrap: wrap;">
        <input v-model="searchKeyword" type="text" placeholder="🔍 搜索合集名称/简介..." class="form-control" style="width: 200px; height: 38px; margin: 0; font-size: 0.84rem;" />
        <template v-if="!isExportMode">
          <button type="button" class="btn-outline-purple" style="height: 38px; padding: 0 14px; margin: 0; white-space: nowrap;" @click="triggerImportBundle">📥 导入主题包</button>
          <button type="button" class="btn-outline-purple" style="height: 38px; padding: 0 14px; margin: 0; white-space: nowrap;" @click="toggleExportMode">📦 批量导出</button>
          <button type="button" class="btn btn-primary-purple" style="height: 38px; padding: 0 16px; margin: 0; white-space: nowrap;" @click="editingCollection = null; isModalOpen = true">+ 新建主题合集</button>
        </template>
      </div>
    </header>

    <CollectionExportToolbar
      v-if="isExportMode"
      :include-stickers="includeStickers"
      :include-canvases="includeCanvases"
      :selected-count="selectedExportIds.length"
      :selectable-count="selectableVisibleIds.length"
      :all-selected="allSelectableSelected"
      :estimate="exportEstimate"
      :estimating="estimating"
      :estimate-slow="estimateSlow"
      @toggle-stickers="handleToggleStickers"
      @toggle-canvases="handleToggleCanvases"
      @toggle-select-all="handleToggleSelectAll"
      @submit-export="handleSubmitExport"
      @exit-export="toggleExportMode"
    />

    <div v-if="loading" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <div class="spinner" style="margin: 0 auto 12px;"></div>
      加载主题合集中...
    </div>

    <div v-else-if="filteredCollections.length === 0" style="text-align: center; padding: 60px; color: var(--text-muted);">
      <span style="font-size: 2.5rem; display: block; margin-bottom: 12px; opacity: 0.6;">📚</span>
      未找到匹配任何主题合集
    </div>

    <div v-else class="collections-grid">
      <CollectionCard
        v-for="col in filteredCollections"
        :key="col.id"
        :collection="col"
        :is-export-mode="isExportMode"
        :is-selected-for-export="selectedExportIds.includes(col.id)"
        :export-selectable="isExportSelectable(col)"
        :export-disabled-reason="getExportDisabledReason(col)"
        @edit="(c) => { editingCollection = c; isModalOpen = true }"
        @toggle-active="handleToggleActive"
        @delete="handleDelete"
        @jump-stickers="jumpToStickers"
        @jump-canvases="jumpToCanvases"
        @toggle-export="handleToggleExportCol"
        @dragstart="handleDragStart($event, col)"
        @dragover="handleDragOver"
        @dragenter="handleDragEnter"
        @dragleave="handleDragLeave"
        @drop="handleDrop($event, col)"
        @dragend="handleDragEnd"
      />
    </div>

    <CollectionFormModal v-model:open="isModalOpen" :editing-collection="editingCollection" :default-sort-order="defaultSortOrder" :total-count="collections.length" @saved="handleCollectionSaved" />
    <CollectionBundleImportModal
      v-model:open="isImportModalOpen"
      :zip-file-name="importZipFileName"
      :temp-token="importTempToken"
      :pack-type="importPackType"
      :spec-version="importSpecVersion"
      :pack-collections="importPackCollections"
      :existing-collections="collections"
      :sticker-series-list="importStickerSeriesList"
      :canvas-series-list="importCanvasSeriesList"
      @import-success="handleCollectionSaved"
    />
    <UploadTransferOverlay :open="transferOpen" :mode="transferMode" :title="transferTitle" :subtitle="transferSubtitle" :progress="transferProgress" :loaded-bytes="transferLoadedBytes" :total-bytes="transferTotalBytes" />
  </div>
</template>
