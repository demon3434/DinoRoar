<script setup lang="ts">
withDefaults(
  defineProps<{
    total: number
    page: number
    totalPages: number
    pageSize: number
    totalNoun?: string
    unitLabel?: string
    pageSizeOptions?: number[]
  }>(),
  {
    totalNoun: '条记录',
    unitLabel: '条',
    pageSizeOptions: () => [10, 20, 50, 100]
  }
)

const emit = defineEmits<{
  (e: 'change-page', page: number): void
  (e: 'change-page-size', size: number): void
}>()
</script>

<template>
  <div class="pagination-footer">
    <div class="footer-left">
      <span>共 <strong style="color: var(--text-main);">{{ total }}</strong> {{ totalNoun }}</span>
      <span class="footer-divider">|</span>
      <label class="page-size-label">
        <span>每页显示</span>
        <select
          :value="pageSize"
          class="page-size-select"
          @change="emit('change-page-size', Number(($event.target as HTMLSelectElement).value))"
        >
          <option v-for="opt in pageSizeOptions" :key="opt" :value="opt">
            {{ opt }} {{ unitLabel }}
          </option>
        </select>
      </label>
    </div>

    <div class="footer-right">
      <button
        type="button"
        class="btn-sm"
        :disabled="page <= 1"
        :style="page <= 1 ? 'opacity: 0.5; cursor: not-allowed;' : ''"
        @click="emit('change-page', page - 1)"
      >
        上一页
      </button>
      <span class="page-count-text">{{ page }} / {{ totalPages }}</span>
      <button
        type="button"
        class="btn-sm"
        :disabled="page >= totalPages"
        :style="page >= totalPages ? 'opacity: 0.5; cursor: not-allowed;' : ''"
        @click="emit('change-page', page + 1)"
      >
        下一页
      </button>
    </div>
  </div>
</template>

<style scoped>
.pagination-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 18px;
  border-top: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  font-size: 0.85rem;
  color: var(--text-muted, #64748b);
  flex-wrap: wrap;
  gap: 12px;
}

.footer-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.footer-divider {
  color: var(--card-border, rgba(0, 0, 0, 0.15));
}

.page-size-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 0.82rem;
}

.page-size-select {
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  border: 1px solid var(--input-border, rgba(0, 0, 0, 0.12));
  color: var(--text-main);
  border-radius: 6px;
  padding: 0 6px;
  height: 28px;
  line-height: 1.3;
  font-size: 0.82rem;
  outline: none;
  cursor: pointer;
}

.footer-right {
  display: flex;
  align-items: center;
  gap: 8px;
}

.page-count-text {
  font-weight: 700;
  color: var(--text-main);
  padding: 0 4px;
}
</style>

