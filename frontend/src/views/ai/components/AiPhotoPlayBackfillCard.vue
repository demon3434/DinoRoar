<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  cancelAdminPhotoPlayBackfill,
  pauseAdminPhotoPlayBackfill,
  resumeAdminPhotoPlayBackfill,
  startAdminPhotoPlayBackfill,
  updateAdminAiConfig,
  type AiMetricsDashboardResponse,
  type AiServiceConfigResponse,
  type BackfillTemplateMode,
  type PhotoPlayBackfillMode,
  type PhotoPlayMode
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

const MODE_OPTIONS: Array<{ value: PhotoPlayMode; label: string }> = [
  { value: 'voice', label: '💬 配台词' },
  { value: 'detective', label: '🔍 大侦探' },
  { value: 'encyclopedia', label: '🏛️ 图鉴卡' },
  { value: 'mini_story', label: '📖 3句小番外' }
]
const ALL_MODES: PhotoPlayMode[] = MODE_OPTIONS.map((o) => o.value)

const autoForm = reactive({
  auto_photo_play_on_diary: true,
  auto_photo_play_modes: [...ALL_MODES] as PhotoPlayMode[],
  auto_photo_play_skip_comfort: true
})

const savingAuto = ref(false)
const batchBusy = ref(false)
const batchMode = ref<PhotoPlayBackfillMode>('missing_only')
const batchPlayModes = ref<PhotoPlayMode[]>([...ALL_MODES])
const batchTemplateMode = ref<BackfillTemplateMode>('random')
const batchTemplateId = ref<number | null>(null)
const batchUserId = ref<string>('all')
const batchDays = ref<number | undefined>(undefined)
const batchSkipComfort = ref(true)

watch(
  () => props.config,
  (cfg) => {
    autoForm.auto_photo_play_on_diary = cfg.auto_photo_play_on_diary ?? true
    autoForm.auto_photo_play_modes = Array.isArray(cfg.auto_photo_play_modes)
      ? [...cfg.auto_photo_play_modes]
      : [...ALL_MODES]
    autoForm.auto_photo_play_skip_comfort = cfg.auto_photo_play_skip_comfort ?? true
  },
  { immediate: true, deep: true }
)

const pm = computed(() => props.metrics?.photo_play_metrics || null)
const enabledChildren = computed(() => (props.config.user_policies || []).filter((p) => p.is_enabled))
const isPaused = computed(() => Boolean(pm.value?.photo_backfill_paused ?? props.config.photo_backfill_paused))
const activeAdminCount = computed(() => pm.value?.admin_backfill_active ?? 0)
const hasActiveAdmin = computed(() => activeAdminCount.value > 0)
const coveragePct = computed(() => Math.max(0, Math.min(100, pm.value?.coverage_rate ?? 0)))

const statusBadge = computed(() => {
  if (isPaused.value) return { text: '⏸️ 批跑已暂停', cls: 'pp-paused' }
  if (hasActiveAdmin.value) return { text: `⚡ 批跑队列 ${activeAdminCount.value} 条`, cls: 'pp-running' }
  return { text: '✅ 批跑空闲', cls: 'pp-idle' }
})

const startBtnDisabled = computed(
  () => batchBusy.value || hasActiveAdmin.value || !props.config.image_analysis_enabled || batchPlayModes.value.length === 0
)

function toggleMode(list: PhotoPlayMode[], mode: PhotoPlayMode) {
  const idx = list.indexOf(mode)
  if (idx >= 0) list.splice(idx, 1)
  else list.push(mode)
}

function selectedStyleLabel(): string {
  if (batchTemplateMode.value === 'preserve') return '沿用各图上次风格（未生成则随机）'
  if (batchTemplateMode.value === 'random') return '🎲 随机防连抽风格'
  const tpl = props.templates.find((t) => t.id === batchTemplateId.value && t.is_enabled)
  return tpl ? `${tpl.badge_display} · ${tpl.name}` : '🎲 随机防连抽风格'
}

async function handleSaveAutoConfig() {
  savingAuto.value = true
  try {
    const nextCfg = await updateAdminAiConfig({
      auto_photo_play_on_diary: autoForm.auto_photo_play_on_diary,
      auto_photo_play_modes: [...autoForm.auto_photo_play_modes],
      auto_photo_play_skip_comfort: autoForm.auto_photo_play_skip_comfort
    })
    emit('updated', nextCfg)
    showToast('已保存自动看图互动设置', 'success')
  } catch {
    // apiClient 统一提示
  } finally {
    savingAuto.value = false
  }
}

async function handleStartBatch() {
  if (batchPlayModes.value.length === 0) {
    showToast('请至少勾选一种看图互动花样', 'warning')
    return
  }
  const modeNames = MODE_OPTIONS.filter((o) => batchPlayModes.value.includes(o.value)).map((o) => o.label).join('、')
  const modeDesc = batchMode.value === 'missing_only' ? '仅补缺（跳过已有文案）' : '全量强制重刷（覆盖已有文案）'
  const daysDesc = batchDays.value && batchDays.value > 0 ? `近 ${batchDays.value} 天` : '全部历史'
  const userObj = enabledChildren.value.find((u) => String(u.user_id) === batchUserId.value)
  const userDesc = userObj ? (userObj.nickname || userObj.username) : '全部已启用孩子账号'
  const ok = await showConfirm({
    title: '确认触发「逗一逗小恐龙」批量补跑？',
    message: `模式：${modeDesc}\n范围：${userDesc} · ${daysDesc}\n花样：${modeNames}\n风格：${selectedStyleLabel()}\n\n任务将以最低优先级（T5）静默排队，复用历史补跑冷却间隔（${props.config.backfill_cooldown_seconds} 秒），不占孩子手动名额、不发通知，且随时可被新日记和手动点击插队。`,
    confirmText: '确认触发',
    type: batchMode.value === 'force_all' ? 'warning' : 'primary'
  })
  if (!ok) return

  batchBusy.value = true
  try {
    const res = await startAdminPhotoPlayBackfill({
      mode: batchMode.value,
      play_modes: [...batchPlayModes.value],
      days: batchDays.value && batchDays.value > 0 ? Math.floor(batchDays.value) : null,
      user_ids: batchUserId.value !== 'all' ? [Number(batchUserId.value)] : undefined,
      template_mode: batchTemplateMode.value,
      template_id: batchTemplateMode.value === 'fixed' ? batchTemplateId.value : null,
      skip_comfort: batchSkipComfort.value
    })
    showToast(res.message, res.enqueued_count > 0 ? 'success' : 'info')
    emit('refresh-metrics')
  } catch {
    // apiClient 统一提示
  } finally {
    batchBusy.value = false
  }
}

async function handleTogglePause() {
  batchBusy.value = true
  try {
    const res = isPaused.value ? await resumeAdminPhotoPlayBackfill() : await pauseAdminPhotoPlayBackfill()
    showToast(res.message, 'success')
    emit('refresh-metrics')
  } catch {
    // apiClient 统一提示
  } finally {
    batchBusy.value = false
  }
}

async function handleCancelBatch() {
  const ok = await showConfirm({
    title: '终止管理员看图互动批次？',
    message: `确定立即终止当前 ${activeAdminCount.value} 条批量看图互动任务吗？\n已完成生成的文案会保留，孩子手动点击与自动触发任务不受影响。`,
    confirmText: '确认终止',
    type: 'danger'
  })
  if (!ok) return
  batchBusy.value = true
  try {
    const res = await cancelAdminPhotoPlayBackfill()
    showToast(res.message, 'success')
    emit('refresh-metrics')
  } catch {
    // apiClient 统一提示
  } finally {
    batchBusy.value = false
  }
}
</script>

<template>
  <section class="card pp-card">
    <div class="pp-section">
      <div class="pp-head">
        <div>
          <div class="card-title" style="margin-bottom: 4px;">✨ 写完日记自动触发「逗一逗小恐龙」</div>
          <p class="card-sub">
            每篇新写、编辑或换图的日记在完成层 1 分析后，后台按低优先级（T3）静默为该日记<strong>全部有效图片</strong>生成缺失花样；不占孩子 5 篇手动排队名额，也不推送消息轰炸。
          </p>
        </div>
      </div>

      <div class="pp-switch-row">
        <label class="pp-check-pill">
          <input v-model="autoForm.auto_photo_play_on_diary" type="checkbox" />
          <span>写完/改图完成分析后自动触发</span>
        </label>
        <label class="pp-check-pill">
          <input v-model="autoForm.auto_photo_play_skip_comfort" type="checkbox" />
          <span>暖心回信（comfort）日记跳过自动生成（仍支持孩子手动点选）</span>
        </label>
      </div>

      <div class="pp-modes-row">
        <span class="pp-row-label">默认自动生成花样：</span>
        <label
          v-for="opt in MODE_OPTIONS"
          :key="`auto-${opt.value}`"
          class="pp-mode-chip"
          :class="{ active: autoForm.auto_photo_play_modes.includes(opt.value) }"
        >
          <input
            type="checkbox"
            :checked="autoForm.auto_photo_play_modes.includes(opt.value)"
            @change="toggleMode(autoForm.auto_photo_play_modes, opt.value)"
          />
          <span>{{ opt.label }}</span>
        </label>
        <div class="pp-actions-end">
          <button type="button" class="btn btn-primary-purple btn-sm" :disabled="savingAuto" @click="handleSaveAutoConfig">
            {{ savingAuto ? '保存中...' : '💾 保存自动看图设置' }}
          </button>
        </div>
      </div>
    </div>

    <div class="pp-section pp-divider">
      <div class="pp-head">
        <div>
          <strong>🦖 管理员批量触发「逗一逗小恐龙」</strong>
          <p class="card-sub">
            按日记撰写日期从新往旧排队（T5 最低优先级，复用补跑冷却 {{ config.backfill_cooldown_seconds }}s）；孩子手动点击与新日记随时可插队抢占。
          </p>
        </div>
        <span class="pp-badge" :class="statusBadge.cls">{{ statusBadge.text }}</span>
      </div>

      <div v-if="pm" class="pp-progress-box">
        <div class="pp-progress-top">
          <span>
            全库图 × 花样覆盖：<strong>{{ pm.cached_slot_count }}</strong> / {{ pm.total_slot_count }}
            （{{ pm.total_photo_count }} 张图 · <strong>{{ pm.coverage_rate }}%</strong>）
          </span>
          <span class="pp-queue-chips">
            手动 <strong>{{ pm.child_manual_active }}</strong> ·
            自动 <strong>{{ pm.auto_diary_active }}</strong> ·
            批跑 <strong>{{ pm.admin_backfill_active }}</strong>
          </span>
        </div>
        <div class="pp-bar-track">
          <div class="pp-bar-fill" :style="{ width: `${coveragePct}%` }"></div>
        </div>
      </div>

      <div v-if="hasActiveAdmin" class="pp-banner" :class="isPaused ? 'is-paused' : 'is-running'">
        <span>
          当前已有 <strong>{{ activeAdminCount }}</strong> 条管理员看图互动补跑任务{{ isPaused ? '处于暂停状态' : '正在运行或排队中' }}，已锁定新批次提交。
        </span>
        <div class="pp-banner-btns">
          <button type="button" class="btn btn-outline-purple btn-sm" :disabled="batchBusy" @click="handleTogglePause">
            {{ isPaused ? '▶️ 恢复补跑' : '⏸️ 暂停补跑' }}
          </button>
          <button type="button" class="btn btn-danger-outline btn-sm" :disabled="batchBusy" @click="handleCancelBatch">
            ⏹️ 终止批次
          </button>
        </div>
      </div>

      <div v-else-if="isPaused" class="pp-banner is-paused">
        <span>管理员看图补跑开关当前处于暂停状态。</span>
        <button type="button" class="btn btn-outline-purple btn-sm" :disabled="batchBusy" @click="handleTogglePause">
          ▶️ 恢复允许调度
        </button>
      </div>

      <div class="pp-controls">
        <select v-model="batchMode" class="form-control pp-select" :disabled="batchBusy">
          <option value="missing_only">仅补缺（跳过已有文案，推荐）</option>
          <option value="force_all">全量强制重刷（覆盖已有文案）</option>
        </select>

        <select v-model="batchUserId" class="form-control pp-select-sm" :disabled="batchBusy">
          <option value="all">全部已启用孩子</option>
          <option v-for="u in enabledChildren" :key="u.user_id" :value="String(u.user_id)">
            {{ u.nickname || u.username }}
          </option>
        </select>

        <AiStyleHierarchyPicker
          :templates="props.templates"
          :mode="batchTemplateMode"
          :template-id="batchTemplateId"
          :disabled="batchBusy"
          @update:mode="batchTemplateMode = $event"
          @update:template-id="batchTemplateId = $event"
        />

        <div class="pp-days">
          <span>限近</span>
          <input v-model.number="batchDays" type="number" min="1" max="3650" placeholder="全部" class="form-control pp-days-input" :disabled="batchBusy" />
          <span>天</span>
        </div>
      </div>

      <div class="pp-modes-row">
        <span class="pp-row-label">触发花样：</span>
        <label
          v-for="opt in MODE_OPTIONS"
          :key="`batch-${opt.value}`"
          class="pp-mode-chip"
          :class="{ active: batchPlayModes.includes(opt.value) }"
        >
          <input
            type="checkbox"
            :checked="batchPlayModes.includes(opt.value)"
            :disabled="batchBusy"
            @change="toggleMode(batchPlayModes, opt.value)"
          />
          <span>{{ opt.label }}</span>
        </label>
        <label class="pp-check-pill">
          <input v-model="batchSkipComfort" type="checkbox" :disabled="batchBusy" />
          <span>跳过暖心回信日记</span>
        </label>
        <div class="pp-actions-end">
          <button type="button" class="btn btn-primary-purple" :disabled="startBtnDisabled" @click="handleStartBatch">
            {{ !config.image_analysis_enabled ? '未开启图片分析' : hasActiveAdmin ? '批跑进行中...' : '🚀 触发看图补跑' }}
          </button>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.pp-card { width: 100%; border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 16px; }
.pp-section { display: flex; flex-direction: column; gap: 12px; }
.pp-divider { border-top: 1px solid var(--card-border); padding-top: 16px; }
.pp-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; flex-wrap: wrap; }
.pp-head strong { font-size: 0.9rem; color: var(--text-main); }
.card-sub { margin: 2px 0 0; font-size: 0.78rem; color: var(--text-muted); line-height: 1.5; }
.pp-switch-row, .pp-modes-row, .pp-controls { display: flex; flex-wrap: wrap; align-items: center; gap: 10px; }
.pp-row-label { font-size: 0.8rem; font-weight: 700; color: var(--text-main); }
.pp-check-pill, .pp-mode-chip { display: inline-flex; align-items: center; gap: 6px; padding: 6px 11px; border-radius: 8px; border: 1px solid var(--card-border); background: var(--surface-subtle, rgba(148, 163, 184, 0.08)); font-size: 0.8rem; color: var(--text-main); cursor: pointer; user-select: none; }
.pp-mode-chip.active { border-color: var(--primary); background: rgba(99, 102, 241, 0.12); font-weight: 700; }
.pp-check-pill input, .pp-mode-chip input { accent-color: var(--primary); cursor: pointer; }
.pp-actions-end { margin-left: auto; }
.pp-badge { display: inline-flex; padding: 3px 10px; border-radius: 999px; font-size: 0.75rem; font-weight: 700; white-space: nowrap; }
.pp-idle { background: rgba(16, 185, 129, 0.12); color: #10b981; border: 1px solid rgba(16, 185, 129, 0.3); }
.pp-running { background: rgba(59, 130, 246, 0.14); color: #3b82f6; border: 1px solid rgba(59, 130, 246, 0.35); }
.pp-paused { background: rgba(245, 158, 11, 0.12); color: #f59e0b; border: 1px solid rgba(245, 158, 11, 0.3); }
.pp-progress-box { display: flex; flex-direction: column; gap: 6px; padding: 10px 12px; border-radius: 10px; background: var(--surface-subtle, rgba(148, 163, 184, 0.08)); border: 1px solid var(--card-border); font-size: 0.78rem; color: var(--text-muted); }
.pp-progress-top { display: flex; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.pp-progress-top strong, .pp-queue-chips strong { color: var(--text-main); }
.pp-bar-track { width: 100%; height: 7px; border-radius: 999px; background: rgba(148, 163, 184, 0.25); overflow: hidden; }
.pp-bar-fill { height: 100%; border-radius: 999px; background: linear-gradient(90deg, #6366f1, #10b981); transition: width 0.25s ease; }
.pp-banner { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 10px; padding: 9px 12px; border-radius: 10px; font-size: 0.78rem; color: var(--text-main); }
.pp-banner.is-running { background: rgba(59, 130, 246, 0.1); border: 1px solid rgba(59, 130, 246, 0.32); }
.pp-banner.is-paused { background: rgba(245, 158, 11, 0.1); border: 1px solid rgba(245, 158, 11, 0.32); }
.pp-banner-btns { display: inline-flex; gap: 8px; }
.pp-select { min-width: 240px; width: auto; height: 38px; padding: 0 32px 0 12px; font-size: 0.83rem; }
.pp-select-sm { min-width: 150px; width: auto; height: 38px; padding: 0 32px 0 12px; font-size: 0.83rem; }
.pp-days { display: inline-flex; align-items: center; gap: 6px; font-size: 0.82rem; color: var(--text-muted); }
.pp-days-input { width: 82px; height: 38px; padding: 0 8px; text-align: center; font-size: 0.83rem; }
.btn-sm { padding: 5px 11px; font-size: 0.78rem; border-radius: 8px; }
.btn-danger-outline { border: 1px solid rgba(239, 68, 68, 0.45); background: rgba(239, 68, 68, 0.08); color: #ef4444; font-weight: 700; cursor: pointer; }
.btn-danger-outline:hover:not(:disabled) { background: rgba(239, 68, 68, 0.16); border-color: #ef4444; }
.btn-danger-outline:disabled { opacity: 0.55; cursor: not-allowed; }
@media (max-width: 640px) { .pp-actions-end { margin-left: 0; } }
</style>

