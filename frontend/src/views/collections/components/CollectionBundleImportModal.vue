<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  cancelCollectionBundleImport,
  confirmCollectionBundleImport
} from '@/api/assetIo'
import type { AssetCollectionItem } from '@/api/collections'
import BaseModal from '@/components/common/BaseModal.vue'
import ImportCollectionSelector, {
  type ImportCollectionConfig
} from '@/components/common/ImportCollectionSelector.vue'
import type { ImportPackCollectionMeta } from '@/composables/useZipExportImport'
import { resolveEffectiveCanvasRatio } from '@/utils/canvasRatios'
import { showToast } from '@/utils/toast'
import CanvasImportSeriesAccordion, {
  type ImportCanvasSeries
} from '@/views/canvases/components/CanvasImportSeriesAccordion.vue'
import CanvasLightboxModal from '@/views/canvases/components/CanvasLightboxModal.vue'

interface ImportStickerSeriesItem {
  series_name: string
  collection_name?: string
  source_collection_name?: string
  sticker_count: number
  is_name_conflict: boolean
  stickers: { name: string; image_b64: string }[]
}

const props = withDefaults(
  defineProps<{
    open: boolean
    zipFileName: string
    tempToken: string
    packType: 'collection_bundle' | 'stickers' | 'canvases'
    specVersion: string
    packCollections: ImportPackCollectionMeta[]
    existingCollections: AssetCollectionItem[]
    stickerSeriesList: ImportStickerSeriesItem[]
    canvasSeriesList: ImportCanvasSeries[]
  }>(),
  {
    packType: 'collection_bundle',
    specVersion: '2.0',
    packCollections: () => [],
    existingCollections: () => [],
    stickerSeriesList: () => [],
    canvasSeriesList: () => []
  }
)

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'import-success'): void
}>()

const activeTab = ref<'stickers' | 'canvases'>('stickers')
const selectedStickerSeriesNames = ref<string[]>([])
const localCanvasSeries = ref<ImportCanvasSeries[]>([])
const selectedCanvasSetsMap = ref<Record<string, string[]>>({})
const conflictResolution = ref<'rename' | 'merge' | 'skip'>('rename')
const isImporting = ref(false)
const collectionConfig = ref<ImportCollectionConfig>({
  mode: 'pack',
  usePackCollections: true,
  targetCollectionId: null,
  newCollectionName: '',
  newCollectionDescription: '',
  isReady: false
})

const isLightboxOpen = ref(false)
const lightboxImageUrl = ref('')
const lightboxTitle = ref('')

const packTypeLabel = computed(() => {
  if (props.packType === 'collection_bundle') return '主题综合包'
  if (props.packType === 'stickers') return '标准贴纸包'
  return '标准画布包'
})

const seriesHaveCollectionName = computed(() => {
  const stHas = props.stickerSeriesList.some((s) =>
    Boolean((s.collection_name || s.source_collection_name || '').trim())
  )
  const cvHas = localCanvasSeries.value.some((s) =>
    Boolean((s.collection_name || s.source_collection_name || '').trim())
  )
  return stHas || cvHas
})

const totalSelectedCanvasSets = computed(() =>
  localCanvasSeries.value.reduce(
    (sum, s) => sum + (selectedCanvasSetsMap.value[s.series_name] || []).length,
    0
  )
)

const totalAvailableCanvasSets = computed(() =>
  localCanvasSeries.value.reduce((sum, s) => sum + (s.canvas_sets?.length || 0), 0)
)

watch(
  () => [props.open, props.stickerSeriesList, props.canvasSeriesList] as const,
  ([open, stList, cvList]) => {
    if (!open) return
    selectedStickerSeriesNames.value = (stList || []).map((s) => s.series_name)
    const map: Record<string, string[]> = {}
    localCanvasSeries.value = (cvList || []).map((s) => {
      map[s.series_name] = (s.canvas_sets || []).map((cs) => cs.name)
      return {
        ...s,
        isExpanded: true,
        canvas_sets: (s.canvas_sets || []).map((cs) => ({
          ...cs,
          activeRatio: resolveEffectiveCanvasRatio(cs.instances, cs.activeRatio) || '16:9'
        }))
      }
    })
    selectedCanvasSetsMap.value = map
    activeTab.value = (stList?.length || 0) > 0 ? 'stickers' : 'canvases'
  },
  { immediate: true }
)

function toggleStickerSeries(name: string) {
  if (selectedStickerSeriesNames.value.includes(name)) {
    selectedStickerSeriesNames.value = selectedStickerSeriesNames.value.filter((n) => n !== name)
  } else {
    selectedStickerSeriesNames.value.push(name)
  }
}

function toggleAllStickers() {
  const all = props.stickerSeriesList.map((s) => s.series_name)
  selectedStickerSeriesNames.value =
    selectedStickerSeriesNames.value.length === all.length ? [] : all
}

function toggleCanvasSet(seriesName: string, setName: string) {
  if (!selectedCanvasSetsMap.value[seriesName]) {
    selectedCanvasSetsMap.value[seriesName] = []
  }
  const list = selectedCanvasSetsMap.value[seriesName]
  const idx = list.indexOf(setName)
  if (idx > -1) list.splice(idx, 1)
  else list.push(setName)
}

function toggleCanvasSeriesAll(s: ImportCanvasSeries) {
  const cur = selectedCanvasSetsMap.value[s.series_name] || []
  const total = s.canvas_sets?.length || 0
  selectedCanvasSetsMap.value[s.series_name] =
    cur.length === total ? [] : (s.canvas_sets || []).map((cs) => cs.name)
}

function toggleAllCanvases() {
  const allSelected =
    totalAvailableCanvasSets.value > 0 &&
    totalSelectedCanvasSets.value === totalAvailableCanvasSets.value
  const map: Record<string, string[]> = {}
  for (const s of localCanvasSeries.value) {
    map[s.series_name] = allSelected ? [] : (s.canvas_sets || []).map((cs) => cs.name)
  }
  selectedCanvasSetsMap.value = map
}

function openLightbox(url: string, title: string) {
  lightboxImageUrl.value = url
  lightboxTitle.value = title
  isLightboxOpen.value = true
}

async function handleClose() {
  if (isImporting.value) return
  if (props.tempToken) {
    try {
      await cancelCollectionBundleImport(props.tempToken)
    } catch {
      // 忽略清理报错
    }
  }
  emit('update:open', false)
}

async function handleConfirm() {
  if (!collectionConfig.value.isReady) {
    showToast('请先选择已有主题合集或输入名称新建主题合集！', 'warning')
    return
  }

  const canvasSeriesNames: string[] = []
  const canvasSetsPayload: Record<string, string[]> = {}
  for (const s of localCanvasSeries.value) {
    const picked = selectedCanvasSetsMap.value[s.series_name] || []
    if (picked.length > 0) {
      canvasSeriesNames.push(s.series_name)
      canvasSetsPayload[s.series_name] = picked
    }
  }

  if (selectedStickerSeriesNames.value.length === 0 && canvasSeriesNames.length === 0) {
    showToast('请至少勾选一个需要导入的贴纸系列或画布套件！', 'warning')
    return
  }

  isImporting.value = true
  try {
    const res = await confirmCollectionBundleImport({
      temp_token: props.tempToken,
      selected_sticker_series_names: selectedStickerSeriesNames.value,
      selected_canvas_series_names: canvasSeriesNames,
      selected_canvas_sets_map: canvasSetsPayload,
      conflict_resolution: conflictResolution.value,
      use_pack_collections: collectionConfig.value.usePackCollections,
      target_collection_id: collectionConfig.value.targetCollectionId,
      new_collection_name: collectionConfig.value.newCollectionName || null,
      new_collection_description: collectionConfig.value.newCollectionDescription || null
    })
    showToast(res?.message || '主题包导入成功！', 'success')
    emit('update:open', false)
    emit('import-success')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    isImporting.value = false
  }
}
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1250"
    dialog-style="max-width: 1080px; width: 95%; height: 88vh; max-height: 860px; display: flex; flex-direction: column; overflow: hidden; padding: 22px 26px; box-sizing: border-box; border-radius: 18px;"
    @close="handleClose"
  >
    <div class="bundle-modal-head">
      <div class="head-title-wrap">
        <span class="head-title">📥 导入主题合集包确认</span>
        <span class="pack-badge">{{ packTypeLabel }} · v{{ specVersion }}</span>
        <span class="zip-name">{{ zipFileName }}</span>
      </div>
      <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
    </div>

    <div style="flex-shrink: 0;">
      <ImportCollectionSelector
        :spec-version="specVersion"
        :pack-collections="packCollections"
        :existing-collections="existingCollections"
        :series-have-collection-name="seriesHaveCollectionName"
        :asset-type="activeTab === 'canvases' ? 'CANVAS_SET' : 'STICKER'"
        @change="collectionConfig = $event"
      />
    </div>

    <div class="bundle-tabs-row">
      <div class="bundle-tabs">
        <button
          v-if="stickerSeriesList.length > 0"
          type="button"
          class="bundle-tab-btn"
          :class="{ active: activeTab === 'stickers' }"
          @click="activeTab = 'stickers'"
        >
          🦄 贴纸系列 ({{ selectedStickerSeriesNames.length }} / {{ stickerSeriesList.length }})
        </button>
        <button
          v-if="localCanvasSeries.length > 0"
          type="button"
          class="bundle-tab-btn"
          :class="{ active: activeTab === 'canvases' }"
          @click="activeTab = 'canvases'"
        >
          🖼️ 画布套件 ({{ totalSelectedCanvasSets }} / {{ totalAvailableCanvasSets }})
        </button>
      </div>

      <button
        v-if="activeTab === 'stickers' && stickerSeriesList.length > 0"
        type="button"
        class="btn btn-outline tab-select-all"
        @click="toggleAllStickers"
      >
        {{ selectedStickerSeriesNames.length === stickerSeriesList.length ? '取消全选贴纸' : '全选贴纸' }}
      </button>
      <button
        v-else-if="activeTab === 'canvases' && localCanvasSeries.length > 0"
        type="button"
        class="btn btn-outline tab-select-all"
        @click="toggleAllCanvases"
      >
        {{ totalSelectedCanvasSets === totalAvailableCanvasSets ? '取消全选画布' : '全选画布' }}
      </button>
    </div>

    <div class="bundle-scroll-area">
      <div v-show="activeTab === 'stickers'" class="sticker-series-list">
        <div
          v-for="s in stickerSeriesList"
          :key="s.series_name"
          class="sticker-series-card"
        >
          <div class="sticker-series-head">
            <label class="sticker-series-label">
              <input
                type="checkbox"
                :checked="selectedStickerSeriesNames.includes(s.series_name)"
                style="width: 16px; height: 16px; accent-color: #7c3aed;"
                @change="toggleStickerSeries(s.series_name)"
              />
              <span>📁 {{ s.series_name }}</span>
              <span v-if="s.collection_name || s.source_collection_name" class="series-collection-pill">
                📚 {{ s.collection_name || s.source_collection_name }}
              </span>
              <span v-if="s.is_name_conflict" class="conflict-tag">⚠️ 同合集存在同名</span>
            </label>
            <span class="count-text">共 {{ s.sticker_count }} 张贴纸</span>
          </div>
          <div v-if="s.stickers?.length" class="sticker-thumb-strip">
            <div v-for="(st, idx) in s.stickers" :key="idx" class="sticker-thumb-box" :title="st.name">
              <img :src="st.image_b64 || '/static/images/ic_launcher.png'" />
            </div>
          </div>
        </div>
      </div>

      <div v-show="activeTab === 'canvases'" class="canvas-series-list">
        <CanvasImportSeriesAccordion
          v-for="s in localCanvasSeries"
          :key="s.series_name"
          :series="s"
          :temp-token="tempToken"
          :selected-set-names="selectedCanvasSetsMap[s.series_name] || []"
          preview-file-base-url="/api/admin/collections/import/preview-file"
          @toggle-expand="s.isExpanded = !s.isExpanded"
          @toggle-series-all="toggleCanvasSeriesAll(s)"
          @toggle-set="toggleCanvasSet(s.series_name, $event)"
          @open-lightbox="openLightbox"
        />
      </div>
    </div>

    <div class="bundle-footer-wrap">
      <div class="conflict-row">
        <span class="conflict-title">⚙️ 同合集内同名系列处理策略：</span>
        <label><input v-model="conflictResolution" type="radio" value="rename" /> 自动重命名为 "名称_1"</label>
        <label><input v-model="conflictResolution" type="radio" value="merge" /> 追加/合并</label>
        <label><input v-model="conflictResolution" type="radio" value="skip" /> 跳过同名</label>
      </div>
      <div class="footer-btns">
        <button type="button" class="btn btn-secondary" style="width: 85px;" :disabled="isImporting" @click="handleClose">取消</button>
        <button type="button" class="btn btn-primary-purple" :disabled="isImporting || !collectionConfig.isReady" @click="handleConfirm">
          {{
            isImporting
              ? '⏳ 正在写入落库...'
              : `🚀 确认导入（贴纸 ${selectedStickerSeriesNames.length} 系列 / 画布 ${totalSelectedCanvasSets} 套）`
          }}
        </button>
      </div>
    </div>
  </BaseModal>

  <CanvasLightboxModal v-model="isLightboxOpen" :image-url="lightboxImageUrl" :title="lightboxTitle" />
</template>

<style scoped>
.bundle-modal-head { display: flex; justify-content: space-between; align-items: center; padding-bottom: 12px; margin-bottom: 12px; border-bottom: 1px solid var(--card-border); flex-shrink: 0; }
.head-title-wrap { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.head-title { font-weight: 800; font-size: 1.15rem; color: var(--text-main); }
.pack-badge { font-size: 0.72rem; font-weight: 800; color: #8b5cf6; background: rgba(139, 92, 246, 0.14); padding: 2px 8px; border-radius: 999px; }
.zip-name { font-size: 0.78rem; color: var(--text-muted); }
.bundle-tabs-row { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 10px; flex-shrink: 0; }
.bundle-tabs { display: flex; gap: 8px; }
.bundle-tab-btn { padding: 6px 14px; border-radius: 10px; font-size: 0.82rem; font-weight: 800; border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-muted); cursor: pointer; }
.bundle-tab-btn.active { color: #fff; background: #7c3aed; border-color: #7c3aed; }
.tab-select-all { padding: 5px 12px; font-size: 0.78rem; }
.bundle-scroll-area { flex: 1 1 0px; min-height: 0; overflow-y: auto; padding-right: 6px; }
.sticker-series-list, .canvas-series-list { display: flex; flex-direction: column; gap: 12px; }
.sticker-series-card { background: var(--surface-subtle); border: 1.5px solid var(--card-border); border-radius: 12px; padding: 12px 14px; display: flex; flex-direction: column; gap: 10px; }
.sticker-series-head { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
.sticker-series-label { display: inline-flex; align-items: center; gap: 8px; font-weight: 700; color: var(--text-main); cursor: pointer; flex-wrap: wrap; }
.conflict-tag { background: #f59e0b; color: #000; font-size: 0.72rem; padding: 2px 7px; border-radius: 6px; font-weight: 700; }
.count-text { font-size: 0.76rem; color: var(--text-muted); }
.sticker-thumb-strip { display: flex; gap: 8px; overflow-x: auto; padding-bottom: 4px; }
.sticker-thumb-box { width: 44px; height: 44px; border-radius: 8px; background: rgba(0, 0, 0, 0.2); border: 1px solid var(--card-border); display: flex; align-items: center; justify-content: center; flex-shrink: 0; padding: 4px; }
.sticker-thumb-box img { max-width: 100%; max-height: 100%; object-fit: contain; }
.bundle-footer-wrap { margin-top: 12px; padding-top: 10px; border-top: 1px dashed var(--card-border); display: flex; flex-direction: column; gap: 12px; flex-shrink: 0; }
.conflict-row { display: flex; align-items: center; gap: 16px; flex-wrap: wrap; font-size: 0.82rem; color: var(--text-main); }
.conflict-title { font-weight: 700; }
.conflict-row label { display: inline-flex; align-items: center; gap: 4px; cursor: pointer; }
.footer-btns { display: flex; justify-content: flex-end; gap: 12px; }
</style>

