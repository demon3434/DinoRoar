<script setup lang="ts">
import { ref, onMounted, onUnmounted } from 'vue'
import apiClient from '@/api/client'
import { useThemeStore } from '@/stores/theme'
import { showToast } from '@/utils/toast'

const props = defineProps<{
  disabledEsc?: boolean
}>()

const themeStore = useThemeStore()
const isOpen = ref(false)
const pickerRef = ref<HTMLElement | null>(null)

async function handleQuickSelectTheme(themeId: string) {
  themeStore.applyTheme(themeId)
  isOpen.value = false
  try {
    await apiClient.post('/api/auth/theme', { theme: themeId }, { silentError: true })
    showToast('已切换主题配色', 'success')
  } catch {
    // 主题已本地生效，静默忽略持久化波动
  }
}

function handleOutsideClick(e: MouseEvent) {
  if (isOpen.value && pickerRef.value && !pickerRef.value.contains(e.target as Node)) {
    isOpen.value = false
  }
}

function handleKeydown(e: KeyboardEvent) {
  if (e.key === 'Escape' && isOpen.value && !props.disabledEsc) {
    isOpen.value = false
  }
}

onMounted(() => {
  document.addEventListener('click', handleOutsideClick)
  document.addEventListener('keydown', handleKeydown)
})

onUnmounted(() => {
  document.removeEventListener('click', handleOutsideClick)
  document.removeEventListener('keydown', handleKeydown)
})
</script>

<template>
  <div ref="pickerRef" class="theme-picker-wrap">
    <button
      type="button"
      class="hero-btn"
      @click.stop="isOpen = !isOpen"
    >
      🎨 主题快切
    </button>
    <div v-if="isOpen" class="theme-dropdown" @click.stop>
      <div class="theme-dropdown-title">选择管理台主题 (16 套)</div>
      <div class="theme-dropdown-grid">
        <button
          v-for="t in themeStore.themes"
          :key="t.id"
          type="button"
          class="theme-option-btn"
          :class="{ active: themeStore.currentTheme === t.id }"
          @click="handleQuickSelectTheme(t.id)"
        >
          <span class="theme-dot" :style="{ backgroundColor: t.color }" />
          <span class="theme-name">{{ t.name }}</span>
        </button>
      </div>
    </div>
  </div>
</template>

<style scoped>
.theme-picker-wrap {
  position: relative;
}

.hero-btn {
  height: 38px;
  padding: 0 14px;
  border-radius: 10px;
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  color: var(--text-main);
  font-size: 0.82rem;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.2s;
}

.hero-btn:hover {
  background: var(--surface-hover);
  border-color: var(--accent-border);
}

.theme-dropdown {
  position: absolute;
  top: 46px;
  right: 0;
  width: 320px;
  background: var(--surface-solid, var(--surface-elevated));
  border: 1px solid var(--card-border);
  border-radius: 14px;
  padding: 12px;
  box-shadow: var(--card-shadow);
  z-index: 200;
}

.theme-dropdown-title {
  font-size: 0.76rem;
  font-weight: 800;
  color: var(--text-muted);
  margin-bottom: 8px;
}

.theme-dropdown-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
  max-height: 280px;
  overflow-y: auto;
}

.theme-option-btn {
  display: flex;
  align-items: center;
  gap: 7px;
  padding: 7px 9px;
  border-radius: 8px;
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  color: var(--text-main);
  font-size: 0.76rem;
  cursor: pointer;
  text-align: left;
}

.theme-option-btn.active {
  background: var(--accent-soft);
  border-color: var(--primary);
  color: var(--primary);
  font-weight: 700;
}

.theme-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  flex-shrink: 0;
}

.theme-name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>

