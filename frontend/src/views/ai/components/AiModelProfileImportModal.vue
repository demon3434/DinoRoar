<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import {
  parseImportedProfileJson,
  type ImportedProfileResult
} from '@/utils/aiModelProfileForm'
import { showToast } from '@/utils/toast'

const props = defineProps<{
  open: boolean
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'loaded', result: ImportedProfileResult): void
}>()

const rawText = ref('')
const fileInputRef = ref<HTMLInputElement | null>(null)
const fileName = ref('')

watch(
  () => props.open,
  (val) => {
    if (!val) return
    rawText.value = ''
    fileName.value = ''
    if (fileInputRef.value) fileInputRef.value.value = ''
  }
)

const previewState = computed<{ ok: boolean; error?: string; result?: ImportedProfileResult }>(() => {
  if (!rawText.value.trim()) return { ok: false }
  try {
    return { ok: true, result: parseImportedProfileJson(rawText.value) }
  } catch (err: any) {
    return { ok: false, error: err?.message || 'JSON 格式有误' }
  }
})

async function handleFileSelected(e: Event) {
  const input = e.target as HTMLInputElement
  const file = input.files?.[0]
  if (!file) return
  if (file.size > 256 * 1024) {
    showToast('模板 JSON 文件过大（上限 256 KB）', 'warning')
    input.value = ''
    return
  }
  try {
    rawText.value = await file.text()
    fileName.value = file.name
  } catch {
    showToast('读取本地文件失败', 'error')
  }
}

function handleLoadToEditor() {
  if (!previewState.value.ok || !previewState.value.result) {
    showToast(previewState.value.error || '请先选择 JSON 文件或粘贴合法内容', 'warning')
    return
  }
  const res = previewState.value.result
  if (!res.draft.profile_key && fileName.value) {
    res.draft.profile_key = fileName.value.replace(/\.json$/i, '').slice(0, 80)
  }
  emit('loaded', res)
  emit('close')
}
</script>

<template>
  <BaseModal :open="open" dialog-class="import-dialog" @close="emit('close')">
    <div class="modal-head">
      <div>
        <h3>📥 导入模型模板 JSON</h3>
        <p>选择本地 <code>.json</code> 文件或粘贴文本，校验后将载入编辑器核对与试连。</p>
      </div>
      <button type="button" class="close-btn" @click="emit('close')">✕</button>
    </div>

    <div class="modal-body">
      <div class="file-row">
        <label class="btn btn-outline-purple file-btn">
          📁 选择本地 .json 文件
          <input ref="fileInputRef" type="file" accept=".json,application/json" hidden @change="handleFileSelected" />
        </label>
        <span v-if="fileName" class="file-name">已读取：{{ fileName }}</span>
        <span v-else class="file-hint">或直接在下方粘贴标准 schema_version: 1 JSON</span>
      </div>

      <textarea
        v-model="rawText"
        rows="9"
        class="form-control json-input"
        placeholder='{"schema_version": 1, "profile_key": "my-model", "profile_name": "我的新模型", "base_url": "http://host:8080/v1", "model_name": "model-id"}'
      ></textarea>

      <div v-if="previewState.error" class="parse-box is-err">
        ⚠️ {{ previewState.error }}
      </div>
      <div v-else-if="previewState.ok && previewState.result" class="parse-box is-ok">
        <div class="ok-title">✅ JSON 校验通过，可载入编辑器核对：</div>
        <div class="ok-grid">
          <span>名称：<strong>{{ previewState.result.draft.profile_name || '（未填）' }}</strong></span>
          <span>文件名：<code>{{ previewState.result.draft.profile_key || '（待填）' }}.json</code></span>
          <span>地址：<code>{{ previewState.result.draft.base_url || '（未填）' }}</code></span>
          <span>模型：<code>{{ previewState.result.draft.model_name || '（未填）' }}</code></span>
          <span>思考：{{ previewState.result.draft.thinking_mode }}</span>
          <span>密钥：{{ previewState.result.importedKeyProvided ? '含新密钥（已隐藏）' : '未携带（可编辑页补填）' }}</span>
        </div>
        <ul v-if="previewState.result.warnings.length > 0" class="warn-list">
          <li v-for="(w, i) in previewState.result.warnings" :key="i">{{ w }}</li>
        </ul>
      </div>
    </div>

    <div class="modal-foot">
      <button type="button" class="btn btn-outline-purple" @click="emit('close')">取消</button>
      <button type="button" class="btn btn-primary-purple" :disabled="!previewState.ok" @click="handleLoadToEditor">
        校验并载入编辑器 →
      </button>
    </div>
  </BaseModal>
</template>

<style scoped>
:global(.import-dialog) {
  width: min(620px, 94vw);
  max-height: 86vh;
  display: flex;
  flex-direction: column;
  padding: 0;
  overflow: hidden;
  border-radius: 16px;
  background: var(--surface-elevated);
  border: 1px solid var(--card-border);
}
.modal-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; padding: 16px 20px; border-bottom: 1px solid var(--card-border); }
.modal-head h3 { margin: 0; font-size: 1rem; font-weight: 800; color: var(--text-main); }
.modal-head p { margin: 3px 0 0; font-size: 0.76rem; color: var(--text-muted); }
.close-btn { border: none; background: transparent; color: var(--text-muted); font-size: 1rem; cursor: pointer; padding: 4px 8px; border-radius: 8px; }
.close-btn:hover { background: var(--surface-hover); color: var(--text-main); }
.modal-body { padding: 16px 20px; overflow-y: auto; display: flex; flex-direction: column; gap: 12px; }
.file-row { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.file-btn { cursor: pointer; font-size: 0.8rem; padding: 6px 12px; }
.file-name { font-size: 0.78rem; font-weight: 700; color: var(--primary); }
.file-hint { font-size: 0.76rem; color: var(--text-muted); }
.json-input { font-family: monospace; font-size: 0.78rem; line-height: 1.45; resize: vertical; }
.parse-box { border-radius: 10px; padding: 10px 12px; font-size: 0.78rem; border: 1px solid var(--card-border); }
.is-err { background: rgba(239, 68, 68, 0.08); border-color: rgba(239, 68, 68, 0.35); color: #ef4444; }
.is-ok { background: rgba(16, 185, 129, 0.08); border-color: rgba(16, 185, 129, 0.35); color: var(--text-main); display: flex; flex-direction: column; gap: 7px; }
.ok-title { font-weight: 700; }
.ok-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 4px 12px; font-size: 0.75rem; word-break: break-all; }
.warn-list { margin: 2px 0 0; padding-left: 18px; color: #d97706; font-size: 0.74rem; }
.modal-foot { display: flex; justify-content: flex-end; gap: 10px; padding: 12px 20px; border-top: 1px solid var(--card-border); background: var(--surface-subtle); }
@media (max-width: 560px) { .ok-grid { grid-template-columns: 1fr; } }
</style>

