import { computed, ref, type Ref } from 'vue'
import { showToast } from '@/utils/toast'

export interface AssetSeriesBase {
  id: number
  name: string
  sort_order: number
  is_active: boolean
}

export interface AssetSeriesListOptions<TSeries extends AssetSeriesBase> {
  seriesList: Ref<TSeries[]>
  getChildNames: (series: TSeries) => string[]
  onRename: (series: TSeries, newName: string) => Promise<void>
  renameSuccessText?: (newName: string) => string
}

/**
 * 贴纸/画布系列列表通用搜索、默认排序与原地重命名逻辑。
 */
export function useAssetSeriesList<TSeries extends AssetSeriesBase>(
  options: AssetSeriesListOptions<TSeries>
) {
  const searchKeyword = ref('')
  const editingSeriesId = ref<number | null>(null)

  const filteredSeries = computed(() => {
    const kw = searchKeyword.value.trim().toLowerCase()
    if (!kw) return options.seriesList.value
    return options.seriesList.value.filter(
      (s) =>
        s.name.toLowerCase().includes(kw) ||
        options.getChildNames(s).some((childName) => childName.toLowerCase().includes(kw))
    )
  })

  const defaultSeriesSort = computed(() => {
    if (options.seriesList.value.length === 0) return 1
    const maxSort = options.seriesList.value.reduce(
      (max, s) => Math.max(max, Number(s.sort_order) || 0),
      0
    )
    return maxSort + 1
  })

  function startRenameSeries(series: TSeries) {
    editingSeriesId.value = series.id
  }

  function cancelRenameSeries() {
    editingSeriesId.value = null
  }

  async function handleSaveSeriesRename(newName: string) {
    if (!editingSeriesId.value) return
    const id = editingSeriesId.value
    const target = options.seriesList.value.find((s) => s.id === id)
    if (!target) {
      editingSeriesId.value = null
      return
    }

    const trimmed = newName.trim()
    if (!trimmed) {
      showToast('系列名称不能为空！', 'warning')
      editingSeriesId.value = null
      return
    }

    if (trimmed === target.name) {
      editingSeriesId.value = null
      return
    }

    const oldName = target.name
    try {
      await options.onRename(target, trimmed)
      target.name = trimmed
      showToast(
        options.renameSuccessText ? options.renameSuccessText(trimmed) : '系列名称修改成功！',
        'success'
      )
    } catch {
      target.name = oldName
    } finally {
      editingSeriesId.value = null
    }
  }

  return {
    searchKeyword,
    editingSeriesId,
    filteredSeries,
    defaultSeriesSort,
    startRenameSeries,
    cancelRenameSeries,
    handleSaveSeriesRename
  }
}

