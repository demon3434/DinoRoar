<script setup lang="ts">
import { useThemeStore } from '@/stores/theme'
import ConfirmModal from '@/components/common/ConfirmModal.vue'
import ToastContainer from '@/components/common/ToastContainer.vue'
import { confirmState, resolveConfirm } from '@/composables/useConfirm'

// Initialize and bind theme on root app mount
useThemeStore()
</script>

<template>
  <router-view />
  <ToastContainer />
  <ConfirmModal
    :model-value="confirmState.open"
    :title="confirmState.title"
    :message="confirmState.message"
    :confirm-text="confirmState.confirmText"
    :cancel-text="confirmState.cancelText"
    :type="confirmState.type"
    @update:model-value="(val) => { if (!val) resolveConfirm(false) }"
    @confirm="resolveConfirm(true)"
    @cancel="resolveConfirm(false)"
  />
</template>

<style>
/* Global baseline styles defined in src/styles/main.css */
</style>
