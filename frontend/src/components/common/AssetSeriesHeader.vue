<script setup lang="ts">
import { computed } from 'vue'

const props = withDefaults(
  defineProps<{
    title: string
    searchKeyword: string
    importLabel: string
    isExportMode: boolean
    selectedExportCount: number
    allExportSelected: boolean
  }>(),
  {}
)

const emit = defineEmits<{
  (e: 'update:searchKeyword', val: string): void
  (e: 'trigger-import'): void
  (e: 'toggle-export-mode'): void
  (e: 'toggle-select-all-export'): void
  (e: 'submit-export'): void
  (e: 'create-series'): void
}>()

const keywordProxy = computed({
  get: () => props.searchKeyword,
  set: (val: string) => emit('update:searchKeyword', val)
})
</script>

<template>
  <header class="asset-series-header">
    <div>
      <h2 class="asset-series-title">{{ title }}</h2>
    </div>

    <div class="asset-series-actions">
      <input
        v-model="keywordProxy"
        type="text"
        placeholder="🔍 搜索筛选..."
        class="form-control asset-search-input"
      />

      <div v-if="!isExportMode" class="asset-btn-group">
        <button class="btn-outline-purple asset-action-btn" @click="emit('trigger-import')">
          {{ importLabel }}
        </button>
        <button class="btn-outline-purple asset-action-btn" @click="emit('toggle-export-mode')">
          📦 批量导出
        </button>
        <button class="btn btn-primary-purple asset-primary-btn" @click="emit('create-series')">
          + 新建系列
        </button>
      </div>

      <div v-else class="asset-btn-group">
        <label class="export-select-all-label">
          <input
            type="checkbox"
            :checked="allExportSelected"
            class="export-select-all-checkbox"
            @change="emit('toggle-select-all-export')"
          />
          全选
        </label>
        <button class="btn btn-primary-purple asset-primary-btn" @click="emit('submit-export')">
          🚀 确认导出 ({{ selectedExportCount }})
        </button>
        <button class="logout-btn asset-action-btn" @click="emit('toggle-export-mode')">
          退出导出
        </button>
      </div>
    </div>
  </header>
</template>

<style scoped>
.asset-series-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.asset-series-title {
  font-size: 1.4rem;
  font-weight: 800;
  margin: 0;
  color: var(--text-main);
}

.asset-series-actions {
  display: flex;
  gap: 12px;
  align-items: center;
  flex-wrap: wrap;
}

.asset-search-input {
  width: 150px;
  height: 38px;
  padding: 0 12px;
  margin: 0;
  font-size: 0.82rem;
}

.asset-btn-group {
  display: flex;
  gap: 12px;
  align-items: center;
}

.asset-action-btn {
  margin: 0;
  white-space: nowrap;
  height: 38px;
  padding: 0 14px;
}

.asset-primary-btn {
  margin: 0;
  white-space: nowrap;
  height: 38px;
  padding: 0 16px;
}

.export-select-all-label {
  font-size: 0.82rem;
  cursor: pointer;
  color: #7c3aed;
  font-weight: 800;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.export-select-all-checkbox {
  accent-color: #7c3aed;
  width: 16px;
  height: 16px;
  cursor: pointer;
}
</style>

