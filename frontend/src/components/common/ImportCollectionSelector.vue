<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { AssetCollectionItem } from '@/api/collections'
import type { ImportPackCollectionMeta } from '@/composables/useZipExportImport'
import CollectionSearchSelect from './CollectionSearchSelect.vue'

export interface ImportCollectionConfig {
  mode: 'pack' | 'existing' | 'new'
  usePackCollections: boolean
  targetCollectionId: number | null
  newCollectionName: string
  newCollectionDescription: string
  isReady: boolean
}

const props = withDefaults(
  defineProps<{
    specVersion: string
    packCollections: ImportPackCollectionMeta[]
    existingCollections: AssetCollectionItem[]
    defaultCollectionId?: number | null
    seriesHaveCollectionName?: boolean
    assetType?: 'STICKER' | 'CANVAS_SET'
  }>(),
  {
    assetType: 'STICKER'
  }
)

const emit = defineEmits<{
  (e: 'change', cfg: ImportCollectionConfig): void
}>()

const hasPackCollections = computed(
  () =>
    props.specVersion === '2.0' &&
    (props.packCollections.length > 0 || Boolean(props.seriesHaveCollectionName))
)

const mode = ref<'pack' | 'existing' | 'new'>('pack')
const targetCollectionId = ref<number | null>(null)
const newCollectionName = ref('')
const newCollectionDescription = ref('')

function syncDefaults() {
  if (hasPackCollections.value) {
    mode.value = 'pack'
  } else if (props.existingCollections.length > 0) {
    mode.value = 'existing'
  } else {
    mode.value = 'new'
  }
  targetCollectionId.value = props.defaultCollectionId ?? props.existingCollections[0]?.id ?? null
  newCollectionName.value = ''
  newCollectionDescription.value = ''
  emitState()
}

watch(
  () => [props.specVersion, props.packCollections, props.defaultCollectionId, props.existingCollections],
  syncDefaults,
  { immediate: true }
)

const isReady = computed(() => {
  if (mode.value === 'pack') return hasPackCollections.value
  if (mode.value === 'existing') return Boolean(targetCollectionId.value)
  return newCollectionName.value.trim().length > 0
})

function emitState() {
  emit('change', {
    mode: mode.value,
    usePackCollections: mode.value === 'pack',
    targetCollectionId: mode.value === 'existing' ? targetCollectionId.value : null,
    newCollectionName: mode.value === 'new' ? newCollectionName.value.trim() : '',
    newCollectionDescription: mode.value === 'new' ? newCollectionDescription.value.trim() : '',
    isReady: isReady.value
  })
}

watch([mode, targetCollectionId, newCollectionName, newCollectionDescription, isReady], emitState, {
  immediate: true
})
</script>

<template>
  <div
    style="margin-bottom: 14px; padding: 12px 14px; border-radius: 12px; border: 1.5px solid;"
    :style="{
      borderColor: !isReady ? '#f59e0b' : 'rgba(139, 92, 246, 0.35)',
      background: !isReady ? 'rgba(245, 158, 11, 0.08)' : 'rgba(139, 92, 246, 0.06)'
    }"
  >
    <div style="display: flex; justify-content: space-between; align-items: center; gap: 10px; margin-bottom: 8px; flex-wrap: wrap;">
      <span style="font-size: 0.85rem; font-weight: 800; color: var(--text-main);">
        📚 主题合集归属策略（规范 v{{ specVersion || '1.0' }}）
      </span>
      <span
        v-if="!hasPackCollections"
        style="font-size: 0.74rem; font-weight: 700; color: #f59e0b; background: rgba(245, 158, 11, 0.14); padding: 2px 8px; border-radius: 6px;"
      >
        ⚠️ 旧版 ZIP 未携带合集归属，请指定已有合集或行内新建
      </span>
    </div>

    <div style="display: flex; gap: 16px; flex-wrap: wrap; font-size: 0.82rem; font-weight: 700; color: var(--text-main); margin-bottom: 10px;">
      <label v-if="hasPackCollections" style="display: inline-flex; align-items: center; gap: 5px; cursor: pointer;">
        <input v-model="mode" type="radio" value="pack" /> 按包内主题合集自动匹配/自动新建
      </label>
      <label style="display: inline-flex; align-items: center; gap: 5px; cursor: pointer;">
        <input v-model="mode" type="radio" value="existing" /> 导入到指定已有合集
      </label>
      <label style="display: inline-flex; align-items: center; gap: 5px; cursor: pointer;">
        <input v-model="mode" type="radio" value="new" /> 行内新建主题合集
      </label>
    </div>

    <div v-if="mode === 'pack' && packCollections.length > 0" style="display: flex; gap: 10px; flex-wrap: wrap;">
      <div
        v-for="pc in packCollections"
        :key="pc.name"
        style="display: flex; align-items: center; gap: 8px; padding: 6px 10px; border-radius: 8px; background: var(--surface-subtle); border: 1px solid var(--card-border);"
      >
        <img
          v-if="pc.cover_b64"
          :src="pc.cover_b64"
          style="width: 40px; height: 30px; object-fit: cover; border-radius: 4px;"
        />
        <div style="font-size: 0.78rem;">
          <div style="font-weight: 800; color: var(--text-main);">{{ pc.name }}</div>
          <div style="color: var(--text-muted); font-size: 0.72rem;">
            {{ pc.will_create ? '将自动新建并恢复封面' : `匹配本地：${pc.matched_collection_name}` }}
          </div>
        </div>
      </div>
    </div>

    <div v-else-if="mode === 'existing'">
      <CollectionSearchSelect
        v-model="targetCollectionId"
        :collections="existingCollections"
        :asset-type="assetType"
        placeholder="🔍 搜索目标主题合集（支持 0 系列合集）..."
      />
    </div>

    <div v-else-if="mode === 'new'" style="display: grid; grid-template-columns: 1fr 1fr; gap: 10px;">
      <input
        v-model="newCollectionName"
        type="text"
        class="form-control"
        maxlength="60"
        placeholder="输入新主题合集名称（必填）"
        style="height: 34px; font-size: 0.82rem; margin: 0;"
      />
      <input
        v-model="newCollectionDescription"
        type="text"
        class="form-control"
        maxlength="120"
        placeholder="主题合集简介（选填）"
        style="height: 34px; font-size: 0.82rem; margin: 0;"
      />
    </div>
  </div>
</template>

