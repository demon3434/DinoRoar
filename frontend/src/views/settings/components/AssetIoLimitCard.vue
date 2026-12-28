<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import {
  fetchAssetIoConfig,
  resetAssetIoConfig,
  updateAssetIoConfig,
  type AssetIoConfigUpdatePayload
} from '@/api/assetIo'
import { showConfirm } from '@/composables/useConfirm'
import { formatDateTime } from '@/utils/format'
import { showToast } from '@/utils/toast'

const loading = ref(false)
const saving = ref(false)
const resetting = ref(false)
const updatedAt = ref<string | null>(null)
const minImportMb = ref(1)
const minExportMb = ref(0)
const maxLimitMb = ref(10240)

const form = reactive<AssetIoConfigUpdatePayload>({
  sticker_import_max_mb: 50,
  sticker_export_max_mb: 50,
  canvas_import_max_mb: 50,
  canvas_export_max_mb: 50,
  collection_import_max_mb: 100,
  collection_export_max_mb: 100
})

const rows = [
  {
    key: 'sticker',
    label: '🦄 贴纸包',
    desc: '贴纸管理页导入/导出单品类 ZIP',
    importField: 'sticker_import_max_mb' as const,
    exportField: 'sticker_export_max_mb' as const,
    defaultImport: 50,
    defaultExport: 50
  },
  {
    key: 'canvas',
    label: '🖼️ 画布包',
    desc: '画布管理页导入/导出单品类 ZIP',
    importField: 'canvas_import_max_mb' as const,
    exportField: 'canvas_export_max_mb' as const,
    defaultImport: 50,
    defaultExport: 50
  },
  {
    key: 'collection',
    label: '📚 主题合集包',
    desc: '主题合集页综合包导入/导出 ZIP',
    importField: 'collection_import_max_mb' as const,
    exportField: 'collection_export_max_mb' as const,
    defaultImport: 100,
    defaultExport: 100
  }
]

function applyConfig(cfg: any) {
  form.sticker_import_max_mb = Number(cfg.sticker_import_max_mb ?? 50)
  form.sticker_export_max_mb = Number(cfg.sticker_export_max_mb ?? 50)
  form.canvas_import_max_mb = Number(cfg.canvas_import_max_mb ?? 50)
  form.canvas_export_max_mb = Number(cfg.canvas_export_max_mb ?? 50)
  form.collection_import_max_mb = Number(cfg.collection_import_max_mb ?? 100)
  form.collection_export_max_mb = Number(cfg.collection_export_max_mb ?? 100)
  updatedAt.value = cfg.updated_at || null
  minImportMb.value = Number(cfg.min_import_mb ?? 1)
  minExportMb.value = Number(cfg.min_export_mb ?? 0)
  maxLimitMb.value = Number(cfg.max_limit_mb ?? 10240)
}

async function loadConfig() {
  loading.value = true
  try {
    const cfg = await fetchAssetIoConfig()
    applyConfig(cfg)
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    loading.value = false
  }
}

function validateForm(): string | null {
  for (const row of rows) {
    const impVal = Number(form[row.importField])
    const expVal = Number(form[row.exportField])
    if (!Number.isInteger(impVal) || impVal < minImportMb.value || impVal > maxLimitMb.value) {
      return `${row.label}导入上限须为 ${minImportMb.value} ~ ${maxLimitMb.value} 之间的整数 MB`
    }
    if (!Number.isInteger(expVal) || expVal < minExportMb.value || expVal > maxLimitMb.value) {
      return `${row.label}导出上限须为 ${minExportMb.value} ~ ${maxLimitMb.value} 之间的整数 MB（0 表示不限制）`
    }
  }
  return null
}

async function handleSave() {
  const err = validateForm()
  if (err) {
    showToast(err, 'warning')
    return
  }
  saving.value = true
  try {
    const cfg = await updateAssetIoConfig({
      sticker_import_max_mb: Number(form.sticker_import_max_mb),
      sticker_export_max_mb: Number(form.sticker_export_max_mb),
      canvas_import_max_mb: Number(form.canvas_import_max_mb),
      canvas_export_max_mb: Number(form.canvas_export_max_mb),
      collection_import_max_mb: Number(form.collection_import_max_mb),
      collection_export_max_mb: Number(form.collection_export_max_mb)
    })
    applyConfig(cfg)
    showToast('导入导出体积上限配置已保存并立即生效！', 'success')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    saving.value = false
  }
}

async function handleReset() {
  const confirmed = await showConfirm({
    title: '恢复默认体积上限',
    message: '确定要将导入导出上限恢复为默认值（贴纸 50MB / 画布 50MB / 主题合集 100MB）吗？',
    confirmText: '确认恢复',
    type: 'warning'
  })
  if (!confirmed) return
  resetting.value = true
  try {
    const cfg = await resetAssetIoConfig()
    applyConfig(cfg)
    showToast('已恢复默认体积上限配置！', 'success')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    resetting.value = false
  }
}

onMounted(loadConfig)
</script>

<template>
  <section class="card limit-card">
    <div class="limit-head">
      <div>
        <div class="card-title" style="margin-bottom: 4px;">📦 导入导出文件体积上限配置</div>
        <p class="limit-sub">
          按贴纸 / 画布 / 主题合集分别控制 ZIP 上传与导出体积上限，保存后立即热生效（无需重启容器）。导出上限填 <code>0</code> 表示「不限制」。
        </p>
      </div>
      <span v-if="updatedAt" class="limit-updated">更新于 {{ formatDateTime(updatedAt) }}</span>
    </div>

    <div v-if="loading" class="limit-loading">正在加载体积上限配置...</div>

    <div v-else class="limit-table">
      <div class="limit-row limit-row-header">
        <div>资产包类型</div>
        <div>导入上限 (MB)</div>
        <div>导出上限 (MB，0 = 不限制)</div>
      </div>

      <div v-for="row in rows" :key="row.key" class="limit-row">
        <div class="limit-type-col">
          <strong>{{ row.label }}</strong>
          <span>{{ row.desc }}</span>
        </div>

        <div class="limit-input-col">
          <div class="input-with-unit">
            <input
              v-model.number="form[row.importField]"
              type="number"
              class="form-control limit-input"
              :min="minImportMb"
              :max="maxLimitMb"
              step="1"
            />
            <span class="unit">MB</span>
          </div>
          <small>默认 {{ row.defaultImport }} MB</small>
        </div>

        <div class="limit-input-col">
          <div class="input-with-unit">
            <input
              v-model.number="form[row.exportField]"
              type="number"
              class="form-control limit-input"
              :min="minExportMb"
              :max="maxLimitMb"
              step="1"
            />
            <span class="unit">{{ form[row.exportField] === 0 ? '不限' : 'MB' }}</span>
          </div>
          <small>默认 {{ row.defaultExport }} MB · 填 0 不限制</small>
        </div>
      </div>
    </div>

    <div class="limit-actions">
      <button type="button" class="btn btn-outline" :disabled="saving || resetting || loading" @click="handleReset">
        {{ resetting ? '恢复中...' : '↺ 恢复默认' }}
      </button>
      <button type="button" class="btn btn-primary-purple" :disabled="saving || resetting || loading" @click="handleSave">
        {{ saving ? '保存中...' : '💾 保存配置' }}
      </button>
    </div>

    <div class="nginx-tip">
      ⚠️ <strong>外网反代提醒</strong>：若通过 Nginx / 宝塔云 WAF 外网访问上传大体积 ZIP 包，请在反代配置中同步放宽对应接口的 <code>client_max_body_size</code>（建议设为 <code>0</code> 或不小于此处上限）与读写超时（<code>600s</code>），详见仓库文档 <code>docs/nginx_waf_media_optimization.md</code>。
    </div>
  </section>
</template>

<style scoped>
.limit-card {
  width: 100%;
  min-width: 0;
  border: 1px solid var(--card-border);
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.limit-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
}

.limit-sub {
  margin: 0;
  font-size: 0.84rem;
  color: var(--text-muted);
  line-height: 1.55;
}

.limit-updated {
  font-size: 0.74rem;
  color: var(--text-muted);
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  padding: 3px 10px;
  border-radius: 999px;
  white-space: nowrap;
}

.limit-loading {
  padding: 20px 0;
  color: var(--text-muted);
  font-size: 0.88rem;
}

.limit-table {
  display: flex;
  flex-direction: column;
  border: 1px solid var(--card-border);
  border-radius: 12px;
  overflow: hidden;
}

.limit-row {
  display: grid;
  grid-template-columns: minmax(180px, 1.3fr) minmax(150px, 1fr) minmax(170px, 1fr);
  gap: 14px;
  align-items: center;
  padding: 14px 16px;
  border-top: 1px solid var(--card-border);
}

.limit-row-header {
  border-top: none;
  background: var(--surface-subtle);
  font-size: 0.78rem;
  font-weight: 800;
  color: var(--text-muted);
  padding: 10px 16px;
}

.limit-type-col {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.limit-type-col strong {
  font-size: 0.9rem;
  color: var(--text-main);
}

.limit-type-col span {
  font-size: 0.75rem;
  color: var(--text-muted);
}

.limit-input-col {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.limit-input-col small {
  font-size: 0.72rem;
  color: var(--text-muted);
}

.input-with-unit {
  display: flex;
  align-items: center;
  gap: 6px;
}

.limit-input {
  width: 110px;
  height: 36px;
  padding: 0 10px;
  margin: 0;
  font-size: 0.88rem;
  font-weight: 700;
}

.unit {
  font-size: 0.78rem;
  font-weight: 700;
  color: var(--text-muted);
  white-space: nowrap;
}

.limit-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.nginx-tip {
  font-size: 0.78rem;
  line-height: 1.55;
  color: var(--text-muted);
  padding: 11px 14px;
  border-radius: 10px;
  background: rgba(245, 158, 11, 0.08);
  border: 1px solid rgba(245, 158, 11, 0.28);
}

@media (max-width: 720px) {
  .limit-row {
    grid-template-columns: 1fr;
  }
  .limit-row-header {
    display: none;
  }
}
</style>

