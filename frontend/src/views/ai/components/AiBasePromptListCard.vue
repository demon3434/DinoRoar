<script setup lang="ts">
import { reactive, ref } from 'vue'
import {
  resetAdminBasePrompt,
  updateAdminBasePrompt,
  type AiBasePromptItemDto
} from '@/api/aiPrompts'
import { showConfirm } from '@/composables/useConfirm'
import { showToast } from '@/utils/toast'

const props = defineProps<{
  prompts: AiBasePromptItemDto[]
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
  (e: 'updated', item: AiBasePromptItemDto): void
}>()

const editingKey = ref<string | null>(null)
const savingKey = ref<string | null>(null)
const draft = reactive({
  content: '',
  temperature: null as number | null
})

function sourceBadge(src: string): { cls: string; text: string } {
  if (src === 'db') return { cls: 'src-db', text: '在线修改' }
  if (src === 'file') return { cls: 'src-file', text: '文件覆盖' }
  return { cls: 'src-builtin', text: '内置默认' }
}

function startEdit(item: AiBasePromptItemDto) {
  editingKey.value = item.prompt_key
  draft.content = item.content
  draft.temperature = item.temperature
}

function cancelEdit() {
  editingKey.value = null
}

async function handleSave(item: AiBasePromptItemDto) {
  savingKey.value = item.prompt_key
  try {
    const updated = await updateAdminBasePrompt(item.prompt_key, {
      content: draft.content,
      temperature_override: draft.temperature
    })
    emit('updated', updated)
    editingKey.value = null
    showToast(`已保存「${item.title}」，无需重启立即热生效`, 'success')
  } catch {
    // 错误已由 apiClient 统一单次提示（含缺失占位符 400 提示）
  } finally {
    savingKey.value = null
  }
}

async function handleReset(item: AiBasePromptItemDto) {
  const ok = await showConfirm({
    title: '恢复基础提示词默认',
    message: `确定清空「${item.title}」的在线覆盖内容，还原为文件覆盖层或内置默认吗？`,
    confirmText: '确认恢复',
    type: 'warning'
  })
  if (!ok) return
  savingKey.value = item.prompt_key
  try {
    const restored = await resetAdminBasePrompt(item.prompt_key)
    emit('updated', restored)
    if (editingKey.value === item.prompt_key) editingKey.value = null
    showToast(`已恢复「${item.title}」默认配置`, 'success')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    savingKey.value = null
  }
}
</script>

<template>
  <section class="card base-prompt-card">
    <div class="bp-head">
      <div>
        <div class="card-title" style="margin-bottom: 4px;">🧩 基础提示词清单</div>
        <p class="card-sub">
          输出格式与安全校验由系统自动保障；此处可随时微调各环节引导话术并即时生效，保存时会自动检查必需占位符是否完整。
        </p>
      </div>
      <button type="button" class="btn btn-outline-purple" :disabled="props.loading" @click="emit('refresh')">
        🔄 刷新清单
      </button>
    </div>

    <div v-if="props.loading && props.prompts.length === 0" class="empty-tip">正在加载基础提示词清单...</div>
    <div v-else class="bp-list">
      <div v-for="item in props.prompts" :key="item.prompt_key" class="bp-item">
        <div class="bp-top">
          <div class="bp-title-row">
            <strong>{{ item.title }}</strong>
            <code class="bp-key">{{ item.prompt_key }}</code>
            <span class="src-badge" :class="sourceBadge(item.source).cls">
              {{ sourceBadge(item.source).text }}
            </span>
          </div>
          <div class="bp-actions">
            <template v-if="editingKey === item.prompt_key">
              <button type="button" class="mini-btn" @click="cancelEdit">取消</button>
              <button
                type="button"
                class="mini-btn primary"
                :disabled="savingKey === item.prompt_key"
                @click="handleSave(item)"
              >
                {{ savingKey === item.prompt_key ? '保存中...' : '💾 保存热生效' }}
              </button>
            </template>
            <template v-else>
              <button type="button" class="mini-btn primary" @click="startEdit(item)">✏️ 编辑</button>
              <button
                v-if="item.source === 'db'"
                type="button"
                class="mini-btn"
                :disabled="savingKey === item.prompt_key"
                @click="handleReset(item)"
              >
                ↺ 恢复默认
              </button>
            </template>
          </div>
        </div>

        <div class="bp-meta">
          <span><strong>使用位置：</strong>{{ item.used_in }}</span>
          <span v-if="item.required_placeholders.length > 0">
            <strong>必需占位符：</strong>
            <code v-for="ph in item.required_placeholders" :key="ph" class="ph-tag">{{ ph }}</code>
          </span>
        </div>

        <div v-if="editingKey === item.prompt_key" class="bp-editor">
          <textarea v-model="draft.content" rows="6" class="form-control bp-textarea"></textarea>
        </div>
        <pre v-else class="bp-content">{{ item.content }}</pre>
      </div>
    </div>
  </section>
</template>

<style scoped>
.base-prompt-card { border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 14px; }
.bp-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; flex-wrap: wrap; }
.card-sub { margin: 0; font-size: 0.8rem; color: var(--text-muted); line-height: 1.5; }
.bp-list { display: flex; flex-direction: column; gap: 10px; }
.bp-item { border: 1px solid var(--card-border); background: var(--surface-subtle); border-radius: 12px; padding: 12px 14px; display: flex; flex-direction: column; gap: 8px; }
.bp-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.bp-title-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.bp-title-row strong { font-size: 0.88rem; color: var(--text-main); }
.bp-key { font-size: 0.72rem; color: var(--text-muted); background: var(--surface-elevated); padding: 1px 6px; border-radius: 6px; border: 1px solid var(--card-border); }
.src-badge { font-size: 0.7rem; font-weight: 700; padding: 1px 8px; border-radius: 999px; }
.src-builtin { background: rgba(148, 163, 184, 0.16); color: var(--text-muted); }
.src-file { background: rgba(59, 130, 246, 0.14); color: #3b82f6; }
.src-db { background: rgba(16, 185, 129, 0.14); color: #10b981; }
.bp-meta { display: flex; flex-wrap: wrap; gap: 10px 18px; font-size: 0.76rem; color: var(--text-muted); line-height: 1.45; }
.ph-tag { margin-left: 4px; padding: 0 5px; border-radius: 5px; background: rgba(245, 158, 11, 0.14); color: #d97706; font-size: 0.72rem; }
.bp-content { margin: 0; padding: 9px 11px; border-radius: 8px; background: var(--surface-elevated); border: 1px solid var(--card-border); font-size: 0.76rem; line-height: 1.55; color: var(--text-main); white-space: pre-wrap; word-break: break-word; font-family: inherit; max-height: 180px; overflow-y: auto; }
.bp-textarea { width: 100%; padding: 10px; font-size: 0.8rem; line-height: 1.55; resize: vertical; }
.bp-actions { display: flex; gap: 6px; }
.mini-btn { padding: 4px 10px; border-radius: 7px; border: 1px solid var(--card-border); background: var(--surface-elevated); color: var(--text-main); font-size: 0.74rem; font-weight: 700; cursor: pointer; }
.mini-btn.primary { border-color: var(--primary); color: var(--primary); }
.mini-btn:disabled { opacity: 0.5; cursor: not-allowed; }
.empty-tip { padding: 18px; text-align: center; color: var(--text-muted); font-size: 0.82rem; }
</style>

