<script setup lang="ts">
import { onMounted, onUnmounted, ref, watch } from 'vue'
import {
  fetchAdminAiConfig,
  fetchAdminAiMetrics,
  type AiMetricsDashboardResponse,
  type AiServiceConfigResponse
} from '@/api/aiAdmin'
import { fetchAdminTemplates, type AiPromptTemplateDto } from '@/api/aiPrompts'
import {
  activateAdminAiModelProfile,
  cancelAdminAiPendingSwitch,
  deleteAdminAiModelProfile,
  fetchAdminAiModelProfiles,
  fetchAdminAiModelRuntimeStatus,
  type AiModelProfileDto,
  type AiModelProfileListResponse,
  type AiModelRuntimeStatusResponse
} from '@/api/aiModelProfiles'
import { showConfirm } from '@/composables/useConfirm'
import type { AiModelProfileDraft, ImportedProfileResult } from '@/utils/aiModelProfileForm'
import { showToast } from '@/utils/toast'
import AiGlobalServiceBar from './components/AiGlobalServiceBar.vue'
import AiMetricsDashboardCard from './components/AiMetricsDashboardCard.vue'
import AiModelProfileEditorModal, { type EditorMode } from './components/AiModelProfileEditorModal.vue'
import AiModelProfileImportModal from './components/AiModelProfileImportModal.vue'
import AiModelProfilesCard from './components/AiModelProfilesCard.vue'
import AiModelSwitchGuardModal from './components/AiModelSwitchGuardModal.vue'
import AiModelSwitchStatusBanner from './components/AiModelSwitchStatusBanner.vue'
import AiPhotoPlayBackfillCard from './components/AiPhotoPlayBackfillCard.vue'
import AiPolicyStyleCard from './components/AiPolicyStyleCard.vue'
import AiPromptWorkshopTab from './components/AiPromptWorkshopTab.vue'
import AiScheduleBackfillCard from './components/AiScheduleBackfillCard.vue'

type TabKey = 'metrics' | 'connection' | 'policy' | 'schedule' | 'prompts'

const loading = ref(true)
const metricsLoading = ref(false)
const profilesLoading = ref(false)
const loadError = ref(false)
const activeTab = ref<TabKey>('metrics')
const config = ref<AiServiceConfigResponse | null>(null)
const metrics = ref<AiMetricsDashboardResponse | null>(null)
const templates = ref<AiPromptTemplateDto[]>([])
const modelProfiles = ref<AiModelProfileListResponse | null>(null)
const runtimeStatus = ref<AiModelRuntimeStatusResponse | null>(null)
const busyProfileKey = ref('')
const cancellingPending = ref(false)

// 安全切换拦截弹窗状态
const guardOpen = ref(false)
const guardTarget = ref<AiModelProfileDto | null>(null)
const guardSubmitting = ref(false)

// 统一模板编辑器与导入弹窗状态
const editorOpen = ref(false)
const editorMode = ref<EditorMode>('create')
const editorSource = ref<AiModelProfileDto | null>(null)
const editorDraft = ref<AiModelProfileDraft | null>(null)
const importKeyHint = ref(false)
const importWarnings = ref<string[]>([])
const importOpen = ref(false)

const tabs: Array<{ key: TabKey; label: string }> = [
  { key: 'metrics', label: '📊 运维看板' },
  { key: 'connection', label: '🔌 模型与连接' },
  { key: 'policy', label: '🎯 风格与白名单' },
  { key: 'schedule', label: '⚙️ 调度与补跑' },
  { key: 'prompts', label: '📝 提示词与模板' }
]

const POLL_INTERVAL_MS = 5000
const RUNTIME_POLL_MS = 2000
let pollTimer: ReturnType<typeof setInterval> | null = null
let runtimeTimer: ReturnType<typeof setInterval> | null = null

function clearMetricsPolling() {
  if (pollTimer !== null) {
    clearInterval(pollTimer)
    pollTimer = null
  }
}

function clearRuntimePolling() {
  if (runtimeTimer !== null) {
    clearInterval(runtimeTimer)
    runtimeTimer = null
  }
}

function shouldAutoPoll(): boolean {
  const m = metrics.value
  if ((activeTab.value !== 'metrics' && activeTab.value !== 'schedule') || !m) return false
  const pm = m.photo_play_metrics
  const photoBusy = Boolean(
    pm && (
      pm.queue_running > 0 ||
      pm.child_manual_active > 0 ||
      pm.auto_diary_active > 0 ||
      (pm.admin_backfill_active > 0 && !pm.photo_backfill_paused)
    )
  )
  return m.queue_running > 0 || (m.queue_pending > 0 && !m.backfill_paused) || ((m.admin_backfill_active_count ?? 0) > 0 && !m.backfill_paused) || photoBusy
}

function syncMetricsPolling() {
  if (!shouldAutoPoll()) return clearMetricsPolling()
  if (pollTimer !== null) return
  pollTimer = setInterval(() => { if (!metricsLoading.value) loadMetricsSilent() }, POLL_INTERVAL_MS)
}

function syncRuntimePolling() {
  const rt = runtimeStatus.value
  if (activeTab.value !== 'connection' || !rt || (!rt.busy && !rt.pending_switch)) {
    return clearRuntimePolling()
  }
  if (runtimeTimer !== null) return
  runtimeTimer = setInterval(() => { void pollRuntimeStatus() }, RUNTIME_POLL_MS)
}

async function pollRuntimeStatus() {
  const prevPending = runtimeStatus.value?.pending_switch || null
  try {
    const next = await fetchAdminAiModelRuntimeStatus(true)
    runtimeStatus.value = next
    // 监测到安全排空切换已自动完成，即时同步页面状态与提示
    if (prevPending && !next.pending_switch && next.active_profile_key === prevPending.target_profile_key) {
      showToast(`原任务已完成，已自动切换至「${prevPending.target_profile_name}」`, 'success')
      await Promise.all([
        fetchAdminAiConfig(true).then((c) => { config.value = c }).catch(() => {}),
        loadModelProfiles(true),
        loadMetricsSilent()
      ])
    }
  } catch {
    // 静默轮询不打扰管理员
  } finally {
    syncRuntimePolling()
  }
}

async function loadMetricsSilent() {
  try {
    metrics.value = await fetchAdminAiMetrics(true)
  } catch {
    // 静默轮询
  } finally {
    syncMetricsPolling()
  }
}

async function loadMetricsOnly() {
  metricsLoading.value = true
  try {
    metrics.value = await fetchAdminAiMetrics(false)
  } catch {
    // 错误已由 apiClient 单次提示
  } finally {
    metricsLoading.value = false
    syncMetricsPolling()
  }
}

async function loadTemplatesAndConfig() {
  try {
    const [tplRes, cfgRes] = await Promise.all([fetchAdminTemplates(true), fetchAdminAiConfig(true)])
    templates.value = tplRes || []
    config.value = cfgRes
  } catch {
    // 静默同步
  }
}

async function loadModelProfiles(silentError = true) {
  profilesLoading.value = true
  try {
    const res = await fetchAdminAiModelProfiles(silentError)
    modelProfiles.value = res
    if (res.runtime_status) runtimeStatus.value = res.runtime_status
  } catch {
    // 错误已处理或静默
  } finally {
    profilesLoading.value = false
    syncRuntimePolling()
  }
}

async function loadAll() {
  loading.value = true
  loadError.value = false
  try {
    const [cfgRes, metRes, tplRes, profRes] = await Promise.all([
      fetchAdminAiConfig(false),
      fetchAdminAiMetrics(true).catch(() => null),
      fetchAdminTemplates(true).catch(() => []),
      fetchAdminAiModelProfiles(true).catch(() => null)
    ])
    config.value = cfgRes
    metrics.value = metRes
    templates.value = tplRes || []
    modelProfiles.value = profRes
    if (profRes?.runtime_status) runtimeStatus.value = profRes.runtime_status
  } catch {
    loadError.value = true
  } finally {
    loading.value = false
    syncMetricsPolling()
    syncRuntimePolling()
  }
}

function openEditor(mode: EditorMode, source: AiModelProfileDto | null = null, imported: ImportedProfileResult | null = null) {
  editorMode.value = mode
  editorSource.value = source
  editorDraft.value = imported ? imported.draft : null
  importKeyHint.value = imported ? imported.importedKeyProvided : false
  importWarnings.value = imported ? imported.warnings : []
  editorOpen.value = true
}

function handleImportLoaded(result: ImportedProfileResult) {
  openEditor('import', null, result)
}

async function handleEditorSaved(payload: { profile: AiModelProfileDto; applied: boolean; queued: boolean }) {
  await loadModelProfiles(true)
  if (payload.applied) {
    config.value = await fetchAdminAiConfig(true).catch(() => config.value)
    loadMetricsSilent()
  }
  syncRuntimePolling()
}

async function handleRequestActivate(item: AiModelProfileDto) {
  let st: AiModelRuntimeStatusResponse | null = null
  try {
    st = await fetchAdminAiModelRuntimeStatus(true)
    runtimeStatus.value = st
  } catch {
    st = runtimeStatus.value
  }
  // 忙碌态直接弹出安全排空拦截弹窗，避免“双弹窗”打扰
  if (st?.busy) {
    guardTarget.value = item
    guardOpen.value = true
    syncRuntimePolling()
    return
  }

  const ok = await showConfirm({
    title: item.is_active ? '恢复模板配置' : '切换模型',
    message: item.is_active
      ? `确定按「${item.profile_name}」重新加载吗？\n\n当前临时的参数改动会恢复为该模板保存的值。`
      : `确定切换使用「${item.profile_name}」吗？\n\n切换后立刻生效，后续日记将由新模型分析。\n总开关、伙伴名称和孩子白名单不会改变。`,
    confirmText: item.is_active ? '确认恢复' : '确认切换',
    type: 'primary'
  })
  if (!ok) return

  busyProfileKey.value = item.profile_key
  try {
    const res = await activateAdminAiModelProfile(item.profile_key, 'strict', true)
    config.value = res.config
    showToast(res.message, 'success')
    await loadModelProfiles(true)
    loadMetricsSilent()
  } catch (err: any) {
    const detail = err?.response?.data?.detail
    if (err?.response?.status === 409 && detail?.code === 'MODEL_BUSY') {
      runtimeStatus.value = detail.runtime_status || runtimeStatus.value
      guardTarget.value = item
      guardOpen.value = true
      syncRuntimePolling()
      return
    }
    showToast(typeof detail === 'string' ? detail : detail?.msg || '切换模型失败', 'error')
  } finally {
    busyProfileKey.value = ''
  }
}

async function handleConfirmQueueSwitch() {
  const target = guardTarget.value
  if (!target) return
  guardSubmitting.value = true
  try {
    const res = await activateAdminAiModelProfile(target.profile_key, 'queue', false)
    config.value = res.config
    showToast(res.message, res.switch_status === 'applied' ? 'success' : 'info')
    guardOpen.value = false
    await loadModelProfiles(true)
    if (res.switch_status === 'applied') loadMetricsSilent()
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    guardSubmitting.value = false
    syncRuntimePolling()
  }
}

async function handleCancelPendingSwitch() {
  cancellingPending.value = true
  try {
    const res = await cancelAdminAiPendingSwitch()
    runtimeStatus.value = res.runtime_status
    showToast(res.message, 'success')
    await loadModelProfiles(true)
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    cancellingPending.value = false
    syncRuntimePolling()
  }
}

async function handleRequestDelete(item: AiModelProfileDto) {
  const activeHint = item.is_active ? '\n\n当前正在运行的模型会继续正常工作，不受影响。' : ''
  const ok = await showConfirm({
    title: `删除模板「${item.profile_name}」`,
    message: `确定删除这个模型模板吗？删除后无法恢复。${activeHint}`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!ok) return
  busyProfileKey.value = item.profile_key
  try {
    const res = await deleteAdminAiModelProfile(item.profile_key)
    showToast(`已删除模板文件「${res.filename}」`, 'success')
    await loadModelProfiles(true)
    if (res.cleared_active) config.value = await fetchAdminAiConfig(true).catch(() => config.value)
  } catch {
    // 错误已提示
  } finally {
    busyProfileKey.value = ''
  }
}

function handleConfigUpdated(nextCfg: AiServiceConfigResponse) { config.value = nextCfg }
function handleScheduleUpdated(nextCfg: AiServiceConfigResponse) { config.value = nextCfg; loadModelProfiles(true) }
function showSection(section: TabKey): boolean { return activeTab.value === section }

function handleVisibilityChange() {
  if (document.visibilityState !== 'visible') return
  if (activeTab.value === 'metrics' || activeTab.value === 'schedule') loadMetricsSilent()
  else if (activeTab.value === 'connection') void pollRuntimeStatus()
}

watch(activeTab, (tab) => {
  if (tab === 'metrics' || tab === 'schedule') {
    clearRuntimePolling()
    loadMetricsSilent()
  } else {
    syncMetricsPolling()
    if (tab === 'connection') {
      loadModelProfiles(true)
      loadMetricsSilent()
    } else {
      clearRuntimePolling()
    }
  }
})

onMounted(() => {
  loadAll()
  document.addEventListener('visibilitychange', handleVisibilityChange)
})
onUnmounted(() => {
  clearMetricsPolling()
  clearRuntimePolling()
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})
</script>

<template>
  <div class="ai-admin-view">
    <header class="view-header">
      <div>
        <h2>🦕 写作伙伴配置与运维看板</h2>
        <p>统一管理多模型模板库、全局服务开关、成长风格档位、账号白名单、调度补跑策略及脱敏运维指标。</p>
      </div>
      <button type="button" class="btn btn-outline-purple refresh-btn" :disabled="loading" @click="loadAll">
        <span :class="{ spinning: loading }">🔄</span> 刷新全部
      </button>
    </header>

    <div class="tab-bar">
      <button
        v-for="t in tabs"
        :key="t.key"
        type="button"
        class="tab-pill"
        :class="{ active: activeTab === t.key }"
        @click="activeTab = t.key"
      >
        {{ t.label }}
      </button>
    </div>

    <div v-if="loading && !config" class="card state-card">正在加载写作伙伴配置与脱敏看板...</div>
    <div v-else-if="loadError && !config" class="card state-card">
      <p style="margin-bottom: 12px;">加载配置失败，请检查后端服务状态后重试。</p>
      <button type="button" class="btn btn-primary-purple" @click="loadAll">重新加载</button>
    </div>

    <div v-else-if="config" class="sections-stack">
      <AiMetricsDashboardCard v-if="showSection('metrics')" :metrics="metrics" :loading="metricsLoading" @refresh="loadMetricsOnly" />

      <template v-if="showSection('connection')">
        <AiModelSwitchStatusBanner
          :runtime-status="runtimeStatus"
          :cancelling="cancellingPending"
          @cancel-pending="handleCancelPendingSwitch"
        />
        <AiGlobalServiceBar
          :config="config"
          :profiles="modelProfiles"
          :metrics="metrics"
          :busy-key="busyProfileKey"
          @updated="handleConfigUpdated"
          @profiles-changed="loadModelProfiles(true)"
          @tested="loadMetricsOnly"
          @edit-profile="openEditor('edit', $event)"
          @archive-current="openEditor('archive')"
          @request-activate="handleRequestActivate"
        />
        <AiModelProfilesCard
          :profiles="modelProfiles"
          :loading="profilesLoading"
          :busy-key="busyProfileKey"
          :pending-switch-key="runtimeStatus?.pending_switch?.target_profile_key"
          @refresh="loadModelProfiles(false)"
          @create="openEditor('create')"
          @open-import="importOpen = true"
          @edit="openEditor('edit', $event)"
          @clone="openEditor('clone', $event)"
          @request-activate="handleRequestActivate"
          @request-delete="handleRequestDelete"
          @pinned-changed="loadModelProfiles(true)"
        />
      </template>

      <AiPolicyStyleCard v-if="showSection('policy')" :config="config" :templates="templates" @updated="handleConfigUpdated" />
      <template v-if="showSection('schedule')">
        <AiScheduleBackfillCard :config="config" :metrics="metrics" :templates="templates" @updated="handleScheduleUpdated" @refresh-metrics="loadMetricsOnly" />
        <AiPhotoPlayBackfillCard :config="config" :metrics="metrics" :templates="templates" @updated="handleConfigUpdated" @refresh-metrics="loadMetricsOnly" />
      </template>
      <AiPromptWorkshopTab v-if="showSection('prompts')" :templates="templates" @templates-changed="loadTemplatesAndConfig" />

      <AiModelProfileEditorModal
        :open="editorOpen"
        :mode="editorMode"
        :source-profile="editorSource"
        :initial-draft="editorDraft"
        :config="config"
        :import-key-hint="importKeyHint"
        :import-warnings="importWarnings"
        @close="editorOpen = false"
        @saved="handleEditorSaved"
      />
      <AiModelProfileImportModal :open="importOpen" @close="importOpen = false" @loaded="handleImportLoaded" />
      <AiModelSwitchGuardModal
        :open="guardOpen"
        scenario="activate"
        :target-name="guardTarget?.profile_name || ''"
        :runtime-status="runtimeStatus"
        :busy="guardSubmitting"
        @close="guardOpen = false"
        @queue="handleConfirmQueueSwitch"
      />
    </div>
  </div>
</template>

<style scoped>
.ai-admin-view { width: 100%; display: flex; flex-direction: column; gap: 16px; }
.view-header { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; }
.view-header h2 { font-size: 1.4rem; font-weight: 800; margin: 0; color: var(--text-main); }
.view-header p { font-size: 0.82rem; color: var(--text-muted); margin: 4px 0 0; line-height: 1.5; }
.refresh-btn { white-space: nowrap; flex-shrink: 0; }
.spinning { display: inline-block; animation: spin 1s linear infinite; }
@keyframes spin { 100% { transform: rotate(360deg); } }
.tab-bar { display: flex; flex-wrap: wrap; gap: 8px; }
.tab-pill { border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-muted); padding: 6px 14px; border-radius: 999px; font-size: 0.82rem; font-weight: 700; cursor: pointer; transition: all 0.15s ease; }
.tab-pill:hover { color: var(--text-main); border-color: var(--primary); }
.tab-pill.active { background: var(--primary); border-color: var(--primary); color: #fff; }
.sections-stack { display: flex; flex-direction: column; gap: 16px; width: 100%; }
.state-card { text-align: center; padding: 36px 20px; color: var(--text-muted); border: 1px solid var(--card-border); }
</style>
