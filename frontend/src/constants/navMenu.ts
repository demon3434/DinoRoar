export type GroupKey = 'users' | 'stickers' | 'promotions' | 'checkin' | 'system' | 'personal'

export interface NavTopLink {
  key: string
  to: string
  emoji: string
  label: string
}

export interface NavMenuItem {
  to: string
  label: string
}

export interface NavMenuGroup {
  key: GroupKey
  emoji: string
  label: string
  matchPrefixes: string[]
  children: NavMenuItem[]
}

export const ADMIN_TOP_LINKS: NavTopLink[] = [
  {
    key: 'dashboard',
    to: '/admin/dashboard',
    emoji: '📊',
    label: '首页看板'
  }
]

export const DEFAULT_OPEN_GROUPS: Record<GroupKey, boolean> = {
  users: false,
  stickers: false,
  promotions: false,
  checkin: false,
  system: false,
  personal: false
}

export const ADMIN_NAV_GROUPS: NavMenuGroup[] = [
  {
    key: 'users',
    emoji: '👥',
    label: '账户管理',
    matchPrefixes: ['/admin/users'],
    children: [{ to: '/admin/users', label: '👦 账号列表' }]
  },
  {
    key: 'stickers',
    emoji: '🎨',
    label: '手账资产管理',
    matchPrefixes: ['/admin/collections', '/admin/stickers', '/admin/canvases'],
    children: [
      { to: '/admin/collections', label: '📚 主题合集管理' },
      { to: '/admin/stickers', label: '🦄 贴纸管理' },
      { to: '/admin/canvases', label: '🖼️ 画布管理' }
    ]
  },
  {
    key: 'promotions',
    emoji: '🎉',
    label: '活动运营',
    matchPrefixes: ['/admin/promotions', '/admin/energy-boosts'],
    children: [
      { to: '/admin/promotions', label: '🏷️ 商城优惠活动管理' },
      { to: '/admin/energy-boosts', label: '⚡ 蛋能量加倍活动' }
    ]
  },
  {
    key: 'checkin',
    emoji: '🥚',
    label: '签到与能量',
    matchPrefixes: ['/admin/checkin', '/admin/energy'],
    children: [
      { to: '/admin/checkin', label: '🥚 签到与能量配置' },
      { to: '/admin/energy/ledger', label: '📜 蛋能量流水账本' }
    ]
  },
  {
    key: 'system',
    emoji: '⚙️',
    label: '系统维护',
    matchPrefixes: ['/admin/ai', '/admin/maintenance', '/admin/stt-models', '/admin/app-update'],
    children: [
      { to: '/admin/ai', label: '🦕 写作伙伴配置' },
      { to: '/admin/app-update', label: '📱 客户端更新' },
      { to: '/admin/stt-models', label: '🎙️ 语音模型管理' },
      { to: '/admin/maintenance', label: '🧹 系统维护与限额' }
    ]
  },
  {
    key: 'personal',
    emoji: '🔧',
    label: '个人设置',
    matchPrefixes: ['/admin/password', '/admin/theme'],
    children: [
      { to: '/admin/password', label: '🔒 修改安全密码' },
      { to: '/admin/theme', label: '🎨 个性化主题色' }
    ]
  }
]

export function isGroupActive(group: NavMenuGroup, path: string): boolean {
  return group.matchPrefixes.some((prefix) => path.startsWith(prefix))
}

export function getGroupFromPath(path: string): GroupKey | null {
  const matched = ADMIN_NAV_GROUPS.find((group) => isGroupActive(group, path))
  return matched ? matched.key : null
}
