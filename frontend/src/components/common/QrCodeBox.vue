<script setup lang="ts">
import { ref, watch } from 'vue'
import QRCode from 'qrcode'
import { showToast } from '@/utils/toast'

const props = withDefaults(
  defineProps<{
    url: string
    size?: number
    downloadFilename?: string
    showActions?: boolean
  }>(),
  {
    size: 200,
    downloadFilename: 'dinoroar-download-qr.png',
    showActions: true
  }
)

const qrDataUrl = ref('')
const renderError = ref('')

async function renderQr() {
  const target = (props.url || '').trim()
  if (!target) {
    qrDataUrl.value = ''
    renderError.value = ''
    return
  }
  try {
    qrDataUrl.value = await QRCode.toDataURL(target, {
      width: props.size,
      margin: 2,
      errorCorrectionLevel: 'M',
      color: {
        dark: '#0f172a',
        light: '#ffffff'
      }
    })
    renderError.value = ''
  } catch {
    qrDataUrl.value = ''
    renderError.value = '二维码生成失败，请检查链接格式'
  }
}

watch(() => [props.url, props.size], renderQr, { immediate: true })

async function copyUrl() {
  const target = (props.url || '').trim()
  if (!target) return
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(target)
    } else {
      const textarea = document.createElement('textarea')
      textarea.value = target
      textarea.style.position = 'fixed'
      textarea.style.opacity = '0'
      document.body.appendChild(textarea)
      textarea.select()
      document.execCommand('copy')
      document.body.removeChild(textarea)
    }
    showToast('已复制下载链接', 'success')
  } catch {
    showToast('复制失败，请手动选中链接复制', 'warning')
  }
}

function saveQrImage() {
  if (!qrDataUrl.value) return
  const link = document.createElement('a')
  link.href = qrDataUrl.value
  link.download = props.downloadFilename
  document.body.appendChild(link)
  link.click()
  document.body.removeChild(link)
  showToast('已保存二维码图片', 'success')
}
</script>

<template>
  <div class="qr-box">
    <div class="qr-frame" :style="{ width: `${size + 16}px`, height: `${size + 16}px` }">
      <img v-if="qrDataUrl" :src="qrDataUrl" :width="size" :height="size" alt="下载二维码" class="qr-img" />
      <div v-else class="qr-empty">{{ renderError || '暂无链接' }}</div>
    </div>

    <div v-if="showActions && qrDataUrl" class="qr-actions">
      <button type="button" class="btn btn-outline qr-btn" @click="copyUrl">📋 复制链接</button>
      <button type="button" class="btn btn-outline qr-btn" @click="saveQrImage">💾 保存二维码</button>
    </div>
  </div>
</template>

<style scoped>
.qr-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
}

.qr-frame {
  display: flex;
  align-items: center;
  justify-content: center;
  background: #ffffff;
  border-radius: 14px;
  padding: 8px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.22);
}

.qr-img {
  display: block;
  border-radius: 8px;
}

.qr-empty {
  font-size: 0.78rem;
  color: #475569;
  text-align: center;
  padding: 12px;
}

.qr-actions {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
  justify-content: center;
}

.qr-btn {
  padding: 6px 12px;
  font-size: 0.8rem;
  border-radius: 8px;
}
</style>

