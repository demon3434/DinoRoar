export interface DragReorderOptions<T extends { id: number }> {
  getList: () => T[]
  setList: (next: T[]) => void
  itemSelector: string
  isDisabled?: () => boolean
  onReorder: (orderedIds: number[]) => Promise<void>
}

/**
 * 通用 HTML5 拖拽排序控制器（用于系列文件夹与详情内条目排序）。
 */
export function useDragReorder<T extends { id: number }>(options: DragReorderOptions<T>) {
  let draggedItem: T | null = null

  function clearAllOverClasses() {
    document.querySelectorAll(`${options.itemSelector}.over`).forEach((el) => {
      el.classList.remove('over')
    })
  }

  function handleDragStart(e: DragEvent, item: T) {
    if (options.isDisabled?.()) return
    draggedItem = item
    if (e.dataTransfer) {
      e.dataTransfer.effectAllowed = 'move'
      e.dataTransfer.setData('text/plain', String(item.id))
    }
  }

  function handleDragOver(e: DragEvent) {
    e.preventDefault()
    if (e.dataTransfer) {
      e.dataTransfer.dropEffect = 'move'
    }
  }

  function handleDragEnter(e: DragEvent) {
    const target = (e.target as HTMLElement | null)?.closest(options.itemSelector)
    if (target) target.classList.add('over')
  }

  function handleDragLeave(e: DragEvent) {
    const target = (e.target as HTMLElement | null)?.closest(options.itemSelector)
    if (target) target.classList.remove('over')
  }

  async function handleDrop(e: DragEvent, targetItem: T) {
    e.preventDefault()
    const target = (e.target as HTMLElement | null)?.closest(options.itemSelector)
    if (target) target.classList.remove('over')

    if (!draggedItem || draggedItem.id === targetItem.id) {
      draggedItem = null
      return
    }

    const list = [...options.getList()]
    const fromIdx = list.findIndex((item) => item.id === draggedItem!.id)
    const toIdx = list.findIndex((item) => item.id === targetItem.id)

    if (fromIdx !== -1 && toIdx !== -1) {
      const [moved] = list.splice(fromIdx, 1)
      if (moved) {
        list.splice(toIdx, 0, moved)
        options.setList(list)
        try {
          await options.onReorder(list.map((item) => item.id))
        } catch {
          // 错误已由全局 apiClient 拦截器统一提示
        }
      }
    }
    draggedItem = null
  }

  function handleDragEnd() {
    clearAllOverClasses()
    draggedItem = null
  }

  return {
    handleDragStart,
    handleDragOver,
    handleDragEnter,
    handleDragLeave,
    handleDrop,
    handleDragEnd
  }
}

