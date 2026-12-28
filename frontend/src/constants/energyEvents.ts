export interface EnergyEventMeta {
  icon: string
  label: string
  color: string
  bg: string
}

export const ENERGY_EVENT_OPTIONS = [
  { value: 101, label: '🥚 每日签到奖励' },
  { value: 201, label: '📖 手账日记奖励' },
  { value: 202, label: '🦕 仔细阅读建议奖励' },
  { value: 301, label: '🛒 商城资产兑换' },
  { value: 401, label: '🎁 活动神秘奖品' }
] as const

const EVENT_META_MAP: Record<number, EnergyEventMeta> = {
  101: { icon: '🥚', label: '每日签到', color: '#10b981', bg: 'rgba(16, 185, 129, 0.12)' },
  201: { icon: '📖', label: '手账日记', color: '#3b82f6', bg: 'rgba(59, 130, 246, 0.12)' },
  202: { icon: '🦕', label: '阅读建议', color: '#06b6d4', bg: 'rgba(6, 182, 212, 0.12)' },
  301: { icon: '🛒', label: '商城兑换', color: '#f59e0b', bg: 'rgba(245, 158, 11, 0.12)' },
  401: { icon: '🎁', label: '活动奖品', color: '#ec4899', bg: 'rgba(236, 72, 153, 0.12)' }
}

const DEFAULT_META: EnergyEventMeta = {
  icon: '⚡',
  label: '能量变动',
  color: '#8b5cf6',
  bg: 'rgba(139, 92, 246, 0.12)'
}

export function getEventMeta(eventTypeId: number): EnergyEventMeta {
  return EVENT_META_MAP[eventTypeId] || DEFAULT_META
}

