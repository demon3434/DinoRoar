import { ref, type Ref } from 'vue'
import apiClient from '@/api/client'
import { triggerBlobDownload } from '@/utils/download'
import { showToast } from '@/utils/toast'

export interface ImportPackCollectionMeta {
  name: string
  description?: string
  cover_file?: string
  cover_b64?: string
  matched_collection_id?: number | null
  matched_collection_name?: string | null
  will_create?: boolean
}

export interface ZipExportImportOptions<TSeries extends { id: number }, TImportSeries> {
  getVisibleSeries: () => TSeries[]
  exportUrl: string
  importPreviewUrl: string
  exportFilePrefix: string
  emptyExportTip: string
  exportSuccessTip: string
  parsingTip: string
}

/**
 * 贴纸/画布通用的 ZIP 批量导出与导入预览状态管理（支持 2.0/1.0 规范与按合集全选）。
 */
export function useZipExportImport<TSeries extends { id: number }, TImportSeries = any>(
  options: ZipExportImportOptions<TSeries, TImportSeries>
) {
  const isExportMode = ref(false)
  const selectedExportSeriesIds = ref<number[]>([])

  const importZipInputRef = ref<HTMLInputElement | null>(null)
  const isImportPreviewModalOpen = ref(false)
  const importTempToken = ref('')
  const importZipFileName = ref('')
  const importSeriesList = ref<TImportSeries[]>([]) as Ref<TImportSeries[]>
  const importSpecVersion = ref('1.0')
  const importPackCollections = ref<ImportPackCollectionMeta[]>([])

  function toggleExportMode() {
    isExportMode.value = !isExportMode.value
    selectedExportSeriesIds.value = []
  }

  function toggleExportSelect(seriesId: number) {
    if (selectedExportSeriesIds.value.includes(seriesId)) {
      selectedExportSeriesIds.value = selectedExportSeriesIds.value.filter((id) => id !== seriesId)
    } else {
      selectedExportSeriesIds.value.push(seriesId)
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
    if (selectedExportSeriesIds.value.length === 0) {
      showToast(options.emptyExportTip, 'warning')
      return
    }
    try {
      const res: any = await apiClient.post(
        options.exportUrl,
        { series_ids: selectedExportSeriesIds.value },
        { responseType: 'blob' }
      )
      const dateStr = new Date().toISOString().slice(0, 10)
      triggerBlobDownload(res, `${options.exportFilePrefix}_${dateStr}.zip`)
      showToast(options.exportSuccessTip, 'success')
      isExportMode.value = false
      selectedExportSeriesIds.value = []
    } catch {
      // 错误已由 apiClient 统一弹窗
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

    const formData = new FormData()
    formData.append('file', file)

    try {
      showToast(options.parsingTip, 'info')
      const res: any = await apiClient.post(options.importPreviewUrl, formData, {
        headers: { 'Content-Type': 'multipart/form-data' }
      })
      importTempToken.value = res.temp_token
      importZipFileName.value = file.name
      importSeriesList.value = res.series_list || []
      importSpecVersion.value = res.spec_version || '1.0'
      importPackCollections.value = res.collections || []
      isImportPreviewModalOpen.value = true
    } catch {
      // 错误已由 apiClient 统一弹窗
    }
  }

  return {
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
  }
}
