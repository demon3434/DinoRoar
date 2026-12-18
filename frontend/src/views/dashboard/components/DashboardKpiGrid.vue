<script setup lang="ts">
import { computed } from 'vue'
import type { DashboardSummary } from '@/api/dashboard'

const props = defineProps<{
  summary: DashboardSummary
  firstPendingLockUserId?: number | null
}>()

const emit = defineEmits<{
  (e: 'navigate', path: string): void
}>()

const avgRedeemableEnergy = computed(() => {
  if (!props.summary.active_children || props.summary.active_children <= 0) return 0
  return Math.round(props.summary.redeemable_egg_energy / props.summary.active_children)
})

const pendingLockPath = computed(() =>
  props.firstPendingLockUserId
    ? `/admin/users?highlight_user_id=${props.firstPendingLockUserId}`
    : '/admin/users'
)
</script>

<template>
  <section class="kpi-grid">
    <!-- 1. 手账商城资产（左右双区平等大号加粗 + 独立跳转） -->
    <div class="kpi-card">
      <div class="kpi-head">
        <div class="kpi-head-title-wrap">
          <span class="kpi-icon-badge" style="color: var(--accent-cloudy);">🎨</span>
          <span class="kpi-card-name">手账商城资产</span>
        </div>
        <span class="kpi-tag info">双资产总览</span>
      </div>

      <div class="kpi-split-grid">
        <button
          type="button"
          class="kpi-split-pane"
          title="前往贴纸管理"
          @click="emit('navigate', '/admin/stickers')"
        >
          <span class="pane-label">🦄 贴纸管理 <span class="pane-arrow">→</span></span>
          <div class="pane-value-row">
            <span class="kpi-big-num">{{ summary.sticker_total_count }}</span>
            <span class="kpi-unit">款</span>
          </div>
          <span
            class="pane-foot"
            :title="`已上架 ${summary.sticker_active_count} / 总 ${summary.sticker_total_count} 款 · 启用 ${summary.sticker_active_series_count} / 总 ${summary.sticker_series_count} 系列`"
          >
            已上架 {{ summary.sticker_active_count }} · {{ summary.sticker_active_series_count }}/{{ summary.sticker_series_count }} 系列
          </span>
        </button>

        <button
          type="button"
          class="kpi-split-pane"
          title="前往画布管理"
          @click="emit('navigate', '/admin/canvases')"
        >
          <span class="pane-label">🖼️ 画布管理 <span class="pane-arrow">→</span></span>
          <div class="pane-value-row">
            <span class="kpi-big-num">{{ summary.canvas_set_count }}</span>
            <span class="kpi-unit">套</span>
          </div>
          <span
            class="pane-foot"
            :title="`已上架 ${summary.canvas_active_count} / 总 ${summary.canvas_set_count} 套 · 启用 ${summary.canvas_active_series_count} / 总 ${summary.canvas_series_count} 系列 · 实例 ${summary.canvas_instance_count} 张`"
          >
            已上架 {{ summary.canvas_active_count }} · {{ summary.canvas_active_series_count }}/{{ summary.canvas_series_count }} 系列 · {{ summary.canvas_instance_count }} 张
          </span>
        </button>
      </div>
    </div>

    <!-- 2. 用户与蛋能量池（账号守护 + 活跃孩子可兑换蛋能量总和） -->
    <div class="kpi-card">
      <div class="kpi-head">
        <div class="kpi-head-title-wrap">
          <span class="kpi-icon-badge" style="color: var(--primary);">👦</span>
          <span class="kpi-card-name">用户与蛋能量池</span>
        </div>
        <button
          v-if="summary.pending_lock_reset_count > 0"
          type="button"
          class="kpi-alert-pill"
          title="存在待重置恐龙手势锁的申请，点击定位处理"
          @click="emit('navigate', pendingLockPath)"
        >
          🔑 {{ summary.pending_lock_reset_count }} 待重置锁 →
        </button>
        <span v-else class="kpi-tag">供需水位</span>
      </div>

      <div class="kpi-split-grid">
        <button
          type="button"
          class="kpi-split-pane"
          title="前往账号列表"
          @click="emit('navigate', '/admin/users')"
        >
          <span class="pane-label">孩子账号 <span class="pane-arrow">→</span></span>
          <div class="pane-value-row">
            <span class="kpi-big-num">{{ summary.active_children }}</span>
            <span class="kpi-sub-num">/ {{ summary.total_children }} 活跃</span>
          </div>
          <span class="pane-foot">今日已签 {{ summary.today_checkins }} 人</span>
        </button>

        <button
          type="button"
          class="kpi-split-pane"
          title="前往蛋能量流水账本"
          @click="emit('navigate', '/admin/energy/ledger')"
        >
          <span class="pane-label">可兑蛋能量 <span class="pane-arrow">→</span></span>
          <div class="pane-value-row">
            <span class="kpi-big-num energy-num">{{ summary.redeemable_egg_energy.toLocaleString() }}</span>
            <span class="kpi-unit">⚡</span>
          </div>
          <span class="pane-foot">活跃人均 {{ avgRedeemableEnergy.toLocaleString() }} ⚡</span>
        </button>
      </div>
    </div>

    <!-- 3. 日记与多媒体足迹（纯脱敏统计展示，严禁超链接与可点击态） -->
    <div class="kpi-card kpi-card-static">
      <div class="kpi-head">
        <div class="kpi-head-title-wrap">
          <span class="kpi-icon-badge" style="color: var(--dino-green);">📝</span>
          <span class="kpi-card-name">日记与多媒体足迹</span>
        </div>
        <span class="kpi-tag success">本周 +{{ summary.week_diaries }}</span>
      </div>

      <div class="diary-main-row">
        <div class="pane-value-row">
          <span class="kpi-big-num">{{ summary.total_diaries }}</span>
          <span class="kpi-unit">篇日记</span>
        </div>
        <span class="diary-today-pill">今日新增 {{ summary.today_diaries }} 篇</span>
      </div>

      <div class="media-tri-grid">
        <div class="media-cell">
          <span class="media-cell-label">🖼️ 图片</span>
          <strong class="media-cell-val">{{ summary.image_attachment_count }}</strong>
        </div>
        <div class="media-cell">
          <span class="media-cell-label">🎙️ 语音</span>
          <strong class="media-cell-val">{{ summary.audio_attachment_count }}</strong>
        </div>
        <div class="media-cell">
          <span class="media-cell-label">🎬 视频</span>
          <strong class="media-cell-val">{{ summary.video_attachment_count }}</strong>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.kpi-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 1180px) {
  .kpi-grid {
    grid-template-columns: 1fr;
  }
}

.kpi-card {
  background: var(--card-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-lg);
  padding: 16px 18px;
  box-shadow: var(--card-shadow);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  display: flex;
  flex-direction: column;
  gap: 12px;
  cursor: default;
}

.kpi-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.kpi-head-title-wrap {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
}

.kpi-icon-badge {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 1.1rem;
  flex-shrink: 0;
}

.kpi-card-name {
  font-size: 0.94rem;
  font-weight: 800;
  color: var(--text-main);
  white-space: nowrap;
}

.kpi-tag {
  font-size: 0.71rem;
  font-weight: 700;
  color: var(--text-muted);
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  padding: 3px 9px;
  border-radius: 999px;
  white-space: nowrap;
}

.kpi-tag.success {
  color: var(--dino-green);
  background: color-mix(in srgb, var(--dino-green) 12%, transparent);
  border-color: color-mix(in srgb, var(--dino-green) 28%, transparent);
}

.kpi-tag.info {
  color: var(--accent-cloudy);
  background: color-mix(in srgb, var(--accent-cloudy) 12%, transparent);
  border-color: color-mix(in srgb, var(--accent-cloudy) 28%, transparent);
}

.kpi-alert-pill {
  font-size: 0.71rem;
  font-weight: 800;
  color: var(--dino-red);
  background: color-mix(in srgb, var(--dino-red) 14%, transparent);
  border: 1px solid color-mix(in srgb, var(--dino-red) 35%, transparent);
  padding: 3px 9px;
  border-radius: 999px;
  white-space: nowrap;
  cursor: pointer;
  transition: transform 0.15s ease, background 0.15s ease;
}

.kpi-alert-pill:hover {
  transform: translateY(-1px);
  background: color-mix(in srgb, var(--dino-red) 20%, transparent);
}

.kpi-split-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  flex: 1;
}

.kpi-split-pane {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  justify-content: space-between;
  gap: 6px;
  padding: 11px 12px;
  border-radius: 12px;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  cursor: pointer;
  text-align: left;
  transition: transform 0.18s ease, border-color 0.18s ease, background 0.18s ease;
}

.kpi-split-pane:hover {
  transform: translateY(-2px);
  border-color: var(--accent-border);
  background: var(--surface-hover);
}

.pane-label {
  font-size: 0.76rem;
  font-weight: 700;
  color: var(--text-muted);
  display: flex;
  align-items: center;
  gap: 4px;
}

.pane-arrow {
  color: var(--primary);
  font-weight: 800;
}

.pane-value-row {
  display: flex;
  align-items: baseline;
  gap: 5px;
  flex-wrap: wrap;
}

.kpi-big-num {
  font-size: 1.62rem;
  font-weight: 800;
  line-height: 1.15;
  color: var(--text-main);
  font-variant-numeric: tabular-nums;
}

.energy-num {
  color: var(--accent-sunny);
}

.kpi-unit {
  font-size: 0.84rem;
  font-weight: 700;
  color: var(--text-muted);
}

.kpi-sub-num {
  font-size: 0.82rem;
  font-weight: 600;
  color: var(--text-muted);
}

.pane-foot {
  font-size: 0.72rem;
  color: var(--text-muted);
  line-height: 1.35;
}

.diary-main-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  padding: 4px 2px 0;
  flex-wrap: wrap;
}

.diary-today-pill {
  font-size: 0.75rem;
  font-weight: 700;
  color: var(--text-muted);
}

.media-tri-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin-top: auto;
}

.media-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  padding: 9px 6px;
  border-radius: 11px;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
}

.media-cell-label {
  font-size: 0.71rem;
  color: var(--text-muted);
  font-weight: 600;
  white-space: nowrap;
}

.media-cell-val {
  font-size: 1.05rem;
  font-weight: 800;
  color: var(--text-main);
  font-variant-numeric: tabular-nums;
}
</style>
