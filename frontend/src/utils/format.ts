export function pad2(n: number): string {
  return String(n).padStart(2, '0')
}

/**
 * 获取当前自然月的第一天和最后一天（YYYY-MM-DD）。
 */
export function getCurrentMonthRange(): { firstDay: string; lastDay: string } {
  const now = new Date()
  const year = now.getFullYear()
  const month = now.getMonth() + 1
  const firstDay = `${year}-${pad2(month)}-01`
  const lastDayObj = new Date(year, month, 0)
  const lastDay = `${year}-${pad2(month)}-${pad2(lastDayObj.getDate())}`
  return { firstDay, lastDay }
}

/**
 * 格式化日期时间为 YYYY-MM-DD HH:mm。
 */
export function formatDateTime(dtStr?: string | null): string {
  if (!dtStr) return '--'
  const d = new Date(dtStr)
  if (Number.isNaN(d.getTime())) return dtStr
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())} ${pad2(d.getHours())}:${pad2(d.getMinutes())}`
}

/**
 * 将 Date 格式化为 <input type="datetime-local"> 所需的本地时间字符串。
 */
export function toLocalDatetimeInputString(date: Date): string {
  return `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}T${pad2(date.getHours())}:${pad2(date.getMinutes())}`
}

/**
 * 将字节数自适应格式化为 B / KB / MB / GB 可读文本。
 */
export function formatFileSize(bytes?: number | null): string {
  if (bytes === null || bytes === undefined || Number.isNaN(bytes)) return '-'
  if (bytes <= 0) return '0 B'
  if (bytes < 1024) return `${bytes} B`
  const kb = bytes / 1024
  if (kb < 1024) return `${kb.toFixed(1)} KB`
  const mb = kb / 1024
  if (mb < 1024) return `${mb.toFixed(1)} MB`
  return `${(mb / 1024).toFixed(2)} GB`
}

/**
 * 将字节数格式化为 MB 文本（向后兼容保留）。
 */
export function formatFileSizeMB(bytes?: number | null): string {
  if (!bytes) return '-'
  return `${(bytes / 1024 / 1024).toFixed(1)} MB`
}

