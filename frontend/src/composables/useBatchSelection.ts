import { computed, ref } from 'vue'

export interface BatchSelectionOptions<T extends { id: number }> {
  getItems: () => T[]
  isSelectable?: (item: T) => boolean
}

/**
 * 通用批量勾选与删除模式状态机。
 */
export function useBatchSelection<T extends { id: number }>(options: BatchSelectionOptions<T>) {
  const isBatchMode = ref(false)
  const selectedIds = ref<number[]>([])

  const selectableItems = computed(() => {
    const items = options.getItems() || []
    return options.isSelectable ? items.filter(options.isSelectable) : items
  })

  const isAllSelected = computed(() => {
    return (
      selectableItems.value.length > 0 &&
      selectedIds.value.length === selectableItems.value.length
    )
  })

  function enterBatchMode() {
    isBatchMode.value = true
  }

  function exitBatchMode() {
    isBatchMode.value = false
    selectedIds.value = []
  }

  function toggleSelect(id: number) {
    const target = options.getItems().find((it) => it.id === id)
    if (target && options.isSelectable && !options.isSelectable(target)) return

    if (selectedIds.value.includes(id)) {
      selectedIds.value = selectedIds.value.filter((itemId) => itemId !== id)
    } else {
      selectedIds.value.push(id)
    }
  }

  function toggleSelectAll(e: Event) {
    const checked = (e.target as HTMLInputElement).checked
    selectedIds.value = checked ? selectableItems.value.map((item) => item.id) : []
  }

  return {
    isBatchMode,
    selectedIds,
    selectableItems,
    isAllSelected,
    enterBatchMode,
    exitBatchMode,
    toggleSelect,
    toggleSelectAll
  }
}

