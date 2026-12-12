<script setup lang="ts">
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { showToast } from '@/utils/toast'

interface FrameItem {
  uid: string
  file: File
  url: string
}

const props = withDefaults(
  defineProps<{
    open: boolean
    editMode?: boolean
  }>(),
  {
    editMode: false
  }
)

const emit = defineEmits<{
  (e: 'first-file-loaded', file: File): void
}>()

const fileInputRef = ref<HTMLInputElement | null>(null)
const frames = ref<FrameItem[]>([])
const fps = ref(8)
const pixelUpscale = ref(true)
const removeBlackGlow = ref(false)
const autoCrop = ref(true)
const previewIndex = ref(0)
const dragOverZone = ref(false)
const draggingUid = ref<string | null>(null)

let previewTimer: ReturnType<typeof setInterval> | null = null
let uidSeq = 0

const currentPreviewUrl = computed(() => {
  if (frames.value.length === 0) return ''
  const idx = previewIndex.value % frames.value.length
  return frames.value[idx]?.url || ''
})

function naturalCompare(a: string, b: string): number {
  return a.localeCompare(b, undefined, { numeric: true, sensitivity: 'base' })
}

function restartPreviewTimer() {
  if (previewTimer) {
    clearInterval(previewTimer)
    previewTimer = null
  }
  if (!props.open || frames.value.length <= 1) {
    previewIndex.value = 0
    return
  }
  const intervalMs = Math.max(30, Math.round(1000 / Math.max(1, fps.value)))
  previewTimer = setInterval(() => {
    if (frames.value.length > 0) {
      previewIndex.value = (previewIndex.value + 1) % frames.value.length
    }
  }, intervalMs)
}

watch([() => props.open, fps, () => frames.value.length], () => {
  restartPreviewTimer()
})

function appendFiles(fileList: FileList | File[]) {
  const incoming = Array.from(fileList).filter((f) => f.type.startsWith('image/') || /\.(png|webp|gif|jpe?g)$/i.test(f.name))
  if (incoming.length === 0) {
    showToast('请选择 PNG / WebP 等有效图片序列帧！', 'warning')
    return
  }
  incoming.sort((a, b) => naturalCompare(a.name, b.name))
  const hadEmpty = frames.value.length === 0
  const room = Math.max(0, 60 - frames.value.length)
  if (incoming.length > room) {
    showToast('单次最多支持 60 帧，已自动截取前 60 帧', 'warning')
  }
  const added = incoming.slice(0, room).map((file) => ({
    uid: `frame_${++uidSeq}`,
    file,
    url: URL.createObjectURL(file)
  }))
  frames.value.push(...added)
  if (hadEmpty && added[0]) {
    emit('first-file-loaded', added[0].file)
  }
}

function handleFileSelect(e: Event) {
  const input = e.target as HTMLInputElement
  if (input.files && input.files.length > 0) {
    appendFiles(input.files)
  }
  input.value = ''
}

function handleZoneDrop(e: DragEvent) {
  dragOverZone.value = false
  if (e.dataTransfer?.files && e.dataTransfer.files.length > 0) {
    appendFiles(e.dataTransfer.files)
  }
}

function removeFrame(uid: string) {
  const idx = frames.value.findIndex((f) => f.uid === uid)
  if (idx >= 0) {
    URL.revokeObjectURL(frames.value[idx].url)
    frames.value.splice(idx, 1)
    previewIndex.value = 0
  }
}

function handleFrameDragStart(uid: string) {
  draggingUid.value = uid
}

function handleFrameDrop(targetUid: string) {
  if (!draggingUid.value || draggingUid.value === targetUid) return
  const fromIdx = frames.value.findIndex((f) => f.uid === draggingUid.value)
  const toIdx = frames.value.findIndex((f) => f.uid === targetUid)
  if (fromIdx < 0 || toIdx < 0) return
  const [moved] = frames.value.splice(fromIdx, 1)
  frames.value.splice(toIdx, 0, moved)
  draggingUid.value = null
}

function reset() {
  if (previewTimer) {
    clearInterval(previewTimer)
    previewTimer = null
  }
  frames.value.forEach((f) => URL.revokeObjectURL(f.url))
  frames.value = []
  fps.value = 8
  pixelUpscale.value = true
  removeBlackGlow.value = false
  autoCrop.value = true
  previewIndex.value = 0
  draggingUid.value = null
}

function hasFrames(): boolean {
  return frames.value.length > 0
}

function getPayload() {
  return {
    files: frames.value.map((f) => f.file),
    fps: fps.value,
    pixelUpscale: pixelUpscale.value,
    removeBlackGlow: removeBlackGlow.value,
    autoCrop: autoCrop.value
  }
}

onBeforeUnmount(() => {
  reset()
})

defineExpose({ getPayload, reset, hasFrames })
</script>

<template>
  <div class="frames-uploader">
    <div style="display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-shrink: 0;">
      <label class="form-label" style="margin: 0;">选择多张 PNG 序列帧 (已选 {{ frames.length }} 帧)</label>
      <div style="display: flex; gap: 8px;">
        <button type="button" class="btn-outline-purple" style="padding: 4px 10px; font-size: 0.78rem;" @click="fileInputRef?.click()">
          + 添加帧图
        </button>
        <button
          v-if="frames.length > 0"
          type="button"
          class="btn btn-secondary"
          style="padding: 4px 10px; font-size: 0.78rem;"
          @click="reset"
        >
          清空
        </button>
      </div>
      <input
        ref="fileInputRef"
        type="file"
        accept="image/png,image/webp,image/*"
        multiple
        style="display: none;"
        @change="handleFileSelect"
      />
    </div>

    <div
      class="frames-preview-stage media-upload-stage"
      :class="{ 'drag-hover': dragOverZone, 'has-media': frames.length > 0 }"
      @dragover.prevent="dragOverZone = true"
      @dragleave="dragOverZone = false"
      @drop.prevent="handleZoneDrop"
      @click="frames.length === 0 ? fileInputRef?.click() : null"
    >
      <template v-if="frames.length > 0">
        <img :src="currentPreviewUrl" alt="序列帧预览" class="preview-sprite" />
        <span class="frame-counter-pill">第 {{ (previewIndex % frames.length) + 1 }}/{{ frames.length }} 帧 · {{ fps }} FPS</span>
      </template>
      <div v-else class="empty-tip">
        <div class="empty-tip-icon">🎞️</div>
        <div>点击或拖入多张序列帧（如 27-1.png ~ 27-8.png）</div>
        <div style="font-size: 0.72rem; opacity: 0.7;">
          {{ editMode ? '留空保留原贴纸图片，添加序列帧则重新合成替换' : '自动按文件名数字序排列' }}
        </div>
      </div>
    </div>

    <div v-if="frames.length > 0" class="frames-strip">
      <div
        v-for="(item, idx) in frames"
        :key="item.uid"
        class="frame-chip"
        :class="{ active: (previewIndex % frames.length) === idx }"
        draggable="true"
        :title="`${item.file.name}（可拖拽调整播放顺序）`"
        @dragstart="handleFrameDragStart(item.uid)"
        @dragover.prevent
        @drop.prevent="handleFrameDrop(item.uid)"
        @dragend="draggingUid = null"
      >
        <img :src="item.url" :alt="item.file.name" />
        <span class="chip-idx">{{ idx + 1 }}</span>
        <span class="chip-del" title="移除此帧" @click.stop="removeFrame(item.uid)">✕</span>
      </div>
    </div>

    <div class="frames-controls">
      <div class="fps-row">
        <span style="font-size: 0.8rem; color: var(--text-main); font-weight: 600;">帧率 (FPS)：{{ fps }}</span>
        <input v-model.number="fps" type="range" min="1" max="24" step="1" style="flex: 1; accent-color: #8b5cf6;" />
      </div>
      <div class="toggle-row">
        <label class="switch-label">
          <input v-model="pixelUpscale" type="checkbox" />
          <span>像素高清整数放大 (适合小人精灵)</span>
        </label>
        <label class="switch-label">
          <input v-model="removeBlackGlow" type="checkbox" />
          <span>仙术光效去黑底发光</span>
        </label>
        <label class="switch-label">
          <input v-model="autoCrop" type="checkbox" />
          <span>自动裁切透明白边 (联合外接框不抖动)</span>
        </label>
      </div>
    </div>
  </div>
</template>

<style scoped>
.frames-uploader { height: 100%; display: flex; flex-direction: column; gap: 10px; }
.frames-preview-stage {
  flex: 1;
  min-height: 150px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.preview-sprite { max-width: calc(100% - 24px); max-height: calc(100% - 24px); object-fit: contain; image-rendering: pixelated; }
.frame-counter-pill {
  position: absolute; bottom: 8px; right: 8px;
  background: rgba(15, 23, 42, 0.8); color: #e2e8f0;
  font-size: 0.72rem; padding: 2px 8px; border-radius: 10px;
}
.empty-tip { text-align: center; color: var(--text-muted); font-size: 0.82rem; display: flex; flex-direction: column; gap: 6px; padding: 12px; }
.empty-tip-icon { font-size: 2.2rem; opacity: 0.5; line-height: 1.1; }
.frames-strip { display: flex; gap: 8px; overflow-x: auto; padding: 4px 2px; flex-shrink: 0; }
.frame-chip {
  position: relative; width: 48px; height: 48px; flex-shrink: 0;
  border-radius: 8px; border: 1.5px solid var(--card-border);
  background-color: #666666;
  background-image:
    linear-gradient(45deg, #808080 25%, transparent 25%, transparent 75%, #808080 75%, #808080),
    linear-gradient(45deg, #808080 25%, transparent 25%, transparent 75%, #808080 75%, #808080);
  background-size: 10px 10px;
  background-position: 0 0, 5px 5px;
  display: flex; align-items: center; justify-content: center;
  cursor: grab; padding: 3px;
}
.frame-chip.active { border-color: #8b5cf6; box-shadow: 0 0 0 1px rgba(139, 92, 246, 0.5); }
.frame-chip img { max-width: 100%; max-height: 100%; object-fit: contain; image-rendering: pixelated; }
.chip-idx {
  position: absolute; left: 2px; bottom: 2px; font-size: 0.62rem; line-height: 1;
  padding: 1px 4px; border-radius: 4px; background: rgba(0,0,0,0.7); color: #fff;
}
.chip-del {
  position: absolute; right: -4px; top: -4px; width: 16px; height: 16px; border-radius: 50%;
  background: #ef4444; color: #fff; font-size: 0.65rem; display: flex; align-items: center; justify-content: center;
  cursor: pointer;
}
.frames-controls {
  display: flex; flex-direction: column; gap: 6px; flex-shrink: 0;
  background: var(--bg-surface, rgba(255, 255, 255, 0.03));
  padding: 8px 12px; border-radius: 10px; border: 1px solid var(--card-border);
}
.fps-row { display: flex; align-items: center; gap: 10px; }
.toggle-row { display: flex; flex-wrap: wrap; gap: 12px; font-size: 0.78rem; color: var(--text-main); }
.switch-label { display: inline-flex; align-items: center; gap: 5px; cursor: pointer; }
.switch-label input { accent-color: #8b5cf6; cursor: pointer; }
</style>

