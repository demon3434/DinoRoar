<script setup lang="ts">
import type { JsonOutputMode, ThinkingMode } from '@/api/aiModelProfiles'
import { formatExtraBodyJson } from '@/utils/aiModelProfileForm'
import { showToast } from '@/utils/toast'

const props = withDefaults(
  defineProps<{
    thinkingMode: ThinkingMode
    jsonOutputMode: JsonOutputMode
    temperatureMinStr: string
    extraBodyStr: string
    disabled?: boolean
    compact?: boolean
  }>(),
  {
    disabled: false,
    compact: false
  }
)

const emit = defineEmits<{
  (e: 'update:thinkingMode', val: ThinkingMode): void
  (e: 'update:jsonOutputMode', val: JsonOutputMode): void
  (e: 'update:temperatureMinStr', val: string): void
  (e: 'update:extraBodyStr', val: string): void
}>()

function handleFormatJson() {
  try {
    emit('update:extraBodyStr', formatExtraBodyJson(props.extraBodyStr))
    showToast('已格式化 extra_body JSON', 'success')
  } catch (err: any) {
    showToast(err?.message || 'extra_body 不是合法的 JSON 对象', 'warning')
  }
}
</script>

<template>
  <div class="adapt-box" :class="{ 'is-compact': compact }">
    <div v-if="!compact" class="adapt-title">🧠 模型推理适配参数（随模型模板保存与切换）</div>
    <div class="form-grid">
      <div class="field-item">
        <label>思考强度策略（thinking_mode）</label>
        <select
          :value="thinkingMode"
          :disabled="disabled"
          class="form-control"
          @change="emit('update:thinkingMode', ($event.target as HTMLSelectElement).value as ThinkingMode)"
        >
          <option value="default">默认（跟随服务端）</option>
          <option value="low">低思考（reasoning_effort = low）</option>
          <option value="off">关闭思考（enable_thinking = false）</option>
        </select>
        <small>应对部分模型默认强开 xhigh 思考拖慢耗时或截断</small>
      </div>

      <div class="field-item">
        <label>温度下限保底（选填，0 ~ 1.5）</label>
        <input
          :value="temperatureMinStr"
          :disabled="disabled"
          type="text"
          class="form-control"
          placeholder="留空表示不限制"
          @input="emit('update:temperatureMinStr', ($event.target as HTMLInputElement).value)"
        />
        <small>文学模板自带 0.31~0.42 基准温度，此处仅设下限保底；top_p / repeat_penalty 等采样参数请填下方 extra_body</small>
      </div>

      <div class="field-item field-span-2">
        <label>JSON 输出约束（json_output_mode）</label>
        <select
          :value="jsonOutputMode"
          :disabled="disabled"
          class="form-control"
          @change="emit('update:jsonOutputMode', ($event.target as HTMLSelectElement).value as JsonOutputMode)"
        >
          <option value="off">关闭（仅靠提示词约束）</option>
          <option value="json_object">基础 JSON 对象（response_format: json_object）</option>
          <option value="json_schema">严格 JSON Schema（含数组/长度上限，推荐裸 llama-server / Qwen3.8）</option>
        </select>
        <small>仅在日记分析/看图互动/素材精排请求中注入（连通自检不注入）。推荐在「关闭思考」模式下启用 <code>json_schema</code>；直连裸 <code>llama-server</code> 或经透传代理均可无缝兼容。</small>
      </div>

      <div class="field-item field-span-2">
        <div class="extra-label-row">
          <label>扩展透传参数（extra_body，合法 JSON 对象）</label>
          <button
            type="button"
            class="btn-link-fmt"
            :disabled="disabled"
            @click="handleFormatJson"
          >
            ✨ 格式化 JSON
          </button>
        </div>
        <textarea
          :value="extraBodyStr"
          :disabled="disabled"
          rows="3"
          class="form-control extra-textarea"
          placeholder='例如：{"presence_penalty": 1.0, "repeat_penalty": 1.05}'
          @input="emit('update:extraBodyStr', ($event.target as HTMLTextAreaElement).value)"
        ></textarea>
        <small>禁止包含保留键 <code>model</code> / <code>messages</code> / <code>stream</code>，上限 4096 字符</small>
      </div>
    </div>
  </div>
</template>

<style scoped>
.adapt-box { border: 1px solid var(--card-border); border-radius: 12px; padding: 13px 14px; background: var(--surface-elevated); display: flex; flex-direction: column; gap: 12px; }
.adapt-box.is-compact { border: none; padding: 0; background: transparent; gap: 10px; }
.adapt-title { font-size: 0.86rem; font-weight: 800; color: var(--text-main); }
.form-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.field-item { display: flex; flex-direction: column; gap: 4px; min-width: 0; }
.field-span-2 { grid-column: span 2; }
.field-item label { font-size: 0.8rem; font-weight: 700; color: var(--text-main); }
.field-item small { font-size: 0.72rem; color: var(--text-muted); line-height: 1.4; }
.extra-label-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.btn-link-fmt { border: none; background: transparent; color: var(--primary); font-size: 0.74rem; font-weight: 700; cursor: pointer; padding: 0 4px; }
.btn-link-fmt:disabled { opacity: 0.5; cursor: not-allowed; }
.switch-item { display: flex; align-items: flex-start; gap: 10px; padding: 10px 12px; border-radius: 10px; border: 1px solid var(--card-border); background: var(--surface-subtle); cursor: pointer; }
.switch-item.is-disabled { opacity: 0.65; cursor: not-allowed; }
.switch-item input[type='checkbox'] { margin-top: 3px; width: 16px; height: 16px; accent-color: var(--primary); }
.switch-item strong { display: block; font-size: 0.84rem; color: var(--text-main); }
.switch-item span { display: block; font-size: 0.73rem; color: var(--text-muted); margin-top: 2px; line-height: 1.4; }
.extra-textarea { font-family: monospace; font-size: 0.78rem; line-height: 1.45; resize: vertical; }
@media (max-width: 760px) {
  .form-grid { grid-template-columns: 1fr; }
  .field-span-2 { grid-column: span 1; }
}
</style>
