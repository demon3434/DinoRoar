<script setup lang="ts">
import type { EnergyBoostItem } from '@/types/energyBoost'
import { formatDateTime } from '@/utils/format'
import PaginationBar from '@/components/common/PaginationBar.vue'

defineProps<{
  campaigns: EnergyBoostItem[]
  loading: boolean
  totalCount: number
  currentPage: number
  totalPages: number
  pageSize: number
}>()

const emit = defineEmits<{
  (e: 'edit', item: EnergyBoostItem): void
  (e: 'delete', item: EnergyBoostItem): void
  (e: 'toggle-status', item: EnergyBoostItem, isEnded: boolean): void
  (e: 'create'): void
  (e: 'change-page', page: number): void
  (e: 'change-page-size', size: number): void
}>()

const WEEK_NAME_MAP: Record<string, string> = {
  '1': '周一',
  '2': '周二',
  '3': '周三',
  '4': '周四',
  '5': '周五',
  '6': '周六',
  '7': '周日'
}

function isCampaignEnded(item: EnergyBoostItem): boolean {
  return new Date() > new Date(item.end_time)
}

function getBoostStatus(item: EnergyBoostItem) {
  const now = new Date()
  const start = new Date(item.start_time)
  const end = new Date(item.end_time)
  if (now > end) {
    return { label: '已结束', icon: '⚪', cls: 'ended' }
  }
  if (!item.is_active) {
    return { label: '已停用', icon: '🔴', cls: 'disabled' }
  }
  if (now < start) {
    return { label: '未开始', icon: '🟡', cls: 'upcoming' }
  }
  return { label: '进行中', icon: '🟢', cls: 'active' }
}

function formatWeekdays(mask: string | null): string {
  if (!mask) return '每天生效'
  return mask
    .split(',')
    .map((d) => WEEK_NAME_MAP[d.trim()] || d)
    .join('·')
}

function formatMultiplier(m: number): string {
  const val = Math.round(Number(m) * 10) / 10
  return Number.isInteger(val) ? `${val}.0×` : `${val}×`
}
</script>

<template>
  <div class="boost-table-card">
    <div v-if="loading" style="text-align: center; padding: 60px 20px; color: var(--text-muted);">
      正在加载蛋能量加倍活动...
    </div>

    <div v-else-if="campaigns.length === 0" style="text-align: center; padding: 60px 20px;">
      <div style="font-size: 2.5rem; margin-bottom: 12px;">⚡</div>
      <div style="font-size: 1.1rem; font-weight: 800; color: var(--text-main); margin-bottom: 6px;">暂无蛋能量加倍活动</div>
      <div style="font-size: 0.85rem; color: var(--text-muted); margin-bottom: 16px;">创建双倍或三倍写日记活动，激发孩子多记录生活点滴</div>
      <button type="button" class="btn btn-primary-purple" @click="emit('create')">创建第一个加倍活动</button>
    </div>

    <div v-else>
      <table class="boost-table">
        <thead>
          <tr>
            <th style="text-align: left; min-width: 190px;">活动名称与倍率</th>
            <th style="text-align: left; width: 195px; white-space: nowrap;">状态及生效时间</th>
            <th style="text-align: left;">规则与防刷护栏</th>
            <th style="text-align: left; width: 160px; white-space: nowrap;">激励战报</th>
            <th style="width: 78px; text-align: center; white-space: nowrap;">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in campaigns" :key="item.id">
            <td>
              <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap;">
                <span class="mult-badge">⚡ {{ formatMultiplier(item.multiplier) }}</span>
                <span style="font-weight: 800; color: var(--text-main); font-size: 0.94rem;">{{ item.name }}</span>
              </div>
              <div v-if="item.description" style="font-size: 0.78rem; color: var(--text-muted); margin-top: 4px;">
                💬 {{ item.description }}
              </div>
            </td>

            <td style="line-height: 1.5; white-space: nowrap;">
              <div style="margin-bottom: 6px;">
                <span class="status-badge" :class="getBoostStatus(item).cls">
                  {{ getBoostStatus(item).icon }} {{ getBoostStatus(item).label }}
                </span>
              </div>
              <div style="font-size: 0.8rem; color: var(--text-muted);">起: {{ formatDateTime(item.start_time) }}</div>
              <div style="font-size: 0.8rem; color: var(--text-muted);">止: {{ formatDateTime(item.end_time) }}</div>
            </td>

            <td style="font-size: 0.82rem; line-height: 1.65;">
              <div style="font-weight: 700; color: var(--text-main);">
                {{ item.reward_scope === 'DIARY_MEDIA_ONLY' ? '📸 仅图文/音视频日记加倍' : '📝 全部写日记（文字+图文）加倍' }}
              </div>
              <div style="color: var(--text-muted);">
                📅 {{ formatWeekdays(item.weekdays_mask) }} ·
                {{ item.target_user_scope === 'SPECIFIC' ? `🎯 指定 ${item.target_user_ids.length} 位孩子` : '👦 全员孩子' }}
              </div>
              <div style="color: var(--text-muted);">
                🛡️ {{ item.daily_limit_per_user > 0 ? `每日限 ${item.daily_limit_per_user} 篇` : '每日不限篇数' }} ·
                {{ item.min_content_length > 0 ? `至少 ${item.min_content_length} 字` : '字数不限' }}
              </div>
            </td>

            <td style="white-space: nowrap;">
              <div class="stat-line">📝 触发 <strong>{{ item.triggered_diary_count }}</strong> 篇</div>
              <div class="stat-line bonus">✨ 加赠 <strong>+{{ item.bonus_energy_granted }}</strong> ⚡</div>
            </td>

            <td style="text-align: center; padding: 8px 6px;">
              <div style="display: flex; flex-direction: column; gap: 6px; align-items: center;">
                <button
                  type="button"
                  class="btn-sm btn-sm-primary"
                  style="padding: 2px 0; font-size: 0.76rem; width: 54px; border-radius: 6px; font-weight: 700; background: rgba(139, 92, 246, 0.15); color: #8b5cf6; border: 1px solid rgba(139, 92, 246, 0.3);"
                  @click="emit('edit', item)"
                >
                  编辑
                </button>
                <div
                  class="capsule-switch"
                  :class="item.is_active && !isCampaignEnded(item) ? 'active' : 'disabled'"
                  :title="isCampaignEnded(item) ? '活动已结束，请先编辑延长时间段' : item.is_active ? '点击停用活动' : '点击启用活动'"
                  @click="emit('toggle-status', item, isCampaignEnded(item))"
                >
                  <span class="capsule-switch-dot"></span>
                  <span class="capsule-switch-text">{{ item.is_active && !isCampaignEnded(item) ? '启用' : '停用' }}</span>
                </div>
                <button
                  type="button"
                  class="btn-sm btn-danger"
                  style="padding: 2px 0; font-size: 0.76rem; width: 54px; border-radius: 6px; font-weight: 700; background: #ef4444; color: #fff; border: 1px solid #ef4444;"
                  @click="emit('delete', item)"
                >
                  删除
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>

      <PaginationBar
        :total="totalCount"
        :page="currentPage"
        :total-pages="totalPages"
        :page-size="pageSize"
        total-noun="条蛋能量加倍活动"
        unit-label="条"
        :page-size-options="[5, 10, 20, 50]"
        @change-page="emit('change-page', $event)"
        @change-page-size="emit('change-page-size', $event)"
      />
    </div>
  </div>
</template>

<style scoped>
.boost-table-card { background: var(--card-bg, rgba(255, 255, 255, 0.8)); border: 1px solid var(--card-border); border-radius: 16px; overflow: hidden; box-shadow: 0 4px 20px rgba(0, 0, 0, 0.04); }
.boost-table { width: 100%; border-collapse: collapse; }
.boost-table th { background: rgba(0, 0, 0, 0.03); padding: 14px 16px; font-size: 0.82rem; font-weight: 700; color: var(--text-muted); border-bottom: 1px solid var(--card-border); }
.boost-table td { padding: 14px 16px; border-bottom: 1px solid var(--card-border); font-size: 0.86rem; color: var(--text-main); vertical-align: middle; }
.mult-badge { display: inline-flex; align-items: center; padding: 2px 9px; border-radius: 999px; font-size: 0.78rem; font-weight: 800; background: linear-gradient(135deg, #f59e0b, #ea580c); color: #fff; }
.status-badge { display: inline-flex; align-items: center; gap: 4px; padding: 3px 10px; border-radius: 20px; font-size: 0.78rem; font-weight: 700; }
.status-badge.active { background: rgba(16, 185, 129, 0.12); color: #059669; border: 1px solid rgba(16, 185, 129, 0.3); }
.status-badge.upcoming { background: rgba(245, 158, 11, 0.12); color: #d97706; border: 1px solid rgba(245, 158, 11, 0.3); }
.status-badge.ended { background: rgba(156, 163, 175, 0.12); color: #6b7280; border: 1px solid rgba(156, 163, 175, 0.3); }
.status-badge.disabled { background: rgba(239, 68, 68, 0.12); color: #dc2626; border: 1px solid rgba(239, 68, 68, 0.3); }
.stat-line { font-size: 0.8rem; color: var(--text-muted); line-height: 1.5; }
.stat-line.bonus { color: #d97706; }
.capsule-switch { position: relative; display: inline-flex; align-items: center; width: 54px; height: 22px; border-radius: 11px; cursor: pointer; user-select: none; transition: all 0.25s ease; }
.capsule-switch.active { background: #10b981; }
.capsule-switch.disabled { background: #94a3b8; }
.capsule-switch-dot { position: absolute; top: 2px; left: 2px; width: 18px; height: 18px; background: #fff; border-radius: 50%; transition: transform 0.25s ease; }
.capsule-switch.active .capsule-switch-dot { transform: translateX(32px); }
.capsule-switch-text { width: 100%; font-size: 0.68rem; font-weight: 800; color: #fff; text-align: right; padding-right: 5px; }
.capsule-switch.active .capsule-switch-text { text-align: left; padding-left: 6px; padding-right: 0; }
</style>

