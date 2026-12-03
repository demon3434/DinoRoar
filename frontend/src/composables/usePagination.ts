import { computed, ref } from 'vue'

/**
 * 通用列表分页状态管理。
 */
export function usePagination(initialPageSize = 20) {
  const page = ref(1)
  const pageSize = ref(initialPageSize)
  const total = ref(0)

  const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))

  function resetPage() {
    page.value = 1
  }

  return {
    page,
    pageSize,
    total,
    totalPages,
    resetPage
  }
}

