<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  testAdminAiConnection,
  updateAdminAiConfig,
  type AiConnectionTestResponse,
  type AiMetricsDashboardResponse,
  type AiServiceConfigResponse
} from '@/api/aiAdmin'
import {
  saveAdminAiModelProfile,
  type AiModelProfileDto,
  type AiModelProfileListResponse
} from '@/api/aiModelProfiles'
import { showConfirm } from '@/composables/useConfirm'
import { extractProfileHost, JSON_OUTPUT_SHORT, resolveJsonOutputMode, THINKING_SHORT } from '@/utils/aiModelProfileForm'
import { formatDateTime } from '@/utils/format'
import { showToast } from '@/utils/toast'
import AiModelProfileQuickSwitch from './AiModelProfileQuickSwitch.vue'

const props = defineProps<{
  config: AiServiceConfigResponse
  profiles: AiModelProfileListResponse | null
  metrics: AiMetricsDashboardResponse | null
  busyKey?: string
}>()

const emit = defineEmits<{
  (e: 'updated', cfg: AiServiceConfigResponse): void
  (e: 'profiles-changed'): void
  (e: 'tested'): void
  (e: 'edit-profile', item: AiModelProfileDto): void
  (e: 'archive-current'): void
  (e: 'request-activate', item: AiModelProfileDto): void
}>()

const savingGlobal = ref(false)
const testingCurrent = ref(false)
const syncingDiff = ref(false)
const quickSwitchOpen = ref(false)
const currentTest = ref<AiConnectionTestResponse | null>(null)

const globalForm = reactive({
  enabled: false,
  companion_name: '小恐龙'
})

watch(
  () => [props.config.enabled, props.config.companion_name],
  ([enabled, name]) => {
    globalForm.enabled = Boolean(enabled)
    globalForm.companion_name = String(name || '小恐龙')
  },
  { immediate: true }
)

const activeProfile = computed<AiModelProfileDto | null>(() => {
  const key = props.config.active_profile_key
  if (!key || !props.profiles) return null
  return props.profiles.items.find((p) => p.profile_key === key && !p.corrupted) || null
})

const diffItems = computed(() => props.profiles?.active_profile_diff || [])
const hasDiff = computed(() => Boolean(props.profiles?.active_profile_modified && diffItems.value.length > 0))
const currentHost = computed(() => extractProfileHost(props.config.base_url).hostPort)

const activeJsonMode = computed(() =>
  resolveJsonOutputMode(props.config.json_output_mode, props.config.use_json_format)
)
const activeJsonChip = computed(() => JSON_OUTPUT_SHORT[activeJsonMode.value] || '')
const hostStatus = computed(() => {
  if (!props.metrics) return { cls: 'dot-muted', text: '未探测' }
  if (props.metrics.host_online && props.metrics.host_loaded) return { cls: 'dot-ok', text: '在线就绪' }
  if (props.metrics.host_online) return { cls: 'dot-warn', text: '模型加载中' }
  return { cls: 'dot-err', text: '暂不可达' }
})

async function handleSaveGlobal() {
  const name = globalForm.companion_name.trim()
  if (!name) {
    showToast('请填写面向孩子展示的写作伙伴名称', 'warning')
    return
  }
  if (globalForm.enabled && (!props.config.base_url.trim() || !props.config.model_name.trim())) {
    showToast('启用写作伙伴总开关前，请先切换启用或新建一个完整的模型模板', 'warning')
    return
  }
  savingGlobal.value = true
  try {
    const updated = await updateAdminAiConfig({
      enabled: globalForm.enabled,
      companion_name: name
    })
    emit('updated', updated)
    showToast('全局服务开关与伙伴名称已保存', 'success')
  } catch {
    // 错误已由 apiClient 统一单次提示
  } finally {
    savingGlobal.value = false
  }
}

async function handleTestCurrent() {
  if (!props.config.base_url.trim()) {
    showToast('当前未配置模型接口地址', 'warning')
    return
  }
  testingCurrent.value = true
  currentTest.value = null
  try {
    const res = await testAdminAiConnection({ timeout_seconds: 30 })
    currentTest.value = res
    emit('tested')
    showToast(res.chat_ok ? `当前模型试连通过（${res.latency_ms} ms）` : res.message, res.chat_ok ? 'success' : 'warning')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    testingCurrent.value = false
  }
}

async function handlePushDiffToTemplate() {
  const target = activeProfile.value
  if (!target) return
  const ok = await showConfirm({
    title: '把修改保存到模板',
    message: `确定把当前的 ${diffItems.value.length} 项最新参数保存到「${target.profile_name}」吗？`,
    confirmText: '确认保存',
    type: 'warning'
  })
  if (!ok) return
  syncingDiff.value = true
  try {
    await saveAdminAiModelProfile({
      profile_key: target.profile_key,
      profile_name: target.profile_name,
      description: target.description,
      pinned: target.pinned,
      tags: target.tags,
      overwrite: true,
      from_current_config: true
    })
    showToast(`已将运行态参数同步写回「${target.filename}」`, 'success')
    emit('profiles-changed')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    syncingDiff.value = false
  }
}

function handleRevertToTemplate() {
  const target = activeProfile.value
  if (!target) return
  emit('request-activate', target)
}
</script>

<template>
  <section class="global-bar-wrap">
    <div class="top-grid">
      <!-- 左区：全局业务开关与伙伴展示名 -->
      <div class="card global-card">
        <div class="sec-head">
          <div>
            <div class="sec-title">🌐 全局服务开关</div>
            <p class="sec-sub">独立保存，与模型模板切换彻底解耦。</p>
          </div>
          <button
            type="button"
            class="btn btn-primary-purple btn-xs"
            :disabled="savingGlobal"
            @click="handleSaveGlobal"
          >
            {{ savingGlobal ? '保存中...' : '💾 保存' }}
          </button>
        </div>

        <label class="switch-line">
          <input v-model="globalForm.enabled" type="checkbox" />
          <div>
            <strong>启用写作伙伴总开关</strong>
            <span>关闭后暂停调度，孩子端自动隐藏入口</span>
          </div>
        </label>

        <div class="name-row">
          <label>孩子端展示名称</label>
          <input
            v-model="globalForm.companion_name"
            type="text"
            maxlength="20"
            class="form-control name-input"
            placeholder="小恐龙"
          />
          <small>显示为“{{ globalForm.companion_name.trim() || '小恐龙' }}的建议”</small>
        </div>
      </div>

      <!-- 右区：当前生效模型只读摘要与快速切换 -->
      <div class="card active-card">
        <div class="sec-head">
          <div class="active-title-line">
            <span class="sec-title">⚡ 当前生效模型</span>
            <span class="status-pill" :class="hostStatus.cls">
              <i class="dot"></i>{{ hostStatus.text }}
            </span>
          </div>
          <div class="quick-btns">
            <button
              type="button"
              class="btn btn-outline-purple btn-xs"
              :disabled="!profiles || profiles.items.filter((i) => !i.corrupted).length === 0"
              @click="quickSwitchOpen = true"
            >
              ⚡ 快速切换
            </button>
            <button
              type="button"
              class="btn btn-outline-purple btn-xs"
              :disabled="testingCurrent"
              @click="handleTestCurrent"
            >
              {{ testingCurrent ? '试连中...' : '🔌 试连' }}
            </button>
            <button
              v-if="activeProfile"
              type="button"
              class="btn btn-outline-purple btn-xs"
              @click="emit('edit-profile', activeProfile)"
            >
              ✏️ 编辑
            </button>
            <button
              v-else
              type="button"
              class="btn btn-primary-purple btn-xs"
              @click="emit('archive-current')"
            >
              📥 归档为模板
            </button>
          </div>
        </div>

        <div class="active-body">
          <div class="active-name-row">
            <strong>{{ activeProfile ? activeProfile.profile_name : '自定义运行配置（未绑定模板）' }}</strong>
            <span v-if="activeProfile" class="file-tag">{{ activeProfile.filename }}</span>
            <span v-if="config.updated_at" class="upd-tag">更新于 {{ formatDateTime(config.updated_at) }}</span>
          </div>
          <div class="active-meta">
            <span>Model：<code>{{ config.model_name || '（未填）' }}</code></span>
            <span v-if="currentHost">节点：<code>{{ currentHost }}</code></span>
            <span>
              密钥：<code v-if="config.has_api_key">{{ config.api_key_masked }}</code>
              <em v-else class="muted">未配置</em>
            </span>
          </div>
          <div class="cap-row">
            <span class="cap-chip">{{ config.image_analysis_enabled ? `📷 看图 ≤${config.max_vision_images ?? 4}张` : '📝 仅纯文本' }}</span>
            <span class="cap-chip">tok {{ config.max_tokens }}</span>
            <span class="cap-chip">{{ THINKING_SHORT[config.thinking_mode || 'default'] }}</span>
            <span class="cap-chip">超时 {{ config.request_timeout_seconds }}s</span>
            <span v-if="activeJsonChip" class="cap-chip is-accent">{{ activeJsonChip }}</span>
            <span v-if="config.temperature_min !== null && config.temperature_min !== undefined" class="cap-chip is-accent">温度≥{{ config.temperature_min }}</span>
          </div>
        </div>

        <div v-if="currentTest" class="inline-test" :class="currentTest.chat_ok ? 'is-ok' : 'is-warn'">
          <span>
            <strong>{{ currentTest.chat_ok ? '✅' : '⚠️' }} {{ currentTest.message }}</strong>
            <template v-if="currentTest.latency_ms > 0"> · {{ currentTest.latency_ms }} ms</template>
          </span>
          <button type="button" class="close-x" @click="currentTest = null">✕</button>
        </div>
      </div>
    </div>

    <!-- 字段级运行态漂移对比条 -->
    <div v-if="hasDiff && activeProfile" class="diff-banner">
      <div class="diff-head">
        <div>
          <strong>⚠️ 运行态与模板「{{ activeProfile.filename }}」存在 {{ diffItems.length }} 项差异</strong>
          <span>通常是在「调度与补跑」页临时微调了参数所致；可选择同步固化或按模板还原。</span>
        </div>
        <div class="diff-actions">
          <button type="button" class="btn btn-outline-purple btn-xs" :disabled="syncingDiff" @click="handleRevertToTemplate">
            ↩️ 按模板还原
          </button>
          <button type="button" class="btn btn-primary-purple btn-xs" :disabled="syncingDiff" @click="handlePushDiffToTemplate">
            ⬆️ 同步写回模板
          </button>
        </div>
      </div>
      <div class="diff-grid">
        <div v-for="d in diffItems" :key="d.field" class="diff-row">
          <span class="diff-label">{{ d.label }}</span>
          <span class="diff-vals">
            <code class="val-tpl">{{ d.profile_value }}</code>
            <span class="arrow">→</span>
            <code class="val-run">{{ d.runtime_value }}</code>
          </span>
        </div>
      </div>
    </div>

    <AiModelProfileQuickSwitch
      :open="quickSwitchOpen"
      :items="profiles?.items || []"
      :busy-key="busyKey"
      @close="quickSwitchOpen = false"
      @select="emit('request-activate', $event)"
    />
  </section>
</template>

<style scoped>
.global-bar-wrap { display: flex; flex-direction: column; gap: 12px; width: 100%; }
.top-grid { display: grid; grid-template-columns: minmax(260px, 0.85fr) minmax(360px, 1.45fr); gap: 14px; }
.global-card, .active-card { border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 11px; padding: 14px 16px; min-width: 0; }
.sec-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; flex-wrap: wrap; }
.sec-title { font-size: 0.9rem; font-weight: 800; color: var(--text-main); }
.sec-sub { margin: 2px 0 0; font-size: 0.72rem; color: var(--text-muted); }
.switch-line { display: flex; align-items: flex-start; gap: 9px; padding: 8px 10px; border-radius: 10px; border: 1px solid var(--card-border); background: var(--surface-subtle); cursor: pointer; }
.switch-line input { margin-top: 2px; width: 15px; height: 15px; accent-color: var(--primary); }
.switch-line strong { display: block; font-size: 0.82rem; color: var(--text-main); }
.switch-line span { display: block; font-size: 0.71rem; color: var(--text-muted); }
.name-row { display: flex; flex-direction: column; gap: 3px; }
.name-row label { font-size: 0.74rem; font-weight: 700; color: var(--text-main); }
.name-input { height: 32px; font-size: 0.82rem; padding: 0 10px; }
.name-row small { font-size: 0.7rem; color: var(--text-muted); }
.active-title-line { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.status-pill { display: inline-flex; align-items: center; gap: 5px; font-size: 0.7rem; font-weight: 700; padding: 2px 8px; border-radius: 999px; border: 1px solid var(--card-border); }
.dot { width: 7px; height: 7px; border-radius: 50%; display: inline-block; }
.dot-ok { color: #10b981; background: rgba(16, 185, 129, 0.1); border-color: rgba(16, 185, 129, 0.3); }
.dot-ok .dot { background: #10b981; }
.dot-warn { color: #d97706; background: rgba(245, 158, 11, 0.1); border-color: rgba(245, 158, 11, 0.3); }
.dot-warn .dot { background: #f59e0b; }
.dot-err { color: #ef4444; background: rgba(239, 68, 68, 0.1); border-color: rgba(239, 68, 68, 0.3); }
.dot-err .dot { background: #ef4444; }
.dot-muted { color: var(--text-muted); background: var(--surface-subtle); }
.dot-muted .dot { background: #94a3b8; }
.quick-btns { display: flex; gap: 6px; flex-wrap: wrap; }
.active-body { display: flex; flex-direction: column; gap: 7px; }
.active-name-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 0.92rem; color: var(--text-main); }
.file-tag { font-size: 0.7rem; font-family: monospace; padding: 1px 6px; border-radius: 6px; border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-muted); }
.upd-tag { font-size: 0.7rem; color: var(--text-muted); margin-left: auto; }
.active-meta { display: flex; flex-wrap: wrap; gap: 6px 14px; font-size: 0.76rem; color: var(--text-main); word-break: break-all; }
.muted { font-style: normal; color: var(--text-muted); }
.cap-row { display: flex; flex-wrap: wrap; gap: 5px; }
.cap-chip { font-size: 0.7rem; padding: 2px 8px; border-radius: 999px; border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-muted); }
.cap-chip.is-accent { color: var(--primary); border-color: var(--accent-border, rgba(99, 102, 241, 0.35)); }
.inline-test { display: flex; justify-content: space-between; align-items: center; gap: 8px; border-radius: 8px; padding: 6px 10px; font-size: 0.74rem; border: 1px solid var(--card-border); }
.is-ok { background: rgba(16, 185, 129, 0.1); border-color: rgba(16, 185, 129, 0.35); }
.is-warn { background: rgba(245, 158, 11, 0.1); border-color: rgba(245, 158, 11, 0.35); }
.close-x { border: none; background: transparent; color: var(--text-muted); cursor: pointer; font-size: 0.78rem; padding: 2px 4px; }
.diff-banner { border: 1px solid rgba(245, 158, 11, 0.42); background: rgba(245, 158, 11, 0.08); border-radius: 12px; padding: 12px 14px; display: flex; flex-direction: column; gap: 9px; }
.diff-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; flex-wrap: wrap; }
.diff-head strong { display: block; font-size: 0.84rem; color: var(--text-main); }
.diff-head span { display: block; font-size: 0.73rem; color: var(--text-muted); margin-top: 2px; }
.diff-actions { display: flex; gap: 7px; flex-wrap: wrap; }
.diff-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(260px, 1fr)); gap: 6px 12px; }
.diff-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; font-size: 0.74rem; padding: 4px 8px; border-radius: 7px; background: var(--surface-elevated); border: 1px solid var(--card-border); }
.diff-label { color: var(--text-muted); font-weight: 600; }
.diff-vals { display: inline-flex; align-items: center; gap: 5px; word-break: break-all; text-align: right; }
.val-tpl { color: var(--text-muted); text-decoration: line-through; }
.val-run { color: var(--primary); font-weight: 700; }
.arrow { color: var(--text-muted); }
.btn-xs { padding: 4px 10px; font-size: 0.74rem; white-space: nowrap; }
@media (max-width: 920px) { .top-grid { grid-template-columns: 1fr; } .upd-tag { margin-left: 0; } }
</style>

