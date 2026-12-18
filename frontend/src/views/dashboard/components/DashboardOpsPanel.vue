<script setup lang="ts">
import { computed } from 'vue'
import type { DashboardPromoItem, DashboardPromotionsOverview, DashboardSummary, DashboardSystemHealth } from '@/api/dashboard'
import { formatFileSize } from '@/utils/format'
import DashboardBoostCard from './DashboardBoostCard.vue'

const props = defineProps<{
  summary: DashboardSummary
  promotions: DashboardPromotionsOverview
  health: DashboardSystemHealth
}>()

const emit = defineEmits<{
  (e: 'navigate', path: string): void
}>()

const quickShortcuts = [
  { emoji: '👦', label: '账号管理', path: '/admin/users' },
  { emoji: '🦄', label: '贴纸管理', path: '/admin/stickers' },
  { emoji: '🖼️', label: '画布管理', path: '/admin/canvases' },
  { emoji: '🏷️', label: '商城优惠', path: '/admin/promotions' },
  { emoji: '🥚', label: '签到配置', path: '/admin/checkin' },
  { emoji: '🧹', label: '冗余清理', path: '/admin/maintenance' }
]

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

function getPromoCountdown(item: DashboardPromoItem): string {
  if (item.status === 'active') {
    return formatCountdown(item.end_time, '剩', '即将到期')
  }
  return formatCountdown(item.start_time, '距开始', '即将开始')
}

const earliestEndingLabel = computed(() => {
  const firstActive = props.promotions.items.find((p) => p.status === 'active')
  if (!firstActive) return null
  return formatCountdown(firstActive.end_time, '最快结束于', '即将结束')
})
</script>

<template>
  <div class="ops-stack">
    <!-- 1. 高频入口 6 宫格 -->
    <section class="dash-card">
      <div class="dash-card-header">
        <h3 class="dash-card-title">⚡ 高频快捷通道</h3>
      </div>
      <div class="shortcut-grid">
        <button
          v-for="item in quickShortcuts"
          :key="item.path"
          type="button"
          class="shortcut-btn"
          @click="emit('navigate', item.path)"
        >
          <span class="shortcut-emoji">{{ item.emoji }}</span>
          <span class="shortcut-label">{{ item.label }}</span>
        </button>
      </div>
    </section>

    <!-- 2. 商城限时特惠（独立卡片） -->
    <section class="dash-card">
      <div class="dash-card-header">
        <div>
          <h3 class="dash-card-title">🏷️ 商城限时特惠</h3>
          <p class="dash-card-sub">
            进行中 {{ summary.active_promotions_count }} 场 · 待开始 {{ summary.upcoming_promotions_count }} 场
            <template v-if="earliestEndingLabel"> · {{ earliestEndingLabel }}</template>
          </p>
        </div>
        <button type="button" class="link-btn" @click="emit('navigate', '/admin/promotions')">
          管理活动 →
        </button>
      </div>

      <div class="promo-mini-list">
        <button
          v-if="promotions.items.length === 0"
          type="button"
          class="promo-empty-btn"
          @click="emit('navigate', '/admin/promotions')"
        >
          暂无生效或待开始活动，点击前往配置促销 →
        </button>
        <div
          v-for="p in promotions.items"
          :key="p.id"
          class="promo-mini-item"
          @click="emit('navigate', '/admin/promotions')"
        >
          <div class="promo-mini-top">
            <span class="promo-name">{{ p.name }}</span>
            <div class="promo-badges">
              <span class="promo-countdown">{{ getPromoCountdown(p) }}</span>
              <span class="promo-status" :class="p.status">
                {{ p.status === 'active' ? '进行中' : '即将开始' }}
              </span>
            </div>
          </div>
          <div class="promo-rule">{{ p.highlight_text }}</div>
        </div>
      </div>
    </section>

    <!-- 2.5 蛋能量加倍活动（独立卡片组件） -->
    <DashboardBoostCard
      :items="promotions.boost_items || []"
      :active-count="summary.active_boosts_count || 0"
      :upcoming-count="summary.upcoming_boosts_count || 0"
      @navigate="emit('navigate', $event)"
    />

    <!-- 3. 每日签到策略（独立卡片） -->
    <section class="dash-card">
      <div class="dash-card-header">
        <h3 class="dash-card-title">🥚 每日签到策略</h3>
        <button type="button" class="link-btn" @click="emit('navigate', '/admin/checkin')">
          调参 →
        </button>
      </div>

      <div class="policy-box">
        <div class="policy-row">
          <span>每日基础奖励</span>
          <strong>{{ promotions.checkin_policy.base_min }} ~ {{ promotions.checkin_policy.base_max }} ⚡</strong>
        </div>
        <div class="policy-row">
          <span>随机暴击机制</span>
          <strong>
            {{ Math.round(promotions.checkin_policy.crit_rate * 100) }}% 概率 ·
            {{ promotions.checkin_policy.crit_min }}~{{ promotions.checkin_policy.crit_max }} ⚡
          </strong>
        </div>
        <div class="policy-row">
          <span>连续签到加成</span>
          <strong :style="{ color: promotions.checkin_policy.streak_enabled ? 'var(--dino-green)' : 'var(--text-muted)' }">
            {{ promotions.checkin_policy.streak_enabled ? '已开启' : '已关闭' }}
          </strong>
        </div>
      </div>
    </section>

    <!-- 4. 家庭服务器健康舱 -->
    <section class="dash-card">
      <div class="dash-card-header">
        <h3 class="dash-card-title">🖥️ 家庭服务器健康舱</h3>
        <span class="server-id-tag">#{{ health.server_id_short }}</span>
      </div>

      <div class="health-list">
        <div class="health-item">
          <span class="health-label">局域网 mDNS 广播</span>
          <span class="health-val" :class="health.mdns_active ? 'ok' : 'warn'">
            {{ health.mdns_active ? '在线广播中' : '未激活' }}
          </span>
        </div>
        <div v-if="health.advertised_address" class="health-item">
          <span class="health-label">广播地址</span>
          <span class="health-mono">{{ health.advertised_address }}</span>
        </div>
        <div class="health-item" :title="health.stt_message">
          <span class="health-label">云端语音容器</span>
          <span
            class="health-val"
            :class="!health.stt_enabled ? 'muted' : health.stt_online ? 'ok' : 'warn'"
          >
            {{ !health.stt_enabled ? '未启用' : health.stt_online ? '在线就绪' : '暂不可达' }}
          </span>
        </div>
        <div v-if="health.stt_enabled && !health.stt_online && health.stt_message" class="stt-warn-tip">
          ⚠️ {{ health.stt_message }}
        </div>
        <div class="health-item">
          <span class="health-label">离线语音模型缓存</span>
          <span class="health-mono">{{ health.stt_ready_models }} / {{ health.stt_total_models }} 就绪</span>
        </div>
        <div class="health-item">
          <span class="health-label">上传媒体目录体积</span>
          <span class="health-mono">{{ formatFileSize(health.storage_uploads_bytes) }}</span>
        </div>
        <div class="health-item">
          <span class="health-label">SQLite 数据库占用</span>
          <span class="health-mono">{{ formatFileSize(health.storage_db_bytes) }}</span>
        </div>
      </div>

      <div class="health-actions">
        <button type="button" class="health-action-btn" @click="emit('navigate', '/admin/stt-models')">
          🎙️ 语音模型
        </button>
        <button type="button" class="health-action-btn" @click="emit('navigate', '/admin/maintenance')">
          🧹 磁盘清理
        </button>
      </div>
    </section>
  </div>
</template>

<style scoped>
.ops-stack {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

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
  gap: 10px;
  margin-bottom: 12px;
}

.dash-card-title {
  font-size: 0.98rem;
  font-weight: 800;
  color: var(--text-main);
  margin: 0;
}

.dash-card-sub {
  font-size: 0.72rem;
  color: var(--text-muted);
  margin: 3px 0 0;
}

.link-btn {
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  color: var(--primary);
  font-size: 0.74rem;
  font-weight: 700;
  padding: 4px 10px;
  border-radius: 8px;
  cursor: pointer;
  white-space: nowrap;
  flex-shrink: 0;
}

.link-btn:hover {
  background: var(--accent-soft);
  border-color: var(--accent-border);
}

.shortcut-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
}

.shortcut-btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 12px 6px;
  border-radius: 12px;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  color: var(--text-main);
  cursor: pointer;
  transition: all 0.2s;
}

.shortcut-btn:hover {
  background: var(--accent-soft);
  border-color: var(--accent-border);
  transform: translateY(-2px);
}

.shortcut-emoji {
  font-size: 1.25rem;
}

.shortcut-label {
  font-size: 0.75rem;
  font-weight: 700;
}

.policy-box {
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  border-radius: 11px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.policy-row {
  display: flex;
  justify-content: space-between;
  font-size: 0.78rem;
  color: var(--text-muted);
}

.policy-row strong {
  color: var(--text-main);
}

.promo-mini-list {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.promo-empty-btn {
  width: 100%;
  font-size: 0.76rem;
  color: var(--text-muted);
  text-align: center;
  padding: 12px;
  border-radius: 10px;
  background: var(--surface-subtle);
  border: 1px dashed var(--card-border);
  cursor: pointer;
  transition: border-color 0.2s, color 0.2s;
}

.promo-empty-btn:hover {
  border-color: var(--accent-border);
  color: var(--primary);
}

.promo-mini-item {
  padding: 9px 11px;
  border-radius: 10px;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  cursor: pointer;
  transition: border-color 0.2s, background 0.2s;
}

.promo-mini-item:hover {
  border-color: var(--accent-border);
  background: var(--surface-hover);
}

.promo-mini-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 8px;
}

.promo-name {
  font-size: 0.82rem;
  font-weight: 700;
  color: var(--text-main);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.promo-badges {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex-shrink: 0;
}

.promo-countdown {
  font-size: 0.68rem;
  font-weight: 700;
  color: var(--accent-sunny);
}

.promo-status {
  font-size: 0.68rem;
  font-weight: 800;
  padding: 2px 7px;
  border-radius: 999px;
}

.promo-status.active {
  color: var(--dino-green);
  background: color-mix(in srgb, var(--dino-green) 14%, transparent);
}

.promo-status.upcoming {
  color: var(--accent-cloudy);
  background: color-mix(in srgb, var(--accent-cloudy) 14%, transparent);
}

.promo-rule {
  font-size: 0.74rem;
  color: var(--text-muted);
  margin-top: 3px;
}

.server-id-tag {
  font-family: monospace;
  font-size: 0.72rem;
  font-weight: 700;
  color: var(--primary);
  background: var(--accent-soft);
  border: 1px solid var(--accent-border);
  padding: 2px 8px;
  border-radius: 8px;
}

.health-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.health-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 0.79rem;
}

.health-label {
  color: var(--text-muted);
}

.health-val {
  font-weight: 700;
}

.health-val.ok {
  color: var(--dino-green);
}

.health-val.warn {
  color: var(--dino-orange);
}

.health-val.muted {
  color: var(--text-muted);
}

.stt-warn-tip {
  font-size: 0.72rem;
  color: var(--dino-orange);
  background: color-mix(in srgb, var(--dino-orange) 10%, transparent);
  border: 1px solid color-mix(in srgb, var(--dino-orange) 28%, transparent);
  border-radius: 8px;
  padding: 5px 8px;
  line-height: 1.4;
}

.health-mono {
  font-family: monospace;
  font-weight: 700;
  color: var(--text-main);
}

.health-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  margin-top: 12px;
}

.health-action-btn {
  padding: 7px 10px;
  border-radius: 9px;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  color: var(--text-main);
  font-size: 0.76rem;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.2s;
}

.health-action-btn:hover {
  background: var(--accent-soft);
  border-color: var(--accent-border);
}
</style>
