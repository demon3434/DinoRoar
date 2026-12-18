import apiClient from '@/api/client'

export interface EnergyAssetDisplay {
  title: string
  subtitle?: string
  badge_label: string
  type_icon?: string
  image_url: string | null
  theme_color: string
  direction?: string
  detail_info: Record<string, any> | null
}

export interface TransactionItem {
  id: number
  user_id: number
  username: string
  nickname: string | null
  event_type_id: number
  event_name: string
  change_amount: number
  balance_after: number
  target_type_id: number
  target_id: number
  request_uuid: string | null
  created_at: string
  month_group: string
  asset_display: EnergyAssetDisplay
  base_amount?: number | null
  boost_campaign_id?: number | null
  boost_multiplier?: number | null
  boost_campaign_name?: string | null
  bonus_amount?: number
}

export interface UserOption {
  id: number
  username: string
  nickname: string | null
  egg_energy?: number
}

export interface FetchTransactionsParams {
  page: number
  page_size: number
  user_id?: number
  event_type_id?: number
  start_date?: string
  end_date?: string
}

export async function fetchChildUsers(): Promise<UserOption[]> {
  const res: any = await apiClient.get('/api/admin/users')
  return (res || []).filter((u: any) => !u.is_admin)
}

export function fetchEnergyTransactions(
  params: FetchTransactionsParams
): Promise<{ items: TransactionItem[]; total: number }> {
  return apiClient.get('/api/admin/energy/transactions', { params }) as Promise<{
    items: TransactionItem[]
    total: number
  }>
}

