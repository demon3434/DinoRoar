import apiClient from '@/api/client'

export interface StreakRuleItem {
  days: number
  reward: number
}

export interface CheckinConfigForm {
  base_min: number
  base_max: number
  crit_rate: number
  crit_min: number
  crit_max: number
  streak_enabled: boolean
}

export interface CheckinConfigPayload extends CheckinConfigForm {
  streak_rules_json: string
}

export function fetchCheckinConfig(): Promise<CheckinConfigPayload> {
  return apiClient.get('/api/admin/checkin/config') as Promise<CheckinConfigPayload>
}

export function saveCheckinConfig(payload: CheckinConfigPayload): Promise<any> {
  return apiClient.post('/api/admin/checkin/config', payload)
}

