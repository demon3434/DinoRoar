<script setup lang="ts">
import { reactive, ref, watch, onMounted, onUnmounted } from 'vue'
import type { AdminSttModelItem, EngineTypeOption, SttModelFormPayload } from '@/api/sttModels'
import { createAdminSttModel, updateAdminSttModel } from '@/api/sttModels'
import { showToast } from '@/utils/toast'

const props = defineProps<{
  modelValue: boolean
  editingModel: AdminSttModelItem | null
  engineTypes: EngineTypeOption[]
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', val: boolean): void
  (e: 'saved'): void
}>()

const saving = ref(false)
const triggerDownload = ref(true)
let mouseDownOnBackdrop = false

const form = reactive({
  id: '',
  name: '',
  version: '1.0',
  engine_type: 'offline_sensevoice',
  badge: '',
  description: '',
  approx_size_mb: 80,
  min_onnx_mb: 10,
  recommended: false,
  prefer_tar_first: false,
  required_files_text: 'model.int8.onnx\ntokens.txt',
  file_mirrors_text: '',
  tar_urls_text: ''
})

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    const m = props.editingModel
    if (m) {
      form.id = m.id
      form.name = m.name
      form.version = m.version || '1.0'
      form.engine_type = m.engine_type
      form.badge = m.badge || ''
      form.description = m.description || ''
      form.approx_size_mb = m.approx_size_mb || 80
      form.min_onnx_mb = Math.max(1, Math.round((m.min_total_onnx_bytes || 10485760) / 1024 / 1024))
      form.recommended = !!m.recommended
      form.prefer_tar_first = !!m.prefer_tar_first
      form.required_files_text = (m.required_files || []).join('\n')
      form.file_mirrors_text = (m.file_mirror_bases || []).join('\n')
      form.tar_urls_text = (m.fallback_tar_bz2_urls || []).join('\n')
      triggerDownload.value = false
    } else {
      form.id = ''
      form.name = ''
      form.version = '1.0'
      form.engine_type = props.engineTypes[0]?.value || 'offline_sensevoice'
      form.badge = ''
      form.description = ''
      form.approx_size_mb = 80
      form.min_onnx_mb = 10
      form.recommended = false
      form.prefer_tar_first = false
      form.required_files_text = 'model.int8.onnx\ntokens.txt'
      form.file_mirrors_text = ''
      form.tar_urls_text = ''
      triggerDownload.value = true
    }
  }
)

function parseLines(text: string): string[] {
  return text
    .split(/\r?\n/)
    .map((s) => s.trim())
    .filter(Boolean)
}

function close() {
  if (saving.value) return
  emit('update:modelValue', false)
}

function onBackdropMouseDown(e: MouseEvent) {
  mouseDownOnBackdrop = e.target === e.currentTarget
}

function onBackdropClick(e: MouseEvent) {
  if (e.target === e.currentTarget && mouseDownOnBackdrop) {
    close()
  }
  mouseDownOnBackdrop = false
}

function onKeyDown(e: KeyboardEvent) {
  if (e.key === 'Escape' && props.modelValue) {
    e.stopPropagation()
    close()
  }
}

onMounted(() => window.addEventListener('keydown', onKeyDown))
onUnmounted(() => window.removeEventListener('keydown', onKeyDown))

async function handleSubmit() {
  if (saving.value) return
  const payload: SttModelFormPayload = {
    id: form.id.trim().toLowerCase(),
    name: form.name.trim(),
    version: form.version.trim() || '1.0',
    engine_type: form.engine_type,
    badge: form.badge.trim(),
    description: form.description.trim(),
    approx_size_mb: Math.max(1, Number(form.approx_size_mb) || 50),
    recommended: form.recommended,
    required_files: parseLines(form.required_files_text),
    min_total_onnx_bytes: Math.max(1, Number(form.min_onnx_mb) || 5) * 1024 * 1024,
    file_mirror_bases: parseLines(form.file_mirrors_text),
    fallback_tar_bz2_urls: parseLines(form.tar_urls_text),
    prefer_tar_first: form.prefer_tar_first
  }

  if (!payload.id || !payload.name) {
    showToast('请填写模型标识 ID 与展示名称', 'warning')
    return
  }

  saving.value = true
  try {
    const res = props.editingModel
      ? await updateAdminSttModel(props.editingModel.id, payload, triggerDownload.value)
      : await createAdminSttModel(payload, triggerDownload.value)
    showToast(res?.message || '模型配置已保存', 'success')
    emit('saved')
    emit('update:modelValue', false)
  } catch (err: any) {
    const msg = err?.response?.data?.detail || err?.message || '保存失败'
    showToast(msg, 'error')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div
      v-if="modelValue"
      class="stt-modal-backdrop"
      @mousedown="onBackdropMouseDown"
      @click="onBackdropClick"
    >
      <div class="stt-modal-card">
        <div class="stt-modal-header">
          <h3>{{ editingModel ? `编辑模型：${editingModel.name}` : '新增端侧离线语音模型' }}</h3>
          <button type="button" class="close-btn" @click="close">✕</button>
        </div>

        <div class="stt-modal-body">
          <div class="form-grid">
            <label class="field">
              <span>模型 ID（唯一英文标识）*</span>
              <input v-model="form.id" :disabled="!!editingModel" placeholder="如 whisper_tiny_zh" />
            </label>
            <label class="field">
              <span>展示名称 *</span>
              <input v-model="form.name" placeholder="如 Whisper Tiny 中文版" />
            </label>
            <label class="field">
              <span>引擎家族 (engine_type) *</span>
              <select v-model="form.engine_type">
                <option v-for="opt in engineTypes" :key="opt.value" :value="opt.value">
                  {{ opt.label }}
                </option>
              </select>
            </label>
            <label class="field">
              <span>版本号 / 日期标记</span>
              <input v-model="form.version" placeholder="如 2026-03-01" />
            </label>
            <label class="field">
              <span>标签徽标 (badge)</span>
              <input v-model="form.badge" placeholder="如 推荐 · 中文高精" />
            </label>
            <div class="field-row-inline">
              <label class="field">
                <span>预估体积 (MB)</span>
                <input v-model.number="form.approx_size_mb" type="number" min="1" />
              </label>
              <label class="field">
                <span>最小校验 (MB)</span>
                <input v-model.number="form.min_onnx_mb" type="number" min="1" />
              </label>
            </div>
          </div>

          <label class="field full">
            <span>简介说明</span>
            <input v-model="form.description" placeholder="给手机端用户展示的模型特点与适用场景" />
          </label>

          <label class="field full">
            <span>必需文件清单（每行一个，须含 .onnx 与 tokens.txt）*</span>
            <textarea v-model="form.required_files_text" rows="3" placeholder="model.int8.onnx&#10;tokens.txt" />
          </label>

          <label class="field full">
            <span>单文件镜像源基址（每行一个，如魔搭/HF-Mirror 目录 URL）</span>
            <textarea v-model="form.file_mirrors_text" rows="3" placeholder="https://modelscope.cn/models/.../resolve/master" />
          </label>

          <label class="field full">
            <span>.tar.bz2 归档镜像源（每行一个，支持魔搭/GitHub Release 压缩包）</span>
            <textarea v-model="form.tar_urls_text" rows="2" placeholder="https://modelscope.cn/models/.../xxx.tar.bz2" />
          </label>

          <div class="checkbox-row">
            <label><input type="checkbox" v-model="form.recommended" /> 标记为手机端推荐模型</label>
            <label><input type="checkbox" v-model="form.prefer_tar_first" /> 优先拉取 .tar.bz2 归档源</label>
            <label>
              <input type="checkbox" v-model="triggerDownload" />
              {{ editingModel ? '保存后立即强制重新拉取' : '保存后立即后台拉取' }}
            </label>
          </div>
        </div>

        <div class="stt-modal-footer">
          <button type="button" class="btn-outline-purple" style="height: 38px; padding: 0 16px; margin: 0;" @click="close" :disabled="saving">取消</button>
          <button type="button" class="btn btn-primary-purple" style="height: 38px; padding: 0 18px; margin: 0;" @click="handleSubmit" :disabled="saving">
            {{ saving ? '保存中...' : '保存配置' }}
          </button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.stt-modal-backdrop {
  position: fixed;
  inset: 0;
  background: rgba(10, 14, 24, 0.72);
  backdrop-filter: blur(4px);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1200;
  padding: 16px;
}
.stt-modal-card {
  width: 100%;
  max-width: 720px;
  max-height: 90vh;
  display: flex;
  flex-direction: column;
  background: var(--card-bg, #1b2234);
  border: 1px solid var(--card-border, rgba(255, 255, 255, 0.1));
  border-radius: 16px;
  overflow: hidden;
}
.stt-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 16px 20px;
  border-bottom: 1px solid var(--card-border, rgba(255, 255, 255, 0.08));
}
.stt-modal-header h3 {
  margin: 0;
  font-size: 1.05rem;
}
.close-btn {
  background: transparent;
  border: none;
  color: var(--text-muted);
  font-size: 1.1rem;
  cursor: pointer;
}
.stt-modal-body {
  padding: 18px 20px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.field-row-inline {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}
.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 0.82rem;
  color: var(--text-muted);
}
.field input,
.field select,
.field textarea {
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid var(--card-border, rgba(255, 255, 255, 0.12));
  border-radius: 8px;
  padding: 8px 10px;
  color: var(--text-main);
  font-size: 0.86rem;
  font-family: inherit;
}
.field textarea {
  resize: vertical;
  font-family: monospace;
  font-size: 0.8rem;
}
.checkbox-row {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  font-size: 0.84rem;
  color: var(--text-main);
  padding-top: 4px;
}
.checkbox-row label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  cursor: pointer;
}
.stt-modal-footer {
  padding: 14px 20px;
  border-top: 1px solid var(--card-border, rgba(255, 255, 255, 0.08));
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}
</style>

