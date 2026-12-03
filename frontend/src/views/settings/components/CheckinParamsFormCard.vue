<script setup lang="ts">
import type { CheckinConfigForm, StreakRuleItem } from '@/api/checkin'
import CheckinStreakEditor from './CheckinStreakEditor.vue'

defineProps<{
  config: CheckinConfigForm
  streakList: StreakRuleItem[]
  saving: boolean
}>()

const emit = defineEmits<{
  (e: 'save'): void
}>()
</script>

<template>
  <div class="card config-card">
    <div class="card-header">
      <div class="card-title-group">
        <span class="card-icon">⚙️</span>
        <h3 class="card-title">算法核心参数设置</h3>
      </div>
      <span class="card-tag">实时热更新 · 权威控制</span>
    </div>

    <form class="config-form" @submit.prevent="emit('save')">
      <div class="param-section section-base">
        <div class="section-title text-base">
          <span>🎁</span> 基础日常奖励区间 (日常均匀随机)
        </div>
        <div class="form-row-2">
          <div class="form-group">
            <label class="form-label">日常保底蛋能量 (base_min)</label>
            <input
              v-model.number="config.base_min"
              type="number"
              class="form-control"
              required
              min="1"
              max="1000"
            />
          </div>
          <div class="form-group">
            <label class="form-label">日常最高蛋能量 (base_max)</label>
            <input
              v-model.number="config.base_max"
              type="number"
              class="form-control"
              required
              min="1"
              max="1000"
            />
          </div>
        </div>
      </div>

      <div class="param-section section-crit">
        <div class="section-title text-crit">
          <span>🔥</span> 暴击奖励机制 (Critical Hit 随机惊喜)
        </div>
        <div class="form-row-3">
          <div class="form-group">
            <label class="form-label">暴击概率 (0~1，如0.2=20%)</label>
            <input
              v-model.number="config.crit_rate"
              type="number"
              step="0.01"
              min="0"
              max="1"
              class="form-control"
              required
            />
          </div>
          <div class="form-group">
            <label class="form-label">暴击最小能量 (crit_min)</label>
            <input
              v-model.number="config.crit_min"
              type="number"
              class="form-control"
              required
              min="1"
              max="5000"
            />
          </div>
          <div class="form-group">
            <label class="form-label">暴击最高能量 (crit_max)</label>
            <input
              v-model.number="config.crit_max"
              type="number"
              class="form-control"
              required
              min="1"
              max="5000"
            />
          </div>
        </div>
      </div>

      <CheckinStreakEditor
        v-model:streak-enabled="config.streak_enabled"
        :streak-list="streakList"
      />

      <div class="form-footer">
        <button type="submit" class="btn btn-primary-purple btn-save" :disabled="saving">
          <span>💾</span> {{ saving ? '保存中...' : '保存配置并即时生效' }}
        </button>
      </div>
    </form>
  </div>
</template>

<style scoped>
.card {
  background: var(--card-bg, rgba(255, 255, 255, 0.85));
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  border-radius: 16px;
  padding: 20px;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.04);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  display: flex;
  flex-direction: column;
  height: 100%;
  box-sizing: border-box;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--card-border, rgba(0, 0, 0, 0.06));
}

.card-title-group {
  display: flex;
  align-items: center;
  gap: 8px;
}

.card-icon {
  font-size: 1.2rem;
}

.card-title {
  margin: 0;
  font-size: 1.05rem;
  font-weight: 800;
  color: var(--text-main);
}

.card-tag {
  font-size: 0.75rem;
  color: var(--text-muted, #64748b);
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  padding: 3px 8px;
  border-radius: 6px;
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.06));
}

.param-section {
  border-radius: 12px;
  padding: 14px;
  margin-bottom: 14px;
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
}

.section-base {
  background: rgba(59, 130, 246, 0.03);
  border-color: rgba(59, 130, 246, 0.15);
}

.section-crit {
  background: rgba(239, 68, 68, 0.03);
  border-color: rgba(239, 68, 68, 0.18);
}

.section-title {
  font-weight: 800;
  font-size: 0.88rem;
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 10px;
}

.text-base { color: #3b82f6; }
.text-crit { color: #ef4444; }

.form-row-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.form-row-3 {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr;
  gap: 10px;
}

.form-group {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.form-label {
  font-size: 0.78rem;
  color: var(--text-muted, #64748b);
  font-weight: 600;
}

.form-control {
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  border: 1px solid var(--input-border, rgba(0, 0, 0, 0.12));
  color: var(--text-main);
  border-radius: 8px;
  padding: 6px 10px;
  font-size: 0.85rem;
  outline: none;
  width: 100%;
  box-sizing: border-box;
}

.form-footer {
  display: flex;
  justify-content: flex-end;
  margin-top: 14px;
  padding-top: 12px;
  border-top: 1px solid var(--card-border, rgba(0, 0, 0, 0.06));
}

.btn-save {
  height: 36px;
  padding: 0 20px;
  font-size: 0.86rem;
  font-weight: 700;
}
</style>

