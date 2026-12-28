<script setup lang="ts">
import { ref, watch, onMounted } from 'vue'
import type { PromotionItem, PromotionTarget } from '@/types/promotion'
import apiClient from '@/api/client'
import { fetchAdminCollections, type AssetCollectionItem } from '@/api/collections'
import { fetchCanvasSeriesSummary, fetchStickerSeriesSummary } from '@/api/assetAdmin'
import { showToast } from '@/utils/toast'
import { toLocalDatetimeInputString } from '@/utils/format'
import BaseModal from '@/components/common/BaseModal.vue'
import PromotionTargetPicker from './PromotionTargetPicker.vue'
import PromotionRuleRow, { type RuleRow } from './PromotionRuleRow.vue'

const props = defineProps<{
  modelValue: boolean
  promotionData?: PromotionItem | null
}>()

const emit = defineEmits<{
  (e: 'update:modelValue', val: boolean): void
  (e: 'save', data: Partial<PromotionItem>): void
}>()

const name = ref('')
const description = ref('')
const startTime = ref('')
const endTime = ref('')
const sortOrder = ref(1)
const rules = ref<RuleRow[]>([])

const availableCollections = ref<AssetCollectionItem[]>([])
const availableStickerSeries = ref<any[]>([])
const availableCanvasSeries = ref<any[]>([])

const isPickerOpen = ref(false)
const pickerMode = ref<'SERIES' | 'COLLECTION'>('SERIES')
const activePickerRuleIdx = ref<number | null>(null)
const pickerType = ref<'STICKER' | 'CANVAS_SET'>('STICKER')
const selectedPickerTargetId = ref<number | null>(null)

async function loadMetadata() {
  try {
    const [colRes, stRes, cvRes] = await Promise.all([
      fetchAdminCollections().catch(() => []),
      fetchStickerSeriesSummary().catch(() => []),
      fetchCanvasSeriesSummary().catch(() => [])
    ])
    availableCollections.value = colRes || []
    availableStickerSeries.value = (stRes as any) || []
    availableCanvasSeries.value = (cvRes as any) || []
  } catch {}
}

function defaultRule(): RuleRow {
  return {
    target_scope: 'ALL',
    target_type: 'CANVAS_SET',
    target_id: null,
    pricing_mode: 'DISCOUNT',
    discount_rate_display: '8.0',
    fixed_price: ''
  }
}

watch(
  () => props.promotionData,
  (val) => {
    if (val) {
      name.value = val.name
      description.value = val.description || ''
      startTime.value = val.start_time ? toLocalDatetimeInputString(new Date(val.start_time)) : ''
      endTime.value = val.end_time ? toLocalDatetimeInputString(new Date(val.end_time)) : ''
      sortOrder.value = val.sort_order || 1

      const srcTargets = val.targets || (val as any).rules || []
      rules.value =
        srcTargets.length > 0
          ? srcTargets.map((t: any) => {
              const scope = t.target_scope === 'SHOP_ITEM' ? 'SERIES' : t.target_scope || 'ALL'
              const isFixed = t.fixed_price != null && t.fixed_price !== ''
              return {
                id: t.id,
                target_scope: scope,
                target_type: t.target_type || (scope === 'COLLECTION' ? 'ALL' : 'CANVAS_SET'),
                target_id: t.target_id || null,
                pricing_mode: isFixed ? 'FIXED' : 'DISCOUNT',
                discount_rate_display: t.discount_rate != null ? (t.discount_rate * 10).toFixed(1) : '8.0',
                fixed_price: t.fixed_price != null ? t.fixed_price : ''
              }
            })
          : [defaultRule()]
    } else {
      name.value = ''
      description.value = ''
      const now = new Date()
      const after7Days = new Date(now.getTime() + 7 * 24 * 60 * 60 * 1000)
      startTime.value = toLocalDatetimeInputString(now)
      endTime.value = toLocalDatetimeInputString(after7Days)
      sortOrder.value = 1
      rules.value = [defaultRule()]
    }
  },
  { immediate: true }
)

function openPickerModal(idx: number, mode: 'SERIES' | 'COLLECTION') {
  activePickerRuleIdx.value = idx
  pickerMode.value = mode
  const r = rules.value[idx]
  pickerType.value = r.target_type === 'CANVAS_SET' ? 'CANVAS_SET' : 'STICKER'
  selectedPickerTargetId.value = r.target_id
  isPickerOpen.value = true
}

function handlePickerSelect(targetId: number, targetType: 'STICKER' | 'CANVAS_SET' | 'ALL') {
  if (activePickerRuleIdx.value !== null) {
    const r = rules.value[activePickerRuleIdx.value]
    r.target_id = targetId
    if (r.target_scope !== 'COLLECTION') {
      r.target_type = targetType
    }
  }
}

function handleClose() {
  emit('update:modelValue', false)
}

function handleSubmit() {
  if (!name.value.trim()) {
    showToast('请输入活动名称', 'warning')
    return
  }
  if (!startTime.value || !endTime.value) {
    showToast('请设置活动起止时间', 'warning')
    return
  }
  if (new Date(endTime.value) <= new Date(startTime.value)) {
    showToast('活动结束时间必须晚于开始时间', 'warning')
    return
  }
  for (const r of rules.value) {
    if ((r.target_scope === 'COLLECTION' || r.target_scope === 'SERIES') && !r.target_id) {
      showToast('请为所有「指定主题合集 / 指定系列」规则选择具体目标对象！', 'warning')
      return
    }
  }

  const formattedTargets: PromotionTarget[] = rules.value.map((r) => {
    const isFixed = r.pricing_mode === 'FIXED'
    const rateVal = parseFloat(r.discount_rate_display)
    const rate = !isNaN(rateVal) ? Number((rateVal / 10).toFixed(4)) : 0.8
    const fixedVal = r.fixed_price !== '' ? Number(r.fixed_price) : undefined

    return {
      target_scope: r.target_scope,
      target_type: r.target_type,
      target_id:
        r.target_scope === 'SERIES' || r.target_scope === 'COLLECTION' ? r.target_id : undefined,
      discount_rate: isFixed ? undefined : rate,
      fixed_price: isFixed ? fixedVal : undefined
    }
  })

  emit('save', {
    name: name.value.trim(),
    description: description.value.trim(),
    start_time: startTime.value,
    end_time: endTime.value,
    sort_order: Number(sortOrder.value) || 1,
    targets: formattedTargets
  })
}

onMounted(() => {
  loadMetadata()
})
</script>

<template>
  <BaseModal
    :open="modelValue"
    :z-index="1000"
    dialog-class="modal-dialog-custom"
    dialog-style="max-width: 780px; width: 95%; max-height: 90vh; display: flex; flex-direction: column; overflow: hidden; padding: 20px 24px; box-sizing: border-box; border-radius: 18px;"
    @close="handleClose"
  >
    <div class="modal-header" style="display: flex; justify-content: space-between; align-items: center; width: 100%; flex-shrink: 0; margin-bottom: 14px; padding-bottom: 12px; border-bottom: 1px solid var(--card-border);">
      <span style="font-weight: 800; font-size: 1.15rem; color: var(--text-main);">
        {{ promotionData ? '编辑商城优惠活动' : '创建商城优惠活动' }}
      </span>
      <span class="modal-close-icon" title="关闭" @click="handleClose">✕</span>
    </div>

    <div style="padding-right: 4px; overflow-y: auto; flex: 1;">
      <form style="display: flex; flex-direction: column; gap: 12px;" @submit.prevent="handleSubmit">
        <div class="form-group" style="margin: 0;">
          <label class="form-label" style="display: block; margin-bottom: 6px; font-size: 0.95rem; font-weight: 800; color: var(--text-main);">
            活动名称 <span style="color: #ef4444;">*</span>
            <span style="font-size: 0.78rem; font-weight: 600; color: var(--text-muted);">(30字以内)</span>
          </label>
          <input v-model="name" type="text" class="form-control" maxlength="30" placeholder="例如：新仙剑奇侠传十周年专场特惠" required style="height: 36px; padding: 0 12px; font-size: 0.85rem; width: 100%;" />
        </div>

        <div class="form-group" style="margin: 0;">
          <label class="form-label" style="display: block; margin-bottom: 6px; font-size: 0.95rem; font-weight: 800; color: var(--text-main);">
            活动文案说明 <span style="font-size: 0.78rem; font-weight: 600; color: var(--text-muted);">(50字以内，商城横幅展示，选填)</span>
          </label>
          <input v-model="description" type="text" class="form-control" maxlength="50" placeholder="例如：好好学习，天天向上" style="height: 36px; padding: 0 12px; font-size: 0.85rem; width: 100%;" />
        </div>

        <div style="display: flex; gap: 20px; align-items: flex-end; margin-bottom: 4px;">
          <div class="form-group" style="width: 220px; margin: 0;">
            <label class="form-label" style="display: block; margin-bottom: 6px; font-size: 0.95rem; font-weight: 800; color: var(--text-main);">
              生效开始时间 <span style="color: #ef4444;">*</span>
            </label>
            <input v-model="startTime" type="datetime-local" class="form-control" required style="height: 36px; padding: 0 12px; font-size: 0.85rem;" />
          </div>
          <div class="form-group" style="width: 220px; margin: 0;">
            <label class="form-label" style="display: block; margin-bottom: 6px; font-size: 0.95rem; font-weight: 800; color: var(--text-main);">
              生效结束时间 <span style="color: #ef4444;">*</span>
            </label>
            <input v-model="endTime" type="datetime-local" class="form-control" required style="height: 36px; padding: 0 12px; font-size: 0.85rem;" />
          </div>
        </div>

        <div style="margin-top: 8px;">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 10px;">
            <span style="font-size: 0.95rem; font-weight: 800; color: var(--text-main);">优惠规则配置</span>
            <button
              type="button"
              class="btn-outline-purple"
              style="padding: 4px 12px; font-size: 0.8rem; height: 30px; font-weight: 700; display: inline-flex; align-items: center; gap: 4px;"
              @click="rules.push(defaultRule())"
            >
              ➕ 添加一条规则
            </button>
          </div>

          <div style="display: flex; flex-direction: column; gap: 8px;">
            <PromotionRuleRow
              v-for="(rule, idx) in rules"
              :key="idx"
              :rule="rule"
              :available-collections="availableCollections"
              :available-sticker-series="availableStickerSeries"
              :available-canvas-series="availableCanvasSeries"
              @open-series-picker="openPickerModal(idx, 'SERIES')"
              @open-collection-picker="openPickerModal(idx, 'COLLECTION')"
              @remove="rules.splice(idx, 1)"
            />
          </div>
        </div>

        <div style="margin-top: 16px; padding-top: 14px; border-top: 1px solid var(--card-border); display: flex; justify-content: flex-end; gap: 12px;">
          <button type="button" class="btn-outline-purple" style="padding: 6px 18px; border-radius: 8px; font-weight: 700;" @click="handleClose">取消</button>
          <button type="submit" class="btn btn-primary-purple" style="padding: 6px 20px; border-radius: 8px; font-weight: 700;">保存活动</button>
        </div>
      </form>
    </div>
  </BaseModal>

  <PromotionTargetPicker
    v-model:open="isPickerOpen"
    :mode="pickerMode"
    :initial-type="pickerType"
    :current-selected-id="selectedPickerTargetId"
    :collections="availableCollections"
    :sticker-series="availableStickerSeries"
    :canvas-series="availableCanvasSeries"
    @select="handlePickerSelect"
  />
</template>
