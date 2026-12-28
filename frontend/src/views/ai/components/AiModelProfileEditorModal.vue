<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import type { AiConnectionTestResponse, AiServiceConfigResponse } from '@/api/aiAdmin'
import {
  saveAdminAiModelProfile,
  testAdminAiModelProfileDraft,
  updateAdminAiModelProfile,
  type AiModelProfileDto,
  type AiModelRuntimeStatusResponse,
  type SwitchMode
} from '@/api/aiModelProfiles'
import { showConfirm } from '@/composables/useConfirm'
import {
  buildModelFieldsFromDraft,
  createDefaultDraft,
  draftFromConfig,
  draftFromProfile,
  type AiModelProfileDraft
} from '@/utils/aiModelProfileForm'
import { showToast } from '@/utils/toast'
import AiInferenceAdaptFields from './AiInferenceAdaptFields.vue'
import AiModelSwitchGuardModal from './AiModelSwitchGuardModal.vue'

export type EditorMode = 'create' | 'edit' | 'clone' | 'import' | 'archive'

const props = defineProps<{
  open: boolean
  mode: EditorMode
  sourceProfile?: AiModelProfileDto | null
  initialDraft?: AiModelProfileDraft | null
  config: AiServiceConfigResponse
  importKeyHint?: boolean
  importWarnings?: string[]
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'saved', payload: { profile: AiModelProfileDto; applied: boolean; queued: boolean }): void
}>()

const saving = ref(false)
const testing = ref(false)
const renameUnlocked = ref(false)
const testResult = ref<AiConnectionTestResponse | null>(null)
const guardOpen = ref(false)
const guardStatus = ref<AiModelRuntimeStatusResponse | null>(null)
const pendingOverwrite = ref(false)
const draft = reactive<AiModelProfileDraft>(createDefaultDraft())

watch(
  () => props.open,
  (isOpen) => {
    if (!isOpen) return
    testResult.value = null
    renameUnlocked.value = false
    let next: AiModelProfileDraft
    if (props.mode === 'edit' && props.sourceProfile) {
      next = draftFromProfile(props.sourceProfile, false)
    } else if (props.mode === 'clone' && props.sourceProfile) {
      next = draftFromProfile(props.sourceProfile, true)
    } else if (props.mode === 'archive') {
      next = draftFromConfig(props.config)
    } else if (props.mode === 'import' && props.initialDraft) {
      next = { ...props.initialDraft }
    } else {
      next = createDefaultDraft()
    }
    Object.assign(draft, next)
  }
)

const isEditMode = computed(() => props.mode === 'edit' && Boolean(props.sourceProfile))
const isEditingActive = computed(() => isEditMode.value && Boolean(props.sourceProfile?.is_active))
const keyLocked = computed(() => isEditMode.value && !renameUnlocked.value)

const modalTitle = computed(() => {
  if (props.mode === 'edit') return `✏️ 编辑模型模板：${props.sourceProfile?.profile_name || ''}`
  if (props.mode === 'clone') return `📋 复制模型模板（源自 ${props.sourceProfile?.profile_name || ''}）`
  if (props.mode === 'import') return '📥 核对并导入模型模板'
  if (props.mode === 'archive') return '📥 将当前运行配置归档为模板'
  return '➕ 新建模型配置模板'
})

const keyPlaceholder = computed(() => {
  if (draft.clear_api_key) return '已勾选清空密钥（保存后将为空）'
  if (props.mode === 'edit' && props.sourceProfile?.has_api_key) {
    return `留空保留原模板密钥（${props.sourceProfile.api_key_masked}）`
  }
  if (props.mode === 'clone' && props.sourceProfile?.has_api_key) {
    return `留空由服务端安全沿用源模板密钥（${props.sourceProfile.api_key_masked}）`
  }
  if (props.mode === 'archive' && props.config.has_api_key) {
    return `留空固化当前线上密钥（${props.config.api_key_masked}）`
  }
  return '选填 API Key，如 sk-...（免鉴权本地服务可留空）'
})

const keyHelperText = computed(() => {
  if (props.mode === 'edit') return '留空维持原模板密钥不变；输入新值覆盖；如需彻底移除请勾选「清空密钥」。'
  if (props.mode === 'clone') return '克隆时服务端直接复用来源模板真实密钥，前端全程不接触明文。'
  if (props.mode === 'archive') return '留空将直接固化当前运行态密钥；若要换密钥请直接填入新值。'
  return '仅持久化于服务器独立 JSON 文件（chmod 0600），前端始终脱敏回显。'
})

const normalizedKeyPreview = computed(() => {
  const k = draft.profile_key.trim().replace(/\.json$/i, '')
  return k ? `${k}.json` : '<文件名>.json'
})

const draftTestSourceKey = computed(() => {
  if (props.mode === 'edit' || props.mode === 'clone') return props.sourceProfile?.profile_key
  return undefined
})

async function handleTestDraft() {
  if (!draft.base_url.trim()) {
    showToast('请先填写接口地址（Base URL）', 'warning')
    return
  }
  let fields: ReturnType<typeof buildModelFieldsFromDraft>
  try {
    fields = buildModelFieldsFromDraft(draft)
  } catch (err: any) {
    showToast(err?.message || '参数格式有误', 'warning')
    return
  }
  testing.value = true
  testResult.value = null
  try {
    const res = await testAdminAiModelProfileDraft({
      base_url: fields.base_url,
      model_name: fields.model_name,
      api_key: draft.clear_api_key ? undefined : draft.api_key.trim() || undefined,
      clear_api_key: draft.clear_api_key,
      source_profile_key: draft.api_key.trim() || draft.clear_api_key ? undefined : draftTestSourceKey.value,
      timeout_seconds: 30,
      thinking_mode: fields.thinking_mode,
      use_json_format: fields.use_json_format,
      json_output_mode: fields.json_output_mode,
      temperature_min: fields.temperature_min,
      extra_body: fields.extra_body
    })
    testResult.value = res
    showToast(res.chat_ok ? `草稿试连通过（${res.latency_ms} ms）` : res.message, res.chat_ok ? 'success' : 'warning')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    testing.value = false
  }
}

async function handleSave(applyImmediately: boolean, applyMode: SwitchMode = 'strict', forceOverwrite = false) {
  const cleanKey = draft.profile_key.trim().replace(/\.json$/i, '')
  const cleanName = draft.profile_name.trim()
  if (!cleanKey) return showToast('请填写模板文件名（不含路径）', 'warning')
  if (!cleanName) return showToast('请填写便于辨认的模板显示名称', 'warning')
  let fields: ReturnType<typeof buildModelFieldsFromDraft>
  try {
    fields = buildModelFieldsFromDraft(draft)
  } catch (err: any) {
    return showToast(err?.message || '参数校验未通过', 'warning')
  }

  if (applyImmediately && applyMode === 'strict' && !isEditingActive.value && !forceOverwrite) {
    const ok = await showConfirm({
      title: `保存并切换到「${cleanName}」`,
      message: '确定保存设置，并立刻改用这个模型吗？\n\n总开关、伙伴名称和孩子白名单不会改变。',
      confirmText: '保存并切换',
      type: 'primary'
    })
    if (!ok) return
  }

  saving.value = true
  try {
    let saved: AiModelProfileDto
    if (isEditMode.value && props.sourceProfile) {
      const oldKey = props.sourceProfile.profile_key
      saved = await updateAdminAiModelProfile(oldKey, {
        ...fields,
        new_profile_key: cleanKey !== oldKey ? cleanKey : undefined,
        profile_name: cleanName,
        description: draft.description.trim(),
        api_key: draft.clear_api_key ? undefined : draft.api_key.trim() || undefined,
        clear_api_key: draft.clear_api_key,
        apply_immediately: applyImmediately,
        apply_mode: applyMode
      }, applyImmediately)
    } else {
      saved = await saveAdminAiModelProfile({
        ...fields,
        profile_key: cleanKey,
        profile_name: cleanName,
        description: draft.description.trim(),
        overwrite: forceOverwrite,
        from_current_config: false,
        inherit_current_api_key: props.mode === 'archive',
        copy_api_key_from: props.mode === 'clone' ? props.sourceProfile?.profile_key : undefined,
        apply_immediately: applyImmediately,
        apply_mode: applyMode,
        api_key: draft.clear_api_key ? undefined : draft.api_key.trim() || undefined,
        clear_api_key: draft.clear_api_key
      }, true)
    }
    const queued = Boolean(applyImmediately && saved.pending_switch_queued)
    const applied = Boolean(applyImmediately && !queued)
    showToast(
      queued ? `已保存「${saved.profile_name}」，将在当前调用结束后自动生效` : applied ? `已保存「${saved.profile_name}」并立即生效` : `已保存模板「${saved.filename}」`,
      'success'
    )
    guardOpen.value = false
    emit('saved', { profile: saved, applied, queued })
    emit('close')
  } catch (err: any) {
    const detail = err?.response?.data?.detail
    if (err?.response?.status === 409 && detail?.code === 'MODEL_BUSY') {
      guardStatus.value = detail.runtime_status || null
      pendingOverwrite.value = forceOverwrite
      guardOpen.value = true
      return
    }
    if (err?.response?.status === 409 && !isEditMode.value && !forceOverwrite) {
      const ok = await showConfirm({
        title: '模板名已存在',
        message: `已经有同名模板「${cleanKey}.json」了，要直接覆盖它吗？`,
        confirmText: '覆盖保存',
        type: 'warning'
      })
      if (ok) await handleSave(applyImmediately, applyMode, true)
      return
    }
    showToast(typeof detail === 'string' ? detail : detail?.msg || '保存模型模板失败', 'error')
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <BaseModal :open="open" dialog-class="editor-dialog" @close="emit('close')">
    <div class="modal-head">
      <h3>{{ modalTitle }}</h3>
      <button type="button" class="close-btn" @click="emit('close')">✕</button>
    </div>

    <div class="modal-body">
      <div v-if="importWarnings && importWarnings.length > 0" class="warn-banner">
        <div v-for="(w, idx) in importWarnings" :key="idx">⚠️ {{ w }}</div>
      </div>

      <!-- 1. 模板标识与管理元数据 -->
      <div class="group-box">
        <div class="group-title">1. 模板标识与分组标签</div>
        <div class="form-grid">
          <div class="field-item">
            <label>显示名称 *</label>
            <input v-model="draft.profile_name" type="text" maxlength="60" class="form-control" placeholder="例如：主力视觉模型（稳态）" />
          </div>

          <div class="field-item">
            <div class="label-inline">
              <label>文件名（<code>data/ai_model_profiles/{{ normalizedKeyPreview }}</code>）*</label>
              <label v-if="isEditMode" class="mini-check">
                <input v-model="renameUnlocked" type="checkbox" /> 修改文件名
              </label>
            </div>
            <input v-model="draft.profile_key" :disabled="keyLocked" type="text" maxlength="80" class="form-control" placeholder="例如：strata-stable" />
          </div>

          <div class="field-item field-span-2">
            <label>备注说明（选填）</label>
            <input v-model="draft.description" type="text" maxlength="240" class="form-control" placeholder="记录显存占用、端口互斥或适配要点" />
          </div>

          <div class="field-item">
            <label>短标签（选填，逗号分隔，最多 8 个）</label>
            <input v-model="draft.tags_str" type="text" class="form-control" placeholder="例如：主力, 本地, 视觉" />
          </div>

          <label class="switch-inline pin-box">
            <input v-model="draft.pinned" type="checkbox" />
            <span>⭐ 设为常用置顶（不触发运行态差异告警）</span>
          </label>
        </div>
      </div>

      <!-- 2. 连接与鉴权 -->
      <div class="group-box">
        <div class="group-title">2. 连接与鉴权</div>
        <div class="form-grid">
          <div class="field-item">
            <label>接口地址（Base URL）</label>
            <input v-model="draft.base_url" type="text" class="form-control" placeholder="例如：http://192.168.4.30:8080/v1" />
          </div>
          <div class="field-item">
            <label>模型名称（Model ID）</label>
            <input v-model="draft.model_name" type="text" class="form-control" placeholder="须与 /v1/models 返回的模型 ID 一致" />
          </div>
          <div class="field-item field-span-2">
            <div class="label-inline">
              <label>API Key</label>
              <label class="mini-check">
                <input v-model="draft.clear_api_key" type="checkbox" /> 清空密钥
              </label>
            </div>
            <input
              v-model="draft.api_key"
              :disabled="draft.clear_api_key"
              type="password"
              autocomplete="new-password"
              class="form-control"
              :placeholder="keyPlaceholder"
            />
            <small>{{ keyHelperText }}<span v-if="importKeyHint">（当前框内已预填导入文件中的密钥）</span></small>
          </div>
        </div>
      </div>

      <!-- 3. 视觉与推理适配 -->
      <div class="group-box">
        <div class="group-title">3. 视觉与推理适配</div>
        <div class="form-grid" style="margin-bottom: 10px;">
          <label class="switch-inline">
            <input v-model="draft.image_analysis_enabled" type="checkbox" />
            <span>允许图片附件分析（长边 768px 内网解析）</span>
          </label>
          <div class="field-item">
            <label>单篇最多送图张数（1~6）</label>
            <input v-model.number="draft.max_vision_images" :disabled="!draft.image_analysis_enabled" type="number" min="1" max="6" class="form-control" />
          </div>
        </div>
        <AiInferenceAdaptFields
          v-model:thinking-mode="draft.thinking_mode"
          v-model:json-output-mode="draft.json_output_mode"
          v-model:temperature-min-str="draft.temperature_min_str"
          v-model:extra-body-str="draft.extra_body_str"
          compact
        />
      </div>

      <!-- 4. 输出预算与调度限流 -->
      <div class="group-box">
        <div class="group-title">4. 输出预算与调度限流（随模板保存与切换）</div>
        <div class="budget-grid">
          <div class="field-item">
            <label>max_tokens（512~16384）</label>
            <input v-model.number="draft.max_tokens" type="number" min="512" max="16384" step="256" class="form-control" />
          </div>
          <div class="field-item">
            <label>请求超时（秒）</label>
            <input v-model.number="draft.request_timeout_seconds" type="number" min="10" max="600" class="form-control" />
          </div>
          <div class="field-item">
            <label>最大并发（1~4）</label>
            <input v-model.number="draft.max_concurrency" type="number" min="1" max="4" class="form-control" />
          </div>
          <div class="field-item">
            <label>常规冷却（秒）</label>
            <input v-model.number="draft.normal_cooldown_seconds" type="number" min="0" max="300" class="form-control" />
          </div>
          <div class="field-item">
            <label>补跑冷却（秒）</label>
            <input v-model.number="draft.backfill_cooldown_seconds" type="number" min="0" max="600" class="form-control" />
          </div>
          <div class="field-item">
            <label>离线探活周期（秒）</label>
            <input v-model.number="draft.offline_probe_interval_seconds" type="number" min="15" max="3600" class="form-control" />
          </div>
        </div>
      </div>

      <div v-if="testResult" class="test-box" :class="testResult.chat_ok ? 'is-ok' : 'is-warn'">
        <strong>{{ testResult.chat_ok ? '✅' : '⚠️' }} {{ testResult.message }}</strong>
        <div class="test-meta">
          <span>/health：{{ testResult.health_online ? (testResult.model_loaded ? '在线就绪' : '加载中') : '不可达' }}</span>
          <span v-if="testResult.detected_model">模型：{{ testResult.detected_model }}</span>
          <span v-if="testResult.latency_ms > 0">延迟：{{ testResult.latency_ms }} ms</span>
        </div>
      </div>
    </div>

    <div class="modal-foot">
      <button type="button" class="btn btn-outline-purple" :disabled="testing || saving" @click="handleTestDraft">
        {{ testing ? '试连中...' : '🔌 试连当前草稿' }}
      </button>
      <div class="foot-right">
        <button type="button" class="btn btn-outline-purple" :disabled="saving" @click="emit('close')">取消</button>
        <template v-if="isEditingActive">
          <button type="button" class="btn btn-outline-purple" :disabled="saving || testing" @click="handleSave(false)">
            仅更新模板
          </button>
          <button type="button" class="btn btn-primary-purple" :disabled="saving || testing" @click="handleSave(true)">
            {{ saving ? '保存中...' : '💾 保存并立即生效' }}
          </button>
        </template>
        <template v-else>
          <button type="button" class="btn btn-outline-purple" :disabled="saving || testing" @click="handleSave(true)">
            ⚡ 保存并切换启用
          </button>
          <button type="button" class="btn btn-primary-purple" :disabled="saving || testing" @click="handleSave(false)">
            {{ saving ? '保存中...' : '💾 保存模板' }}
          </button>
        </template>
      </div>
    </div>
    <AiModelSwitchGuardModal
      :open="guardOpen"
      scenario="editor_apply"
      :target-name="draft.profile_name || draft.profile_key"
      :runtime-status="guardStatus"
      :busy="saving"
      @close="guardOpen = false"
      @queue="handleSave(true, 'queue', pendingOverwrite)"
      @save-only="handleSave(false, 'strict', pendingOverwrite)"
    />
  </BaseModal>
</template>

<style scoped>
:global(.editor-dialog) {
  width: min(760px, 95vw);
  max-height: 90vh;
  display: flex;
  flex-direction: column;
  padding: 0;
  overflow: hidden;
  border-radius: 16px;
  background: var(--surface-elevated);
  border: 1px solid var(--card-border);
}
.modal-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; padding: 14px 20px; border-bottom: 1px solid var(--card-border); }
.modal-head h3 { margin: 0; font-size: 1rem; font-weight: 800; color: var(--text-main); }
.close-btn { border: none; background: transparent; color: var(--text-muted); font-size: 1rem; cursor: pointer; padding: 4px 8px; border-radius: 8px; }
.close-btn:hover { background: var(--surface-hover); color: var(--text-main); }
.modal-body { padding: 14px 20px; overflow-y: auto; display: flex; flex-direction: column; gap: 12px; }
.warn-banner { border: 1px solid rgba(245, 158, 11, 0.35); background: rgba(245, 158, 11, 0.08); border-radius: 10px; padding: 8px 12px; font-size: 0.76rem; color: #d97706; }
.group-box { border: 1px solid var(--card-border); border-radius: 12px; padding: 12px 14px; background: var(--surface-subtle); display: flex; flex-direction: column; gap: 9px; }
.group-title { font-size: 0.82rem; font-weight: 800; color: var(--text-main); }
.form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px 12px; }
.budget-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px 12px; }
.field-item { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.field-span-2 { grid-column: span 2; }
.field-item label { font-size: 0.76rem; font-weight: 700; color: var(--text-main); }
.field-item small { font-size: 0.7rem; color: var(--text-muted); line-height: 1.35; }
.label-inline { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.mini-check { display: inline-flex; align-items: center; gap: 4px; font-size: 0.72rem !important; font-weight: 600 !important; color: var(--primary) !important; cursor: pointer; }
.switch-inline { display: flex; align-items: center; gap: 8px; padding: 8px 10px; border-radius: 9px; border: 1px solid var(--card-border); background: var(--surface-elevated); font-size: 0.78rem; font-weight: 600; color: var(--text-main); cursor: pointer; }
.pin-box { align-self: end; }
.switch-inline input { width: 15px; height: 15px; accent-color: var(--primary); }
.test-box { border-radius: 10px; padding: 9px 12px; font-size: 0.8rem; border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 4px; }
.is-ok { background: rgba(16, 185, 129, 0.1); border-color: rgba(16, 185, 129, 0.35); }
.is-warn { background: rgba(245, 158, 11, 0.1); border-color: rgba(245, 158, 11, 0.35); }
.test-meta { display: flex; flex-wrap: wrap; gap: 12px; font-size: 0.72rem; color: var(--text-muted); }
.modal-foot { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; padding: 12px 20px; border-top: 1px solid var(--card-border); background: var(--surface-subtle); }
.foot-right { display: flex; gap: 8px; flex-wrap: wrap; margin-left: auto; }
@media (max-width: 680px) {
  .form-grid, .budget-grid { grid-template-columns: 1fr; }
  .field-span-2 { grid-column: span 1; }
  .foot-right { margin-left: 0; }
}
</style>

