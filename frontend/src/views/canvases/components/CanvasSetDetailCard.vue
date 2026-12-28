<script setup lang="ts">
import { computed } from 'vue'
import { Trash2 } from 'lucide-vue-next'
import {
  STANDARD_CANVAS_RATIOS,
  appendImageVersion,
  buildCanvasThumbUrl,
  findValidCanvasInstance,
  getCanvasImageVersionKey,
  handleCanvasThumbError,
  hasValidCanvasRatio,
  resolveEffectiveCanvasRatio
} from '@/utils/canvasRatios'

const props = defineProps<{
  set: any
  activeRatio: string | null
  imageVersionMap?: Record<string, number>
  isBatchDeleteMode: boolean
  isSelectedForDelete: boolean
}>()

const emit = defineEmits<{
  (e: 'select-ratio', ratio: string): void
  (e: 'toggle-delete'): void
  (e: 'open-lightbox', url: string, title: string): void
  (e: 'open-edit', set: any): void
  (e: 'open-upload', set: any, ratio: string): void
  (e: 'toggle-active', ev: Event, set: any): void
  (e: 'delete', ev: Event, set: any): void
  (e: 'dragstart', ev: DragEvent): void
  (e: 'dragover', ev: DragEvent): void
  (e: 'dragenter', ev: DragEvent): void
  (e: 'dragleave', ev: DragEvent): void
  (e: 'drop', ev: DragEvent): void
  (e: 'dragend'): void
}>()

const isBuiltinSet = computed(() => props.set.id === 3001 || props.set.name === '森林家园')

const effectiveRatio = computed(() =>
  resolveEffectiveCanvasRatio(props.set?.instances, props.activeRatio)
)

function hasRatio(ratio: string): boolean {
  return hasValidCanvasRatio(props.set?.instances, ratio)
}

const activeInstance = computed(() =>
  effectiveRatio.value ? findValidCanvasInstance(props.set?.instances, effectiveRatio.value) : null
)

const currentPreviewUrl = computed(() => {
  const inst = activeInstance.value
  if (!inst?.image_url || !effectiveRatio.value) return ''
  const version = props.imageVersionMap?.[getCanvasImageVersionKey(props.set.id, effectiveRatio.value)]
  return appendImageVersion(inst.image_url, version)
})

const currentThumbUrl = computed(() => {
  const inst = activeInstance.value
  if (!inst?.id || !effectiveRatio.value) return currentPreviewUrl.value
  const version = props.imageVersionMap?.[getCanvasImageVersionKey(props.set.id, effectiveRatio.value)]
  return buildCanvasThumbUrl(inst.id, 540, version)
})

const needsBlurBackdrop = computed(() =>
  Boolean(currentPreviewUrl.value && effectiveRatio.value && effectiveRatio.value !== '16:9')
)

const uploadBtnTitle = computed(() =>
  effectiveRatio.value
    ? `上传/裁剪底图（当前 ${effectiveRatio.value}，弹窗内可切换任意比例）`
    : '上传/裁剪画布底图'
)

function handleRatioClick(ratio: string) {
  if (!hasRatio(ratio)) return
  emit('select-ratio', ratio)
}
</script>

<template>
  <div
    class="set-detail-card"
    :class="{
      'grayscale-active': !set.is_active,
      'batch-selected': isSelectedForDelete
    }"
    :draggable="!isBatchDeleteMode"
    @dragstart="emit('dragstart', $event)"
    @dragover="emit('dragover', $event)"
    @dragenter="emit('dragenter', $event)"
    @dragleave="emit('dragleave', $event)"
    @drop="emit('drop', $event)"
    @dragend="emit('dragend')"
  >
    <!-- 批量删除勾选复选框 -->
    <div
      v-if="isBatchDeleteMode"
      class="batch-delete-checkbox-box"
      :title="isBuiltinSet ? '内置预设底图不可删除' : '勾选删除'"
      @click.stop="isBuiltinSet ? null : emit('toggle-delete')"
    >
      <input
        type="checkbox"
        :checked="isSelectedForDelete"
        :disabled="isBuiltinSet"
        style="accent-color: #ef4444; width: 18px; height: 18px;"
        :style="isBuiltinSet ? 'opacity: 0.3; cursor: not-allowed;' : 'cursor: pointer;'"
      />
    </div>

    <!-- 1. 预览图与横幅 -->
    <div class="set-card-preview-box" :class="{ 'is-empty': !currentPreviewUrl }">
      <template v-if="currentPreviewUrl">
        <img
          v-if="needsBlurBackdrop"
          :src="currentThumbUrl"
          alt=""
          aria-hidden="true"
          draggable="false"
          loading="lazy"
          decoding="async"
          class="set-card-preview-backdrop"
          @error="handleCanvasThumbError($event, currentPreviewUrl)"
        />
        <img
          :src="currentThumbUrl"
          :alt="set.name"
          class="set-card-preview-img"
          :class="{ 'is-wide-fit': !needsBlurBackdrop }"
          draggable="false"
          loading="lazy"
          decoding="async"
          @error="handleCanvasThumbError($event, currentPreviewUrl)"
          @click.stop="emit('open-lightbox', currentPreviewUrl, `${set.name} (${effectiveRatio})`)"
        />
        <span class="preview-zoom-hint" aria-hidden="true">🔍</span>
      </template>

      <button
        v-else
        type="button"
        class="set-card-empty-upload"
        title="点击上传第一张画布底图"
        @click.stop="emit('open-upload', set, '16:9')"
      >
        <span class="empty-upload-icon" aria-hidden="true">🖼️</span>
        <span class="empty-upload-text">暂无底图 · 点击上传</span>
      </button>

      <!-- 停用状态角标 -->
      <span
        v-if="!set.is_active && !isBatchDeleteMode"
        class="asset-ban-badge"
        title="该画布已停用"
      >🚫</span>

      <!-- 底部名称与蛋能量价格标签 -->
      <div class="set-card-title-banner" :class="{ 'is-empty-banner': !currentPreviewUrl }">
        <span class="set-card-name-banner" :title="set.name">{{ set.name }}</span>
        <span class="set-card-price-banner">🥚 {{ set.exchange_price }}</span>
      </div>
    </div>

    <!-- 2. 4 种比例快速切换选项卡 -->
    <div class="ratio-switcher-row">
      <button
        v-for="r in STANDARD_CANVAS_RATIOS"
        :key="r"
        type="button"
        class="btn-ratio-switch"
        :disabled="!hasRatio(r)"
        :class="{
          active: hasRatio(r) && effectiveRatio === r,
          'has-image': hasRatio(r),
          'is-disabled': !hasRatio(r)
        }"
        :title="hasRatio(r) ? `切换预览 ${r} 比例` : `未上传 ${r} 比例，可点击下方 📤 补传`"
        @click.stop="handleRatioClick(r)"
      >
        {{ r }}
      </button>
    </div>

    <!-- 3. 卡片底部操作按钮栏 -->
    <div class="set-card-btn-bar">
      <button
        type="button"
        class="btn-icon edit-btn"
        title="修改套件基础信息"
        @click.stop="emit('open-edit', set)"
      >
        ✏️
      </button>
      <button
        type="button"
        class="btn-icon upload-btn"
        :title="uploadBtnTitle"
        @click.stop="emit('open-upload', set, effectiveRatio || '16:9')"
      >
        📤
      </button>
      <button
        type="button"
        class="btn-icon btn-status-toggle"
        :class="{ 'btn-enable': !set.is_active }"
        :title="set.is_active ? '停用此画布' : '启用此画布'"
        @click.stop="emit('toggle-active', $event, set)"
      >
        <span v-if="set.is_active" aria-hidden="true">🚫</span>
        <svg
          v-else
          width="13"
          height="13"
          viewBox="0 0 24 24"
          fill="none"
          stroke="#10b981"
          stroke-width="2.5"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <path d="M3 12a9 9 0 1 0 3-6.7L3 8" />
          <path d="M3 3v5h5" />
        </svg>
      </button>
      <button
        v-if="isBuiltinSet"
        type="button"
        class="btn-icon del-btn disabled"
        disabled
        title="内置预设底图不可删除，但可以停用"
      >
        <Trash2 :size="14" :stroke-width="2.2" aria-hidden="true" />
      </button>
      <button
        v-else
        type="button"
        class="btn-icon del-btn"
        title="删除此画布套件"
        @click.stop="emit('delete', $event, set)"
      >
        <Trash2 :size="14" :stroke-width="2.2" aria-hidden="true" />
      </button>
    </div>
  </div>
</template>

<style scoped>
.set-detail-card {
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  border-radius: 12px;
  padding: 8px 8px 6px 8px;
  display: flex;
  flex-direction: column;
  cursor: grab;
  transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s;
  position: relative;
  height: 188px;
  justify-content: space-between;
  box-sizing: border-box;
}
.set-detail-card:active { cursor: grabbing; }
.set-detail-card.over { border: 2px dashed var(--primary) !important; transform: scale(1.03); }
.set-detail-card.grayscale-active .set-card-preview-box { opacity: 0.65; filter: grayscale(85%); }
.set-detail-card:hover { border-color: var(--accent-border); box-shadow: 0 4px 14px var(--accent-soft); }
.set-detail-card.batch-selected { border-color: #ef4444 !important; box-shadow: 0 0 0 2px rgba(239, 68, 68, 0.4); }

.batch-delete-checkbox-box {
  position: absolute;
  top: 6px;
  right: 6px;
  z-index: 10;
  background: rgba(0, 0, 0, 0.6);
  border-radius: 4px;
  padding: 2px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.set-card-preview-box {
  width: 100%;
  height: 110px;
  background: var(--surface-subtle);
  border-radius: 8px;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 1px solid var(--card-border);
  position: relative;
}

.set-card-preview-backdrop {
  position: absolute;
  inset: -12px;
  width: calc(100% + 24px);
  height: calc(100% + 24px);
  object-fit: cover;
  filter: blur(10px) brightness(0.62) saturate(1.1);
  transform: scale(1.06);
  pointer-events: none;
  z-index: 1;
}

.set-card-preview-img {
  position: relative;
  z-index: 2;
  max-width: 100%;
  max-height: 100%;
  width: auto;
  height: auto;
  object-fit: contain;
  cursor: zoom-in;
  border-radius: 4px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.35);
}

.set-card-preview-img.is-wide-fit {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 0;
  box-shadow: none;
}

.preview-zoom-hint {
  position: absolute;
  top: 6px;
  left: 6px;
  z-index: 6;
  font-size: 0.7rem;
  line-height: 1;
  padding: 3px 5px;
  border-radius: 5px;
  background: rgba(15, 23, 42, 0.62);
  color: #ffffff;
  opacity: 0;
  transition: opacity 0.2s ease;
  pointer-events: none;
}

.set-card-preview-box:hover .preview-zoom-hint {
  opacity: 1;
}

.set-card-empty-upload {
  width: 100%;
  height: 100%;
  padding: 0 8px 22px 8px;
  border: 1px dashed var(--card-border);
  border-radius: 7px;
  background: var(--surface-subtle);
  color: var(--text-muted);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  cursor: pointer;
  transition: border-color 0.2s, background 0.2s, color 0.2s;
  box-sizing: border-box;
}

.set-card-empty-upload:hover {
  border-color: var(--primary);
  background: var(--surface-hover);
  color: var(--text-main);
}
.empty-upload-icon { font-size: 1.25rem; opacity: 0.75; line-height: 1; }
.empty-upload-text { font-size: 0.7rem; font-weight: 700; }

.set-card-title-banner {
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  background: linear-gradient(to top, rgba(0, 0, 0, 0.78) 0%, rgba(0, 0, 0, 0.32) 65%, transparent 100%);
  padding: 10px 6px 4px 6px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  z-index: 5;
  pointer-events: none;
}

.set-card-title-banner.is-empty-banner {
  background: var(--surface-hover);
  border-top: 1px solid var(--card-border);
  padding: 3px 6px;
}

.set-card-name-banner {
  font-size: 0.76rem;
  font-weight: 800;
  color: #ffffff;
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.8);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  flex: 1;
  text-align: left;
}

.set-card-title-banner.is-empty-banner .set-card-name-banner {
  color: var(--text-main);
  text-shadow: none;
}

.set-card-price-banner {
  font-size: 0.65rem;
  background: rgba(16, 185, 129, 0.88);
  color: #ffffff;
  padding: 1px 5px;
  border-radius: 4px;
  font-weight: 800;
  margin-left: 6px;
  flex-shrink: 0;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.35);
}

.ratio-switcher-row {
  display: flex;
  gap: 3px;
  width: 100%;
  margin: 3px 0 2px 0;
}

.btn-ratio-switch {
  flex: 1;
  font-size: 0.68rem;
  font-weight: 700;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  color: var(--text-main);
  padding: 2px 0;
  border-radius: 4px;
  cursor: pointer;
  position: relative;
  transition: background 0.15s, border-color 0.15s, color 0.15s, opacity 0.15s;
}
.btn-ratio-switch:hover:not(:disabled) { background: var(--surface-hover); border-color: var(--accent-border); }
.btn-ratio-switch.active { background: var(--primary); color: #ffffff; border-color: var(--primary); font-weight: 800; }
.btn-ratio-switch.has-image::after {
  content: '';
  position: absolute;
  top: 2px;
  right: 2px;
  width: 4px;
  height: 4px;
  background: #10b981;
  border-radius: 50%;
  pointer-events: none;
}
.btn-ratio-switch.active.has-image::after { background: #34d399; box-shadow: 0 0 0 1px rgba(255, 255, 255, 0.55); }
.btn-ratio-switch.is-disabled,
.btn-ratio-switch:disabled {
  background: transparent;
  border: 1px dashed var(--card-border);
  color: var(--text-muted);
  opacity: 0.42;
  cursor: not-allowed;
  pointer-events: auto;
}
.btn-ratio-switch:focus:not(:focus-visible),
.set-card-empty-upload:focus:not(:focus-visible),
.set-card-btn-bar .btn-icon:focus:not(:focus-visible) { outline: none; }
.btn-ratio-switch:focus-visible,
.set-card-empty-upload:focus-visible,
.set-card-btn-bar .btn-icon:focus-visible { outline: 2px solid var(--accent-border); outline-offset: 1px; }

.set-card-btn-bar { display: flex; gap: 5px; width: 100%; margin-top: 4px; }
.set-card-btn-bar .btn-icon {
  flex: 1;
  height: 26px;
  font-size: 0.82rem;
  border-radius: 6px;
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  color: var(--text-main);
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background 0.2s, border-color 0.2s, transform 0.2s;
}
.set-card-btn-bar .btn-icon:hover:not(:disabled) { background: var(--surface-hover); border-color: var(--accent-border); transform: translateY(-1px); }
.set-card-btn-bar .btn-icon.del-btn:not(:disabled) { color: #ef4444; background: rgba(239, 68, 68, 0.09); border-color: rgba(239, 68, 68, 0.38); }
.set-card-btn-bar .btn-icon.del-btn:hover:not(:disabled) { background: #ef4444; border-color: #ef4444; color: #ffffff; box-shadow: 0 3px 8px rgba(239, 68, 68, 0.32); }
.set-card-btn-bar .btn-icon.del-btn:disabled { opacity: 0.35; cursor: not-allowed; }
</style>
