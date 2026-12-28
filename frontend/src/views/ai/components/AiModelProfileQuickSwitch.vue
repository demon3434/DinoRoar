<script setup lang="ts">
import { computed, nextTick, ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import type { AiModelProfileDto } from '@/api/aiModelProfiles'
import { extractProfileHost, matchesProfileQuery, THINKING_SHORT } from '@/utils/aiModelProfileForm'

const props = defineProps<{
  open: boolean
  items: AiModelProfileDto[]
  busyKey?: string
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'select', item: AiModelProfileDto): void
}>()

const query = ref('')
const inputRef = ref<HTMLInputElement | null>(null)

watch(
  () => props.open,
  async (val) => {
    if (!val) return
    query.value = ''
    await nextTick()
    inputRef.value?.focus()
  }
)

const filtered = computed(() =>
  props.items.filter((i) => !i.corrupted && matchesProfileQuery(i, query.value))
)

function handleSelect(item: AiModelProfileDto) {
  emit('close')
  emit('select', item)
}

function handleEnterPick() {
  const first = filtered.value[0]
  if (first) handleSelect(first)
}
</script>

<template>
  <BaseModal :open="open" dialog-class="qs-dialog" @close="emit('close')">
    <div class="qs-head">
      <div>
        <h3>⚡ 快速切换模型模板</h3>
        <p>输入名称、Model ID、端口或标签即可定位，选中后经二次确认切换。</p>
      </div>
      <button type="button" class="close-btn" @click="emit('close')">✕</button>
    </div>

    <div class="qs-search">
      <input
        ref="inputRef"
        v-model="query"
        type="text"
        class="form-control"
        placeholder="搜索：如 qwen4、8081、4.30、看图、主力..."
        @keydown.enter.prevent="handleEnterPick"
      />
    </div>

    <div class="qs-list">
      <div v-if="filtered.length === 0" class="qs-empty">
        未找到匹配的可用模型模板
      </div>
      <button
        v-for="item in filtered"
        :key="item.profile_key"
        type="button"
        class="qs-row"
        :class="{ 'is-active': item.is_active }"
        :disabled="busyKey === item.profile_key"
        @click="handleSelect(item)"
      >
        <div class="qs-row-main">
          <div class="qs-title-line">
            <span v-if="item.pinned" class="star-mark">⭐</span>
            <strong>{{ item.profile_name }}</strong>
            <span v-if="item.is_active" class="badge-act">生效中</span>
            <span v-for="tag in item.tags.slice(0, 3)" :key="tag" class="mini-tag">{{ tag }}</span>
          </div>
          <div class="qs-sub-line">
            <code>{{ item.model_name || '（未填 Model ID）' }}</code>
            <span v-if="extractProfileHost(item.base_url).hostPort" class="host-pill">
              {{ extractProfileHost(item.base_url).hostPort }}
            </span>
          </div>
        </div>
        <div class="qs-row-right">
          <span class="mini-chip">{{ item.image_analysis_enabled ? `📷≤${item.max_vision_images}` : '📝纯文' }}</span>
          <span class="mini-chip">{{ THINKING_SHORT[item.thinking_mode] || item.thinking_mode }}</span>
          <span class="qs-go">{{ item.is_active ? '↻ 重载' : '切换 →' }}</span>
        </div>
      </button>
    </div>
  </BaseModal>
</template>

<style scoped>
:global(.qs-dialog) {
  width: min(640px, 94vw);
  max-height: 82vh;
  display: flex;
  flex-direction: column;
  padding: 0;
  overflow: hidden;
  border-radius: 16px;
  background: var(--surface-elevated);
  border: 1px solid var(--card-border);
}
.qs-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; padding: 15px 18px 10px; border-bottom: 1px solid var(--card-border); }
.qs-head h3 { margin: 0; font-size: 1rem; font-weight: 800; color: var(--text-main); }
.qs-head p { margin: 3px 0 0; font-size: 0.76rem; color: var(--text-muted); }
.close-btn { border: none; background: transparent; color: var(--text-muted); font-size: 1rem; cursor: pointer; padding: 4px 8px; border-radius: 8px; }
.close-btn:hover { background: var(--surface-hover); color: var(--text-main); }
.qs-search { padding: 12px 18px 8px; }
.qs-list { padding: 4px 18px 16px; overflow-y: auto; display: flex; flex-direction: column; gap: 7px; max-height: 52vh; }
.qs-empty { padding: 28px 12px; text-align: center; font-size: 0.84rem; color: var(--text-muted); }
.qs-row { width: 100%; border: 1px solid var(--card-border); background: var(--surface-subtle); border-radius: 11px; padding: 10px 12px; display: flex; justify-content: space-between; align-items: center; gap: 12px; text-align: left; cursor: pointer; transition: border-color 0.14s ease, background 0.14s ease; }
.qs-row:hover { border-color: var(--primary); background: var(--surface-hover); }
.qs-row.is-active { border-color: var(--primary); background: var(--accent-soft, rgba(99, 102, 241, 0.08)); }
.qs-row-main { min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.qs-title-line { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; font-size: 0.88rem; color: var(--text-main); }
.star-mark { font-size: 0.8rem; }
.badge-act { font-size: 0.68rem; font-weight: 700; color: #10b981; background: rgba(16, 185, 129, 0.14); border: 1px solid rgba(16, 185, 129, 0.35); padding: 1px 7px; border-radius: 999px; }
.mini-tag { font-size: 0.68rem; color: var(--primary); background: var(--surface-elevated); border: 1px solid var(--card-border); padding: 0 6px; border-radius: 6px; }
.qs-sub-line { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 0.74rem; color: var(--text-muted); word-break: break-all; }
.host-pill { padding: 0 6px; border-radius: 6px; background: var(--surface-elevated); border: 1px solid var(--card-border); font-family: monospace; font-size: 0.71rem; }
.qs-row-right { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }
.mini-chip { font-size: 0.7rem; padding: 2px 7px; border-radius: 999px; background: var(--surface-elevated); border: 1px solid var(--card-border); color: var(--text-muted); white-space: nowrap; }
.qs-go { font-size: 0.76rem; font-weight: 700; color: var(--primary); white-space: nowrap; margin-left: 4px; }
@media (max-width: 600px) {
  .qs-row { flex-direction: column; align-items: flex-start; }
  .qs-row-right { flex-wrap: wrap; }
}
</style>

