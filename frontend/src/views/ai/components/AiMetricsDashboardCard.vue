<script setup lang="ts">
import { computed } from 'vue'
import type { AiMetricsDashboardResponse } from '@/api/aiAdmin'
import AiTemplateHealthTable from './AiTemplateHealthTable.vue'

const props = defineProps<{
  metrics: AiMetricsDashboardResponse | null
  loading: boolean
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
}>()

const ERROR_LABELS: Record<string, string> = {
  offline: '主机离线',
  timeout: '请求超时',
  auth_401: '密钥无效',
  truncated: '思考耗尽截断',
  truncated_json: 'JSON输出截断',
  http_error: '服务异常',
  json_parse_error: '格式异常',
  empty_content: '正文为空',
  degraded_offline: '检索降级',
  config_missing: '缺少配置',
  unknown_error: '未知异常'
}

const SOURCE_LABELS: Record<string, string> = {
  new_log: '新写日记',
  edited_log: '日记内容更新',
  edited_media: '图片附件变动',
  child_manual_rerun: '孩子手动重跑',
  admin_backfill: '历史补跑 / 重新分析',
  photo_child_manual: '孩子手动逗小恐龙',
  photo_auto_diary: '写日记自动逗小恐龙',
  photo_admin_backfill: '管理员批量逗小恐龙'
}

const activeRunBanner = computed(() => {
  const m = props.metrics
  if (!m) return null
  const pending = m.queue_pending || 0
  const running = m.queue_running || 0
  const sleeping = m.queue_sleeping || 0
  const pm = m.photo_play_metrics || null
  const pRunning = pm?.queue_running || 0
  const pPending = pm?.queue_pending || 0
  const pSleeping = pm?.queue_sleeping || 0
  const totalQueued = pending + running
  if (running > 0 || pRunning > 0) {
    const src = (m.running_task_source && SOURCE_LABELS[m.running_task_source]) || '后台分析'
    const elapsed = m.running_elapsed_seconds > 0 ? `已运行 ${m.running_elapsed_seconds}s` : '刚刚启动'
    const restParts: string[] = []
    if (pending > 0) restParts.push(`日记待处理 ${pending} 篇`)
    if (pPending > 0) restParts.push(`看图待处理 ${pPending} 条`)
    const restText = restParts.length ? ` · ${restParts.join('，')}` : ''
    return {
      cls: 'run-banner-active',
      icon: '⚡',
      text: `AI 正在分析中（${src} · ${elapsed}${restText}）`,
      hint: '每 5 秒自动刷新进度'
    }
  }
  if (pending > 0) {
    if (m.backfill_paused) {
      return {
        cls: 'run-banner-paused',
        icon: '⏸️',
        text: `队列中有 ${pending} 篇任务（历史补跑当前已暂停）`,
        hint: '可在「⚙️ 调度与补跑」恢复'
      }
    }
    return {
      cls: 'run-banner-queued',
      icon: '⏳',
      text: `AI 队列处理中（冷却或等待调度 · 待处理 ${totalQueued} 篇）`,
      hint: '每 5 秒自动刷新进度'
    }
  }
  if (pPending > 0) {
    if (pm?.photo_backfill_paused && (pm.child_manual_active + pm.auto_diary_active) === 0) {
      return {
        cls: 'run-banner-paused',
        icon: '⏸️',
        text: `看图队列中有 ${pPending} 条任务（管理员看图批跑已暂停）`,
        hint: '可在「⚙️ 调度与补跑」恢复'
      }
    }
    return {
      cls: 'run-banner-queued',
      icon: '⏳',
      text: `看图互动队列处理中（待处理 ${pPending} 条 · 手动 ${pm?.child_manual_active || 0} / 自动 ${pm?.auto_diary_active || 0} / 批跑 ${pm?.admin_backfill_active || 0}）`,
      hint: '每 5 秒自动刷新进度'
    }
  }
  if (sleeping > 0 || pSleeping > 0) {
    return {
      cls: 'run-banner-sleep',
      icon: '💤',
      text: `队列休眠等待中（日记 ${sleeping} 篇 · 看图 ${pSleeping} 条，待内网主机在线后自动续跑）`,
      hint: ''
    }
  }
  return {
    cls: 'run-banner-idle',
    icon: '✅',
    text: '当前空闲，暂无待分析任务',
    hint: ''
  }
})

const finalizedStatusBadge = computed(() => {
  const m = props.metrics
  if (!m) return null
  if (m.queue_running > 0) {
    return { label: '⚡ 正在分析', cls: 'idx-running' }
  }
  if (m.in_queue_diary_count > 0 && m.backfill_paused) {
    return { label: '⏸️ 已暂停', cls: 'idx-pending' }
  }
  if (m.queue_pending > 0) {
    return { label: '⏳ 排队处理中', cls: 'idx-running' }
  }
  if (m.queue_sleeping > 0) {
    return { label: '💤 等待主机开机', cls: 'idx-pending' }
  }
  const remaining = Math.max(0, m.enabled_child_diary_count - m.finalized_diary_count)
  if (m.enabled_child_diary_count > 0 && remaining === 0) {
    return { label: '✅ 全部已定稿', cls: 'idx-done' }
  }
  return { label: `还有 ${remaining} 篇未分析`, cls: 'idx-pending' }
})

const hostStatusInfo = computed(() => {
  const m = props.metrics
  if (!m) return { label: '探测中...', cls: 'status-idle', detail: '' }
  if (m.host_online && m.host_loaded) {
    return {
      label: '在线就绪',
      cls: 'status-ok',
      detail: m.host_model ? `模型 ${m.host_model}` : '内网节点响应正常'
    }
  }
  if (m.host_online && !m.host_loaded) {
    return {
      label: '模型加载中',
      cls: 'status-warn',
      detail: '重启加载约需 90~110 秒，任务自动休眠等待'
    }
  }
  if (m.host_error === '未配置服务地址') {
    return {
      label: '尚未配置',
      cls: 'status-warn',
      detail: '请先在「🔌 连接与密钥」填写接口地址与模型名称'
    }
  }
  return {
    label: '离线休眠',
    cls: 'status-off',
    detail: m.host_error || '内网主机未开机，任务将安静等待恢复'
  }
})

function formatDuration(ms: number): string {
  if (!ms || ms <= 0) return '0 ms'
  if (ms >= 1000) return `${(ms / 1000).toFixed(1)} s`
  return `${ms} ms`
}

const errorEntries = computed(() => {
  const counts = props.metrics?.error_category_counts || {}
  return Object.entries(counts)
    .filter(([, cnt]) => cnt > 0)
    .map(([key, cnt]) => ({ key, label: ERROR_LABELS[key] || key, count: cnt }))
})

// 纯 SVG 近期耗时趋势图（宽度 600，高度 150）
const CHART_W = 600
const CHART_H = 150
const PAD_L = 44
const PAD_R = 16
const PAD_T = 16
const PAD_B = 26

const chartData = computed(() => {
  const pts = props.metrics?.recent_durations || []
  if (pts.length === 0) return null
  const maxVal = Math.max(1000, ...pts.map((p) => p.duration_ms))
  const plotW = CHART_W - PAD_L - PAD_R
  const plotH = CHART_H - PAD_T - PAD_B
  const stepX = pts.length > 1 ? plotW / (pts.length - 1) : 0
  const nodes = pts.map((p, idx) => {
    const x = pts.length > 1 ? PAD_L + stepX * idx : PAD_L + plotW / 2
    const y = PAD_T + plotH - (p.duration_ms / maxVal) * plotH
    const kind =
      p.task_type === 'material_search'
        ? '素材检索'
        : p.task_type === 'photo_play'
          ? '看图互动'
          : '日记分析'
    const state =
      p.error_category === 'truncated_json'
        ? 'JSON输出截断'
        : p.is_truncated
          ? '思考耗尽截断'
          : p.success
            ? '成功'
            : '失败'
    return {
      x: Math.round(x * 10) / 10,
      y: Math.round(y * 10) / 10,
      raw: p,
      tooltip: `${p.created_at} · ${kind} · ${formatDuration(p.duration_ms)} (${state})`
    }
  })
  const polyline = nodes.map((n) => `${n.x},${n.y}`).join(' ')
  const area = `${nodes[0].x},${PAD_T + plotH} ${polyline} ${nodes[nodes.length - 1].x},${PAD_T + plotH}`
  return {
    maxLabel: formatDuration(maxVal),
    midLabel: formatDuration(Math.round(maxVal / 2)),
    baseY: PAD_T + plotH,
    midY: PAD_T + plotH / 2,
    topY: PAD_T,
    nodes,
    polyline,
    area
  }
})
</script>

<template>
  <section class="card ops-card">
    <div class="ops-head">
      <div>
        <div class="card-title" style="margin-bottom: 4px;">📊 脱敏运维简易看板</div>
        <p class="ops-sub">
          仅聚合分析篇数、耗时、Token、主机健康度与阅读统计，严守零日记正文与零建议内容泄露红线。
        </p>
      </div>
      <div class="ops-head-right">
        <span class="host-pill" :class="hostStatusInfo.cls" :title="hostStatusInfo.detail">
          <span class="host-dot"></span>
          <span>{{ hostStatusInfo.label }}</span>
        </span>
        <button type="button" class="btn btn-outline-purple btn-sm" :disabled="loading" @click="emit('refresh')">
          <span :class="{ spinning: loading }">🔄</span> 刷新看板
        </button>
      </div>
    </div>

    <div v-if="!metrics" class="ops-loading">正在读取脱敏运维指标...</div>

    <template v-else>
      <div v-if="hostStatusInfo.detail" class="host-detail-line">{{ hostStatusInfo.detail }}</div>

      <div v-if="activeRunBanner" class="run-banner" :class="activeRunBanner.cls">
        <div class="run-banner-left">
          <span v-if="activeRunBanner.cls === 'run-banner-active'" class="run-pulse-dot"></span>
          <span v-else>{{ activeRunBanner.icon }}</span>
          <strong>{{ activeRunBanner.text }}</strong>
        </div>
        <span v-if="activeRunBanner.hint" class="run-banner-hint">{{ activeRunBanner.hint }}</span>
      </div>

      <div v-if="metrics.truncated_alert_count > 0" class="trunc-alert">
        ⚠️ 当前有 <strong>{{ metrics.truncated_alert_count }}</strong> 篇未解决任务触及 <code>max_tokens</code> 输出截断告警（思考耗尽或 JSON 未闭合），建议核查模型模板的 JSON 输出约束（推荐启用严格 <code>json_schema</code>）、思考强度或 <code>max_tokens</code> 预算。
      </div>

      <div
        v-if="((metrics.recent_1h_truncated_count || 0) + (metrics.recent_1h_timeout_count || 0)) >= 3"
        class="trunc-alert retry-wave-alert"
      >
        🟡 近 1 小时检测到隐性波动：截断 <strong>{{ metrics.recent_1h_truncated_count || 0 }}</strong> 次 · 超时 <strong>{{ metrics.recent_1h_timeout_count || 0 }}</strong> 次（近 24 小时共 {{ metrics.recent_24h_retry_error_count || 0 }} 次，含自动重试已恢复任务），建议展开下方模板统计排查。
      </div>

      <div class="kpi-grid">
        <div class="kpi-box">
          <div class="kpi-head-row">
            <div class="kpi-label">已分析定稿</div>
            <span v-if="finalizedStatusBadge" class="idx-badge" :class="finalizedStatusBadge.cls">{{ finalizedStatusBadge.label }}</span>
          </div>
          <div class="kpi-value-row">
            <div class="kpi-value">{{ metrics.finalized_diary_count }} <small>/ {{ metrics.enabled_child_diary_count }} 篇</small></div>
            <span class="kpi-value-sub">其中再次分析过 <strong>{{ metrics.reanalyzed_diary_count }}</strong> 篇</span>
          </div>
          <div class="kpi-foot">近 7/30 天日均 {{ metrics.daily_avg_7d }} / {{ metrics.daily_avg_30d }}</div>
        </div>

        <div class="kpi-box">
          <div class="kpi-label">单篇耗时监控</div>
          <div class="kpi-value">{{ formatDuration(metrics.avg_duration_ms) }}</div>
          <div class="kpi-foot">P95 耗时 <strong>{{ formatDuration(metrics.p95_duration_ms) }}</strong> · 成功率 {{ metrics.request_success_rate }}%</div>
        </div>

        <div class="kpi-box" :class="{ 'kpi-box-running': metrics.queue_running > 0 }">
          <div class="kpi-label">
            <span v-if="metrics.queue_running > 0" class="run-pulse-dot inline-dot"></span>
            运行队列
          </div>
          <div class="kpi-value">{{ metrics.in_queue_diary_count }} <small>篇待完成</small></div>
          <div class="kpi-foot">
            分析中 {{ metrics.queue_running }} · 排队中 {{ metrics.queue_pending }} · 休眠等待 {{ metrics.queue_sleeping }} · 失败 {{ metrics.queue_failed }}
          </div>
        </div>

        <div class="kpi-box">
          <div class="kpi-label">孩子阅读与找素材</div>
          <div class="kpi-value">{{ metrics.read_rate }}<small>% 已读</small></div>
          <div class="kpi-foot">
            已看建议 {{ metrics.read_feedback_count }}/{{ metrics.total_feedback_count }} 篇 · 素材淘金 {{ metrics.material_search_count }} 次（近7天 {{ metrics.material_search_7d_count }} 次）
          </div>
          <div class="kpi-foot">
            看图互动 {{ metrics.photo_play_count || 0 }} 次（近7天 {{ metrics.photo_play_7d_count || 0 }} 次） · 暖心回信 {{ metrics.comfort_letter_count || 0 }} 篇
          </div>
        </div>
      </div>

      <div class="meta-strip">
        <span class="meta-chip">平均输入 <strong>{{ metrics.avg_prompt_tokens }}</strong> tok</span>
        <span class="meta-chip">平均输出 <strong>{{ metrics.avg_completion_tokens }}</strong> tok</span>
        <span class="meta-chip">平均思考 <strong>{{ metrics.avg_reasoning_tokens }}</strong> tok</span>
        <span class="meta-chip">累计离线休眠 <strong>{{ metrics.offline_sleep_count }}</strong> 次</span>
        <span v-if="(metrics.photo_diary_count || 0) > 0" class="meta-chip">
          带图已分析 <strong>{{ metrics.photo_analyzed_diary_count || 0 }} / {{ metrics.photo_diary_count }}</strong> 篇
        </span>
        <span v-if="metrics.photo_play_metrics && metrics.photo_play_metrics.total_slot_count > 0" class="meta-chip">
          图×花样 <strong>{{ metrics.photo_play_metrics.cached_slot_count }} / {{ metrics.photo_play_metrics.total_slot_count }}</strong>（{{ metrics.photo_play_metrics.coverage_rate }}%）
        </span>
        <span
          v-for="err in errorEntries"
          :key="err.key"
          class="meta-chip meta-chip-err"
          title="仅统计当前仍处于失败状态的未解决任务，自动重试或补跑成功后自动清零"
        >
          未解决·{{ err.label }} {{ err.count }}
        </span>
      </div>

      <div class="chart-panel">
        <div class="chart-title">最近 10 次推理耗时趋势</div>
        <div v-if="!chartData" class="chart-empty">暂无推理记录，启用白名单并完成首篇分析后将在此展示耗时曲线。</div>
        <svg v-else :viewBox="`0 0 ${CHART_W} ${CHART_H}`" class="trend-svg" preserveAspectRatio="xMidYMid meet">
          <line :x1="PAD_L" :y1="chartData.topY" :x2="CHART_W - PAD_R" :y2="chartData.topY" class="grid-line" />
          <line :x1="PAD_L" :y1="chartData.midY" :x2="CHART_W - PAD_R" :y2="chartData.midY" class="grid-line" />
          <line :x1="PAD_L" :y1="chartData.baseY" :x2="CHART_W - PAD_R" :y2="chartData.baseY" class="axis-line" />
          <text :x="PAD_L - 6" :y="chartData.topY + 4" text-anchor="end" class="axis-text">{{ chartData.maxLabel }}</text>
          <text :x="PAD_L - 6" :y="chartData.midY + 4" text-anchor="end" class="axis-text">{{ chartData.midLabel }}</text>
          <text :x="PAD_L - 6" :y="chartData.baseY + 4" text-anchor="end" class="axis-text">0</text>
          <polygon v-if="chartData.nodes.length > 1" :points="chartData.area" class="trend-area" />
          <polyline v-if="chartData.nodes.length > 1" :points="chartData.polyline" class="trend-line" fill="none" />
          <g v-for="(n, idx) in chartData.nodes" :key="idx">
            <circle :cx="n.x" :cy="n.y" r="4.5" :class="n.raw.success ? 'dot-ok' : 'dot-fail'">
              <title>{{ n.tooltip }}</title>
            </circle>
            <text
              v-if="chartData.nodes.length <= 6 || idx === 0 || idx === chartData.nodes.length - 1 || idx === Math.floor(chartData.nodes.length / 2)"
              :x="n.x"
              :y="CHART_H - 6"
              text-anchor="middle"
              class="axis-text"
            >
              {{ n.raw.created_at.slice(6) }}
            </text>
          </g>
        </svg>
      </div>

      <AiTemplateHealthTable :items="metrics.template_health_7d || []" />
    </template>
  </section>
</template>

<style scoped>
.ops-card { width: 100%; border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 14px; }
.ops-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.ops-head-right { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.ops-sub { margin: 0; font-size: 0.82rem; color: var(--text-muted); line-height: 1.5; }
.ops-loading { padding: 18px 0; color: var(--text-muted); font-size: 0.88rem; }
.host-pill { display: inline-flex; align-items: center; gap: 6px; padding: 4px 11px; border-radius: 999px; font-size: 0.78rem; font-weight: 700; border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-main); }
.host-dot { width: 8px; height: 8px; border-radius: 50%; background: currentColor; }
.host-pill.status-ok { color: #10b981; border-color: rgba(16, 185, 129, 0.35); background: rgba(16, 185, 129, 0.1); }
.host-pill.status-warn { color: #f59e0b; border-color: rgba(245, 158, 11, 0.35); background: rgba(245, 158, 11, 0.1); }
.host-pill.status-off { color: #ef4444; border-color: rgba(239, 68, 68, 0.35); background: rgba(239, 68, 68, 0.1); }
.host-detail-line { font-size: 0.78rem; color: var(--text-muted); margin-top: -6px; }
.run-banner { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; padding: 10px 14px; border-radius: 10px; font-size: 0.83rem; border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-main); }
.run-banner-left { display: inline-flex; align-items: center; gap: 8px; }
.run-banner-hint { font-size: 0.74rem; color: var(--text-muted); }
.run-banner-active { border-color: rgba(99, 102, 241, 0.45); background: rgba(99, 102, 241, 0.1); color: var(--text-main); }
.run-banner-queued { border-color: rgba(59, 130, 246, 0.4); background: rgba(59, 130, 246, 0.08); }
.run-banner-paused { border-color: rgba(245, 158, 11, 0.4); background: rgba(245, 158, 11, 0.09); }
.run-banner-sleep { border-color: rgba(148, 163, 184, 0.35); background: rgba(148, 163, 184, 0.08); color: var(--text-muted); }
.run-banner-idle { border-color: rgba(16, 185, 129, 0.3); background: rgba(16, 185, 129, 0.06); color: var(--text-muted); }
.run-pulse-dot { width: 9px; height: 9px; border-radius: 50%; background: #6366f1; box-shadow: 0 0 0 0 rgba(99, 102, 241, 0.55); animation: runPulse 1.6s ease-out infinite; flex-shrink: 0; }
.inline-dot { display: inline-block; margin-right: 6px; vertical-align: middle; }
@keyframes runPulse { 0% { box-shadow: 0 0 0 0 rgba(99, 102, 241, 0.55); } 70% { box-shadow: 0 0 0 7px rgba(99, 102, 241, 0); } 100% { box-shadow: 0 0 0 0 rgba(99, 102, 241, 0); } }
.kpi-box-running { border-color: rgba(99, 102, 241, 0.5); background: rgba(99, 102, 241, 0.06); }
.kpi-head-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.kpi-value-row { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; flex-wrap: wrap; }
.kpi-value-sub { font-size: 0.74rem; color: var(--text-muted); white-space: nowrap; }
.kpi-value-sub strong { color: var(--text-main); font-weight: 700; }
.idx-badge { display: inline-flex; padding: 1px 7px; border-radius: 999px; font-weight: 700; font-size: 0.7rem; flex-shrink: 0; }
.idx-done { color: #10b981; background: rgba(16, 185, 129, 0.12); }
.idx-running { color: #6366f1; background: rgba(99, 102, 241, 0.14); }
.idx-pending { color: #f59e0b; background: rgba(245, 158, 11, 0.14); }
.trunc-alert { font-size: 0.82rem; line-height: 1.5; padding: 10px 14px; border-radius: 10px; border: 1px solid rgba(245, 158, 11, 0.4); background: rgba(245, 158, 11, 0.1); color: var(--text-main); }
.retry-wave-alert { border-color: rgba(234, 179, 8, 0.45); background: rgba(234, 179, 8, 0.1); }
.kpi-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; }
.kpi-box { border: 1px solid var(--card-border); background: var(--surface-subtle); border-radius: 12px; padding: 13px 14px; display: flex; flex-direction: column; gap: 6px; min-width: 0; }
.kpi-label { font-size: 0.76rem; color: var(--text-muted); font-weight: 700; }
.kpi-value { font-size: 1.35rem; font-weight: 800; color: var(--text-main); line-height: 1.2; }
.kpi-value small { font-size: 0.78rem; font-weight: 600; color: var(--text-muted); }
.kpi-foot { font-size: 0.74rem; color: var(--text-muted); line-height: 1.4; }
.meta-strip { display: flex; flex-wrap: wrap; gap: 8px; }
.meta-chip { font-size: 0.76rem; color: var(--text-muted); padding: 4px 10px; border-radius: 999px; background: var(--surface-subtle); border: 1px solid var(--card-border); }
.meta-chip strong { color: var(--text-main); }
.meta-chip-err { color: #ef4444; border-color: rgba(239, 68, 68, 0.35); background: rgba(239, 68, 68, 0.08); }
.chart-panel { border: 1px solid var(--card-border); border-radius: 12px; padding: 12px 14px; background: var(--surface-elevated); }
.chart-title { font-size: 0.8rem; font-weight: 700; color: var(--text-muted); margin-bottom: 6px; }
.chart-empty { font-size: 0.82rem; color: var(--text-muted); padding: 18px 0; text-align: center; }
.trend-svg { width: 100%; height: 150px; display: block; }
.grid-line { stroke: var(--chart-grid, rgba(148, 163, 184, 0.25)); stroke-dasharray: 4 4; stroke-width: 1; }
.axis-line { stroke: var(--card-border); stroke-width: 1.2; }
.axis-text { fill: var(--text-muted); font-size: 10.5px; }
.trend-line { stroke: var(--primary); stroke-width: 2.2; stroke-linejoin: round; stroke-linecap: round; }
.trend-area { fill: var(--accent-soft, rgba(99, 102, 241, 0.14)); }
.dot-ok { fill: var(--primary); stroke: var(--surface-elevated); stroke-width: 1.5; cursor: pointer; }
.dot-fail { fill: #ef4444; stroke: var(--surface-elevated); stroke-width: 1.5; cursor: pointer; }
.btn-sm { padding: 6px 12px; font-size: 0.8rem; }
.spinning { display: inline-block; animation: spin 1s linear infinite; }
@keyframes spin { 100% { transform: rotate(360deg); } }
@media (max-width: 1040px) { .kpi-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
@media (max-width: 560px) { .kpi-grid { grid-template-columns: 1fr; } }
</style>

