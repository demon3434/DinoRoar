<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  cancelAdminAiBackfill,
  pauseAdminAiBackfill,
  resumeAdminAiBackfill,
  startAdminAiBackfill,
  updateAdminAiConfig,
  type AiMetricsDashboardResponse,
  type AiServiceConfigResponse,
  type BackfillScope,
  type BackfillTemplateMode
} from '@/api/aiAdmin'
import type { AiPromptTemplateDto } from '@/api/aiPrompts'
import { showConfirm } from '@/composables/useConfirm'
import { showToast } from '@/utils/toast'
import AiStyleHierarchyPicker from './AiStyleHierarchyPicker.vue'

const props = defineProps<{
  config: AiServiceConfigResponse
  metrics: AiMetricsDashboardResponse | null
  templates: AiPromptTemplateDto[]
}>()

const emit = defineEmits<{
  (e: 'updated', cfg: AiServiceConfigResponse): void
  (e: 'refresh-metrics'): void
}>()

type UiBackfillMode = 'unanalyzed' | 'photos' | 'force_all'

const saving = ref(false)
const backfillBusy = ref(false)
const uiMode = ref<UiBackfillMode>('unanalyzed')
const includeAnalyzedPhotos = ref(false)
const clearPhotoPlays = ref(false)
const limitDays = ref<number | undefined>(undefined)
const forceAllTemplateMode = ref<BackfillTemplateMode>('preserve')
const forceAllTemplateId = ref<number | null>(null)

watch(uiMode, (mode) => {
  if (mode !== 'force_all') clearPhotoPlays.value = false
})

const selectedForceAllStyleLabel = computed(() => {
  if (forceAllTemplateMode.value === 'preserve') return '🔄 沿用各篇上次风格（首次分析则随机）'
  if (forceAllTemplateMode.value === 'random') return '🎲 全部重新随机（每篇智能防连抽轮换）'
  const tpl = props.templates.find((t) => t.id === forceAllTemplateId.value && t.is_enabled)
  return tpl ? `${tpl.badge_display} · ${tpl.name}` : '🔄 沿用各篇上次风格（首次分析则随机）'
})

const isPhotoMode = computed(() => uiMode.value === 'photos')
const pendingPhotoCount = computed(() => {
  const total = props.metrics?.photo_diary_count ?? 0
  const done = props.metrics?.photo_analyzed_diary_count ?? 0
  return Math.max(0, total - done)
})

const form = reactive({
  max_concurrency: 1,
  normal_cooldown_seconds: 5,
  backfill_cooldown_seconds: 20,
  offline_probe_interval_seconds: 180,
  max_tokens: 6144,
  request_timeout_seconds: 180,
  max_queued_photo_play_logs: 5
})

watch(
  () => props.config,
  (cfg) => {
    form.max_concurrency = cfg.max_concurrency
    form.normal_cooldown_seconds = cfg.normal_cooldown_seconds
    form.backfill_cooldown_seconds = cfg.backfill_cooldown_seconds
    form.offline_probe_interval_seconds = cfg.offline_probe_interval_seconds
    form.max_tokens = cfg.max_tokens
    form.request_timeout_seconds = cfg.request_timeout_seconds
    form.max_queued_photo_play_logs = cfg.max_queued_photo_play_logs ?? 5
  },
  { immediate: true }
)

const isPaused = computed(() => props.metrics?.backfill_paused ?? props.config.backfill_paused)
const totalActiveQueueCount = computed(() => {
  const m = props.metrics
  return m ? (m.queue_pending ?? 0) + (m.queue_running ?? 0) + (m.queue_sleeping ?? 0) : 0
})
const activeBackfillCount = computed(() => props.metrics?.admin_backfill_active_count ?? 0)
const activeRealtimeCount = computed(() => Math.max(0, totalActiveQueueCount.value - activeBackfillCount.value))
const hasActiveBackfill = computed(() => activeBackfillCount.value > 0)
const hasAnyActiveQueue = computed(() => totalActiveQueueCount.value > 0)
const startBtnDisabled = computed(() => backfillBusy.value || !props.metrics || hasAnyActiveQueue.value)
const startBtnLabel = computed(() => {
  if (backfillBusy.value) return '处理中...'
  if (!props.metrics) return '状态加载中...'
  if (hasActiveBackfill.value) return '🔒 已有批次运行中（请等待或终止）'
  if (activeRealtimeCount.value > 0) return '🔒 实时任务执行中，稍后可启动'
  return '🚀 启动静默补跑'
})
const badgeInfo = computed(() => {
  if (isPaused.value) {
    return {
      cls: 'bf-paused',
      text: hasActiveBackfill.value ? `已暂停 · 剩 ${activeBackfillCount.value} 篇` : '已暂停'
    }
  }
  if (hasActiveBackfill.value) return { cls: 'bf-running', text: `补跑中 · 剩 ${activeBackfillCount.value} 篇` }
  if (activeRealtimeCount.value > 0) return { cls: 'bf-running', text: `实时任务 · ${activeRealtimeCount.value} 篇` }
  return { cls: 'bf-active', text: '允许调度' }
})

async function handleSaveSchedule() {
  if (form.max_tokens < 512) {
    showToast('max_tokens 不得小于 512（建议 4096~8192 防止思考截断）', 'warning')
    return
  }
  if (form.max_concurrency < 1 || form.max_concurrency > 4) {
    showToast('并发上限须在 1 ~ 4 之间（建议保持 1）', 'warning')
    return
  }
  const maxLogs = Number(form.max_queued_photo_play_logs)
  if (!Number.isFinite(maxLogs) || maxLogs < 1 || maxLogs > 50) {
    showToast('单账号看图排队日记上限须在 1 ~ 50 篇之间', 'warning')
    return
  }
  saving.value = true
  try {
    const updated = await updateAdminAiConfig({
      max_concurrency: Number(form.max_concurrency),
      normal_cooldown_seconds: Number(form.normal_cooldown_seconds),
      backfill_cooldown_seconds: Number(form.backfill_cooldown_seconds),
      offline_probe_interval_seconds: Number(form.offline_probe_interval_seconds),
      max_tokens: Number(form.max_tokens),
      request_timeout_seconds: Number(form.request_timeout_seconds),
      max_queued_photo_play_logs: Math.floor(maxLogs)
    })
    emit('updated', updated)
    showToast('任务调度与限流策略已保存', 'success')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    saving.value = false
  }
}

async function handleStartBackfill() {
  if (hasAnyActiveQueue.value || !props.metrics) return
  if (isPhotoMode.value && !props.config.image_analysis_enabled) {
    showToast('请先在「🔌 模型与连接」中编辑当前模型并开启「允许图片附件分析」开关', 'warning')
    return
  }

  const parsedDays =
    limitDays.value && Number(limitDays.value) > 0
      ? Math.min(3650, Math.floor(Number(limitDays.value)))
      : undefined
  const rangeHint = parsedDays ? `近 ${parsedDays} 天` : '全部历史'

  const isForceAll = uiMode.value === 'force_all'
  let targetScope: BackfillScope
  let title: string
  let message: string

  if (uiMode.value === 'photos') {
    if (includeAnalyzedPhotos.value) {
      targetScope = 'all_photos'
      title = '批量分析带图日记（含已分析图片）'
      message = `确定将已启用白名单孩子账号下「${rangeHint}全部带图日记（含此前已分析过图片的）」以低优先级加入队列重新进行图文分析吗？\n\n• 风格策略：默认沿用该日记/图片最近一次分析模板，首次分析自动使用随机模板（不受孩子临时看图选风影响）；\n• 严格单并发并遵守历史补跑冷却间隔，随时可暂停；\n• 单篇最多分析 ${props.config.max_vision_images ?? 4} 张图片（跳过极暗/纯色废片）；\n• 保留已缓存的单图互动，不向孩子手机发送历史通知，也不重复发放阅读蛋能量；\n• 新日记与孩子手动补跑永远插队优先。`
    } else {
      targetScope = 'unanalyzed_photos'
      title = '批量分析带图日记（仅未分析图片）'
      message = `确定将已启用白名单孩子账号下「${rangeHint}尚未完成图片分析的带图日记」以低优先级加入队列静默补跑吗？\n\n• 风格策略：默认沿用该日记/图片最近一次分析模板，首次分析自动使用随机模板（不受孩子临时看图选风影响）；\n• 严格单并发并遵守历史补跑冷却间隔，随时可暂停；\n• 单篇最多分析 ${props.config.max_vision_images ?? 4} 张图片（跳过极暗/纯色废片）；\n• 保留已缓存的单图互动，不向孩子手机发送历史通知，也不重复发放阅读蛋能量；\n• 新日记与孩子手动补跑永远插队优先。`
    }
  } else if (isForceAll) {
    targetScope = 'force_all'
    title = '全量强制重跑（按所选风格刷新全部日记）'
    const photoCacheNote = clearPhotoPlays.value
      ? '• 将同步清空本次范围内已缓存的大图「逗一逗」4 花样，下次点开图片时按新模型/新风格实时重生成；'
      : '• 默认保留已缓存的大图「逗一逗」4 花样（如需刷新可勾选「同时清空大图『逗一逗』缓存」或在单图点击「🔄 换一句」）；'
    message = `确定将已启用白名单孩子账号下「${rangeHint}全部活跃日记（无论是否已分析、含纯文本与带图日记）」按「${selectedForceAllStyleLabel.value}」低优先级全部重跑吗？\n\n• 不会向孩子手机发送历史通知，也不重复发放阅读蛋能量；\n• 不覆盖孩子平时自选风格记忆；\n${photoCacheNote}\n• 新日记与孩子手动补跑永远插队优先。`
  } else {
    targetScope = parsedDays ? 'recent_days' : 'all'
    title = '补跑未分析日记'
    message = `确定将已启用白名单孩子账号下「${rangeHint}尚未分析的历史日记（含纯文本与带图日记，自动顺带升级旧版索引）」以低优先级加入队列吗？\n\n• 风格策略：默认沿用该日记/图片最近一次分析模板，首次分析自动使用随机模板（不受孩子临时看图选风影响）；\n• 孩子新写的日记与手动补跑永远插队优先；\n• 补跑完成后静默写入档案，不会向孩子手机发送历史通知，也不重复发放阅读蛋能量。`
  }

  const ok = await showConfirm({
    title,
    message,
    confirmText: '确认入队',
    type: 'primary'
  })
  if (!ok) return
  backfillBusy.value = true
  try {
    const res = await startAdminAiBackfill({
      scope: targetScope,
      days: parsedDays ?? null,
      template_mode: isForceAll ? forceAllTemplateMode.value : undefined,
      template_id: isForceAll && forceAllTemplateMode.value === 'fixed' ? forceAllTemplateId.value : undefined,
      clear_photo_plays: isForceAll && clearPhotoPlays.value ? true : undefined
    })
    clearPhotoPlays.value = false
    showToast(res.message, 'success')
    emit('updated', { ...props.config, backfill_paused: res.backfill_paused })
    emit('refresh-metrics')
  } catch {
    // 错误已由 apiClient 统一提示（如 409 冲突）；立即刷新指标以同步跨浏览器锁定态
    emit('refresh-metrics')
  } finally {
    backfillBusy.value = false
  }
}

async function handleTogglePause() {
  backfillBusy.value = true
  try {
    const res = isPaused.value ? await resumeAdminAiBackfill() : await pauseAdminAiBackfill()
    showToast(res.message, 'success')
    emit('updated', { ...props.config, backfill_paused: res.backfill_paused })
    emit('refresh-metrics')
  } catch {
    // 错误已由 apiClient 统一提示（如 409 冲突）；立即刷新指标以同步跨浏览器锁定态
    emit('refresh-metrics')
  } finally {
    backfillBusy.value = false
  }
}

async function handleCancelBackfill() {
  if (!hasActiveBackfill.value) return
  const ok = await showConfirm({
    title: '终止当前批量补跑批次',
    message: `确定彻底终止当前剩余的 ${activeBackfillCount.value} 篇批量补跑任务吗？\n\n• 正在进行的补跑推理会立即取消且不写入半成品；\n• 此前已完成的分析结果予以保留；\n• 用户实时新日记与单图互动完全不受影响；\n• 终止后即可立即重新发起新的批量补跑。`,
    confirmText: '确认终止批次',
    type: 'danger'
  })
  if (!ok) return
  backfillBusy.value = true
  try {
    const res = await cancelAdminAiBackfill()
    showToast(res.message, 'success')
    emit('updated', { ...props.config, backfill_paused: res.backfill_paused })
    emit('refresh-metrics')
  } catch {
    emit('refresh-metrics')
  } finally {
    backfillBusy.value = false
  }
}
</script>

<template>
  <section class="card sched-card">
    <div>
      <div class="card-title" style="margin-bottom: 4px;">⚙️ 任务调度与限流策略</div>
      <p class="card-sub">
        结合内网主机负载逐步调整并发、冷却间隔与响应预算；主机关机或模型重启时任务自动休眠等待且不消耗重试次数。
        <template v-if="config.active_profile_key">
          （提示：此处保存仅作用于当前运行态，如需固化回模板请前往「🔌 模型与连接」查看差异并一键同步。）
        </template>
      </p>
    </div>

    <div class="sched-grid">
      <div class="field-item">
        <label>最大并发数</label>
        <input v-model.number="form.max_concurrency" type="number" min="1" max="4" class="form-control" />
        <small>建议设为 1，避免多任务同时抢占资源</small>
      </div>
      <div class="field-item">
        <label>常规冷却间隔（秒）</label>
        <input v-model.number="form.normal_cooldown_seconds" type="number" min="0" max="300" class="form-control" />
        <small>每完成 1 篇新日记/手动补跑后休整时长</small>
      </div>
      <div class="field-item">
        <label>历史补跑冷却间隔（秒）</label>
        <input v-model.number="form.backfill_cooldown_seconds" type="number" min="0" max="600" class="form-control" />
        <small>低优先级批量静默补跑时的错峰间隔</small>
      </div>
      <div class="field-item">
        <label>离线探测周期（秒）</label>
        <input v-model.number="form.offline_probe_interval_seconds" type="number" min="15" max="3600" class="form-control" />
        <small>检测到主机关机后再次探活的间隔</small>
      </div>
      <div class="field-item">
        <label>最大输出 Tokens（max_tokens）</label>
        <input v-model.number="form.max_tokens" type="number" min="512" max="16384" step="256" class="form-control" />
        <small>默认 6144，思考过程计入上限，建议 4096~8192 防长日记截断</small>
      </div>
      <div class="field-item">
        <label>单次请求超时（秒）</label>
        <input v-model.number="form.request_timeout_seconds" type="number" min="10" max="600" class="form-control" />
        <small>兼容模型长思考或排队耗时</small>
      </div>
      <div class="field-item">
        <label>单账号看图排队日记上限（篇）</label>
        <input v-model.number="form.max_queued_photo_play_logs" type="number" min="1" max="50" class="form-control" />
        <small>同一篇日记多图多花样合算 1 篇，不含自动日记分析，默认 5</small>
      </div>
    </div>

    <div class="card-actions">
      <button type="button" class="btn btn-primary-purple" :disabled="saving" @click="handleSaveSchedule">
        {{ saving ? '保存中...' : '💾 保存调度策略' }}
      </button>
    </div>

    <div class="backfill-panel">
      <div class="bf-head">
        <div>
          <strong>📚 历史老日记低优先级静默补跑</strong>
          <span>按日记撰写日期从新往旧排队，支持补跑未分析、专项分析带图或全量重跑（可随时自由浏览下方选项）；新日记与单图「逗一逗」自动插队到队列头部，补跑完成后不弹历史通知且不重复发蛋能量。</span>
        </div>
        <span class="bf-badge" :class="badgeInfo.cls">
          {{ badgeInfo.text }}
        </span>
      </div>

      <div v-if="hasActiveBackfill" class="bf-lock-banner" :class="isPaused ? 'is-paused' : 'is-running'">
        <div class="bf-banner-msg">
          <span v-if="!isPaused" class="bf-pulse-dot"></span>
          <span v-else>⏸️</span>
          <span>
            当前已有 <strong>{{ activeBackfillCount }}</strong> 篇管理员批量补跑任务{{ isPaused ? '处于暂停状态' : '正在运行或排队中' }}，已锁定新批次提交（下方选项仍可查看）。
          </span>
        </div>
        <div class="bf-banner-actions">
          <button type="button" class="btn btn-outline-purple btn-sm" :disabled="backfillBusy" @click="handleTogglePause">
            {{ isPaused ? '▶️ 恢复补跑' : '⏸️ 暂停补跑' }}
          </button>
          <button type="button" class="btn btn-danger-outline btn-sm" :disabled="backfillBusy" @click="handleCancelBackfill">
            ⏹️ 终止批次
          </button>
        </div>
      </div>

      <div v-else-if="activeRealtimeCount > 0" class="bf-lock-banner is-running">
        <div class="bf-banner-msg">
          <span class="bf-pulse-dot"></span>
          <span>
            当前队列中有 <strong>{{ activeRealtimeCount }}</strong> 篇实时日记分析任务正在执行或排队中，请等待完成后再发起批量补跑（下方选项仍可查看）。
          </span>
        </div>
      </div>

      <div v-else-if="isPaused" class="bf-lock-banner is-paused">
        <div class="bf-banner-msg">
          <span>⏸️</span>
          <span>历史补跑开关当前处于暂停状态，点击右侧可恢复允许调度。</span>
        </div>
        <div class="bf-banner-actions">
          <button type="button" class="btn btn-outline-purple btn-sm" :disabled="backfillBusy" @click="handleTogglePause">
            ▶️ 恢复允许调度
          </button>
        </div>
      </div>

      <div v-if="metrics" class="photo-progress-line">
        <span>
          📷 带图日记图片分析进度：已完成 <strong>{{ metrics.photo_analyzed_diary_count ?? 0 }}</strong> /
          {{ metrics.photo_diary_count ?? 0 }} 篇（待补跑 <strong>{{ pendingPhotoCount }}</strong> 篇）
        </span>
        <span v-if="!config.image_analysis_enabled" class="photo-warn-tag">未开启图片分析开关</span>
      </div>

      <div class="bf-controls">
        <select v-model="uiMode" class="form-control bf-select" :disabled="backfillBusy">
          <option value="unanalyzed">补跑未分析日记</option>
          <option value="photos">批量分析带图日记</option>
          <option value="force_all">全量强制重跑（按所选风格刷新全部日记）</option>
        </select>

        <label v-if="isPhotoMode" class="bf-check-wrap">
          <input v-model="includeAnalyzedPhotos" type="checkbox" :disabled="backfillBusy" />
          <span>含已分析图片</span>
        </label>

        <AiStyleHierarchyPicker
          v-if="uiMode === 'force_all'"
          :templates="props.templates"
          :mode="forceAllTemplateMode"
          :template-id="forceAllTemplateId"
          :disabled="backfillBusy"
          @update:mode="forceAllTemplateMode = $event"
          @update:template-id="forceAllTemplateId = $event"
        />

        <label
          v-if="uiMode === 'force_all'"
          class="bf-check-wrap"
          title="勾选后会清空本次范围内已缓存的大图「逗一逗」4 花样，下次点开图片时按新模型/新风格实时重生成"
        >
          <input v-model="clearPhotoPlays" type="checkbox" :disabled="backfillBusy" />
          <span>同时清空大图「逗一逗」缓存</span>
        </label>

        <div class="days-wrap">
          <span>限近</span>
          <input
            v-model.number="limitDays"
            type="number"
            min="1"
            max="3650"
            placeholder="全部"
            class="form-control days-input"
            :disabled="backfillBusy"
          />
          <span>天（留空=全部）</span>
        </div>

        <div class="bf-btns">
          <button type="button" class="btn btn-primary-purple" :disabled="startBtnDisabled" @click="handleStartBackfill">
            {{ startBtnLabel }}
          </button>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.sched-card { width: 100%; border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 16px; }
.card-sub { margin: 0; font-size: 0.82rem; color: var(--text-muted); line-height: 1.5; }
.sched-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 14px; }
.field-item { display: flex; flex-direction: column; gap: 4px; }
.field-item label { font-size: 0.8rem; font-weight: 700; color: var(--text-main); }
.field-item small { font-size: 0.72rem; color: var(--text-muted); line-height: 1.4; }
.card-actions { display: flex; justify-content: flex-end; }
.backfill-panel { border-top: 1px solid var(--card-border); padding-top: 16px; display: flex; flex-direction: column; gap: 12px; }
.bf-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; flex-wrap: wrap; }
.bf-head strong { display: block; font-size: 0.88rem; color: var(--text-main); }
.bf-head span { display: block; font-size: 0.76rem; color: var(--text-muted); margin-top: 2px; line-height: 1.45; }
.bf-badge { display: inline-flex; padding: 3px 10px; border-radius: 999px; font-size: 0.75rem; font-weight: 700; white-space: nowrap; }
.bf-active { background: rgba(16, 185, 129, 0.12); color: #10b981; border: 1px solid rgba(16, 185, 129, 0.3); }
.bf-running { background: rgba(59, 130, 246, 0.14); color: #3b82f6; border: 1px solid rgba(59, 130, 246, 0.35); }
.bf-paused { background: rgba(245, 158, 11, 0.12); color: #f59e0b; border: 1px solid rgba(245, 158, 11, 0.3); }
.bf-lock-banner { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; padding: 9px 12px; border-radius: 10px; font-size: 0.78rem; line-height: 1.45; }
.bf-banner-msg { display: flex; align-items: center; gap: 8px; flex: 1; min-width: 220px; }
.bf-banner-actions { display: inline-flex; align-items: center; gap: 8px; flex-shrink: 0; }
.btn-sm { padding: 5px 11px; font-size: 0.78rem; border-radius: 8px; }
.btn-danger-outline { border: 1px solid rgba(239, 68, 68, 0.45); background: rgba(239, 68, 68, 0.08); color: #ef4444; font-weight: 700; cursor: pointer; }
.btn-danger-outline:hover:not(:disabled) { background: rgba(239, 68, 68, 0.16); border-color: #ef4444; }
.btn-danger-outline:disabled { opacity: 0.55; cursor: not-allowed; }
.bf-lock-banner.is-running { background: rgba(59, 130, 246, 0.10); border: 1px solid rgba(59, 130, 246, 0.32); color: var(--text-main); }
.bf-lock-banner.is-paused { background: rgba(245, 158, 11, 0.10); border: 1px solid rgba(245, 158, 11, 0.32); color: var(--text-main); }
.bf-pulse-dot { width: 8px; height: 8px; border-radius: 50%; background: #3b82f6; flex-shrink: 0; animation: bf-pulse 1.4s ease-in-out infinite; }
@keyframes bf-pulse { 0%, 100% { opacity: 1; transform: scale(1); } 50% { opacity: 0.4; transform: scale(0.8); } }
.bf-controls { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.bf-select { min-width: 280px; width: auto; max-width: 100%; height: 38px; padding: 0 34px 0 12px; font-size: 0.84rem; }
.photo-progress-line { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; font-size: 0.78rem; color: var(--text-muted); padding: 7px 10px; border-radius: 8px; background: var(--surface-subtle, rgba(148, 163, 184, 0.08)); }
.photo-warn-tag { padding: 1px 8px; border-radius: 999px; font-size: 0.72rem; font-weight: 700; color: #f59e0b; background: rgba(245, 158, 11, 0.14); border: 1px solid rgba(245, 158, 11, 0.3); }
.days-wrap { display: inline-flex; align-items: center; gap: 6px; font-size: 0.84rem; color: var(--text-muted); }
.bf-check-wrap { display: inline-flex; align-items: center; gap: 6px; height: 38px; padding: 0 10px; border-radius: 8px; border: 1px solid var(--card-border); background: var(--surface-subtle, rgba(148, 163, 184, 0.08)); font-size: 0.82rem; font-weight: 600; color: var(--text-main); cursor: pointer; user-select: none; white-space: nowrap; }
.bf-check-wrap input { accent-color: var(--primary); cursor: pointer; }
.days-input { width: 88px; height: 38px; padding: 0 10px; font-size: 0.84rem; text-align: center; }
.bf-btns { margin-left: auto; display: flex; gap: 10px; flex-wrap: wrap; }
@media (max-width: 900px) { .sched-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 600px) {
  .sched-grid { grid-template-columns: 1fr; }
  .bf-btns { margin-left: 0; }
}
</style>
