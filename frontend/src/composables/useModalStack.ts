import { onUnmounted, watch } from 'vue'

interface ModalEntry {
  id: symbol
  close: () => void | Promise<void>
}

const modalStack: ModalEntry[] = []
let listenerAttached = false

function handleGlobalKeyDown(e: KeyboardEvent) {
  if (e.key !== 'Escape' || modalStack.length === 0) return
  const top = modalStack[modalStack.length - 1]
  if (!top) return
  e.preventDefault()
  e.stopPropagation()
  void top.close()
}

function ensureGlobalListener() {
  if (!listenerAttached && typeof window !== 'undefined') {
    window.addEventListener('keydown', handleGlobalKeyDown)
    listenerAttached = true
  }
}

/**
 * 将弹窗注册到全局 LIFO 弹窗栈，确保按下 Escape 时仅关闭最顶层弹窗。
 */
export function useModalStack(isOpen: () => boolean, onClose: () => void | Promise<void>) {
  const id = Symbol('modal')

  function pushToStack() {
    ensureGlobalListener()
    if (!modalStack.some((item) => item.id === id)) {
      modalStack.push({ id, close: onClose })
    }
  }

  function removeFromStack() {
    const idx = modalStack.findIndex((item) => item.id === id)
    if (idx !== -1) {
      modalStack.splice(idx, 1)
    }
  }

  watch(
    isOpen,
    (open) => {
      if (open) {
        pushToStack()
      } else {
        removeFromStack()
      }
    },
    { immediate: true }
  )

  onUnmounted(() => {
    removeFromStack()
  })
}

/**
 * 遮罩层防拖拽误触守卫：仅当 mousedown 与 click 均落于遮罩元素本身时才触发关闭。
 */
export function useBackdropClose(onClose: () => void) {
  let mouseDownOnBackdrop = false

  function onBackdropMouseDown(e: MouseEvent) {
    mouseDownOnBackdrop = e.target === e.currentTarget
  }

  function onBackdropClick(e: MouseEvent) {
    if (mouseDownOnBackdrop && e.target === e.currentTarget) {
      onClose()
    }
    mouseDownOnBackdrop = false
  }

  return {
    onBackdropMouseDown,
    onBackdropClick
  }
}

