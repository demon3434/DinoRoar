export type EnergyBoostScope = 'DIARY_ALL' | 'DIARY_MEDIA_ONLY'
export type EnergyBoostTargetUserScope = 'ALL' | 'SPECIFIC'

export interface EnergyBoostItem {
  id: number
  name: string
  description: string | null
  multiplier: number
  reward_scope: EnergyBoostScope
  start_time: string
  end_time: string
  weekdays_mask: string | null
  daily_limit_per_user: number
  min_content_length: number
  target_user_scope: EnergyBoostTargetUserScope
  target_user_ids: number[]
  is_active: boolean
  auto_expired: boolean
  is_deleted: boolean
  created_at: string
  updated_at: string
  triggered_diary_count: number
  bonus_energy_granted: number
}

export interface EnergyBoostPayload {
  name: string
  description?: string | null
  multiplier: number
  reward_scope: EnergyBoostScope
  start_time: string
  end_time: string
  weekdays_mask?: string | null
  daily_limit_per_user: number
  min_content_length: number
  target_user_scope: EnergyBoostTargetUserScope
  target_user_ids: number[]
  is_active?: boolean
}

export interface EnergyBoostListParams {
  page: number
  page_size: number
  keyword?: string
  status?: string
  start_date?: string
  end_date?: string
}

export interface EnergyBoostPaginationResponse {
  items: EnergyBoostItem[]
  total: number
  page: number
  page_size: number
  total_pages: number
}

