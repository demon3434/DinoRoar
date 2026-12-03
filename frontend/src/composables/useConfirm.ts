import { reactive } from 'vue'

export type ConfirmType = 'danger' | 'primary' | 'warning'

export interface ConfirmOptions {
  title?: string
  message: string
  confirmText?: string
  cancelText?: string
  type?: ConfirmType
}

export const confirmState = reactive<{
  open: boolean
  title: string
  message: string
  confirmText: string
  cancelText: string
  type: ConfirmType
}>({
  open: false,
  title: '✨ 温馨提示',
  message: '确定要执行此操作吗？',
  confirmText: '确定',
  cancelText: '取消',
  type: 'primary'
})

let activeResolver: ((confirmed: boolean) => void) | null = null

/**
 * 命令式调起全局确认弹窗，返回用户是否确认。
 */
export function showConfirm(options: ConfirmOptions): Promise<boolean> {
  if (activeResolver) {
    activeResolver(false)
    activeResolver = null
  }

  confirmState.title = options.title ?? '✨ 温馨提示'
  confirmState.message = options.message
  confirmState.confirmText = options.confirmText ?? '确定'
  confirmState.cancelText = options.cancelText ?? '取消'
  confirmState.type = options.type ?? 'primary'
  confirmState.open = true

  return new Promise<boolean>((resolve) => {
    activeResolver = resolve
  })
}

export function resolveConfirm(result: boolean) {
  confirmState.open = false
  if (activeResolver) {
    const resolve = activeResolver
    activeResolver = null
    resolve(result)
  }
}

