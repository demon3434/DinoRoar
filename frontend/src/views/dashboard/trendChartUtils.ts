import type { DashboardTrendPoint } from '@/api/dashboard'

export interface TrendChartCoord {
  index: number
  x: number
  barX: number
  barW: number
  barY: number
  barH: number
  lineY: number
  showLabel: boolean
  point: DashboardTrendPoint
}

export interface TrendChartMetrics {
  svgW: number
  svgH: number
  padL: number
  padR: number
  padT: number
  padB: number
  plotW: number
  plotH: number
  yTicks: number
  maxDiaries: number
  maxEnergy: number
  leftLabels: number[]
  rightLabels: number[]
  coords: TrendChartCoord[]
  linePath: string
  areaPath: string
}

/**
 * 将任意最大值向上规整为易于阅读的 4 等分整数上限。
 */
export function computeNiceAxisMax(rawMax: number, minMax: number, stepBase: number): number {
  const target = Math.max(minMax, rawMax)
  const roughStep = Math.ceil(target / 4)
  const unit = Math.max(1, Math.ceil(roughStep / stepBase) * stepBase)
  return unit * 4
}

/**
 * 计算自适应 X 轴刻度显示掩码，确保宽/窄屏下均不发生文字重叠碰撞。
 */
export function computeVisibleLabelFlags(count: number, stepPx: number): boolean[] {
  if (count <= 0) return []
  if (count <= 12 && stepPx >= 34) {
    return Array(count).fill(true)
  }
  const minLabelGap = 46
  const stride = Math.max(1, Math.ceil(minLabelGap / Math.max(1, stepPx)))
  const flags = Array(count).fill(false)
  let lastShownIdx = -100
  for (let i = 0; i < count; i++) {
    if (i % stride === 0) {
      flags[i] = true
      lastShownIdx = i
    }
  }
  // 若末项与上一个已显示标签距离充足，补充显示末项以便识别区间终点
  const lastIdx = count - 1
  if (!flags[lastIdx] && (lastIdx - lastShownIdx) * stepPx >= 38) {
    flags[lastIdx] = true
  }
  return flags
}

/**
 * 基于真实容器像素宽度构造 1:1 SVG 坐标系，杜绝拉伸变形与 0 值柱溢出。
 */
export function buildTrendChartMetrics(
  points: DashboardTrendPoint[],
  containerWidth: number,
  svgH = 240
): TrendChartMetrics {
  const svgW = Math.max(320, Math.round(containerWidth || 640))
  const padL = 38
  const padR = 44
  const padT = 18
  const padB = 34
  const plotW = Math.max(120, svgW - padL - padR)
  const plotH = Math.max(80, svgH - padT - padB)
  const yTicks = 4

  const rawMaxDiaries = Math.max(0, ...points.map((p) => p.diary_count))
  const rawMaxEnergy = Math.max(0, ...points.map((p) => p.energy_gained))
  const maxDiaries = computeNiceAxisMax(rawMaxDiaries, 4, 1)
  const maxEnergy = computeNiceAxisMax(rawMaxEnergy, 20, 5)

  const leftLabels = Array.from({ length: yTicks + 1 }, (_, i) => Math.round((maxDiaries / yTicks) * (yTicks - i)))
  const rightLabels = Array.from({ length: yTicks + 1 }, (_, i) => Math.round((maxEnergy / yTicks) * (yTicks - i)))

  if (points.length === 0) {
    return {
      svgW,
      svgH,
      padL,
      padR,
      padT,
      padB,
      plotW,
      plotH,
      yTicks,
      maxDiaries,
      maxEnergy,
      leftLabels,
      rightLabels,
      coords: [],
      linePath: '',
      areaPath: ''
    }
  }

  const step = plotW / points.length
  const barW = Math.max(6, Math.min(28, step * 0.46))
  const labelFlags = computeVisibleLabelFlags(points.length, step)

  const coords: TrendChartCoord[] = points.map((p, idx) => {
    const x = padL + step * idx + step / 2
    const rawBarH = p.diary_count > 0 ? Math.max(4, (p.diary_count / maxDiaries) * (plotH - 6)) : 0
    const barH = Math.min(plotH, rawBarH)
    const barY = padT + plotH - barH
    const lineH = p.energy_gained > 0 ? Math.min(plotH - 4, (p.energy_gained / maxEnergy) * (plotH - 6)) : 0
    const lineY = padT + plotH - lineH
    return {
      index: idx,
      x,
      barX: x - barW / 2,
      barW,
      barY,
      barH,
      lineY,
      showLabel: Boolean(labelFlags[idx]),
      point: p
    }
  })

  const linePath = coords
    .map((c, idx) => `${idx === 0 ? 'M' : 'L'} ${c.x.toFixed(1)} ${c.lineY.toFixed(1)}`)
    .join(' ')
  const bottomY = padT + plotH
  const first = coords[0]
  const last = coords[coords.length - 1]
  const areaPath = `${linePath} L ${last.x.toFixed(1)} ${bottomY} L ${first.x.toFixed(1)} ${bottomY} Z`

  return {
    svgW,
    svgH,
    padL,
    padR,
    padT,
    padB,
    plotW,
    plotH,
    yTicks,
    maxDiaries,
    maxEnergy,
    leftLabels,
    rightLabels,
    coords,
    linePath,
    areaPath
  }
}

export function formatDiffSummary(diff: number): { text: string; tone: 'up' | 'down' | 'flat' } {
  if (diff > 0) return { text: `较上期 +${diff} 📈`, tone: 'up' }
  if (diff < 0) return { text: `较上期 ${diff} 📉`, tone: 'down' }
  return { text: '与上期持平', tone: 'flat' }
}

