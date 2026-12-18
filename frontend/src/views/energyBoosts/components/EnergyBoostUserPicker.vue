<script setup lang="ts">
import { ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import type { UserOption } from '@/api/energy'

const props = defineProps<{
  open: boolean
  users: UserOption[]
  selectedIds: number[]
}>()

const emit = defineEmits<{
  (e: 'update:open', val: boolean): void
  (e: 'confirm', ids: number[]): void
}>()

const draftIds = ref<number[]>([])

watch(
  () => props.open,
  (isOpen) => {
    if (isOpen) {
      draftIds.value = [...props.selectedIds]
    }
  },
  { immediate: true }
)

function toggleUser(uid: number) {
  const idx = draftIds.value.indexOf(uid)
  if (idx >= 0) {
    draftIds.value.splice(idx, 1)
  } else {
    draftIds.value.push(uid)
  }
}

function handleConfirm() {
  emit('confirm', [...draftIds.value])
  emit('update:open', false)
}
</script>

<template>
  <BaseModal
    :open="open"
    :z-index="1100"
    dialog-style="max-width: 460px; width: 92%; max-height: 80vh; display: flex; flex-direction: column; overflow: hidden; padding: 18px 22px; border-radius: 16px;"
    @close="emit('update:open', false)"
  >
    <div style="display: flex; justify-content: space-between; align-items: center; padding-bottom: 10px; border-bottom: 1px solid var(--card-border);">
      <span style="font-weight: 800; font-size: 1rem; color: var(--text-main);">👦 选择参与加倍的孩子账号</span>
      <span class="modal-close-icon" title="关闭" @click="emit('update:open', false)">✕</span>
    </div>

    <div style="padding: 12px 0; overflow-y: auto; flex: 1; display: flex; flex-direction: column; gap: 8px;">
      <div v-if="users.length === 0" style="text-align: center; padding: 24px; color: var(--text-muted); font-size: 0.85rem;">
        暂无普通孩子账号
      </div>
      <label
        v-for="u in users"
        :key="u.id"
        class="user-pick-row"
        :class="{ checked: draftIds.includes(u.id) }"
      >
        <input type="checkbox" :checked="draftIds.includes(u.id)" @change="toggleUser(u.id)" />
        <span style="font-weight: 700; color: var(--text-main);">{{ u.nickname || u.username }}</span>
        <span style="font-size: 0.78rem; color: var(--text-muted);">@{{ u.username }}</span>
      </label>
    </div>

    <div style="padding-top: 12px; border-top: 1px solid var(--card-border); display: flex; justify-content: space-between; align-items: center;">
      <span style="font-size: 0.8rem; color: var(--text-muted);">已选 {{ draftIds.length }} 位孩子</span>
      <div style="display: flex; gap: 10px;">
        <button type="button" class="btn-outline-purple" style="padding: 5px 14px;" @click="emit('update:open', false)">
          取消
        </button>
        <button type="button" class="btn btn-primary-purple" style="padding: 5px 16px;" @click="handleConfirm">
          确定
        </button>
      </div>
    </div>
  </BaseModal>
</template>

<style scoped>
.user-pick-row {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 10px;
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  cursor: pointer;
  transition: all 0.15s ease;
}

.user-pick-row.checked {
  border-color: var(--primary);
  background: var(--accent-soft);
}
</style>

