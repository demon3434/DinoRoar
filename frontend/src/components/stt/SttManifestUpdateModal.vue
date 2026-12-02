<script setup lang="ts">
import { ref, watch, onMounted, onUnmounted } from 'vue'
import type { ManifestCheckResponse } from '@/api/sttModels'
import { applyRemoteManifest, checkRemoteManifest, updateManifestUrls } from '@/api/sttModels'
import { showToast } from '@/utils/toast'

const props = defineProps<{
  modelValue: boolean
  manifestUrls: string[]
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', val: boolean): void
  (e: 'applied'): void
}>()

const urlsText = ref('')
const checking = ref(false)
const savingUrls = ref(false)
const applying = ref(false)
const triggerDownload = ref(true)
const checkResult = ref<ManifestCheckResponse | null>(null)
const selectedIds = ref<string[]>([])
let mouseDownOnBackdrop = false

watch(
  () => props.modelValue,
  (open) => {
    if (!open) return
    urlsText.value = (props.manifestUrls || []).join('\n')
    checkResult.value = null
    selectedIds.value = []
  }
)

function close() {
  if (checking.value || applying.value) return
  emit('update:modelValue', false)
}

function onBackdropMouseDown(e: MouseEvent) {
  mouseDownOnBackdrop = e.target === e.currentTarget
}

function onBackdropClick(e: MouseEvent) {
  if (e.target === e.currentTarget && mouseDownOnBackdrop) close()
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

async function handleSaveUrls() {
  const urls = urlsText.value.split(/\r?\n/).map((s) => s.trim()).filter(Boolean)
  if (!urls.length) {
    showToast('请至少填写一个远端清单 URL', 'warning')
    return
  }
  savingUrls.value = true
  try {
    await updateManifestUrls(urls)
    showToast('远端清单订阅地址已保存', 'success')
    emit('applied')
  } catch (err: any) {
    showToast(err?.response?.data?.detail || '保存失败', 'error')
  } finally {
    savingUrls.value = false
  }
}

async function handleCheck() {
  checking.value = true
  checkResult.value = null
  try {
    const firstUrl = urlsText.value.split(/\r?\n/).map((s) => s.trim()).filter(Boolean)[0]
    const res = await checkRemoteManifest(firstUrl)
    checkResult.value = res
    selectedIds.value = res.items
      .filter((it) => it.diff_type !== 'unchanged')
      .map((it) => it.id)
    if (res.added_count === 0 && res.updated_count === 0) {
      showToast('远端清单已是最新，暂无新增或变更项', 'info')
    }
  } catch (err: any) {
    showToast(err?.response?.data?.detail || '检查远端清单失败', 'error')
  } finally {
    checking.value = false
  }
}

function toggleSelect(id: string) {
  const idx = selectedIds.value.indexOf(id)
  if (idx >= 0) selectedIds.value.splice(idx, 1)
  else selectedIds.value.push(id)
}

async function handleApply() {
  if (!checkResult.value || !selectedIds.value.length) {
    showToast('请先勾选至少一个需要应用的模型条目', 'warning')
    return
  }
  const chosen = checkResult.value.items
    .filter((it) => selectedIds.value.includes(it.id))
    .map((it) => it.remote_model)

  applying.value = true
  try {
    const res = await applyRemoteManifest(chosen, triggerDownload.value)
    showToast(`已应用 ${res.applied_count} 项模型配置` + (res.download_triggered ? '，正在后台拉取更新' : ''), 'success')
    emit('applied')
    emit('update:modelValue', false)
  } catch (err: any) {
    showToast(err?.response?.data?.detail || '应用远端清单失败', 'error')
  } finally {
    applying.value = false
  }
}
</script>

<template>
  <Teleport to="body">
    <div
      v-if="modelValue"
      class="manifest-backdrop"
      @mousedown="onBackdropMouseDown"
      @click="onBackdropClick"
    >
      <div class="manifest-card">
        <div class="manifest-header">
          <h3>📡 远端模型清单订阅与更新检查</h3>
          <button type="button" class="close-btn" @click="close">✕</button>
        </div>

        <div class="manifest-body">
          <label class="field">
            <span>远端清单订阅地址列表（每行一个，按顺序自动回退）</span>
            <textarea v-model="urlsText" rows="3" />
          </label>

          <div class="action-bar">
            <button type="button" class="btn-outline-purple" style="height: 38px; padding: 0 14px; margin: 0;" @click="handleSaveUrls" :disabled="savingUrls">
              {{ savingUrls ? '保存中...' : '保存订阅地址' }}
            </button>
            <button type="button" class="btn btn-primary-purple" style="height: 38px; padding: 0 16px; margin: 0;" @click="handleCheck" :disabled="checking">
              {{ checking ? '正在拉取比对...' : '🔍 立即检查远端更新' }}
            </button>
          </div>

          <div v-if="checkResult" class="diff-box">
            <div class="diff-summary">
              来源：<code>{{ checkResult.source_url }}</code>（清单日期：{{ checkResult.manifest_updated_at || '-' }}）
              ｜ 新增 <strong>{{ checkResult.added_count }}</strong> 项，变更 <strong>{{ checkResult.updated_count }}</strong> 项
            </div>

            <div class="diff-list">
              <label
                v-for="item in checkResult.items"
                :key="item.id"
                class="diff-row"
                :class="item.diff_type"
              >
                <input
                  type="checkbox"
                  :checked="selectedIds.includes(item.id)"
                  @change="toggleSelect(item.id)"
                />
                <div class="diff-info">
                  <div class="diff-title">
                    <span class="tag" :class="item.diff_type">
                      {{ item.diff_type === 'added' ? '新增' : item.diff_type === 'updated' ? '有更新' : '一致' }}
                    </span>
                    <strong>{{ item.remote_model.name }}</strong>
                    <code>{{ item.id }}</code>
                  </div>
                  <div class="diff-meta">
                    引擎：{{ item.remote_model.engine_type }} ｜ 版本：{{ item.local_version || '无' }} → {{ item.remote_version }}
                    <span v-if="item.changed_fields.length"> ｜ 变更项：{{ item.changed_fields.join(', ') }}</span>
                  </div>
                </div>
              </label>
            </div>

            <label class="opt-check">
              <input type="checkbox" v-model="triggerDownload" />
              应用更新后立即自动在后台拉取新增/变更的模型权重
            </label>
          </div>
        </div>

        <div class="manifest-footer">
          <button type="button" class="btn-outline-purple" style="height: 38px; padding: 0 16px; margin: 0;" @click="close">关闭</button>
          <button
            v-if="checkResult"
            type="button"
            class="btn btn-primary-purple"
            style="height: 38px; padding: 0 18px; margin: 0;"
            :disabled="applying || !selectedIds.length"
            @click="handleApply"
          >
            {{ applying ? '应用中...' : `应用已选 (${selectedIds.length})` }}
          </button>
        </div>
      </div>
    </div>
  </Teleport>
</template>

<style scoped>
.manifest-backdrop {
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
.manifest-card {
  width: 100%;
  max-width: 720px;
  max-height: 88vh;
  display: flex;
  flex-direction: column;
  background: var(--card-bg, #1b2234);
  border: 1px solid var(--card-border, rgba(255, 255, 255, 0.1));
  border-radius: 16px;
  overflow: hidden;
}
.manifest-header,
.manifest-footer {
  padding: 15px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  border-bottom: 1px solid var(--card-border, rgba(255, 255, 255, 0.08));
}
.manifest-footer {
  border-bottom: none;
  border-top: 1px solid var(--card-border, rgba(255, 255, 255, 0.08));
  justify-content: flex-end;
  gap: 10px;
}
.manifest-header h3 {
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
.manifest-body {
  padding: 18px 20px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.field {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 0.82rem;
  color: var(--text-muted);
}
.field textarea {
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid var(--card-border, rgba(255, 255, 255, 0.12));
  border-radius: 8px;
  padding: 8px 10px;
  color: var(--text-main);
  font-family: monospace;
  font-size: 0.8rem;
}
.action-bar {
  display: flex;
  gap: 10px;
}
.diff-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.diff-summary {
  font-size: 0.82rem;
  color: var(--text-muted);
  word-break: break-all;
}
.diff-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.diff-row {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid var(--card-border, rgba(255, 255, 255, 0.08));
  cursor: pointer;
}
.diff-info {
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.diff-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 0.88rem;
}
.diff-meta {
  font-size: 0.78rem;
  color: var(--text-muted);
}
.tag {
  font-size: 0.72rem;
  padding: 2px 6px;
  border-radius: 6px;
  font-weight: 700;
}
.tag.added {
  background: rgba(34, 197, 94, 0.2);
  color: #4ade80;
}
.tag.updated {
  background: rgba(245, 158, 11, 0.2);
  color: #fbbf24;
}
.tag.unchanged {
  background: rgba(148, 163, 184, 0.2);
  color: #cbd5e1;
}
.opt-check {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 0.84rem;
}
</style>

