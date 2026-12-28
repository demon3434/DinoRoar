import { ref, type Ref } from 'vue'
import apiClient from '@/api/client'
import {
  fetchAssetIoConfig,
  getImportLimitMbByKind,
  LONG_EXPORT_TIMEOUT_MS,
  type AssetIoKind,
  type ExportPrepareResponse
} from '@/api/assetIo'
import { triggerNativeUrlDownload } from '@/utils/download'
import { formatFileSize } from '@/utils/format'
import { showToast } from '@/utils/toast'

export interface ImportPackCollectionMeta {
  name: string
  description?: string
  cover_file?: string
  cover_b64?: string
  matched_collection_id?: number | null
  matched_collection_name?: string | null
  will_create?: boolean
  will_create_new?: boolean
}

export interface ZipExportImportOptions<TSeries extends { id: number }, TImportSeries> {
  assetKind: AssetIoKind
  getVisibleSeries: () => TSeries[]
  getVisibleCollectionIds?: () => number[]
  isCollectionLayer?: () => boolean
  exportPrepareUrl: string
  importPreviewUrl: string
  emptyExportTip: string
  exportSuccessTip: string
  parsingTip: string
}

/**
 * 贴纸/画布通用的 ZIP 批量导出与导入预览状态管理：
 * - 导出走 prepare 签发票据 -> 浏览器原生流式下载（零 JS Blob OOM）；
 * - 导入前读取最新配置做本地秒级超限拦截，上传展示实时进度条浮层。
 */
export function useZipExportImport<TSeries extends { id: number }, TImportSeries = any>(
  options: ZipExportImportOptions<TSeries, TImportSeries>
) {
  const isExportMode = ref(false)
  const selectedExportSeriesIds = ref<number[]>([])
  const selectedExportCollectionIds = ref<number[]>([])

  const importZipInputRef = ref<HTMLInputElement | null>(null)
  const isImportPreviewModalOpen = ref(false)
  const importTempToken = ref('')
  const importZipFileName = ref('')
  const importSeriesList = ref<TImportSeries[]>([]) as Ref<TImportSeries[]>
  const importSpecVersion = ref('1.0')
  const importPackCollections = ref<ImportPackCollectionMeta[]>([])

  const transferOpen = ref(false)
  const transferMode = ref<'upload' | 'pack'>('upload')
  const transferTitle = ref('')
  const transferSubtitle = ref('')
  const transferProgress = ref(0)
  const transferLoadedBytes = ref(0)
  const transferTotalBytes = ref(0)

  function toggleExportMode() {
    isExportMode.value = !isExportMode.value
    selectedExportSeriesIds.value = []
    selectedExportCollectionIds.value = []
  }

  function toggleExportSelect(seriesId: number) {
    if (selectedExportSeriesIds.value.includes(seriesId)) {
      selectedExportSeriesIds.value = selectedExportSeriesIds.value.filter((id) => id !== seriesId)
    } else {
      selectedExportSeriesIds.value.push(seriesId)
    }
  }

  function toggleExportCollection(collectionId: number) {
    if (selectedExportCollectionIds.value.includes(collectionId)) {
      selectedExportCollectionIds.value = selectedExportCollectionIds.value.filter(
        (id) => id !== collectionId
      )
    } else {
      selectedExportCollectionIds.value.push(collectionId)
    }
  }

  function toggleExportSelectBatch(seriesIds: number[]) {
    if (seriesIds.length === 0) return
    const currentSet = new Set(selectedExportSeriesIds.value)
    const allSelected = seriesIds.every((id) => currentSet.has(id))
    if (allSelected) {
      const dropSet = new Set(seriesIds)
      selectedExportSeriesIds.value = selectedExportSeriesIds.value.filter((id) => !dropSet.has(id))
    } else {
      for (const id of seriesIds) {
        if (!currentSet.has(id)) currentSet.add(id)
      }
      selectedExportSeriesIds.value = Array.from(currentSet)
    }
  }

  function toggleSelectAllExport() {
    if (options.isCollectionLayer?.() && options.getVisibleCollectionIds) {
      const colIds = options.getVisibleCollectionIds()
      if (colIds.length === 0) return
      const currentSet = new Set(selectedExportCollectionIds.value)
      const allSelected = colIds.every((id) => currentSet.has(id))
      if (allSelected) {
        const dropSet = new Set(colIds)
        selectedExportCollectionIds.value = selectedExportCollectionIds.value.filter(
          (id) => !dropSet.has(id)
        )
      } else {
        colIds.forEach((id) => currentSet.add(id))
        selectedExportCollectionIds.value = Array.from(currentSet)
      }
      return
    }
    const visible = options.getVisibleSeries()
    const visibleIds = visible.map((s) => s.id)
    if (visibleIds.length === 0) return
    const currentSet = new Set(selectedExportSeriesIds.value)
    const allSelected = visibleIds.every((id) => currentSet.has(id))
    if (allSelected) {
      const dropSet = new Set(visibleIds)
      selectedExportSeriesIds.value = selectedExportSeriesIds.value.filter((id) => !dropSet.has(id))
    } else {
      visibleIds.forEach((id) => currentSet.add(id))
      selectedExportSeriesIds.value = Array.from(currentSet)
    }
  }

  async function handleExportSubmit() {
    if (
      selectedExportSeriesIds.value.length === 0 &&
      selectedExportCollectionIds.value.length === 0
    ) {
      showToast(options.emptyExportTip, 'warning')
      return
    }
    const payload: { series_ids?: number[]; collection_ids?: number[] } = {}
    if (selectedExportSeriesIds.value.length > 0) {
      payload.series_ids = selectedExportSeriesIds.value
    }
    if (selectedExportCollectionIds.value.length > 0) {
      payload.collection_ids = selectedExportCollectionIds.value
    }
    transferMode.value = 'pack'
    transferTitle.value = '📦 正在服务端打包导出压缩包...'
    transferSubtitle.value = '大体积图片采用零重压直存打包，完成后将由浏览器原生下载落盘...'
    transferProgress.value = 0
    transferOpen.value = true
    try {
      const res = (await apiClient.post(options.exportPrepareUrl, payload, {
        timeout: LONG_EXPORT_TIMEOUT_MS
      })) as ExportPrepareResponse
      triggerNativeUrlDownload(res.download_url, res.filename)
      showToast(`${options.exportSuccessTip}（${formatFileSize(res.size_bytes)}）`, 'success')
      isExportMode.value = false
      selectedExportSeriesIds.value = []
      selectedExportCollectionIds.value = []
    } catch {
      // 错误已由 apiClient 统一弹窗
    } finally {
      transferOpen.value = false
    }
  }

  function triggerImportZipFile() {
    if (importZipInputRef.value) {
      importZipInputRef.value.value = ''
      importZipInputRef.value.click()
    }
  }

  async function handleImportZipFileSelect(e: Event) {
    const target = e.target as HTMLInputElement
    if (!target.files || !target.files[0]) return
    const file = target.files[0]
    if (!file.name.toLowerCase().endsWith('.zip')) {
      showToast('请上传标准的 .zip 格式压缩包！', 'warning')
      return
    }

    // 上传前读取最新限额做秒级本地拦截
    try {
      const cfg = await fetchAssetIoConfig(true)
      const limitMb = getImportLimitMbByKind(cfg, options.assetKind)
      const limitBytes = limitMb * 1024 * 1024
      if (file.size > limitBytes) {
        showToast(
          `所选文件大小 ${formatFileSize(file.size)}，超过当前导入上限 ${limitMb} MB。请前往「系统维护」调高上限！`,
          'warning'
        )
        return
      }
    } catch {
      // 配置拉取失败时回退由后端流式校验拦截
    }

    const formData = new FormData()
    formData.append('file', file)

    transferMode.value = 'upload'
    transferTitle.value = options.parsingTip
    transferSubtitle.value = ''
    transferProgress.value = 0
    transferLoadedBytes.value = 0
    transferTotalBytes.value = file.size
    transferOpen.value = true

    try {
      const res: any = await apiClient.post(options.importPreviewUrl, formData, {
        headers: { 'Content-Type': 'multipart/form-data' },
        timeout: 0,
        onUploadProgress: (evt) => {
          const total = evt.total || file.size
          transferLoadedBytes.value = evt.loaded
          transferTotalBytes.value = total
          transferProgress.value =
            total > 0 ? Math.min(100, Math.round((evt.loaded / total) * 100)) : 0
        }
      })
      importTempToken.value = res.temp_token
      importZipFileName.value = file.name
      importSeriesList.value = res.series_list || []
      importSpecVersion.value = res.spec_version || '1.0'
      importPackCollections.value = res.collections || []
      isImportPreviewModalOpen.value = true
    } catch {
      // 错误已由 apiClient 统一弹窗
    } finally {
      transferOpen.value = false
    }
  }

  return {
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
    toggleExportSelectBatch,
    toggleSelectAllExport,
    handleExportSubmit,
    triggerImportZipFile,
    handleImportZipFileSelect
  }
}
