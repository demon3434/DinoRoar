<script setup lang="ts">
import { onMounted, ref } from 'vue'
import {
  fetchAdminBasePrompts,
  type AiBasePromptItemDto,
  type AiPromptTemplateDto
} from '@/api/aiPrompts'
import AiBasePromptListCard from './AiBasePromptListCard.vue'
import AiTemplateManagerCard from './AiTemplateManagerCard.vue'

const props = defineProps<{
  templates: AiPromptTemplateDto[]
}>()

const emit = defineEmits<{
  (e: 'templates-changed'): void
}>()

const subTab = ref<'templates' | 'prompts'>('templates')
const loadingPrompts = ref(false)
const prompts = ref<AiBasePromptItemDto[]>([])

async function loadPrompts() {
  loadingPrompts.value = true
  try {
    const res = await fetchAdminBasePrompts()
    prompts.value = res.items || []
  } catch {
    // 错误已由 apiClient 统一单次提示
  } finally {
    loadingPrompts.value = false
  }
}

function handlePromptUpdated(updated: AiBasePromptItemDto) {
  prompts.value = prompts.value.map((p) => (p.prompt_key === updated.prompt_key ? updated : p))
}

onMounted(() => {
  loadPrompts()
})
</script>

<template>
  <div class="workshop-wrap">
    <div class="workshop-subbar">
      <button
        type="button"
        class="sub-pill"
        :class="{ active: subTab === 'templates' }"
        @click="subTab = 'templates'"
      >
        📚 文学风格模板库（{{ props.templates.length }}）
      </button>
      <button
        type="button"
        class="sub-pill"
        :class="{ active: subTab === 'prompts' }"
        @click="subTab = 'prompts'"
      >
        🧩 基础提示词清单（{{ prompts.length }}）
      </button>
    </div>

    <AiTemplateManagerCard
      v-if="subTab === 'templates'"
      :templates="props.templates"
      @changed="emit('templates-changed')"
    />

    <AiBasePromptListCard
      v-else
      :prompts="prompts"
      :loading="loadingPrompts"
      @refresh="loadPrompts"
      @updated="handlePromptUpdated"
    />
  </div>
</template>

<style scoped>
.workshop-wrap { display: flex; flex-direction: column; gap: 14px; width: 100%; }
.workshop-subbar { display: flex; flex-wrap: wrap; gap: 8px; }
.sub-pill { border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-muted); padding: 5px 12px; border-radius: 999px; font-size: 0.78rem; font-weight: 700; cursor: pointer; transition: all 0.15s ease; }
.sub-pill:hover { border-color: var(--primary); color: var(--text-main); }
.sub-pill.active { background: var(--accent-soft, rgba(99, 102, 241, 0.12)); border-color: var(--primary); color: var(--primary); }
</style>

