<script setup lang="ts">
import { computed, ref } from 'vue'
import type { AiTemplateHealth7dItemDto } from '@/api/aiAdmin'

const props = defineProps<{
  items: AiTemplateHealth7dItemDto[]
}>()

const expanded = ref(false)

const abnormalCount = computed(() =>
  props.items.filter((it) => it.failed_count > 0 || it.truncated_count > 0 || it.timeout_count > 0).length
)

function formatDuration(ms: number): string {
  if (!ms || ms <= 0) return '0 ms'
  if (ms >= 1000) return `${(ms / 1000).toFixed(1)} s`
  return `${ms} ms`
}
</script>

<template>
  <div class="tpl-health-panel">
    <button
      type="button"
      class="tpl-health-toggle"
      :aria-expanded="expanded"
      @click="expanded = !expanded"
    >
      <div class="tpl-health-title">
        <span>📉 近 7 天按文学模板失败/截断统计</span>
        <span class="tpl-summary-chip">
          共 {{ items.length }} 套模板调用
          <template v-if="abnormalCount > 0"> · 异常 {{ abnormalCount }} 套</template>
        </span>
      </div>
      <span class="tpl-chevron">{{ expanded ? '收起 ▲' : '展开 ▼' }}</span>
    </button>

    <div v-if="expanded" class="tpl-health-body">
      <div v-if="items.length === 0" class="tpl-empty">
        近 7 天暂无带模板归因的新调用记录（历史存量记录未记录模板 ID）。
      </div>
      <div v-else class="tpl-table-wrap">
        <table class="tpl-table">
          <thead>
            <tr>
              <th>文学模板</th>
              <th class="num">调用数</th>
              <th class="num">失败</th>
              <th class="num">截断</th>
              <th class="num">超时</th>
              <th class="num">失败率</th>
              <th class="num">均输出 tok</th>
              <th class="num">均耗时</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="row in items"
              :key="row.template_id"
              :class="{ 'row-warn': row.truncated_count > 0 || row.failure_rate >= 10 }"
            >
              <td>
                <span class="tpl-name">{{ row.template_name }}</span>
                <span class="tpl-id">#{{ row.template_id }}</span>
              </td>
              <td class="num">{{ row.total_calls }}</td>
              <td class="num" :class="{ 'val-bad': row.failed_count > 0 }">{{ row.failed_count }}</td>
              <td class="num" :class="{ 'val-warn': row.truncated_count > 0 }">{{ row.truncated_count }}</td>
              <td class="num" :class="{ 'val-warn': row.timeout_count > 0 }">{{ row.timeout_count }}</td>
              <td class="num">{{ row.failure_rate.toFixed(1) }}%</td>
              <td class="num">{{ row.avg_completion_tokens }}</td>
              <td class="num">{{ formatDuration(row.avg_duration_ms) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>
  </div>
</template>

<style scoped>
.tpl-health-panel { border: 1px solid var(--card-border); border-radius: 12px; background: var(--surface-elevated); overflow: hidden; }
.tpl-health-toggle { width: 100%; border: none; background: transparent; padding: 11px 14px; display: flex; justify-content: space-between; align-items: center; gap: 10px; cursor: pointer; color: var(--text-main); text-align: left; }
.tpl-health-toggle:hover { background: var(--surface-subtle); }
.tpl-health-title { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 0.8rem; font-weight: 700; }
.tpl-summary-chip { font-size: 0.72rem; font-weight: 600; color: var(--text-muted); padding: 1px 8px; border-radius: 999px; background: var(--surface-subtle); border: 1px solid var(--card-border); }
.tpl-chevron { font-size: 0.74rem; color: var(--text-muted); white-space: nowrap; }
.tpl-health-body { border-top: 1px solid var(--card-border); padding: 10px 14px 12px; }
.tpl-empty { font-size: 0.78rem; color: var(--text-muted); text-align: center; padding: 10px 0; }
.tpl-table-wrap { width: 100%; overflow-x: auto; }
.tpl-table { width: 100%; border-collapse: collapse; font-size: 0.76rem; }
.tpl-table th, .tpl-table td { padding: 7px 8px; border-bottom: 1px solid var(--card-border); text-align: left; white-space: nowrap; }
.tpl-table th { font-weight: 700; color: var(--text-muted); background: var(--surface-subtle); }
.tpl-table tbody tr:last-child td { border-bottom: none; }
.tpl-table .num { text-align: right; font-variant-numeric: tabular-nums; }
.tpl-name { font-weight: 600; color: var(--text-main); }
.tpl-id { margin-left: 6px; font-size: 0.7rem; color: var(--text-muted); font-family: monospace; }
.row-warn { background: rgba(245, 158, 11, 0.06); }
.val-bad { color: #ef4444; font-weight: 700; }
.val-warn { color: #d97706; font-weight: 700; }
</style>

