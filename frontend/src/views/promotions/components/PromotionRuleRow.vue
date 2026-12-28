<script setup lang="ts">
import type { AssetCollectionItem } from '@/api/collections'

export interface RuleRow {
  id?: number
  target_scope: string // 'ALL' | 'ITEM_TYPE' | 'COLLECTION' | 'SERIES'
  target_type: string // 'ALL' | 'CANVAS_SET' | 'STICKER'
  target_id: number | null
  pricing_mode: string // 'DISCOUNT' | 'FIXED'
  discount_rate_display: string
  fixed_price: number | ''
}

const props = defineProps<{
  rule: RuleRow
  availableCollections: AssetCollectionItem[]
  availableStickerSeries: any[]
  availableCanvasSeries: any[]
}>()

const emit = defineEmits<{
  (e: 'open-series-picker'): void
  (e: 'open-collection-picker'): void
  (e: 'remove'): void
}>()

function onScopeChange() {
  props.rule.target_id = null
  if (props.rule.target_scope === 'COLLECTION') {
    if (!['ALL', 'STICKER', 'CANVAS_SET'].includes(props.rule.target_type)) {
      props.rule.target_type = 'ALL'
    }
  } else if (props.rule.target_scope === 'SERIES' || props.rule.target_scope === 'ITEM_TYPE') {
    if (!['STICKER', 'CANVAS_SET'].includes(props.rule.target_type)) {
      props.rule.target_type = 'CANVAS_SET'
    }
  }
}

function getCollectionInfo(colId: number | null) {
  if (!colId) return null
  const found = props.availableCollections.find((c) => Number(c.id) === Number(colId))
  if (!found) {
    return {
      name: `主题合集 #${colId}`,
      cover: '/static/images/default_collections/col_8001_dino_park.webp'
    }
  }
  return {
    name: found.name,
    cover: found.cover_image_url || '/static/images/default_collections/col_8001_dino_park.webp'
  }
}

function getSeriesInfo(seriesType: string, seriesId: number | null) {
  if (!seriesId) return null
  const list = seriesType === 'CANVAS_SET' ? props.availableCanvasSeries : props.availableStickerSeries
  let found = list.find((s) => Number(s.id) === Number(seriesId))
  let finalType = seriesType
  if (!found) {
    const altList = seriesType === 'CANVAS_SET' ? props.availableStickerSeries : props.availableCanvasSeries
    found = altList.find((s) => Number(s.id) === Number(seriesId))
    if (found) finalType = seriesType === 'CANVAS_SET' ? 'STICKER' : 'CANVAS_SET'
  }
  if (!found) return { name: `系列 #${seriesId}`, cover: '/static/images/ic_launcher.png' }

  const cover =
    finalType === 'STICKER'
      ? found.stickers?.[0]?.image_url || '/static/images/ic_launcher.png'
      : found.sets?.[0]?.instances?.[0]?.image_url ||
        found.sets?.[0]?.image_url ||
        '/static/images/default_canvases/default_canvas_16_9.png'
  return { name: found.name, cover }
}
</script>

<template>
  <div
    class="rule-item-box"
    style="display: flex; align-items: center; gap: 8px; background: var(--bg-surface, rgba(0, 0, 0, 0.02)); border: 1px solid var(--card-border, rgba(0, 0, 0, 0.1)); border-radius: 10px; padding: 6px 10px; flex-wrap: nowrap;"
  >
    <!-- 1. 作用范围 -->
    <div style="width: 148px; flex-shrink: 0;">
      <select
        v-model="rule.target_scope"
        class="form-control"
        style="height: 34px; font-size: 0.82rem; padding: 0 28px 0 8px; border-radius: 6px;"
        @change="onScopeChange"
      >
        <option value="ALL">🌟 全场通用</option>
        <option value="COLLECTION">📚 指定主题合集</option>
        <option value="ITEM_TYPE">📦 按商品大类</option>
        <option value="SERIES">📁 指定系列</option>
      </select>
    </div>

    <!-- 2. 目标对象动态区域 -->
    <div style="width: 220px; flex-shrink: 0;">
      <div
        v-if="rule.target_scope === 'ALL'"
        style="display: flex; align-items: center; height: 34px; font-size: 0.82rem; color: #10b981; font-weight: 700; padding-left: 2px;"
      >
        ✓ 全场所有商品
      </div>

      <div v-else-if="rule.target_scope === 'ITEM_TYPE'">
        <select
          v-model="rule.target_type"
          class="form-control"
          style="width: 100%; height: 34px; font-size: 0.82rem; padding: 0 28px 0 8px; border-radius: 6px;"
        >
          <option value="CANVAS_SET">🖼️ 所有背景画布</option>
          <option value="STICKER">🎨 所有手账贴纸</option>
        </select>
      </div>

      <div v-else-if="rule.target_scope === 'COLLECTION'" style="display: flex; gap: 6px; align-items: center;">
        <button
          v-if="!rule.target_id"
          type="button"
          class="btn-outline-purple"
          style="flex: 1; height: 34px; font-size: 0.78rem; justify-content: center; padding: 0 6px; border-radius: 6px;"
          @click="emit('open-collection-picker')"
        >
          📚 选择合集...
        </button>
        <div
          v-else
          style="flex: 1; min-width: 0; display: flex; align-items: center; justify-content: space-between; background: rgba(139, 92, 246, 0.08); border: 1px solid rgba(139, 92, 246, 0.25); border-radius: 6px; padding: 2px 5px; height: 34px; box-sizing: border-box; gap: 4px;"
        >
          <img
            :src="getCollectionInfo(rule.target_id)?.cover"
            style="width: 24px; height: 18px; object-fit: cover; border-radius: 3px; flex-shrink: 0;"
            onerror="this.src='/static/images/default_canvases/canvas_fallback_4_3.jpg'"
          />
          <span
            style="font-size: 0.76rem; font-weight: 700; color: var(--text-main); overflow: hidden; text-overflow: ellipsis; white-space: nowrap;"
            :title="getCollectionInfo(rule.target_id)?.name"
          >
            {{ getCollectionInfo(rule.target_id)?.name }}
          </span>
          <button
            type="button"
            class="btn-sm btn-sm-primary"
            style="padding: 2px 5px; font-size: 0.7rem; height: 22px; flex-shrink: 0; line-height: 1; border-radius: 4px;"
            @click="emit('open-collection-picker')"
          >
            换
          </button>
        </div>

        <select
          v-model="rule.target_type"
          class="form-control"
          style="width: 90px; height: 34px; font-size: 0.76rem; padding: 0 24px 0 8px; border-radius: 6px; flex-shrink: 0;"
          title="合集优惠覆盖品类"
        >
          <option value="ALL">全合集</option>
          <option value="STICKER">仅贴纸</option>
          <option value="CANVAS_SET">仅画布</option>
        </select>
      </div>

      <div v-else-if="rule.target_scope === 'SERIES'">
        <div v-if="!rule.target_id">
          <button
            type="button"
            class="btn-outline-purple"
            style="width: 100%; height: 34px; font-size: 0.8rem; justify-content: center; padding: 0 8px; border-radius: 6px;"
            @click="emit('open-series-picker')"
          >
            📁 选择系列...
          </button>
        </div>
        <div
          v-else
          style="display: flex; align-items: center; justify-content: space-between; background: rgba(139, 92, 246, 0.08); border: 1px solid rgba(139, 92, 246, 0.25); border-radius: 6px; padding: 2px 6px; height: 34px; box-sizing: border-box; gap: 6px;"
        >
          <div style="display: flex; align-items: center; gap: 6px; overflow: hidden; min-width: 0;">
            <img
              :src="getSeriesInfo(rule.target_type, rule.target_id)?.cover"
              style="width: 24px; height: 24px; object-fit: cover; border-radius: 4px; background: rgba(255, 255, 255, 0.7); flex-shrink: 0;"
              onerror="this.src='/static/images/ic_launcher.png'"
            />
            <span
              style="font-size: 0.8rem; font-weight: 700; color: var(--text-main); overflow: hidden; text-overflow: ellipsis; white-space: nowrap;"
              :title="getSeriesInfo(rule.target_type, rule.target_id)?.name"
            >
              {{ getSeriesInfo(rule.target_type, rule.target_id)?.name }}
            </span>
          </div>
          <button
            type="button"
            class="btn-sm btn-sm-primary"
            style="padding: 2px 7px; font-size: 0.74rem; height: 24px; flex-shrink: 0; white-space: nowrap; line-height: 1; border-radius: 5px;"
            @click="emit('open-series-picker')"
          >
            更换系列
          </button>
        </div>
      </div>
    </div>

    <!-- 3. 优惠定价方式 -->
    <div style="width: 136px; flex-shrink: 0;">
      <select
        v-model="rule.pricing_mode"
        class="form-control"
        style="height: 34px; font-size: 0.82rem; padding: 0 28px 0 8px; border-radius: 6px;"
      >
        <option value="DISCOUNT">🏷️ 折扣率打折</option>
        <option value="FIXED">🎯 一口价特惠</option>
      </select>
    </div>

    <!-- 4. 数值输入框 -->
    <div style="width: 100px; flex-shrink: 0;">
      <input
        v-if="rule.pricing_mode === 'DISCOUNT'"
        v-model="rule.discount_rate_display"
        type="number"
        step="0.1"
        min="0.1"
        max="9.9"
        class="form-control"
        placeholder="折扣率(8.5)"
        style="height: 34px; font-size: 0.82rem; padding: 0 8px; border-radius: 6px;"
      />
      <input
        v-else
        v-model="rule.fixed_price"
        type="number"
        min="1"
        class="form-control"
        placeholder="一口价"
        style="height: 34px; font-size: 0.82rem; padding: 0 8px; border-radius: 6px;"
      />
    </div>

    <!-- 5. 移除规则按钮 -->
    <button type="button" class="rule-delete-btn" title="移除此条规则" @click="emit('remove')">
      ✕
    </button>
  </div>
</template>

<style scoped>
.rule-item-box:hover {
  border-color: rgba(139, 92, 246, 0.4) !important;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.03);
}
.rule-delete-btn {
  width: 20px;
  height: 20px;
  background: #ef4444;
  color: white;
  border-radius: 50%;
  font-size: 0.72rem;
  font-weight: 800;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  border: 1.5px solid #000;
  box-shadow: 0 2px 4px rgba(0, 0, 0, 0.3);
  line-height: 1;
  flex-shrink: 0;
  margin-left: auto;
  padding: 0;
  transition: transform 0.15s ease, background 0.15s ease;
}
.rule-delete-btn:hover {
  background: #dc2626;
  transform: scale(1.1);
}
</style>

