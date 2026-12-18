import apiClient from '@/api/client'
import type { TransactionItem } from '@/api/energy'

export type DashboardTrendPeriod = 'week' | 'month' | 'last_month' | 'year'

export interface DashboardSummary {
  total_children: number
  active_children: number
  pending_lock_reset_count: number
  total_diaries: number
  today_diaries: number
  week_diaries: number
  today_checkins: number
  total_egg_energy: number
  redeemable_egg_energy: number
  image_attachment_count: number
  audio_attachment_count: number
  video_attachment_count: number
  sticker_series_count: number
  sticker_active_series_count: number
  sticker_total_count: number
  sticker_active_count: number
  canvas_series_count: number
  canvas_active_series_count: number
  canvas_set_count: number
  canvas_active_count: number
  canvas_instance_count: number
  active_promotions_count: number
  upcoming_promotions_count: number
  active_boosts_count?: number
  upcoming_boosts_count?: number
}

export interface DashboardTrendTotals {
  diary_count: number
  prev_diary_count: number
  diary_diff: number
  energy_gained: number
  prev_energy_gained: number
  energy_gained_diff: number
  energy_spent: number
  checkin_count: number
}

export interface DashboardTrendPoint {
  key: string
  label: string
  diary_count: number
  energy_gained: number
  energy_spent: number
  checkin_count: number
}

export interface DashboardPeriodTrend {
  period: DashboardTrendPeriod | string
  user_id: number | null
  date_range_str: string
  granularity: 'day' | 'month' | string
  totals: DashboardTrendTotals
  points: DashboardTrendPoint[]
}

export interface DashboardChildCard {
  id: number
  username: string
  nickname: string | null
  is_active: boolean
  egg_energy: number
  diary_count: number
  week_diary_count: number
  checked_in_today: boolean
  streak_days: number
  sticker_owned_count: number
  canvas_owned_count: number
  lock_reset_flag: string
  last_active_date: string | null
}

export interface DashboardPromoItem {
  id: number
  name: string
  status: 'active' | 'upcoming' | string
  start_time: string
  end_time: string
  rules_summary: string[]
  highlight_text: string
}

export interface DashboardCheckinPolicy {
  base_min: number
  base_max: number
  crit_rate: number
  crit_min: number
  crit_max: number
  streak_enabled: boolean
}

export interface DashboardBoostItem {
  id: number
  name: string
  status: 'active' | 'upcoming' | string
  multiplier: number
  reward_scope: string
  start_time: string
  end_time: string
  weekdays_mask?: string | null
  highlight_text: string
}

export interface DashboardPromotionsOverview {
  items: DashboardPromoItem[]
  boost_items?: DashboardBoostItem[]
  checkin_policy: DashboardCheckinPolicy
}

export interface DashboardSystemHealth {
  server_id_short: string
  mdns_active: boolean
  advertised_address: string | null
  stt_enabled: boolean
  stt_online: boolean
  stt_message: string
  stt_ready_models: number
  stt_total_models: number
  storage_uploads_bytes: number
  storage_db_bytes: number
}

export interface AdminDashboardOverview {
  generated_at: string
  summary: DashboardSummary
  period_trend: DashboardPeriodTrend
  children_overview: DashboardChildCard[]
  promotions_overview: DashboardPromotionsOverview
  recent_transactions: TransactionItem[]
  system_health: DashboardSystemHealth
}

/**
 * 获取管理端首页看板聚合概览数据（支持穿透服务端缓存强制刷新）。
 */
export function fetchAdminDashboardOverview(forceRefresh = false): Promise<AdminDashboardOverview> {
  return apiClient.get('/api/admin/dashboard/overview', {
    params: { force_refresh: forceRefresh }
  }) as Promise<AdminDashboardOverview>
}

/**
 * 按自然周期与可选孩子维度获取成长与蛋能量脱敏统计趋势。
 */
export function fetchAdminDashboardTrend(
  period: DashboardTrendPeriod,
  userId?: number | null
): Promise<DashboardPeriodTrend> {
  const params: Record<string, string | number> = { period }
  if (typeof userId === 'number' && userId > 0) {
    params.user_id = userId
  }
  return apiClient.get('/api/admin/dashboard/trend', { params }) as Promise<DashboardPeriodTrend>
}
