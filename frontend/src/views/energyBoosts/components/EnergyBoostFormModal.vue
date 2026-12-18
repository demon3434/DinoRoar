<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import type { UserOption } from '@/api/energy'
import type {
  EnergyBoostItem,
  EnergyBoostPayload,
  EnergyBoostScope,
  EnergyBoostTargetUserScope
} from '@/types/energyBoost'
import { toLocalDatetimeInputString } from '@/utils/format'
import { showToast } from '@/utils/toast'
import EnergyBoostUserPicker from './EnergyBoostUserPicker.vue'

const props = defineProps<{
  modelValue: boolean
  campaignData?: EnergyBoostItem | null
  childUsers: UserOption[]
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', val: boolean): void
  (e: 'save', payload: EnergyBoostPayload): void
}>()

const PRESET_MULTIPLIERS = [1.5, 2.0, 2.5, 3.0, 5.0]
const WEEKDAY_OPTIONS = [
  { val: '1', label: '一' },
  { val: '2', label: '二' },
  { val: '3', label: '三' },
  { val: '4', label: '四' },
  { val: '5', label: '五' },
  { val: '6', label: '六' },
  { val: '7', label: '日' }
]

const name = ref('')
const description = ref('')
const multiplier = ref(2.0)
const rewardScope = ref<EnergyBoostScope>('DIARY_ALL')
const startTime = ref('')
const endTime = ref('')
const selectedWeekdays = ref<string[]>([])
const dailyLimit = ref(3)
const minContentLength = ref(0)
const targetUserScope = ref<EnergyBoostTargetUserScope>('ALL')
const targetUserIds = ref<number[]>([])
const isUserPickerOpen = ref(false)

function initForm(item?: EnergyBoostItem | null) {
  if (item) {
    name.value = item.name
    description.value = item.description || ''
    multiplier.value = Number(item.multiplier) || 2.0
    rewardScope.value = item.reward_scope || 'DIARY_ALL'
    startTime.value = item.start_time ? toLocalDatetimeInputString(new Date(item.start_time)) : ''
    endTime.value = item.end_time ? toLocalDatetimeInputString(new Date(item.end_time)) : ''
    selectedWeekdays.value = item.weekdays_mask
      ? item.weekdays_mask.split(',').map((s) => s.trim()).filter(Boolean)
      : []
    dailyLimit.value = item.daily_limit_per_user ?? 0
    minContentLength.value = item.min_content_length ?? 0
    targetUserScope.value = item.target_user_scope || 'ALL'
    targetUserIds.value = [...(item.target_user_ids || [])]
  } else {
    const now = new Date()
    const after7Days = new Date(now.getTime() + 7 * 24 * 60 * 60 * 1000)
    name.value = ''
    description.value = ''
    multiplier.value = 2.0
    rewardScope.value = 'DIARY_ALL'
    startTime.value = toLocalDatetimeInputString(now)
    endTime.value = toLocalDatetimeInputString(after7Days)
    selectedWeekdays.value = []
    dailyLimit.value = 3
    minContentLength.value = 0
    targetUserScope.value = 'ALL'
    targetUserIds.value = []
  }
}

watch(
  () => [props.modelValue, props.campaignData] as const,
  ([open, data]) => {
    if (open) initForm(data)
  },
  { immediate: true }
)

const safeMult = computed(() => {
  const n = Number(multiplier.value)
  if (Number.isNaN(n) || n < 1.1) return 1.1
  if (n > 10.0) return 10.0
  return Math.round(n * 10) / 10
})

function ceilEnergy(base: number, mult: number): number {
  return Math.ceil(Number((base * mult).toFixed(4)))
}

const previewTextEnergy = computed(() =>
  rewardScope.value === 'DIARY_MEDIA_ONLY' ? 10 : ceilEnergy(10, safeMult.value)
)
const previewMediaEnergy = computed(() => ceilEnergy(30, safeMult.value))

const selectedUsersSummary = computed(() => {
  if (targetUserIds.value.length === 0) return '暂未选择孩子'
  const names = targetUserIds.value.map((id) => {
    const u = props.childUsers.find((x) => x.id === id)
    return u ? u.nickname || u.username : `#${id}`
  })
  return names.join('、')
})

function toggleWeekday(dayVal: string) {
  const idx = selectedWeekdays.value.indexOf(dayVal)
  if (idx >= 0) {
    selectedWeekdays.value.splice(idx, 1)
  } else {
    selectedWeekdays.value.push(dayVal)
    selectedWeekdays.value.sort((a, b) => Number(a) - Number(b))
  }
}

function handleSubmit() {
  if (!name.value.trim()) {
    showToast('请输入蛋能量加倍活动名称', 'warning')
    return
  }
  const m = Number(multiplier.value)
  if (Number.isNaN(m) || m < 1.1 || m > 10.0) {
    showToast('倍率需在 1.1 至 10.0 之间', 'warning')
    return
  }
  if (Math.abs(m * 10 - Math.round(m * 10)) > 1e-4) {
    showToast('倍率最多支持 1 位小数（如 1.5、2.0、3.0）', 'warning')
    return
  }
  if (!startTime.value || !endTime.value) {
    showToast('请设置活动生效起止时间', 'warning')
    return
  }
  if (new Date(endTime.value) <= new Date(startTime.value)) {
    showToast('活动结束时间必须晚于开始时间', 'warning')
    return
  }
  if (targetUserScope.value === 'SPECIFIC' && targetUserIds.value.length === 0) {
    showToast('请选择至少一位参与活动的孩子账号', 'warning')
    return
  }

  emit('save', {
    name: name.value.trim(),
    description: description.value.trim() || null,
    multiplier: Math.round(m * 10) / 10,
    reward_scope: rewardScope.value,
    start_time: startTime.value,
    end_time: endTime.value,
    weekdays_mask: selectedWeekdays.value.length > 0 ? selectedWeekdays.value.join(',') : null,
    daily_limit_per_user: Math.max(0, Math.floor(Number(dailyLimit.value) || 0)),
    min_content_length: Math.max(0, Math.floor(Number(minContentLength.value) || 0)),
    target_user_scope: targetUserScope.value,
    target_user_ids: targetUserScope.value === 'SPECIFIC' ? [...targetUserIds.value] : []
  })
}
</script>

<template>
  <BaseModal
    :open="modelValue"
    :z-index="1000"
    dialog-class="modal-dialog-custom"
    dialog-style="max-width: 720px; width: 95%; max-height: 90vh; display: flex; flex-direction: column; overflow: hidden; padding: 20px 24px; box-sizing: border-box; border-radius: 18px;"
    @close="emit('update:modelValue', false)"
  >
    <div class="modal-header-bar">
      <span class="modal-title-text">
        {{ campaignData ? '✏️ 编辑蛋能量加倍活动' : '⚡ 创建蛋能量加倍活动' }}
      </span>
      <span class="modal-close-icon" title="关闭" @click="emit('update:modelValue', false)">✕</span>
    </div>

    <div style="overflow-y: auto; flex: 1; padding-right: 4px;">
      <form class="boost-form" @submit.prevent="handleSubmit">
        <div class="form-row-2">
          <div class="form-field">
            <label class="field-label">活动名称 <span class="req">*</span></label>
            <input v-model="name" type="text" class="form-control" maxlength="40" placeholder="例如：周末写日记双倍风暴" />
          </div>
          <div class="form-field">
            <label class="field-label">活动说明（孩子端横幅展示，选填）</label>
            <input v-model="description" type="text" class="form-control" maxlength="80" placeholder="例如：认真拍照记录生活可得双倍能量哦" />
          </div>
        </div>

        <div class="boost-card-box">
          <div class="field-label" style="margin-bottom: 8px;">⚡ 奖励倍率与实时收益试算 <span class="req">*</span></div>
          <div class="mult-row">
            <div class="mult-pills">
              <button
                v-for="p in PRESET_MULTIPLIERS"
                :key="p"
                type="button"
                class="mult-pill"
                :class="{ active: Math.abs(multiplier - p) < 0.05 }"
                @click="multiplier = p"
              >
                {{ p }}×
              </button>
            </div>
            <div class="mult-custom">
              <span>自定义：</span>
              <input v-model.number="multiplier" type="number" step="0.1" min="1.1" max="10.0" class="form-control" style="width: 82px; height: 32px; text-align: center;" />
              <span>倍</span>
            </div>
          </div>

          <div class="preview-strip">
            <span>试算效果：</span>
            <span class="preview-chip">✍️ 纯文字日记 10 → <strong>{{ previewTextEnergy }} ⚡</strong></span>
            <span class="preview-chip highlight">🖼️ 图文/音视频日记 30 → <strong>{{ previewMediaEnergy }} ⚡</strong></span>
          </div>
        </div>

        <div class="form-row-2">
          <div class="form-field">
            <label class="field-label">激励作用范围（仅写日记）</label>
            <select v-model="rewardScope" class="form-control">
              <option value="DIARY_ALL">📝 全部写日记（纯文字 + 图文均加倍）</option>
              <option value="DIARY_MEDIA_ONLY">📸 仅图文/语音/视频日记加倍</option>
            </select>
          </div>
          <div class="form-field">
            <label class="field-label">参与孩子范围</label>
            <div style="display: flex; gap: 8px; align-items: center;">
              <select v-model="targetUserScope" class="form-control" style="flex: 1;">
                <option value="ALL">👦 全员孩子账号</option>
                <option value="SPECIFIC">🎯 指定孩子账号</option>
              </select>
              <button
                v-if="targetUserScope === 'SPECIFIC'"
                type="button"
                class="btn-outline-purple"
                style="height: 36px; padding: 0 12px; white-space: nowrap;"
                @click="isUserPickerOpen = true"
              >
                选择 ({{ targetUserIds.length }})
              </button>
            </div>
            <div v-if="targetUserScope === 'SPECIFIC'" class="hint-txt">{{ selectedUsersSummary }}</div>
          </div>
        </div>

        <div class="form-row-2">
          <div class="form-field">
            <label class="field-label">生效开始时间 <span class="req">*</span></label>
            <input v-model="startTime" type="datetime-local" class="form-control" />
          </div>
          <div class="form-field">
            <label class="field-label">生效结束时间 <span class="req">*</span></label>
            <input v-model="endTime" type="datetime-local" class="form-control" />
          </div>
        </div>

        <div class="boost-card-box">
          <div class="weekday-header">
            <span class="field-label">📅 星期循环限定（可选，不选则时间窗内每天生效）</span>
            <div style="display: flex; gap: 6px;">
              <button type="button" class="mini-btn" @click="selectedWeekdays = []">全周有效</button>
              <button type="button" class="mini-btn" @click="selectedWeekdays = ['6', '7']">仅周末 (六/日)</button>
            </div>
          </div>
          <div class="weekday-pills">
            <button
              v-for="w in WEEKDAY_OPTIONS"
              :key="w.val"
              type="button"
              class="weekday-pill"
              :class="{ active: selectedWeekdays.includes(w.val) }"
              @click="toggleWeekday(w.val)"
            >
              周{{ w.label }}
            </button>
          </div>
        </div>

        <div class="form-row-2">
          <div class="form-field">
            <label class="field-label">🛡️ 每人每日加倍上限（篇，0 表示不限）</label>
            <input v-model.number="dailyLimit" type="number" min="0" max="100" class="form-control" />
            <span class="hint-txt">超限后孩子仍可正常写日记，温和降级拿基础 10/30 ⚡</span>
          </div>
          <div class="form-field">
            <label class="field-label">✍️ 日记最低字数门槛（字，0 表示不限）</label>
            <input v-model.number="minContentLength" type="number" min="0" max="2000" class="form-control" />
            <span class="hint-txt">统计字数自动剥离贴纸标签，未达标时拿基础能量</span>
          </div>
        </div>

        <div class="modal-footer-bar">
          <button type="button" class="btn-outline-purple" style="padding: 6px 18px;" @click="emit('update:modelValue', false)">
            取消
          </button>
          <button type="submit" class="btn btn-primary-purple" style="padding: 6px 22px; font-weight: 700;">
            保存活动
          </button>
        </div>
      </form>
    </div>
  </BaseModal>

  <EnergyBoostUserPicker
    v-model:open="isUserPickerOpen"
    :users="childUsers"
    :selected-ids="targetUserIds"
    @confirm="(ids) => (targetUserIds = ids)"
  />
</template>

<style scoped>
.modal-header-bar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; padding-bottom: 12px; border-bottom: 1px solid var(--card-border); }
.modal-title-text { font-weight: 800; font-size: 1.12rem; color: var(--text-main); }
.boost-form { display: flex; flex-direction: column; gap: 12px; }
.form-row-2 { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; }
.form-field { display: flex; flex-direction: column; gap: 6px; }
.field-label { font-size: 0.86rem; font-weight: 700; color: var(--text-main); }
.req { color: #ef4444; }
.hint-txt { font-size: 0.74rem; color: var(--text-muted); }
.boost-card-box { background: var(--surface-subtle); border: 1px solid var(--card-border); border-radius: 12px; padding: 12px; }
.mult-row { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px; }
.mult-pills { display: flex; gap: 6px; flex-wrap: wrap; }
.mult-pill, .weekday-pill { padding: 5px 12px; border-radius: 999px; border: 1px solid var(--card-border); background: var(--card-bg); color: var(--text-main); font-size: 0.82rem; font-weight: 700; cursor: pointer; }
.mult-pill.active, .weekday-pill.active { background: linear-gradient(135deg, #f59e0b, #ea580c); color: #fff; border-color: #ea580c; }
.mult-custom { display: flex; align-items: center; gap: 6px; font-size: 0.82rem; color: var(--text-muted); font-weight: 700; }
.preview-strip { margin-top: 10px; display: flex; align-items: center; flex-wrap: wrap; gap: 8px; font-size: 0.8rem; color: var(--text-muted); }
.preview-chip { padding: 4px 10px; border-radius: 8px; background: var(--card-bg); border: 1px solid var(--card-border); color: var(--text-main); }
.preview-chip.highlight { border-color: rgba(245, 158, 11, 0.45); color: #d97706; }
.weekday-header { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; margin-bottom: 8px; }
.weekday-pills { display: flex; gap: 6px; flex-wrap: wrap; }
.mini-btn { padding: 3px 9px; font-size: 0.74rem; font-weight: 700; border-radius: 6px; border: 1px solid var(--card-border); background: var(--card-bg); color: var(--primary); cursor: pointer; }
.modal-footer-bar { margin-top: 8px; padding-top: 14px; border-top: 1px solid var(--card-border); display: flex; justify-content: flex-end; gap: 12px; }
</style>

