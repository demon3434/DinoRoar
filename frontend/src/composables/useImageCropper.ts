import { nextTick, onMounted, onUnmounted, ref } from 'vue'
import Cropper from 'cropperjs'
import 'cropperjs/dist/cropper.css'
import { showToast } from '@/utils/toast'

export interface UseImageCropperOptions {
  isOpen: () => boolean
  getAspectRatio: () => number
  clipboardFilename?: string
  pasteSuccessTip?: string
  clipboardSuccessTip?: string
  cropperExtraOptions?: Cropper.Options
  onFileLoaded?: (file: File) => void
}

export interface CroppedBlobOptions {
  width?: number
  height?: number
  maxWidth?: number
  maxHeight?: number
  fillColor?: string
}

/**
 * 统一封装 Cropper.js 实例、文件读取、拖拽放图与剪贴板粘贴逻辑。
 */
export function useImageCropper(options: UseImageCropperOptions) {
  const imageRef = ref<HTMLImageElement | null>(null)
  const fileInputRef = ref<HTMLInputElement | null>(null)
  const hasPlaceholder = ref(true)
  let cropperInstance: Cropper | null = null

  function destroyCropper() {
    if (cropperInstance) {
      cropperInstance.destroy()
      cropperInstance = null
    }
  }

  function resetCropper() {
    hasPlaceholder.value = true
    destroyCropper()
    if (imageRef.value) {
      imageRef.value.src = ''
      imageRef.value.style.display = 'none'
    }
    if (fileInputRef.value) {
      fileInputRef.value.value = ''
    }
  }

  function setAspectRatio(ratio: number) {
    if (cropperInstance) {
      cropperInstance.setAspectRatio(ratio)
    }
  }

  function zoomIn() {
    cropperInstance?.zoom(0.1)
  }

  function zoomOut() {
    cropperInstance?.zoom(-0.1)
  }

  function resetCropBox() {
    cropperInstance?.reset()
  }

  function initCropper(imageSrc: string) {
    hasPlaceholder.value = false
    if (!imageRef.value) return
    imageRef.value.src = imageSrc
    imageRef.value.style.display = 'block'
    destroyCropper()

    nextTick(() => {
      if (!imageRef.value) return
      cropperInstance = new Cropper(imageRef.value, {
        aspectRatio: options.getAspectRatio(),
        viewMode: 0,
        dragMode: 'move',
        autoCropArea: 1,
        restore: false,
        toggleDragModeOnDblclick: false,
        ...options.cropperExtraOptions
      })
    })
  }

  function processImageFile(file: File) {
    if (!file.type.startsWith('image/')) {
      showToast('请选择有效的图片文件！', 'warning')
      return
    }
    options.onFileLoaded?.(file)
    const reader = new FileReader()
    reader.onload = (re) => {
      if (re.target?.result) {
        initCropper(re.target.result as string)
      }
    }
    reader.readAsDataURL(file)
  }

  function handleFileSelect(e: Event) {
    const target = e.target as HTMLInputElement
    if (target.files && target.files[0]) {
      processImageFile(target.files[0])
    }
  }

  function handleDragOver(e: DragEvent) {
    e.preventDefault()
  }

  function handleDrop(e: DragEvent) {
    e.preventDefault()
    if (e.dataTransfer?.files?.[0]) {
      processImageFile(e.dataTransfer.files[0])
    }
  }

  async function pasteFromClipboard() {
    try {
      if (navigator.clipboard && navigator.clipboard.read) {
        const items = await navigator.clipboard.read()
        for (const item of items) {
          const imageType = item.types.find((t) => t.startsWith('image/'))
          if (imageType) {
            const blob = await item.getType(imageType)
            const file = new File([blob], options.clipboardFilename || 'clipboard_image.png', {
              type: imageType
            })
            processImageFile(file)
            showToast(options.clipboardSuccessTip || '已从剪贴板读取图片！', 'success')
            return
          }
        }
        showToast('剪贴板中未找到图片数据', 'warning')
      } else {
        showToast('由于浏览器限制，请直接在此弹窗内按 Ctrl + V 粘贴图片！', 'info')
      }
    } catch {
      showToast('直接读取剪贴板受阻，请直接在弹窗内按键盘 Ctrl + V 粘贴！', 'info')
    }
  }

  function handleWindowPaste(e: ClipboardEvent) {
    if (!options.isOpen()) return
    const items = e.clipboardData?.items
    if (!items) return
    for (const item of items) {
      if (item.type.indexOf('image') !== -1) {
        const file = item.getAsFile()
        if (file) {
          processImageFile(file)
          showToast(options.pasteSuccessTip || '已粘贴图片！', 'success')
          break
        }
      }
    }
  }

  function getCroppedBlob(blobOptions: CroppedBlobOptions): Promise<Blob | null> {
    if (!cropperInstance) return Promise.resolve(null)
    const canvasOptions: Cropper.GetCroppedCanvasOptions = {
      fillColor: blobOptions.fillColor,
      imageSmoothingEnabled: true,
      imageSmoothingQuality: 'high'
    }
    if (blobOptions.width !== undefined) canvasOptions.width = blobOptions.width
    if (blobOptions.height !== undefined) canvasOptions.height = blobOptions.height
    if (blobOptions.maxWidth !== undefined) canvasOptions.maxWidth = blobOptions.maxWidth
    if (blobOptions.maxHeight !== undefined) canvasOptions.maxHeight = blobOptions.maxHeight
    const canvas = cropperInstance.getCroppedCanvas(canvasOptions)
    return new Promise((resolve) => {
      canvas.toBlob((blob) => resolve(blob), 'image/png')
    })
  }

  onMounted(() => {
    window.addEventListener('paste', handleWindowPaste)
  })

  onUnmounted(() => {
    window.removeEventListener('paste', handleWindowPaste)
    destroyCropper()
  })

  return {
    imageRef,
    fileInputRef,
    hasPlaceholder,
    hasCropper: () => !!cropperInstance,
    resetCropper,
    setAspectRatio,
    zoomIn,
    zoomOut,
    resetCropBox,
    handleFileSelect,
    handleDragOver,
    handleDrop,
    pasteFromClipboard,
    getCroppedBlob
  }
}

