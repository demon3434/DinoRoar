<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import apiClient from '@/api/client'
import { showToast } from '@/utils/toast'
import BaseModal from '@/components/common/BaseModal.vue'
import CanvasLightboxModal from './CanvasLightboxModal.vue'
import CanvasImportSeriesAccordion, { type ImportCanvasSeries } from './CanvasImportSeriesAccordion.vue'

const props = defineProps<{
  open: boolean
  zipFileName: string
  tempToken: string
  seriesList: ImportCanvasSeries[]
}>()

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'import-success'): void
  (e: 'close'): void
}>()

const selectedSetsMap = ref<Record<string, string[]>>({})
const importConflictResolution = ref<'rename' | 'merge' | 'skip'>('rename')
const isImporting = ref(false)
const localSeriesList = ref<ImportCanvasSeries[]>([])

const isLightboxOpen = ref(false)
const lightboxImageUrl = ref('')
const lightboxTitle = ref('')

function openLightbox(url: string, title: string) {
  lightboxImageUrl.value = url
  lightboxTitle.value = title
  isLightboxOpen.value = true
}

watch(
  () => props.seriesList,
  (list) => {
    const map: Record<string, string[]> = {}
    localSeriesList.value = (list || []).map((s) => {
      map[s.series_name] = (s.canvas_sets || []).map((cs) => cs.name)
      return {
        ...s,
        isExpanded: true,
        canvas_sets: (s.canvas_sets || []).map((cs) => ({
          ...cs,
          activeRatio: cs.activeRatio || cs.instances?.[0]?.aspect_ratio || '16:9'
        }))
      }
    })
    selectedSetsMap.value = map
  },
  { immediate: true }
)

const totalAvailableSetsCount = computed(() =>
  localSeriesList.value.reduce((acc, s) => acc + (s.canvas_sets?.length || 0), 0)
)

const totalSelectedSetsCount = computed(() =>
  localSeriesList.value.reduce(
    (sum, s) => sum + (selectedSetsMap.value[s.series_name] || []).length,
    0
  )
)

function toggleSetSelect(seriesName: string, setName: string) {
  if (!selectedSetsMap.value[seriesName]) {
    selectedSetsMap.value[seriesName] = []
  }
  const list = selectedSetsMap.value[seriesName]
  const idx = list.indexOf(setName)
  if (idx > -1) list.splice(idx, 1)
  else list.push(setName)
}

function toggleSeriesAllSelect(s: ImportCanvasSeries) {
  const selected = selectedSetsMap.value[s.series_name] || []
  const allSelected = (s.canvas_sets?.length || 0) > 0 && selected.length === s.canvas_sets.length
  selectedSetsMap.value[s.series_name] = allSelected
    ? []
    : (s.canvas_sets || []).map((cs) => cs.name)
}

function toggleGlobalAllSelect() {
  const allSelected =
    totalSelectedSetsCount.value === totalAvailableSetsCount.value &&
    totalAvailableSetsCount.value > 0
  const map: Record<string, string[]> = {}
  for (const s of localSeriesList.value) {
    map[s.series_name] = allSelected ? [] : (s.canvas_sets || []).map((cs) => cs.name)
  }
  selectedSetsMap.value = map
}

async function handleClose() {
  if (props.tempToken) {
    try {
      await apiClient.post('/api/canvases/admin/import/cancel', {
        temp_token: props.tempToken
      })
    } catch {
      // 忽略清理临时目录报错
    }
  }
  emit('update:open', false)
  emit('close')
}

async function handleConfirmImportSubmit() {
  const selectedSeriesNames: string[] = []
  const selectedSetsMapPayload: Record<string, string[]> = {}

  for (const s of localSeriesList.value) {
    const sets = selectedSetsMap.value[s.series_name] || []
    if (sets.length > 0) {
      selectedSeriesNames.push(s.series_name)
      selectedSetsMapPayload[s.series_name] = sets
    }
  }

  if (selectedSeriesNames.length === 0 || totalSelectedSetsCount.value === 0) {
    showToast('请至少勾选一个需要导入的画布套件！', 'warning')
    return
  }

  isImporting.value = true
  try {
    const res: any = await apiClient.post('/api/canvases/admin/import/confirm', {
      temp_token: props.tempToken,
      selected_series_names: selectedSeriesNames,
      conflict_resolution: importConflictResolution.value,
      selected_sets_map: selectedSetsMapPayload
    })
    showToast(res?.message || `成功导入 ${totalSelectedSetsCount.value} 套画布！`, 'success')
    emit('update:open', false)
    emit('import-success')
  } catch {
    // 错误已由 apiClient 拦截器统一提示
  } finally {
    isImporting.value = false
  }
}
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1250"
    dialog-style="max-width: 1060px; width: 95%; height: 88vh; max-height: 860px; display: flex; flex-direction: column; overflow: hidden; padding: 22px 28px; box-sizing: border-box; border-radius: 18px;"
    @close="handleClose"
  >
    <div class="modal-header" style="border-bottom: 1px solid var(--card-border); padding-bottom: 12px; margin-bottom: 12px; display: flex; justify-content: space-between; align-items: center; flex-shrink: 0;">
      <div style="display: flex; align-items: baseline; gap: 10px;">
        <span style="font-weight: 800; font-size: 1.15rem; color: var(--text-main);">📥 画布包导入确认</span>
        <span style="font-size: 0.8rem; color: var(--text-muted);">{{ zipFileName }}</span>
      </div>
      <div style="display: flex; align-items: center; gap: 14px;">
        <span style="font-size: 0.85rem; font-weight: 700; color: #8b5cf6;">
          已选 {{ totalSelectedSetsCount }} / {{ totalAvailableSetsCount }} 套画布
        </span>
        <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
      </div>
    </div>

    <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px; flex-shrink: 0;">
      <div style="font-size: 0.85rem; font-weight: 700; color: var(--text-main);">
        请勾选需要导入的系列及画布套件：
      </div>
      <label style="display: inline-flex; align-items: center; gap: 6px; font-size: 0.82rem; font-weight: 700; color: var(--text-main); cursor: pointer; user-select: none;">
        <input
          type="checkbox"
          :checked="totalSelectedSetsCount === totalAvailableSetsCount && totalAvailableSetsCount > 0"
          :indeterminate="totalSelectedSetsCount > 0 && totalSelectedSetsCount < totalAvailableSetsCount"
          style="width: 16px; height: 16px; accent-color: #7c3aed; cursor: pointer;"
          @change="toggleGlobalAllSelect"
        />
        <span>全部全选</span>
      </label>
    </div>

    <div class="import-series-scroll-container">
      <div v-if="localSeriesList.length === 0" style="text-align: center; color: var(--text-muted); padding: 40px;">
        未扫描到任何有效的画布套件
      </div>

      <CanvasImportSeriesAccordion
        v-for="s in localSeriesList"
        :key="s.series_name"
        :series="s"
        :temp-token="tempToken"
        :selected-set-names="selectedSetsMap[s.series_name] || []"
        @toggle-expand="s.isExpanded = !s.isExpanded"
        @toggle-series-all="toggleSeriesAllSelect(s)"
        @toggle-set="toggleSetSelect(s.series_name, $event)"
        @open-lightbox="openLightbox"
      />
    </div>

    <div style="margin-top: 12px; padding-top: 10px; border-top: 1px dashed rgba(255,255,255,0.1); flex-shrink: 0;">
      <div style="font-size: 0.82rem; font-weight: 700; color: var(--text-main); margin-bottom: 6px;">⚙️ 遇到同名系列处理策略：</div>
      <div style="display: flex; gap: 20px; font-size: 0.82rem; color: var(--text-main); flex-wrap: wrap;">
        <label style="cursor: pointer; display: inline-flex; align-items: center; gap: 4px;">
          <input v-model="importConflictResolution" type="radio" value="rename" /> 自动重命名为 "名称 (导入)"
        </label>
        <label style="cursor: pointer; display: inline-flex; align-items: center; gap: 4px;">
          <input v-model="importConflictResolution" type="radio" value="merge" /> 追加/合并到现有同名系列
        </label>
        <label style="cursor: pointer; display: inline-flex; align-items: center; gap: 4px;">
          <input v-model="importConflictResolution" type="radio" value="skip" /> 跳过同名系列
        </label>
      </div>
    </div>

    <div style="margin-top: 14px; display: flex; justify-content: flex-end; gap: 12px; flex-shrink: 0;">
      <button type="button" class="btn btn-secondary" style="width: 85px;" @click="handleClose">取消</button>
      <button type="button" class="btn btn-primary-purple" :disabled="isImporting" @click="handleConfirmImportSubmit">
        {{ isImporting ? '⏳ 正在写入落库...' : `🚀 确认导入已选 (${totalSelectedSetsCount}) 套画布` }}
      </button>
    </div>
  </BaseModal>

  <CanvasLightboxModal
    v-model="isLightboxOpen"
    :image-url="lightboxImageUrl"
    :title="lightboxTitle"
  />
</template>

<style scoped>
.import-series-scroll-container {
  flex: 1 1 0px !important;
  min-height: 0 !important;
  overflow-y: auto !important;
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding-right: 6px;
  box-sizing: border-box;
}
</style>
