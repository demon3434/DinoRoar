<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'

const props = defineProps<{
  open: boolean
  versionName: string
  versionCode: number
  initialNotes: string
  saving: boolean
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'save', notes: string): void
}>()

const draftNotes = ref('')

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      draftNotes.value = props.initialNotes || ''
    }
  },
  { immediate: true }
)

const hasChanges = computed(
  () => draftNotes.value.trim() !== (props.initialNotes || '').trim()
)

function handleClose() {
  if (props.saving) return
  emit('close')
}

function handleSave() {
  if (props.saving || !hasChanges.value) return
  emit('save', draftNotes.value.trim())
}
</script>

<template>
  <BaseModal
    :open="open"
    :close-on-backdrop="!saving"
    :close-on-esc="!saving"
    dialog-style="max-width: 520px; width: 92%;"
    @close="handleClose"
  >
    <div class="notes-modal-head">
      <h3>✏️ 修改当前线上版本说明</h3>
      <button type="button" class="close-btn" :disabled="saving" aria-label="关闭" @click="handleClose">✕</button>
    </div>
    <p class="notes-modal-tip">
      仅修改当前线上 <strong>v{{ versionName }} (Build {{ versionCode }})</strong> 的文字说明，<strong>不会</strong>上传或替换 APK 安装包。
    </p>
    <textarea
      v-model="draftNotes"
      rows="5"
      class="notes-modal-textarea"
      placeholder="填写当前版本的更新亮点与修复内容..."
    />
    <div class="notes-modal-actions">
      <button type="button" class="btn btn-outline btn-sm" :disabled="saving" @click="handleClose">
        取消
      </button>
      <button
        type="button"
        class="btn btn-primary-purple btn-sm"
        :disabled="saving || !hasChanges"
        @click="handleSave"
      >
        {{ saving ? '保存中...' : '💾 保存说明（不换包）' }}
      </button>
    </div>
  </BaseModal>
</template>

<style scoped>
.notes-modal-head { display: flex; align-items: center; justify-content: space-between; gap: 12px; margin-bottom: 10px; }
.notes-modal-head h3 { font-size: 1.05rem; font-weight: 800; margin: 0; }
.close-btn { border: none; background: transparent; color: var(--text-muted); font-size: 1.1rem; cursor: pointer; padding: 2px 6px; }
.notes-modal-tip { font-size: 0.82rem; color: var(--text-muted); line-height: 1.55; margin: 0 0 12px 0; }
.notes-modal-textarea {
  width: 100%; border-radius: 10px; border: 1px solid var(--card-border);
  background: var(--surface-subtle, rgba(0, 0, 0, 0.16)); color: var(--text-main);
  padding: 10px 12px; font-size: 0.86rem; box-sizing: border-box; font-family: inherit; resize: vertical;
}
.notes-modal-actions { display: flex; justify-content: flex-end; gap: 10px; margin-top: 14px; }
.btn-sm { padding: 6px 14px; font-size: 0.82rem; }
</style>

