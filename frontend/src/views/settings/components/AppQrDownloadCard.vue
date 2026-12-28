<script setup lang="ts">
import { computed, ref } from 'vue'
import QrCodeBox from '@/components/common/QrCodeBox.vue'

const props = defineProps<{
  versionName: string
}>()

const emit = defineEmits<{
  (e: 'copy', text: string, tip: string): void
}>()

// 扫码域名基址配置
const originInput = ref(window.location.origin)

const normalizedOrigin = computed(() => {
  const raw = (originInput.value || '').trim().replace(/\/+$/, '')
  return raw || window.location.origin
})

const downloadPageUrl = computed(() => `${normalizedOrigin.value}/app/download`)
const directApkUrl = computed(() => `${normalizedOrigin.value}/api/app-update/download`)

function resetOrigin() {
  originInput.value = window.location.origin
}
</script>

<template>
  <aside class="right-col">
    <section class="card panel qr-panel">
      <div class="panel-head">
        <span class="card-title">📲 手机扫码下载</span>
      </div>
      <p class="qr-desc">
        二维码指向轻量落地页 <code>/app/download</code>，微信/QQ 扫码将自动提示在默认浏览器中打开。
      </p>

      <QrCodeBox
        :url="downloadPageUrl"
        :size="208"
        :download-filename="`DinoRoar-${props.versionName || 'latest'}-qr.png`"
      />

      <div class="origin-config">
        <label class="form-label" for="originInput">二维码访问域名 / 地址前缀</label>
        <div class="origin-row">
          <input
            id="originInput"
            v-model="originInput"
            type="text"
            class="form-input"
            placeholder="例如：https://dino.example.com"
          />
          <button type="button" class="btn btn-outline btn-sm" @click="resetOrigin">恢复当前</button>
        </div>
        <p class="origin-hint">在内网打开后台时，可临时改为外网域名生成二维码发送给家人。</p>
      </div>

      <div class="quick-links">
        <a :href="downloadPageUrl" target="_blank" rel="noopener" class="btn btn-outline link-btn">
          🔗 打开下载落地页
        </a>
        <button
          type="button"
          class="btn btn-outline link-btn"
          @click="emit('copy', directApkUrl, '已复制 APK 直链')"
        >
          📎 复制 APK 直链
        </button>
      </div>
    </section>
  </aside>
</template>

<style scoped>
.panel { border: 1px solid var(--card-border); padding: 18px 20px; display: flex; flex-direction: column; gap: 13px; }
.panel-head { display: flex; align-items: center; justify-content: space-between; gap: 10px; flex-wrap: wrap; }
.qr-panel { align-items: stretch; }
.qr-desc { font-size: 0.82rem; color: var(--text-muted); line-height: 1.55; margin: 0; }
.origin-config { display: flex; flex-direction: column; gap: 6px; }
.form-label { font-size: 0.82rem; font-weight: 700; color: var(--text-main); }
.form-input { width: 100%; border-radius: 10px; border: 1px solid var(--card-border); background: var(--surface-subtle, rgba(0, 0, 0, 0.16)); color: var(--text-main); padding: 10px 12px; font-size: 0.86rem; box-sizing: border-box; font-family: inherit; }
.origin-row { display: flex; gap: 8px; }
.origin-hint { font-size: 0.74rem; color: var(--text-muted); margin: 0; }
.quick-links { display: flex; flex-direction: column; gap: 8px; }
.link-btn { text-align: center; text-decoration: none; justify-content: center; }
.btn-sm { padding: 5px 11px; font-size: 0.78rem; }
</style>

