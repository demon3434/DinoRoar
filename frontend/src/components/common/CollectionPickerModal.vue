<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import type { AssetCollectionItem } from '@/api/collections'
import BaseModal from './BaseModal.vue'

type FilterTab = 'all' | 'active' | 'empty' | 'inactive'

const props = withDefaults(
  defineProps<{
    open: boolean
    collections: AssetCollectionItem[]
    selectedId?: number | null
    currentCollectionId?: number | null
    disableCollectionId?: number | null
    excludeCollectionId?: number | null
    assetType?: 'STICKER' | 'CANVAS_SET' | 'ALL'
    title?: string
    placeholder?: string
    confirmMode?: boolean
    confirmText?: string
    submitting?: boolean
    zIndex?: number
  }>(),
  {
    selectedId: null,
    currentCollectionId: null,
    disableCollectionId: null,
    excludeCollectionId: null,
    assetType: 'ALL',
    title: '📚 选择主题合集',
    placeholder: '🔍 输入主题名称、简介或 #ID 实时定位（按回车快速选中首项）...',
    confirmMode: false,
    confirmText: '确认选择',
    submitting: false,
    zIndex: 2300
  }
)

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'select', col: AssetCollectionItem): void
  (e: 'confirm', col: AssetCollectionItem): void
}>()

const keyword = ref('')
const filterTab = ref<FilterTab>('all')
const draftSelectedId = ref<number | null>(null)
const searchInputRef = ref<HTMLInputElement | null>(null)

const baseCollections = computed(() =>
  props.collections.filter((col) => !(props.excludeCollectionId && col.id === props.excludeCollectionId))
)

function getSeriesCount(col: AssetCollectionItem): number {
  if (props.assetType === 'STICKER') return col.sticker_series_count || 0
  if (props.assetType === 'CANVAS_SET') return col.canvas_series_count || 0
  return (col.sticker_series_count || 0) + (col.canvas_series_count || 0)
}

function getSeriesLabel(col: AssetCollectionItem): string {
  if (props.assetType === 'STICKER') return `贴纸 ${col.sticker_series_count || 0} 系列`
  if (props.assetType === 'CANVAS_SET') return `画布 ${col.canvas_series_count || 0} 系列`
  return `贴纸 ${col.sticker_series_count || 0} · 画布 ${col.canvas_series_count || 0}`
}

const activeCount = computed(() => baseCollections.value.filter((c) => c.is_active).length)
const inactiveCount = computed(() => baseCollections.value.filter((c) => !c.is_active).length)
const emptySeriesCount = computed(() => {
  if (props.assetType === 'ALL') return 0
  return baseCollections.value.filter((c) => getSeriesCount(c) === 0).length
})

const filteredCollections = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  return baseCollections.value.filter((col) => {
    if (filterTab.value === 'active' && !col.is_active) return false
    if (filterTab.value === 'inactive' && col.is_active) return false
    if (filterTab.value === 'empty' && getSeriesCount(col) !== 0) return false
    if (!kw) return true
    return (
      col.name.toLowerCase().includes(kw) ||
      (col.description || '').toLowerCase().includes(kw) ||
      String(col.id).includes(kw)
    )
  })
})

const highlightedId = computed(() => {
  const id = props.confirmMode ? draftSelectedId.value : props.selectedId
  return id && id !== props.disableCollectionId ? id : null
})

const draftSelectedCollection = computed(
  () => baseCollections.value.find((c) => c.id === draftSelectedId.value) || null
)

const canConfirm = computed(
  () =>
    !props.submitting &&
    Boolean(draftSelectedCollection.value) &&
    draftSelectedCollection.value?.id !== props.disableCollectionId
)

watch(
  () => props.open,
  async (isOpen) => {
    if (!isOpen) return
    keyword.value = ''
    filterTab.value = 'all'
    draftSelectedId.value = props.selectedId ?? null
    await nextTick()
    searchInputRef.value?.focus()
  }
)

function handleClose() {
  if (props.submitting) return
  emit('update:open', false)
}

function handleCardClick(col: AssetCollectionItem) {
  if (props.submitting || col.id === props.disableCollectionId) return
  if (props.confirmMode) {
    draftSelectedId.value = col.id
    return
  }
  emit('select', col)
  emit('update:open', false)
}

function handleConfirm() {
  if (!canConfirm.value || !draftSelectedCollection.value) return
  emit('confirm', draftSelectedCollection.value)
}

function handleEnterPick() {
  if (!props.confirmMode) {
    const firstValid = filteredCollections.value.find((c) => c.id !== props.disableCollectionId)
    if (firstValid) handleCardClick(firstValid)
    return
  }
  if (canConfirm.value) {
    handleConfirm()
  }
}
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="zIndex"
    :close-on-backdrop="!submitting"
    :close-on-esc="!submitting"
    dialog-style="max-width: 880px; width: 92vw; height: 80vh; max-height: 760px; display: flex; flex-direction: column; overflow: hidden; padding: 0;"
    @close="handleClose"
  >
    <!-- 固定顶栏 -->
    <div class="col-picker-header">
      <div style="display: flex; align-items: center; gap: 10px; min-width: 0;">
        <span style="font-weight: 800; font-size: 1.08rem; color: var(--text-main); white-space: nowrap;">
          {{ title }}
        </span>
        <span class="col-picker-total-badge">共 {{ baseCollections.length }} 个</span>
      </div>
      <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
    </div>

    <!-- 固定搜索与筛选条 -->
    <div class="col-picker-toolbar">
      <div style="position: relative; width: 100%;">
        <input
          ref="searchInputRef"
          v-model="keyword"
          type="text"
          class="form-control"
          :placeholder="placeholder"
          style="height: 38px; font-size: 0.86rem; margin: 0; padding-right: 34px;"
          @keydown.enter.prevent="handleEnterPick"
        />
        <button
          v-if="keyword"
          type="button"
          title="清空搜索"
          class="col-picker-clear-btn"
          @click="keyword = ''"
        >
          ✕
        </button>
      </div>

      <div class="col-picker-tabs">
        <button type="button" class="col-filter-pill" :class="{ active: filterTab === 'all' }" @click="filterTab = 'all'">
          全部 ({{ baseCollections.length }})
        </button>
        <button type="button" class="col-filter-pill" :class="{ active: filterTab === 'active' }" @click="filterTab = 'active'">
          仅启用 ({{ activeCount }})
        </button>
        <button
          v-if="assetType !== 'ALL' && emptySeriesCount > 0"
          type="button"
          class="col-filter-pill"
          :class="{ active: filterTab === 'empty' }"
          @click="filterTab = 'empty'"
        >
          0 系列空合集 ({{ emptySeriesCount }})
        </button>
        <button
          v-if="inactiveCount > 0"
          type="button"
          class="col-filter-pill"
          :class="{ active: filterTab === 'inactive' }"
          @click="filterTab = 'inactive'"
        >
          已停用 ({{ inactiveCount }})
        </button>
      </div>
    </div>

    <!-- 中间独立滚动 4 列封面网格 -->
    <div class="col-picker-scroll">
      <div v-if="filteredCollections.length === 0" class="col-picker-empty">
        未找到符合条件的主题合集，请调整搜索关键字或切换筛选分类
      </div>
      <div v-else class="col-picker-grid">
        <button
          v-for="col in filteredCollections"
          :key="col.id"
          type="button"
          class="col-picker-card"
          :class="{
            active: col.id === highlightedId,
            disabled: col.id === disableCollectionId
          }"
          :disabled="col.id === disableCollectionId"
          @click="handleCardClick(col)"
        >
          <div class="col-picker-cover-wrap">
            <img
              :src="col.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'"
              class="col-picker-cover-img"
              onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'"
            />
            <span class="col-picker-id-badge">#{{ col.id }}</span>
            <span v-if="col.id === highlightedId" class="col-picker-state-badge selected">✓ 已选</span>
            <span v-else-if="col.id === currentCollectionId" class="col-picker-state-badge current">当前</span>
            <span v-if="!col.is_active" class="col-picker-off-badge">🚫 已停用</span>
          </div>

          <div class="col-picker-card-body">
            <div class="col-picker-card-title" :title="col.name">{{ col.name }}</div>
            <div class="col-picker-card-meta">
              <span
                v-if="assetType !== 'ALL' && getSeriesCount(col) === 0"
                class="col-picker-empty-tag"
              >
                {{ getSeriesLabel(col) }}
              </span>
              <span v-else class="col-picker-count-text">{{ getSeriesLabel(col) }}</span>
            </div>
          </div>
        </button>
      </div>
    </div>

    <!-- 固定底栏 -->
    <div class="col-picker-footer">
      <span class="col-picker-footer-hint">
        匹配 {{ filteredCollections.length }} / {{ baseCollections.length }} 个主题合集
        <template v-if="confirmMode && draftSelectedCollection">
          · 已选「{{ draftSelectedCollection.name }}」
        </template>
        <template v-else-if="!confirmMode">
          · 单击卡片即可选定并返回
        </template>
      </span>
      <div style="display: flex; align-items: center; gap: 10px; flex-shrink: 0;">
        <button type="button" class="btn btn-secondary" :disabled="submitting" @click="handleClose">取消</button>
        <button
          v-if="confirmMode"
          type="button"
          class="btn btn-primary-purple"
          :disabled="!canConfirm"
          @click="handleConfirm"
        >
          {{ submitting ? '处理中...' : confirmText }}
        </button>
      </div>
    </div>
  </BaseModal>
</template>
