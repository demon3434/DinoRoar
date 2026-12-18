<script setup lang="ts">
import type { DashboardBoostItem } from '@/api/dashboard'

defineProps<{
  items: DashboardBoostItem[]
  activeCount: number
  upcomingCount: number
}>()

const emit = defineEmits<{
  (e: 'navigate', path: string): void
}>()

function formatCountdown(isoTime: string, prefix: string, fallback: string): string {
  const target = new Date(isoTime).getTime()
  if (Number.isNaN(target)) return fallback
  const diffMs = target - Date.now()
  if (diffMs <= 0) return fallback
  const totalMins = Math.floor(diffMs / 60000)
  const days = Math.floor(totalMins / 1440)
  const hours = Math.floor((totalMins % 1440) / 60)
  const mins = totalMins % 60
  if (days > 0) return `${prefix} ${days} 天 ${hours} 小时`
  if (hours > 0) return `${prefix} ${hours} 小时 ${mins} 分`
  return `${prefix} ${Math.max(1, mins)} 分钟`
}

function getBoostCountdown(item: DashboardBoostItem): string {
  return item.status === 'active'
    ? formatCountdown(item.end_time, '剩', '即将到期')
    : formatCountdown(item.start_time, '距开始', '即将开始')
}
</script>

<template>
  <section class="dash-card">
    <div class="dash-card-header">
      <div>
        <h3 class="dash-card-title">⚡ 蛋能量加倍活动</h3>
        <p class="dash-card-sub">
          进行中 {{ activeCount }} 场 · 待开始 {{ upcomingCount }} 场
        </p>
      </div>
      <button type="button" class="link-btn" @click="emit('navigate', '/admin/energy-boosts')">
        管理活动 →
      </button>
    </div>

    <div class="boost-mini-list">
      <button
        v-if="items.length === 0"
        type="button"
        class="boost-empty-btn"
        @click="emit('navigate', '/admin/energy-boosts')"
      >
        暂无生效或待开始加倍活动，点击前往创建 →
      </button>
      <div
        v-for="b in items"
        :key="b.id"
        class="boost-mini-item"
        @click="emit('navigate', '/admin/energy-boosts')"
      >
        <div class="boost-mini-top">
          <div style="display: flex; align-items: center; gap: 6px; min-width: 0;">
            <span class="boost-mult-tag">{{ b.multiplier }}×</span>
            <span class="boost-name">{{ b.name }}</span>
          </div>
          <div class="boost-badges">
            <span class="boost-countdown">{{ getBoostCountdown(b) }}</span>
            <span class="boost-status" :class="b.status">
              {{ b.status === 'active' ? '进行中' : '即将开始' }}
            </span>
          </div>
        </div>
        <div class="boost-rule">{{ b.highlight_text }}</div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.dash-card { background: var(--card-bg); border: 1px solid var(--card-border); border-radius: var(--radius-lg); padding: 18px 20px; box-shadow: var(--card-shadow); backdrop-filter: blur(16px); }
.dash-card-header { display: flex; justify-content: space-between; align-items: flex-start; gap: 10px; margin-bottom: 12px; }
.dash-card-title { font-size: 0.98rem; font-weight: 800; color: var(--text-main); margin: 0; }
.dash-card-sub { font-size: 0.72rem; color: var(--text-muted); margin: 3px 0 0; }
.link-btn { border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--primary); font-size: 0.74rem; font-weight: 700; padding: 4px 10px; border-radius: 8px; cursor: pointer; white-space: nowrap; }
.link-btn:hover { background: var(--accent-soft); border-color: var(--accent-border); }
.boost-mini-list { display: flex; flex-direction: column; gap: 7px; }
.boost-empty-btn { width: 100%; font-size: 0.76rem; color: var(--text-muted); text-align: center; padding: 12px; border-radius: 10px; background: var(--surface-subtle); border: 1px dashed var(--card-border); cursor: pointer; }
.boost-empty-btn:hover { border-color: var(--accent-border); color: var(--primary); }
.boost-mini-item { padding: 9px 11px; border-radius: 10px; background: var(--surface-subtle); border: 1px solid var(--card-border); cursor: pointer; transition: border-color 0.2s; }
.boost-mini-item:hover { border-color: rgba(245, 158, 11, 0.55); }
.boost-mini-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.boost-mult-tag { font-size: 0.68rem; font-weight: 800; padding: 1px 6px; border-radius: 999px; color: #fff; background: linear-gradient(135deg, #f59e0b, #ea580c); flex-shrink: 0; }
.boost-name { font-size: 0.82rem; font-weight: 700; color: var(--text-main); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.boost-badges { display: inline-flex; align-items: center; gap: 5px; flex-shrink: 0; }
.boost-countdown { font-size: 0.68rem; font-weight: 700; color: var(--accent-sunny); }
.boost-status { font-size: 0.68rem; font-weight: 800; padding: 2px 7px; border-radius: 999px; }
.boost-status.active { color: var(--dino-green); background: color-mix(in srgb, var(--dino-green) 14%, transparent); }
.boost-status.upcoming { color: var(--accent-cloudy); background: color-mix(in srgb, var(--accent-cloudy) 14%, transparent); }
.boost-rule { font-size: 0.74rem; color: var(--text-muted); margin-top: 3px; }
</style>

