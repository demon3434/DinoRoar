<script setup lang="ts">
import { Trash2 } from 'lucide-vue-next'

withDefaults(
  defineProps<{
    isActive: boolean
    isBuiltin: boolean
    assetNoun?: string
    showMoveCollection?: boolean
  }>(),
  {
    assetNoun: '系列',
    showMoveCollection: false
  }
)

const emit = defineEmits<{
  (e: 'toggle-active', ev: Event): void
  (e: 'edit-series'): void
  (e: 'move-collection', ev: Event): void
  (e: 'delete', ev: Event): void
}>()
</script>

<template>
  <!-- 底部极简三图标操作栏：启停 -> 重命名 -> 删除 -->
  <div class="folder-btn-bar series-action-bar" @click.stop>
    <button
      type="button"
      class="series-action-btn btn-status-toggle"
      :class="{ 'btn-enable': !isActive }"
      :title="isActive ? '停用此系列' : '启用此系列'"
      @click="emit('toggle-active', $event)"
    >
      <span v-if="isActive" aria-hidden="true">🚫</span>
      <svg
        v-else
        width="14"
        height="14"
        viewBox="0 0 24 24"
        fill="none"
        stroke="#10b981"
        stroke-width="2.5"
        stroke-linecap="round"
        stroke-linejoin="round"
        aria-hidden="true"
      >
        <path d="M3 12a9 9 0 1 0 3-6.7L3 8" />
        <path d="M3 3v5h5" />
      </svg>
    </button>

    <button
      type="button"
      class="series-action-btn edit-btn"
      title="编辑系列（名称 / 所属主题合集 / 排序）"
      @click="emit('edit-series')"
    >
      ✏️
    </button>

    <button
      v-if="showMoveCollection"
      type="button"
      class="series-action-btn"
      title="移动到其他主题合集"
      @click="emit('move-collection', $event)"
    >
      ⇄
    </button>

    <button
      v-if="isBuiltin"
      type="button"
      class="series-action-btn del-btn disabled"
      disabled
      :title="`系统内置${assetNoun}不可删除，但可以停用`"
    >
      <Trash2 :size="15" :stroke-width="2.2" aria-hidden="true" />
    </button>
    <button
      v-else
      type="button"
      class="series-action-btn del-btn"
      :title="`删除此${assetNoun}`"
      @click="emit('delete', $event)"
    >
      <Trash2 :size="15" :stroke-width="2.2" aria-hidden="true" />
    </button>
  </div>
</template>

