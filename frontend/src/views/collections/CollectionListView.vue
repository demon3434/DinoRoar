<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { showToast } from '@/utils/toast'
import { showConfirm } from '@/composables/useConfirm'
import { useDragReorder } from '@/composables/useDragReorder'
import {
  fetchAdminCollections,
  reorderAdminCollections,
  toggleAdminCollectionActive,
  deleteAdminCollection,
  type AssetCollectionItem
} from '@/api/collections'
import CollectionCard from './components/CollectionCard.vue'
import CollectionFormModal from './components/CollectionFormModal.vue'

const router = useRouter()
const collections = ref<AssetCollectionItem[]>([])
const loading = ref(false)
const searchKeyword = ref('')
const isModalOpen = ref(false)
const editingCollection = ref<AssetCollectionItem | null>(null)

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

const {
  handleDragStart,
  handleDragOver,
  handleDragEnter,
  handleDragLeave,
  handleDrop,
  handleDragEnd
} = useDragReorder<AssetCollectionItem>({
  getList: () => collections.value,
  setList: (next) => {
    collections.value = next
  },
  itemSelector: '.collection-card',
  isDisabled: () => searchKeyword.value.trim().length > 0,
  onReorder: async (orderedIds) => {
    await reorderAdminCollections(orderedIds)
    collections.value.forEach((c, idx) => {
      c.sort_order = idx + 1
    })
    showToast('主题合集全局排序已更新！', 'success')
  }
})

async function loadData() {
  loading.value = true
  try {
    collections.value = await fetchAdminCollections()
  } catch {
    // 全局拦截器统一提示
  } finally {
    loading.value = false
  }
}

function openCreateModal() {
  editingCollection.value = null
  isModalOpen.value = true
}

function openEditModal(col: AssetCollectionItem) {
  editingCollection.value = col
  isModalOpen.value = true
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
    showToast(updated.is_active ? `已重新启用「${col.name}」` : `已停用「${col.name}」`, 'info')
  } catch {
    // 全局拦截器统一提示
  }
}

async function handleDelete(col: AssetCollectionItem) {
  const totalSeries = (col.sticker_series_count || 0) + (col.canvas_series_count || 0)
  if (totalSeries > 0) {
    showToast(`合集「${col.name}」下仍有 ${totalSeries} 个系列，请先迁移或删除后再删除！`, 'warning')
    return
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
    await loadData()
  } catch {
    // 全局拦截器统一提示
  }
}

function jumpToStickers(col: AssetCollectionItem) {
  router.push({ path: '/admin/stickers', query: { collectionId: String(col.id) } })
}

function jumpToCanvases(col: AssetCollectionItem) {
  router.push({ path: '/admin/canvases', query: { collectionId: String(col.id) } })
}

onMounted(() => {
  loadData()
})
</script>

<template>
  <div class="content-container">
    <header class="asset-series-header" style="display: flex; justify-content: space-between; align-items: center; gap: 16px; flex-wrap: wrap; margin-bottom: 24px;">
      <div>
        <h2 style="font-size: 1.4rem; font-weight: 800; margin: 0; color: var(--text-main);">
          📚 主题合集管理
        </h2>
        <p style="margin: 4px 0 0; font-size: 0.82rem; color: var(--text-muted);">
          统筹贴纸与画布共用的顶层主题合集（支持 4:3 封面裁切、全局拖拽排序及多品类联动下架）
        </p>
      </div>

      <div style="display: flex; gap: 12px; align-items: center; flex-wrap: wrap;">
        <input
          v-model="searchKeyword"
          type="text"
          placeholder="🔍 搜索合集名称/简介..."
          class="form-control"
          style="width: 210px; height: 38px; margin: 0; font-size: 0.84rem;"
        />
        <button type="button" class="btn btn-primary-purple" style="height: 38px; padding: 0 16px;" @click="openCreateModal">
          + 新建主题合集
        </button>
      </div>
    </header>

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
        @edit="openEditModal"
        @toggle-active="handleToggleActive"
        @delete="handleDelete"
        @jump-stickers="jumpToStickers"
        @jump-canvases="jumpToCanvases"
        @dragstart="handleDragStart($event, col)"
        @dragover="handleDragOver"
        @dragenter="handleDragEnter"
        @dragleave="handleDragLeave"
        @drop="handleDrop($event, col)"
        @dragend="handleDragEnd"
      />
    </div>

    <CollectionFormModal
      v-model:open="isModalOpen"
      :editing-collection="editingCollection"
      :default-sort-order="defaultSortOrder"
      :total-count="collections.length"
      @saved="loadData"
    />
  </div>
</template>

