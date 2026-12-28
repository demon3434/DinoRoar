<script setup lang="ts">
export type ProfileQuickFilter = 'all' | 'pinned' | 'vision' | 'text'
export type ProfileViewMode = 'list' | 'grid'

defineProps<{
  search: string
  quickFilter: ProfileQuickFilter
  hostFilter: string
  viewMode: ProfileViewMode
  hosts: string[]
  counts: { all: number; pinned: number; vision: number; text: number }
  matchedCount: number
}>()

const emit = defineEmits<{
  (e: 'update:search', val: string): void
  (e: 'update:quickFilter', val: ProfileQuickFilter): void
  (e: 'update:hostFilter', val: string): void
  (e: 'update:viewMode', val: ProfileViewMode): void
  (e: 'reset'): void
}>()

const filterItems: Array<{ key: ProfileQuickFilter; label: string }> = [
  { key: 'all', label: '全部' },
  { key: 'pinned', label: '⭐ 常用' },
  { key: 'vision', label: '📷 看图' },
  { key: 'text', label: '📝 纯文' }
]
</script>

<template>
  <div class="profiles-toolbar">
    <div class="search-wrap">
      <input
        :value="search"
        type="text"
        class="form-control search-input"
        placeholder="搜索名称 / Model ID / 端口 / 备注 / 标签..."
        @input="emit('update:search', ($event.target as HTMLInputElement).value)"
      />
      <button
        v-if="search"
        type="button"
        class="clear-x"
        title="清空搜索"
        @click="emit('update:search', '')"
      >
        ✕
      </button>
    </div>

    <div class="pill-group">
      <button
        v-for="f in filterItems"
        :key="f.key"
        type="button"
        class="filter-pill"
        :class="{ active: quickFilter === f.key }"
        @click="emit('update:quickFilter', f.key)"
      >
        {{ f.label }}
        <span class="pill-cnt">{{ counts[f.key] }}</span>
      </button>
    </div>

    <select
      v-if="hosts.length > 1 || hostFilter"
      :value="hostFilter"
      class="form-control host-select"
      title="按服务节点主机筛选"
      @change="emit('update:hostFilter', ($event.target as HTMLSelectElement).value)"
    >
      <option value="">全部主机（{{ hosts.length }}）</option>
      <option v-for="h in hosts" :key="h" :value="h">{{ h }}</option>
    </select>

    <button
      v-if="search || quickFilter !== 'all' || hostFilter"
      type="button"
      class="btn-reset"
      @click="emit('reset')"
    >
      重置筛选（{{ matchedCount }}）
    </button>

    <div class="view-toggle" role="group" aria-label="视图切换">
      <button
        type="button"
        class="vt-btn"
        :class="{ active: viewMode === 'list' }"
        title="紧凑清单视图（适合多模型快速定位）"
        @click="emit('update:viewMode', 'list')"
      >
        ☰ 列表
      </button>
      <button
        type="button"
        class="vt-btn"
        :class="{ active: viewMode === 'grid' }"
        title="卡片网格视图"
        @click="emit('update:viewMode', 'grid')"
      >
        ⊞ 卡片
      </button>
    </div>
  </div>
</template>

<style scoped>
.profiles-toolbar { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; padding: 10px 12px; border-radius: 10px; background: var(--surface-subtle); border: 1px solid var(--card-border); }
.search-wrap { position: relative; flex: 1 1 210px; min-width: 180px; }
.search-input { height: 34px; padding: 0 28px 0 11px; font-size: 0.8rem; }
.clear-x { position: absolute; right: 7px; top: 50%; transform: translateY(-50%); border: none; background: transparent; color: var(--text-muted); font-size: 0.78rem; cursor: pointer; padding: 2px 4px; }
.clear-x:hover { color: var(--text-main); }
.pill-group { display: flex; align-items: center; gap: 5px; flex-wrap: wrap; }
.filter-pill { display: inline-flex; align-items: center; gap: 4px; height: 30px; padding: 0 10px; border-radius: 999px; border: 1px solid var(--card-border); background: var(--surface-elevated); color: var(--text-muted); font-size: 0.75rem; font-weight: 700; cursor: pointer; transition: all 0.14s ease; white-space: nowrap; }
.filter-pill:hover { color: var(--text-main); border-color: var(--primary); }
.filter-pill.active { background: var(--primary); border-color: var(--primary); color: #fff; }
.pill-cnt { font-size: 0.68rem; opacity: 0.82; }
.host-select { height: 34px; width: auto; min-width: 140px; max-width: 210px; padding: 0 28px 0 10px; font-size: 0.76rem; }
.btn-reset { border: none; background: transparent; color: var(--primary); font-size: 0.74rem; font-weight: 700; cursor: pointer; padding: 0 6px; white-space: nowrap; }
.view-toggle { display: inline-flex; border: 1px solid var(--card-border); border-radius: 8px; overflow: hidden; margin-left: auto; background: var(--surface-elevated); }
.vt-btn { border: none; background: transparent; color: var(--text-muted); font-size: 0.74rem; font-weight: 700; padding: 5px 10px; cursor: pointer; white-space: nowrap; }
.vt-btn + .vt-btn { border-left: 1px solid var(--card-border); }
.vt-btn.active { background: var(--primary); color: #fff; }
@media (max-width: 720px) { .view-toggle { margin-left: 0; } }
</style>

