/**
 * 管理端画布长宽比解析与缓存版本拼接共享工具。
 * 供画布系列封面、详情弹窗卡片、ZIP 导入预览与单图上传弹窗统一复用。
 */

export const STANDARD_CANVAS_RATIOS = ['16:9', '4:3', '1:1', '2:1'] as const

export type StandardCanvasRatio = (typeof STANDARD_CANVAS_RATIOS)[number]

export interface CanvasRatioInstanceLike {
  id?: number
  aspect_ratio: string
  image_url?: string | null
  image_b64?: string | null
  file_path?: string | null
  is_deleted?: boolean
}

/**
 * 判断画布实例是否有效可用（未软删除且至少具备访问 URL、缩略图或导入文件路径之一）。
 */
export function isValidCanvasInstance(inst?: CanvasRatioInstanceLike | null): boolean {
  return Boolean(inst && !inst.is_deleted && (inst.image_url || inst.image_b64 || inst.file_path))
}

/**
 * 查找套件内指定长宽比的首个有效实例。
 */
export function findValidCanvasInstance<T extends CanvasRatioInstanceLike>(
  instances: readonly T[] | undefined | null,
  ratio?: string | null
): T | undefined {
  if (!instances || !ratio) return undefined
  return instances.find((inst) => inst.aspect_ratio === ratio && isValidCanvasInstance(inst))
}

/**
 * 判断套件是否包含指定长宽比的有效实例。
 */
export function hasValidCanvasRatio(
  instances: readonly CanvasRatioInstanceLike[] | undefined | null,
  ratio?: string | null
): boolean {
  return Boolean(findValidCanvasInstance(instances, ratio))
}

/**
 * 解析套件应激活的有效长宽比：
 * 1. 若期望比例 `preferredRatio` 有效，则直接保留；
 * 2. 否则按 16:9 -> 4:3 -> 1:1 -> 2:1 优先序命中首个有效比例；
 * 3. 若均非标准比例，则回退首个有效实例的比例；
 * 4. 若套件尚无任何有效实例（0 图空套件），返回 null。
 */
export function resolveEffectiveCanvasRatio(
  instances: readonly CanvasRatioInstanceLike[] | undefined | null,
  preferredRatio?: string | null
): string | null {
  if (!instances || instances.length === 0) return null
  if (preferredRatio && hasValidCanvasRatio(instances, preferredRatio)) {
    return preferredRatio
  }
  const standardMatch = STANDARD_CANVAS_RATIOS.find((ratio) => hasValidCanvasRatio(instances, ratio))
  if (standardMatch) return standardMatch
  const firstValid = instances.find((inst) => isValidCanvasInstance(inst))
  return firstValid ? firstValid.aspect_ratio : null
}

/**
 * 生成画布套件指定比例的图片版本号键名，用于管理端局部破除同名覆盖缓存。
 */
export function getCanvasImageVersionKey(setId: number, ratio: string): string {
  return `${setId}_${ratio}`
}

/**
 * 为静态图片 URL 附加或替换局部版本号参数 `v`，跳过空字符串及 data/blob URL。
 */
export function appendImageVersion(url?: string | null, version?: number): string {
  if (!url) return ''
  if (!version || url.startsWith('data:') || url.startsWith('blob:')) return url
  if (/([?&])v=\d+/.test(url)) {
    return url.replace(/([?&])v=\d+/, `$1v=${version}`)
  }
  const separator = url.includes('?') ? '&' : '?'
  return `${url}${separator}v=${version}`
}

/**
 * 构建画布实例 Retina 级缩略图 URL（后端收敛档位 360/540/720），可选拼接局部破缓存版本参数。
 */
export function buildCanvasThumbUrl(
  instanceId?: number | null,
  width: 360 | 540 | 720 = 540,
  version?: number
): string {
  if (!instanceId) return ''
  const base = `/api/canvases/instances/${instanceId}/thumb?w=${width}`
  return version ? `${base}&v=${version}` : base
}

/**
 * 画布缩略图加载失败时的一次性回退守卫：回退至原图 URL，禁止重复触发死循环。
 */
export function handleCanvasThumbError(event: Event, fallbackOriginalUrl?: string | null): void {
  const img = event.target as HTMLImageElement | null
  if (!img || !fallbackOriginalUrl) return
  if (img.dataset.fallbackApplied === '1') return
  img.dataset.fallbackApplied = '1'
  img.src = fallbackOriginalUrl
}

