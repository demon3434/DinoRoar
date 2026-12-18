<script setup lang="ts">
import { ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import CropperDropzone from '@/components/common/CropperDropzone.vue'
import { showToast } from '@/utils/toast'
import {
  createAdminCollection,
  updateAdminCollection,
  type AssetCollectionItem
} from '@/api/collections'

const props = withDefaults(
  defineProps<{
    open: boolean
    editingCollection?: AssetCollectionItem | null
    defaultSortOrder?: number
    totalCount?: number
  }>(),
  {
    editingCollection: null,
    defaultSortOrder: 1,
    totalCount: 0
  }
)

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'saved', col: AssetCollectionItem): void
}>()

const name = ref('')
const description = ref('')
const sortOrder = ref(1)
const hasNewImage = ref(false)
const saving = ref(false)
const cropperRef = ref<InstanceType<typeof CropperDropzone> | null>(null)

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) return
    cropperRef.value?.resetCropper()
    hasNewImage.value = false
    if (props.editingCollection) {
      name.value = props.editingCollection.name
      description.value = props.editingCollection.description || ''
      sortOrder.value = props.editingCollection.sort_order || 1
    } else {
      name.value = ''
      description.value = ''
      sortOrder.value = props.defaultSortOrder || 1
    }
  }
)

function handleClose() {
  if (saving.value) return
  cropperRef.value?.resetCropper()
  emit('update:open', false)
}

async function handleSubmit() {
  const cleanName = name.value.trim()
  if (!cleanName) {
    showToast('请输入主题合集名称', 'warning')
    return
  }

  saving.value = true
  try {
    const fd = new FormData()
    fd.append('name', cleanName)
    fd.append('description', description.value.trim())
    const parsedSort = Math.max(1, Number(sortOrder.value) || 1)
    fd.append('sort_order', String(parsedSort))

    if (hasNewImage.value && cropperRef.value?.hasCropper()) {
      const blob = await cropperRef.value.getCroppedBlob({
        width: 800,
        height: 600,
        fillColor: '#0f172a'
      })
      if (blob) {
        fd.append('file', blob, 'collection_cover.png')
      }
    }

    const saved = props.editingCollection
      ? await updateAdminCollection(props.editingCollection.id, fd)
      : await createAdminCollection(fd)

    showToast(
      props.editingCollection ? `已更新主题合集「${saved.name}」` : `已新建主题合集「${saved.name}」`,
      'success'
    )
    emit('update:open', false)
    emit('saved', saved)
  } catch {
    // 全局拦截器统一提示错误
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1100"
    dialog-style="max-width: 600px; width: 94%; max-height: 90vh; display: flex; flex-direction: column; overflow: hidden; padding: 0;"
    @close="handleClose"
  >
    <div
      class="modal-header"
      style="flex-shrink: 0; padding: 16px 24px 12px; border-bottom: 1px solid var(--card-border); margin: 0;"
    >
      <span style="font-weight: 800; font-size: 1.15rem; color: var(--text-main);">
        {{ editingCollection ? `编辑主题合集 · ${editingCollection.name}` : '新建主题合集' }}
      </span>
      <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
    </div>

    <form style="display: flex; flex-direction: column; flex: 1; min-height: 0; overflow: hidden;" @submit.prevent="handleSubmit">
      <div style="flex: 1; min-height: 0; overflow-y: auto; padding: 16px 24px; display: flex; flex-direction: column; gap: 14px;">
        <div style="display: grid; grid-template-columns: 1fr 126px; gap: 12px; align-items: start;">
          <div class="form-group" style="margin: 0;">
            <label class="form-label">主题合集名称 <span style="color: #ef4444;">*</span></label>
            <input
              v-model="name"
              type="text"
              class="form-control"
              maxlength="60"
              placeholder="例如：新仙剑奇侠传、恐龙乐园"
              required
            />
          </div>

          <div class="form-group" style="margin: 0;">
            <label class="form-label">
              排序权重
              <span v-if="totalCount > 0" style="font-size: 0.7rem; color: var(--text-muted); font-weight: 600;">
                (1~{{ editingCollection ? totalCount : totalCount + 1 }})
              </span>
            </label>
            <input
              v-model="sortOrder"
              type="number"
              class="form-control"
              min="1"
              title="修改排序权重将自动与其余全部主题合集联动重排"
            />
          </div>
        </div>

        <div style="margin-top: -8px; font-size: 0.72rem; color: var(--text-muted);">
          💡 排序权重与其余主题合集自动联动：设为较小数字将提前插入，其余合集序号自动顺延。
        </div>

        <div class="form-group" style="margin: 0;">
          <label class="form-label">合集简介说明（选填）</label>
          <input
            v-model="description"
            type="text"
            class="form-control"
            maxlength="120"
            placeholder="展示于手机端与孩子端封面墙下方，可介绍该合集主题背景"
          />
        </div>

        <CropperDropzone
          ref="cropperRef"
          :open="open"
          :aspect-ratio="4 / 3"
          file-label="4:3 合集封面图（自动压缩为 800×600 WebP，新建可留空后补）"
          placeholder-text="点击选图、拖拽或 Ctrl+V 粘贴（严格锁定 4:3 横幅封面）"
          dropzone-height="236px"
          stage-max-width="360px"
          :show-zoom-controls="true"
          crop-toolbar-label="封面裁切区（4:3 黄金比例）"
          bottom-tip="滚轮或按钮缩放，拖拽画面调整最佳构图"
          :existing-image-url="editingCollection?.cover_image_url || ''"
          existing-image-tip="当前 4:3 封面 · 上传新图可实时裁切替换"
          @file-loaded="hasNewImage = true"
          @placeholder-change="(empty) => { if (empty) hasNewImage = false }"
        />
      </div>

      <div
        style="flex-shrink: 0; display: flex; justify-content: flex-end; gap: 10px; padding: 12px 24px 16px; border-top: 1px solid var(--card-border);"
      >
        <button type="button" class="btn btn-secondary" :disabled="saving" @click="handleClose">取消</button>
        <button type="submit" class="btn btn-primary-purple" :disabled="saving">
          {{ saving ? '保存中...' : editingCollection ? '保存修改' : '立即创建' }}
        </button>
      </div>
    </form>
  </BaseModal>
</template>

