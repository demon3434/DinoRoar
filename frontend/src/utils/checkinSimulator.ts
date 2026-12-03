import type { CheckinConfigForm, StreakRuleItem } from '@/api/checkin'

export interface CheckinSimulationResult {
  avgReward: string
  critPercent: string
  critCount: number
  weeklyTotalEstimate: number
  stickerEquiv: string
  canvasEquiv: string
}

export const DEFAULT_STREAK_LIST: StreakRuleItem[] = [
  { days: 3, reward: 10 },
  { days: 7, reward: 30 }
]

export function parseStreakJson(jsonStr?: string): StreakRuleItem[] {
  try {
    const obj = JSON.parse(jsonStr || '{}')
    const list: StreakRuleItem[] = Object.entries(obj).map(([k, v]) => ({
      days: Number(k),
      reward: Number(v)
    }))
    list.sort((a, b) => a.days - b.days)
    return list.length > 0 ? list : [...DEFAULT_STREAK_LIST.map((item) => ({ ...item }))]
  } catch {
    return DEFAULT_STREAK_LIST.map((item) => ({ ...item }))
  }
}

export function serializeStreakList(streakList: StreakRuleItem[]): string {
  const obj: Record<string, number> = {}
  const sorted = [...streakList].sort((a, b) => (Number(a.days) || 0) - (Number(b.days) || 0))
  sorted.forEach((item) => {
    if (Number(item.days) > 0 && Number(item.reward) > 0) {
      obj[String(item.days)] = Number(item.reward)
    }
  })
  return JSON.stringify(obj)
}

export function validateCheckinConfig(config: CheckinConfigForm): string | null {
  const baseMin = Number(config.base_min)
  const baseMax = Number(config.base_max)
  const critRate = Number(config.crit_rate)
  const critMin = Number(config.crit_min)
  const critMax = Number(config.crit_max)

  if (baseMin > baseMax) {
    return '日常保底能量不能大于最高能量！'
  }
  if (critMin > critMax) {
    return '暴击最小能量不能大于最高能量！'
  }
  if (critRate < 0 || critRate > 1) {
    return '暴击触发率必须在 0 到 1 之间（例如 0.15 代表 15%）！'
  }
  return null
}

/**
 * 1000 次蒙特卡洛抽样模拟签到收益与购买力折算。
 */
export function runCheckinMonteCarloSimulation(
  config: CheckinConfigForm,
  streakList: StreakRuleItem[]
): CheckinSimulationResult {
  const baseMin = Number(config.base_min) || 0
  const baseMax = Number(config.base_max) || 0
  const critRate = Number(config.crit_rate) || 0
  const critMin = Number(config.crit_min) || 0
  const critMax = Number(config.crit_max) || 0

  const streakMap: Record<string, number> = {}
  streakList.forEach((s) => {
    if (s.days > 0 && s.reward > 0) {
      streakMap[String(s.days)] = s.reward
    }
  })

  let total = 0
  let critCount = 0
  const SAMPLES = 1000

  for (let i = 0; i < SAMPLES; i++) {
    const isCrit = Math.random() < critRate
    let reward = 0
    if (isCrit) {
      critCount++
      reward = Math.floor(Math.random() * (critMax - critMin + 1)) + critMin
    } else {
      reward = Math.floor(Math.random() * (baseMax - baseMin + 1)) + baseMin
    }
    total += reward
  }

  const avgReward = (total / SAMPLES).toFixed(1)
  const critPercent = ((critCount / SAMPLES) * 100).toFixed(1)

  let weekBonus = 0
  if (config.streak_enabled) {
    for (let day = 1; day <= 7; day++) {
      weekBonus += Number(streakMap[String(day)] || 0)
    }
  }
  const weeklyTotalEstimate = Math.round(Number(avgReward) * 7 + weekBonus)

  return {
    avgReward,
    critPercent,
    critCount,
    weeklyTotalEstimate,
    stickerEquiv: (weeklyTotalEstimate / 20).toFixed(1),
    canvasEquiv: (weeklyTotalEstimate / 50).toFixed(1)
  }
}

