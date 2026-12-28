<script setup lang="ts">
import BaseModal from '@/components/common/BaseModal.vue'
import type { AiModelRuntimeStatusResponse } from '@/api/aiModelProfiles'

defineProps<{
  open: boolean
  scenario: 'activate' | 'editor_apply'
  targetName: string
  runtimeStatus: AiModelRuntimeStatusResponse | null
  busy?: boolean
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'queue'): void
  (e: 'save-only'): void
}>()
</script>

<template>
  <BaseModal :open="open" :z-index="1100" dialog-class="guard-dialog" @close="emit('close')">
    <div class="guard-head">
      <div>
        <h3>⏳ 模型正在干活，先等一下</h3>
        <p>现在切换可能会打断正在分析的内容，已暂时拦住。</p>
      </div>
      <button type="button" class="close-btn" @click="emit('close')">✕</button>
    </div>

    <div class="guard-body">
      <div class="target-line">
        目标模型：<strong>「{{ targetName }}」</strong>
      </div>

      <div class="calls-box">
        <div class="calls-title">
          当前正在执行的调用（{{ runtimeStatus?.active_call_count || 0 }} 项）：
        </div>
        <div v-if="!runtimeStatus || runtimeStatus.active_calls.length === 0" class="call-row">
          后台仍有未完成的模型任务正在收尾
        </div>
        <div v-for="(c, idx) in runtimeStatus?.active_calls || []" :key="idx" class="call-row">
          <span class="call-name">{{ c.label }}</span>
          <span class="call-meta">
            <code v-if="c.model_name">{{ c.model_name }}</code>
            <span>已耗时 {{ c.elapsed_seconds }}s</span>
          </span>
        </div>
      </div>

      <div class="tip-box">
        <strong>选择「等干完自动切」后会发生什么？</strong>
        <ul>
          <li>先暂停派发新任务，不打断正在进行的分析；</li>
          <li>当前任务一完成，系统会自动切换到新模型并继续工作。</li>
        </ul>
      </div>
    </div>

    <div class="guard-foot">
      <button type="button" class="btn btn-outline-purple" :disabled="busy" @click="emit('close')">
        取消
      </button>
      <div class="foot-right">
        <button
          v-if="scenario === 'editor_apply'"
          type="button"
          class="btn btn-outline-purple"
          :disabled="busy"
          @click="emit('save-only')"
        >
          💾 仅保存模板
        </button>
        <button
          type="button"
          class="btn btn-primary-purple"
          :disabled="busy"
          @click="emit('queue')"
        >
          {{
            busy
              ? '提交中...'
              : scenario === 'editor_apply'
                ? '⏳ 保存并等干完自动切'
                : '⏳ 等干完自动切'
          }}
        </button>
      </div>
    </div>
  </BaseModal>
</template>

<style scoped>
:global(.guard-dialog) {
  width: min(560px, 94vw);
  max-height: 86vh;
  display: flex;
  flex-direction: column;
  padding: 0;
  overflow: hidden;
  border-radius: 16px;
  background: var(--surface-elevated);
  border: 1px solid var(--card-border);
}
.guard-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; padding: 15px 20px; border-bottom: 1px solid var(--card-border); }
.guard-head h3 { margin: 0; font-size: 1rem; font-weight: 800; color: var(--text-main); }
.guard-head p { margin: 3px 0 0; font-size: 0.76rem; color: var(--text-muted); }
.close-btn { border: none; background: transparent; color: var(--text-muted); font-size: 1rem; cursor: pointer; padding: 4px 8px; border-radius: 8px; }
.close-btn:hover { background: var(--surface-hover); color: var(--text-main); }
.guard-body { padding: 15px 20px; overflow-y: auto; display: flex; flex-direction: column; gap: 12px; }
.target-line { font-size: 0.84rem; color: var(--text-main); }
.calls-box { border: 1px solid rgba(59, 130, 246, 0.35); background: rgba(59, 130, 246, 0.06); border-radius: 10px; padding: 10px 12px; display: flex; flex-direction: column; gap: 6px; }
.calls-title { font-size: 0.76rem; font-weight: 700; color: var(--text-main); }
.call-row { display: flex; justify-content: space-between; align-items: center; gap: 8px; font-size: 0.78rem; padding: 5px 8px; border-radius: 7px; background: var(--surface-elevated); border: 1px solid var(--card-border); }
.call-name { font-weight: 700; color: var(--text-main); }
.call-meta { display: inline-flex; align-items: center; gap: 8px; font-size: 0.72rem; color: var(--text-muted); }
.tip-box { border: 1px solid var(--card-border); background: var(--surface-subtle); border-radius: 10px; padding: 10px 12px; font-size: 0.75rem; color: var(--text-muted); line-height: 1.5; }
.tip-box strong { color: var(--text-main); }
.tip-box ul { margin: 5px 0 0; padding-left: 18px; }
.guard-foot { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; padding: 12px 20px; border-top: 1px solid var(--card-border); background: var(--surface-subtle); }
.foot-right { display: flex; gap: 8px; flex-wrap: wrap; margin-left: auto; }
@media (max-width: 560px) { .foot-right { margin-left: 0; } }
</style>

