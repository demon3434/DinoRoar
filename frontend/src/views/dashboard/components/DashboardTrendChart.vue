<script setup lang="ts">
import { ref, computed, onMounted, onUnmounted } from 'vue'
import type { DashboardChildCard, DashboardPeriodTrend, DashboardTrendPeriod } from '@/api/dashboard'
import { buildTrendChartMetrics } from '../trendChartUtils'
import DashboardTrendSummaryStrip from './DashboardTrendSummaryStrip.vue'

const props = defineProps<{
  trend: DashboardPeriodTrend
  childrenList: DashboardChildCard[]
  selectedPeriod: DashboardTrendPeriod
  selectedUserId: number | null
  loading?: boolean
}>()

const emit = defineEmits<{
  (e: 'change-period', period: DashboardTrendPeriod): void
  (e: 'change-user', userId: number | null): void
}>()

const periodTabs: { key: DashboardTrendPeriod; label: string }[] = [
  { key: 'week', label: '本周' },
  { key: 'month', label: '本月' },
  { key: 'last_month', label: '上月' },
  { key: 'year', label: '本年' }
]

const stageRef = ref<HTMLElement | null>(null)
const stageWidth = ref(640)
const hoverIndex = ref<number | null>(null)
let resizeObserver: ResizeObserver | null = null

const metrics = computed(() =>
  buildTrendChartMetrics(props.trend?.points || [], stageWidth.value, 240)
)

const hasAnyActivity = computed(() =>
  (props.trend?.points || []).some(
    (p) => p.diary_count > 0 || p.energy_gained > 0 || p.energy_spent > 0 || p.checkin_count > 0
  )
)

const hoveredCoord = computed(() => {
  if (hoverIndex.value === null) return null
  return metrics.value.coords[hoverIndex.value] || null
})

const tooltipStyle = computed(() => {
  const hovered = hoveredCoord.value
  if (!hovered) return {}
  const ratio = hovered.x / metrics.value.svgW
  if (ratio > 0.65) {
    return { right: `${Math.max(4, Math.round((1 - ratio) * 100 + 2))}%` }
  }
  return { left: `${Math.max(4, Math.round(ratio * 100 + 2))}%` }
})

function onSelectChild(e: Event) {
  const val = (e.target as HTMLSelectElement).value
  hoverIndex.value = null
  emit('change-user', val === '' ? null : Number(val))
}

function onSelectPeriod(key: DashboardTrendPeriod) {
  hoverIndex.value = null
  emit('change-period', key)
}

onMounted(() => {
  if (stageRef.value) {
    stageWidth.value = Math.max(320, Math.round(stageRef.value.clientWidth || 640))
    if (typeof ResizeObserver !== 'undefined') {
      resizeObserver = new ResizeObserver((entries) => {
        for (const entry of entries) {
          const w = Math.round(entry.contentRect.width)
          if (w >= 280) stageWidth.value = w
        }
      })
      resizeObserver.observe(stageRef.value)
    }
  }
})

onUnmounted(() => {
  if (resizeObserver) {
    resizeObserver.disconnect()
    resizeObserver = null
  }
})
</script>

<template>
  <section class="dash-card">
    <div class="dash-card-header">
      <div>
        <h3 class="dash-card-title">📈 成长与能量统计</h3>
        <p class="dash-card-sub">
          📅 周期范围：{{ trend.date_range_str }} · 仅展示脱敏数量统计
        </p>
      </div>

      <div class="trend-controls">
        <select
          class="child-select"
          :value="selectedUserId === null ? '' : String(selectedUserId)"
          aria-label="筛选孩子账号"
          @change="onSelectChild"
        >
          <option value="">全部孩子</option>
          <option v-for="c in childrenList" :key="c.id" :value="String(c.id)">
            {{ c.nickname || c.username }}
          </option>
        </select>

        <div class="range-switch">
          <button
            v-for="tab in periodTabs"
            :key="tab.key"
            type="button"
            class="range-btn"
            :class="{ active: selectedPeriod === tab.key }"
            @click="onSelectPeriod(tab.key)"
          >
            {{ tab.label }}
          </button>
        </div>
      </div>
    </div>

    <DashboardTrendSummaryStrip :totals="trend.totals" :granularity="trend.granularity" />

    <div class="legend-row">
      <span class="legend-item"><i class="legend-dot primary" /> 日记篇数（左轴）</span>
      <span class="legend-item"><i class="legend-dot energy" /> 发放蛋能量（右轴 ⚡）</span>
    </div>

    <div ref="stageRef" class="chart-stage" @mouseleave="hoverIndex = null">
      <svg
        :viewBox="`0 0 ${metrics.svgW} ${metrics.svgH}`"
        :width="metrics.svgW"
        :height="metrics.svgH"
        class="trend-svg"
      >
        <defs>
          <linearGradient id="dashEnergyGrad" x1="0" y1="0" x2="0" y2="1">
            <stop offset="0%" stop-color="var(--accent-sunny)" stop-opacity="0.28" />
            <stop offset="100%" stop-color="var(--accent-sunny)" stop-opacity="0.02" />
          </linearGradient>
        </defs>

        <!-- 背景水平参考线与左右双 Y 轴刻度 -->
        <g v-for="idx in metrics.yTicks + 1" :key="`y-row-${idx}`">
          <line
            :x1="metrics.padL"
            :x2="metrics.svgW - metrics.padR"
            :y1="metrics.padT + (metrics.plotH / metrics.yTicks) * (idx - 1)"
            :y2="metrics.padT + (metrics.plotH / metrics.yTicks) * (idx - 1)"
            :stroke="idx === metrics.yTicks + 1 ? 'var(--card-border)' : 'var(--chart-grid)'"
            :stroke-dasharray="idx === metrics.yTicks + 1 ? undefined : '4 4'"
          />
          <text
            :x="metrics.padL - 8"
            :y="metrics.padT + (metrics.plotH / metrics.yTicks) * (idx - 1) + 4"
            text-anchor="end"
            class="axis-label"
          >
            {{ metrics.leftLabels[idx - 1] }}
          </text>
          <text
            :x="metrics.svgW - metrics.padR + 8"
            :y="metrics.padT + (metrics.plotH / metrics.yTicks) * (idx - 1) + 4"
            text-anchor="start"
            class="axis-label energy-axis"
          >
            {{ metrics.rightLabels[idx - 1] }}
          </text>
        </g>

        <!-- 能量渐变面积 -->
        <path v-if="metrics.areaPath" :d="metrics.areaPath" fill="url(#dashEnergyGrad)" />

        <!-- 日记柱状条（0 值不绘制，杜绝刺穿基线） -->
        <template v-for="(c, idx) in metrics.coords" :key="`bar-${c.point.key}`">
          <rect
            v-if="c.barH > 0"
            :x="c.barX"
            :y="c.barY"
            :width="c.barW"
            :height="c.barH"
            rx="4"
            :fill="hoverIndex === idx ? 'var(--primary)' : 'var(--accent-border)'"
            style="transition: fill 0.15s;"
          />
        </template>

        <!-- 悬停竖向参考线 -->
        <line
          v-if="hoveredCoord"
          :x1="hoveredCoord.x"
          :x2="hoveredCoord.x"
          :y1="metrics.padT"
          :y2="metrics.padT + metrics.plotH"
          stroke="var(--primary)"
          stroke-opacity="0.55"
          stroke-dasharray="3 3"
        />

        <path
          v-if="metrics.linePath"
          :d="metrics.linePath"
          fill="none"
          stroke="var(--accent-sunny)"
          stroke-width="2.5"
          stroke-linecap="round"
          stroke-linejoin="round"
        />

        <!-- 节点圆点、X 轴自适应标签与隐形交互热区 -->
        <g v-for="(c, idx) in metrics.coords" :key="`pt-${c.point.key}`">
          <circle
            :cx="c.x"
            :cy="c.lineY"
            :r="hoverIndex === idx ? 5 : 3.2"
            fill="var(--accent-sunny)"
            stroke="var(--surface-solid, var(--surface-elevated))"
            stroke-width="1.5"
          />
          <text
            v-if="c.showLabel"
            :x="c.x"
            :y="metrics.svgH - 10"
            text-anchor="middle"
            class="axis-label"
          >
            {{ c.point.label }}
          </text>
          <rect
            :x="c.x - (metrics.plotW / metrics.coords.length) / 2"
            :y="metrics.padT"
            :width="metrics.plotW / metrics.coords.length"
            :height="metrics.plotH"
            fill="transparent"
            style="cursor: pointer;"
            @mouseenter="hoverIndex = idx"
          />
        </g>
      </svg>

      <div v-if="hoveredCoord" class="chart-tooltip" :style="tooltipStyle">
        <div class="tip-date">{{ hoveredCoord.point.key }}</div>
        <div class="tip-row">📝 日记：<strong>{{ hoveredCoord.point.diary_count }} 篇</strong></div>
        <div class="tip-row">⚡ 发放：<strong>+{{ hoveredCoord.point.energy_gained }}</strong></div>
        <div class="tip-row">🛍️ 消耗：<strong>-{{ hoveredCoord.point.energy_spent }}</strong></div>
        <div class="tip-row">🥚 签到：<strong>{{ hoveredCoord.point.checkin_count }} 人次</strong></div>
      </div>

      <div v-if="loading" class="loading-overlay">⏳ 统计刷新中...</div>
      <div v-else-if="!hasAnyActivity" class="empty-overlay">
        当前周期暂无日记、签到与能量动态 🦖
      </div>
    </div>
  </section>
</template>

<style scoped>
.dash-card {
  background: var(--card-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-lg);
  padding: 18px 20px;
  box-shadow: var(--card-shadow);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
}

.dash-card-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
}

.dash-card-title {
  font-size: 1.02rem;
  font-weight: 800;
  color: var(--text-main);
  margin: 0;
}

.dash-card-sub {
  font-size: 0.76rem;
  color: var(--text-muted);
  margin-top: 3px;
}

.trend-controls {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.child-select {
  height: 32px;
  padding: 0 10px;
  border-radius: 9px;
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  color: var(--text-main);
  font-size: 0.76rem;
  font-weight: 700;
  outline: none;
  cursor: pointer;
}

.range-switch {
  display: inline-flex;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  border-radius: 10px;
  padding: 3px;
  gap: 3px;
}

.range-btn {
  border: none;
  background: transparent;
  color: var(--text-muted);
  font-size: 0.75rem;
  font-weight: 700;
  padding: 4px 10px;
  border-radius: 7px;
  cursor: pointer;
  transition: all 0.18s;
}

.range-btn.active {
  background: var(--primary);
  color: #ffffff;
}

.legend-row {
  display: flex;
  gap: 18px;
  margin-top: 12px;
  margin-bottom: 4px;
  font-size: 0.74rem;
  color: var(--text-muted);
}

.legend-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.legend-dot {
  width: 10px;
  height: 10px;
  border-radius: 3px;
  display: inline-block;
}

.legend-dot.primary {
  background: var(--primary);
}

.legend-dot.energy {
  background: var(--accent-sunny);
  border-radius: 50%;
}

.chart-stage {
  position: relative;
  width: 100%;
  height: 240px;
}

.trend-svg {
  width: 100%;
  height: 100%;
  display: block;
}

.axis-label {
  fill: var(--text-muted);
  font-size: 10.5px;
  font-weight: 600;
}

.energy-axis {
  fill: var(--accent-sunny);
}

.chart-tooltip {
  position: absolute;
  top: 8px;
  pointer-events: none;
  background: var(--surface-solid, var(--surface-elevated));
  border: 1px solid var(--accent-border);
  border-radius: 10px;
  padding: 8px 12px;
  box-shadow: var(--card-shadow);
  font-size: 0.75rem;
  color: var(--text-main);
  z-index: 10;
  min-width: 138px;
}

.tip-date {
  font-weight: 800;
  color: var(--primary);
  margin-bottom: 4px;
}

.tip-row {
  line-height: 1.5;
  color: var(--text-muted);
}

.tip-row strong {
  color: var(--text-main);
}

.empty-overlay,
.loading-overlay {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 0.84rem;
  color: var(--text-muted);
  pointer-events: none;
}

.loading-overlay {
  background: color-mix(in srgb, var(--card-bg) 55%, transparent);
  font-weight: 700;
}
</style>
