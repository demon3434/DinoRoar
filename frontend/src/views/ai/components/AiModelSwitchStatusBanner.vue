<script setup lang="ts">
import type { AiModelRuntimeStatusResponse } from '@/api/aiModelProfiles'

defineProps<{
  runtimeStatus: AiModelRuntimeStatusResponse | null
  cancelling?: boolean
}>()

const emit = defineEmits<{
  (e: 'cancel-pending'): void
}>()
</script>

<template>
  <div v-if="runtimeStatus?.pending_switch" class="rt-banner is-draining">
    <div class="rt-main">
      <div class="rt-title-line">
        <span class="pulse-amber"></span>
        <strong>
          ⏳ 等待当前任务完成，结束后会自动切到「{{ runtimeStatus.pending_switch.target_profile_name }}」
        </strong>
        <span class="wait-pill">已等 {{ runtimeStatus.pending_switch.wait_seconds }}s</span>
      </div>
      <div class="rt-calls">
        <span v-if="runtimeStatus.active_calls.length === 0" class="call-chip">正在完成切换...</span>
        <span v-for="(c, idx) in runtimeStatus.active_calls" :key="idx" class="call-chip">
          {{ c.label }}
          <em v-if="c.model_name">（{{ c.model_name }}）</em>
          · 已耗时 {{ c.elapsed_seconds }}s
        </span>
      </div>
    </div>
    <button
      type="button"
      class="btn btn-outline-danger btn-xs"
      :disabled="cancelling"
      @click="emit('cancel-pending')"
    >
      {{ cancelling ? '取消中...' : '取消切换' }}
    </button>
  </div>

  <div v-else-if="runtimeStatus?.busy" class="rt-banner is-busy">
    <div class="rt-main">
      <div class="rt-title-line">
        <span class="pulse-blue"></span>
        <strong>
          模型正在干活（{{ runtimeStatus.active_call_count }} 项进行中）
        </strong>
        <span class="sub-hint">现在切换会自动等它干完再切</span>
      </div>
      <div class="rt-calls">
        <span v-for="(c, idx) in runtimeStatus.active_calls" :key="idx" class="call-chip">
          {{ c.label }}
          <em v-if="c.model_name">（{{ c.model_name }}）</em>
          · 已耗时 {{ c.elapsed_seconds }}s
        </span>
      </div>
    </div>
  </div>
</template>

<style scoped>
.rt-banner {
  width: 100%;
  border-radius: 12px;
  padding: 11px 14px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  border: 1px solid var(--card-border);
}
.is-draining {
  background: rgba(245, 158, 11, 0.11);
  border-color: rgba(245, 158, 11, 0.45);
}
.is-busy {
  background: rgba(59, 130, 246, 0.08);
  border-color: rgba(59, 130, 246, 0.35);
}
.rt-main { display: flex; flex-direction: column; gap: 6px; min-width: 0; flex: 1; }
.rt-title-line { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; font-size: 0.82rem; color: var(--text-main); }
.sub-hint { font-size: 0.74rem; color: var(--text-muted); }
.wait-pill { font-size: 0.7rem; font-weight: 700; color: #b45309; background: rgba(245, 158, 11, 0.18); border: 1px solid rgba(245, 158, 11, 0.35); padding: 1px 7px; border-radius: 999px; white-space: nowrap; }
.rt-calls { display: flex; flex-wrap: wrap; gap: 6px; }
.call-chip { font-size: 0.72rem; padding: 2px 9px; border-radius: 999px; background: var(--surface-elevated); border: 1px solid var(--card-border); color: var(--text-main); }
.call-chip em { font-style: normal; color: var(--text-muted); }
.pulse-amber, .pulse-blue { width: 8px; height: 8px; border-radius: 50%; flex-shrink: 0; animation: rt-pulse 1.3s ease-in-out infinite; }
.pulse-amber { background: #f59e0b; }
.pulse-blue { background: #3b82f6; }
@keyframes rt-pulse {
  0%, 100% { opacity: 1; transform: scale(1); }
  50% { opacity: 0.35; transform: scale(0.8); }
}
.btn-xs { padding: 4px 10px; font-size: 0.74rem; white-space: nowrap; }
</style>

