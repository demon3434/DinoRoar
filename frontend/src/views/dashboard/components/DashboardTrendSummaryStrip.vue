<script setup lang="ts">
import { computed } from 'vue'
import type { DashboardTrendTotals } from '@/api/dashboard'
import { formatDiffSummary } from '../trendChartUtils'

const props = defineProps<{
  totals: DashboardTrendTotals
  granularity: string
}>()

const diaryDiff = computed(() => formatDiffSummary(props.totals?.diary_diff || 0))
const energyDiff = computed(() => formatDiffSummary(props.totals?.energy_gained_diff || 0))
</script>

<template>
  <div class="period-summary-strip">
    <div class="summary-stat">
      <span class="stat-label">📝 日记篇数</span>
      <div class="stat-val-line">
        <strong class="stat-num">{{ totals.diary_count }} 篇</strong>
        <span class="stat-diff" :class="diaryDiff.tone">{{ diaryDiff.text }}</span>
      </div>
    </div>

    <div class="summary-stat">
      <span class="stat-label">⚡ 发放能量</span>
      <div class="stat-val-line">
        <strong class="stat-num earn">+{{ totals.energy_gained }}</strong>
        <span class="stat-diff" :class="energyDiff.tone">{{ energyDiff.text }}</span>
      </div>
    </div>

    <div class="summary-stat">
      <span class="stat-label">🛍️ 消耗能量</span>
      <div class="stat-val-line">
        <strong class="stat-num spend">-{{ totals.energy_spent }}</strong>
        <span class="stat-diff flat">商城兑换合计</span>
      </div>
    </div>

    <div class="summary-stat">
      <span class="stat-label">🥚 签到人次</span>
      <div class="stat-val-line">
        <strong class="stat-num">{{ totals.checkin_count }} 次</strong>
        <span class="stat-diff flat">{{ granularity === 'month' ? '按月统计' : '按日统计' }}</span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.period-summary-strip {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin-top: 14px;
}

@media (max-width: 780px) {
  .period-summary-strip {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.summary-stat {
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  border-radius: 11px;
  padding: 9px 11px;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.stat-label {
  font-size: 0.71rem;
  color: var(--text-muted);
  font-weight: 600;
}

.stat-val-line {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 6px;
  flex-wrap: wrap;
}

.stat-num {
  font-size: 0.96rem;
  font-weight: 800;
  color: var(--text-main);
  font-variant-numeric: tabular-nums;
}

.stat-num.earn {
  color: var(--dino-green);
}

.stat-num.spend {
  color: var(--dino-orange);
}

.stat-diff {
  font-size: 0.68rem;
  font-weight: 700;
}

.stat-diff.up {
  color: var(--dino-green);
}

.stat-diff.down {
  color: var(--dino-red);
}

.stat-diff.flat {
  color: var(--text-muted);
}
</style>

