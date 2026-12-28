<script setup lang="ts">
import { Trash2 } from 'lucide-vue-next'
import type { StreakRuleItem } from '@/api/checkin'
import { showToast } from '@/utils/toast'

const props = defineProps<{
  streakEnabled: boolean
  streakList: StreakRuleItem[]
}>()

const emit = defineEmits<{
  (e: 'update:streakEnabled', val: boolean): void
}>()

function addStreakRule() {
  const lastItem = props.streakList.length > 0 ? props.streakList[props.streakList.length - 1] : null
  const targetDays =
    lastItem && Number(lastItem.days) > 0 ? Number(lastItem.days) + 1 : props.streakList.length + 1
  const targetReward =
    lastItem && Number(lastItem.reward) > 0 ? Number(lastItem.reward) + 10 : 5
  props.streakList.push({ days: targetDays, reward: targetReward })
}

function removeStreakRule(index: number) {
  props.streakList.splice(index, 1)
}

function addPresetStreak(days: number, reward: number) {
  const idx = props.streakList.findIndex((s) => Number(s.days) === Number(days))
  if (idx !== -1) {
    showToast(`连签第 ${days} 天的阶梯规则已存在！`, 'info')
    return
  }
  props.streakList.push({ days, reward })
}
</script>

<template>
  <div class="param-section section-streak">
    <div class="section-header">
      <div class="section-title text-streak">
        <span>👣</span> 连续签到阶梯奖励 (Streak Bonus)
      </div>
      <label class="checkbox-label">
        <input
          :checked="streakEnabled"
          type="checkbox"
          class="custom-checkbox"
          @change="emit('update:streakEnabled', ($event.target as HTMLInputElement).checked)"
        />
        <span>启用连签阶梯</span>
      </label>
    </div>

    <div v-if="streakEnabled" class="streak-body">
      <div class="streak-list">
        <div v-for="(item, index) in streakList" :key="index" class="streak-item-row">
          <span class="streak-label">连签满</span>
          <input
            v-model.number="item.days"
            type="number"
            min="1"
            max="365"
            class="form-control streak-input-days"
            placeholder="天数"
          />
          <span class="streak-label">天 ➜ 额外送</span>
          <input
            v-model.number="item.reward"
            type="number"
            min="1"
            max="5000"
            class="form-control streak-input-reward"
            placeholder="蛋能量"
          />
          <span class="streak-unit">🥚</span>
          <button
            type="button"
            class="btn-delete-streak"
            title="删除该阶梯"
            @click="removeStreakRule(index)"
          >
            <Trash2 :size="15" :stroke-width="2.2" aria-hidden="true" />
          </button>
        </div>
      </div>

      <div class="streak-actions-bar">
        <button
          type="button"
          class="btn-sm btn-outline-purple btn-add-streak"
          @click="addStreakRule()"
        >
          ➕ 添加连签阶梯
        </button>
        <div class="preset-group">
          <span class="preset-tip">快捷预设:</span>
          <button type="button" class="btn-preset" @click="addPresetStreak(3, 10)">+ 第3天</button>
          <button type="button" class="btn-preset" @click="addPresetStreak(7, 30)">+ 第7天</button>
          <button type="button" class="btn-preset" @click="addPresetStreak(14, 60)">+ 第14天</button>
          <button type="button" class="btn-preset" @click="addPresetStreak(30, 150)">+ 第30天</button>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.param-section {
  border-radius: 12px;
  padding: 14px;
  margin-bottom: 14px;
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
}

.section-streak {
  background: rgba(16, 185, 129, 0.03);
  border-color: rgba(16, 185, 129, 0.18);
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}

.section-title {
  font-weight: 800;
  font-size: 0.88rem;
  display: flex;
  align-items: center;
  gap: 6px;
}

.text-streak {
  color: #10b981;
}

.form-control {
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  border: 1px solid var(--input-border, rgba(0, 0, 0, 0.12));
  color: var(--text-main);
  border-radius: 8px;
  padding: 6px 10px;
  font-size: 0.85rem;
  outline: none;
  box-sizing: border-box;
}

.checkbox-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 0.82rem;
  font-weight: 700;
  color: var(--text-main);
  cursor: pointer;
}

.custom-checkbox {
  accent-color: #10b981;
  width: 16px;
  height: 16px;
  cursor: pointer;
}

.streak-body {
  margin-top: 10px;
}

.streak-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 10px;
}

.streak-item-row {
  display: flex;
  align-items: center;
  gap: 8px;
  background: var(--card-bg, rgba(255, 255, 255, 0.6));
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  padding: 6px 10px;
  border-radius: 8px;
}

.streak-label {
  font-size: 0.8rem;
  color: var(--text-main);
  white-space: nowrap;
  font-weight: 600;
}

.streak-input-days {
  width: 65px;
  height: 30px;
  padding: 0 6px;
  text-align: center;
  font-weight: 700;
}

.streak-input-reward {
  width: 80px;
  height: 30px;
  padding: 0 6px;
  text-align: center;
  font-weight: 800;
  color: #10b981;
}

.streak-unit {
  font-size: 0.85rem;
}

.btn-delete-streak {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 28px;
  height: 28px;
  padding: 0;
  border-radius: 6px;
  color: #ef4444;
  background: rgba(239, 68, 68, 0.09);
  border: 1px solid rgba(239, 68, 68, 0.38);
  cursor: pointer;
  margin-left: auto;
  transition: all 0.2s ease;
}

.btn-delete-streak:hover {
  background: #ef4444;
  border-color: #ef4444;
  color: #ffffff;
  box-shadow: 0 3px 8px rgba(239, 68, 68, 0.32);
}

.streak-actions-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 6px;
}

.btn-add-streak {
  height: 30px;
  padding: 0 10px;
  font-size: 0.78rem;
  font-weight: 700;
}

.preset-group {
  display: flex;
  align-items: center;
  gap: 4px;
  flex-wrap: wrap;
}

.preset-tip {
  font-size: 0.74rem;
  color: var(--text-muted, #64748b);
}

.btn-preset {
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.1));
  color: var(--text-main);
  border-radius: 6px;
  font-size: 0.74rem;
  padding: 2px 6px;
  cursor: pointer;
  transition: all 0.15s;
}

.btn-preset:hover {
  background: rgba(16, 185, 129, 0.15);
  border-color: #10b981;
  color: #059669;
}
</style>

