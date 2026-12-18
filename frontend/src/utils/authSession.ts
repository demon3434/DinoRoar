import axios from 'axios'
import type { UserInfo } from '@/types/auth'

/**
 * Web 端统一本地存储键名常量（兼容 Vue 3 管理端与孩子端 Jinja2 页面）。
 */
export const AUTH_STORAGE_KEYS = {
  PRIMARY_TOKEN: 'dinoroar_token',
  LEGACY_TOKEN: 'token',
  USER: 'dinoroar_user',
  THEME: 'cachedTheme'
} as const

export const AUTH_CLEARED_EVENT = 'dinoroar:auth-cleared'

export type SessionVerifyResult =
  | { status: 'valid'; user: UserInfo }
  | { status: 'invalid' }
  | { status: 'network_error'; cachedUser: UserInfo | null }

const VERIFY_CACHE_TTL_MS = 5000

let inflightVerifyPromise: Promise<SessionVerifyResult> | null = null
let lastVerifiedAt = 0
let verifiedInCurrentPage = false

function safeSetItem(key: string, value: string): void {
  try {
    localStorage.setItem(key, value)
  } catch {
    // 忽略浏览器隐私模式或配额异常
  }
}

function safeRemoveItem(key: string): void {
  try {
    localStorage.removeItem(key)
  } catch {
    // 忽略存储移除异常
  }
}

/**
 * 获取当前有效的 Bearer Token，优先读取 dinoroar_token 并兼容旧键 token。
 * 若仅存在单键，则自动双写对齐另一键。
 */
export function getAuthToken(): string | null {
  try {
    const primary = localStorage.getItem(AUTH_STORAGE_KEYS.PRIMARY_TOKEN)
    const legacy = localStorage.getItem(AUTH_STORAGE_KEYS.LEGACY_TOKEN)
    const resolved = primary || legacy
    if (!resolved) return null
    if (primary !== resolved) safeSetItem(AUTH_STORAGE_KEYS.PRIMARY_TOKEN, resolved)
    if (legacy !== resolved) safeSetItem(AUTH_STORAGE_KEYS.LEGACY_TOKEN, resolved)
    return resolved
  } catch {
    return null
  }
}

/**
 * 容错读取本地缓存的用户基础信息；若 JSON 损坏则自动清理脏键并返回 null。
 */
export function getCachedUser(): UserInfo | null {
  try {
    const raw = localStorage.getItem(AUTH_STORAGE_KEYS.USER)
    if (!raw) return null
    const parsed = JSON.parse(raw)
    if (parsed && typeof parsed === 'object' && 'username' in parsed) {
      return parsed as UserInfo
    }
    safeRemoveItem(AUTH_STORAGE_KEYS.USER)
    return null
  } catch {
    safeRemoveItem(AUTH_STORAGE_KEYS.USER)
    return null
  }
}

/**
 * 原子保存登录 Token 与可选用户信息，保证双键同步一致。
 */
export function saveAuthSession(token: string, user?: UserInfo | null): void {
  safeSetItem(AUTH_STORAGE_KEYS.PRIMARY_TOKEN, token)
  safeSetItem(AUTH_STORAGE_KEYS.LEGACY_TOKEN, token)
  if (user) {
    safeSetItem(AUTH_STORAGE_KEYS.USER, JSON.stringify(user))
    lastVerifiedAt = Date.now()
    verifiedInCurrentPage = true
  }
}

/**
 * 彻底清理本地全部认证凭证并重置内存校验状态。
 */
export function clearAllAuthSession(options: { clearTheme?: boolean; notify?: boolean } = {}): void {
  const { clearTheme = true, notify = true } = options
  safeRemoveItem(AUTH_STORAGE_KEYS.PRIMARY_TOKEN)
  safeRemoveItem(AUTH_STORAGE_KEYS.LEGACY_TOKEN)
  safeRemoveItem(AUTH_STORAGE_KEYS.USER)
  if (clearTheme) {
    safeRemoveItem(AUTH_STORAGE_KEYS.THEME)
  }
  resetVerificationCache()
  if (notify && typeof window !== 'undefined') {
    window.dispatchEvent(new CustomEvent(AUTH_CLEARED_EVENT))
  }
}

/**
 * 当前页面生命周期内是否已完成过服务端探活校验。
 */
export function hasVerifiedInCurrentPage(): boolean {
  return verifiedInCurrentPage
}

/**
 * 重置单飞探活缓存（用于登出或跨标签页凭证变更）。
 */
export function resetVerificationCache(): void {
  inflightVerifyPromise = null
  lastVerifiedAt = 0
  verifiedInCurrentPage = false
}

/**
 * 单飞探活 /api/auth/me：
 * - 200：同步写入最新用户信息并返回 valid
 * - 401/403：明确判定凭据失效并清理全量本地凭证
 * - 5xx 或网络抖动/超时：保留本地凭证并返回 network_error，防止误踢
 */
export async function verifySessionFromServer(
  options: { force?: boolean } = {}
): Promise<SessionVerifyResult> {
  const token = getAuthToken()
  if (!token) {
    resetVerificationCache()
    return { status: 'invalid' }
  }

  const cachedUser = getCachedUser()
  const now = Date.now()
  if (
    !options.force &&
    verifiedInCurrentPage &&
    cachedUser &&
    now - lastVerifiedAt < VERIFY_CACHE_TTL_MS
  ) {
    return { status: 'valid', user: cachedUser }
  }

  if (inflightVerifyPromise) {
    return inflightVerifyPromise
  }

  inflightVerifyPromise = (async (): Promise<SessionVerifyResult> => {
    try {
      const res = await axios.get<UserInfo>('/api/auth/me', {
        headers: { Authorization: `Bearer ${token}` },
        timeout: 10000
      })
      const user = res.data
      if (user && typeof user === 'object' && 'username' in user) {
        saveAuthSession(token, user)
        return { status: 'valid', user }
      }
      return { status: 'network_error', cachedUser: getCachedUser() }
    } catch (error: any) {
      const statusCode = error?.response?.status
      if (statusCode === 401 || statusCode === 403) {
        clearAllAuthSession({ clearTheme: true, notify: true })
        return { status: 'invalid' }
      }
      return { status: 'network_error', cachedUser: getCachedUser() }
    } finally {
      inflightVerifyPromise = null
    }
  })()

  return inflightVerifyPromise
}

