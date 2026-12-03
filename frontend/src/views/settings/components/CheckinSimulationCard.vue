<script setup lang="ts">
import type { CheckinSimulationResult } from '@/utils/checkinSimulator'

defineProps<{
  simulating: boolean
  simulationResult: CheckinSimulationResult | null
}>()

const emit = defineEmits<{
  (e: 'run'): void
}>()
</script>

<template>
  <div class="card simulation-card">
    <div class="card-header">
      <div class="card-title-group">
        <span class="card-icon">🎲</span>
        <h3 class="card-title">期望收益模拟测算沙盘</h3>
      </div>
      <button
        type="button"
        class="btn btn-primary-purple btn-sim-trigger"
        :disabled="simulating"
        @click="emit('run')"
      >
        <span :class="{ spinning: simulating }">🎲</span> 立即模拟 1000 次签到
      </button>
    </div>

    <div class="simulation-body">
      <div v-if="!simulationResult" class="sim-placeholder">
        <span class="sim-placeholder-icon">📊</span>
        <p>点击右上角的 <strong>「立即模拟 1000 次签到」</strong> 按钮</p>
        <small>系统将在 0.01 秒内模拟 1000 个孩子的打卡过程，为您测算实际收益与购买力</small>
      </div>

      <div v-else class="sim-result-panel">
        <div class="sim-kpi-grid">
          <div class="sim-kpi-box">
            <div class="kpi-label">单次平均期望收益</div>
            <div class="kpi-value text-base">🥚 {{ simulationResult.avgReward }}</div>
            <div class="kpi-sub">平均每次敲蛋所获</div>
          </div>
          <div class="sim-kpi-box">
            <div class="kpi-label">模拟暴击触发率</div>
            <div class="kpi-value text-crit">💥 {{ simulationResult.critPercent }}%</div>
            <div class="kpi-sub">1000次中暴击 {{ simulationResult.critCount }} 次</div>
          </div>
          <div class="sim-kpi-box">
            <div class="kpi-label">每周全勤预估总获</div>
            <div class="kpi-value text-streak">🎁 约 {{ simulationResult.weeklyTotalEstimate }} 🥚</div>
            <div class="kpi-sub">连签 7 天含阶梯加成</div>
          </div>
        </div>

        <div class="sim-purchasing-box">
          <div class="purchasing-title">🏷️ 商城购买力等效折算：</div>
          <div class="purchasing-desc">
            按当前参数测算，孩子每周全勤打卡攒下的蛋能量，大约可兑换
            <strong>{{ simulationResult.stickerEquiv }} 张贴纸</strong> 或
            <strong>{{ simulationResult.canvasEquiv }} 套画布</strong>。
          </div>
        </div>
      </div>
    </div>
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

.btn-sim-trigger {
  height: 32px;
  padding: 0 12px;
  font-size: 0.8rem;
  font-weight: 700;
  white-space: nowrap;
}

.simulation-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.sim-placeholder {
  text-align: center;
  padding: 30px 10px;
  color: var(--text-muted, #64748b);
}

.sim-placeholder-icon {
  font-size: 2.2rem;
  display: block;
  margin-bottom: 8px;
}

.sim-placeholder p {
  margin: 0 0 4px 0;
  font-size: 0.88rem;
  color: var(--text-main);
}

.sim-placeholder small {
  font-size: 0.78rem;
}

.sim-result-panel {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.sim-kpi-grid {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr;
  gap: 10px;
}

.sim-kpi-box {
  background: var(--input-bg, rgba(0, 0, 0, 0.03));
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  border-radius: 10px;
  padding: 10px 12px;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.kpi-label {
  font-size: 0.74rem;
  color: var(--text-muted, #64748b);
  font-weight: 600;
}

.kpi-value {
  font-size: 1.25rem;
  font-weight: 800;
  margin: 2px 0;
}

.kpi-sub {
  font-size: 0.7rem;
  color: var(--text-muted, #94a3b8);
}

.text-base { color: #3b82f6; }
.text-crit { color: #ef4444; }
.text-streak { color: #10b981; }

.sim-purchasing-box {
  background: rgba(139, 92, 246, 0.06);
  border: 1px solid rgba(139, 92, 246, 0.2);
  border-radius: 10px;
  padding: 12px 14px;
}

.purchasing-title {
  font-size: 0.82rem;
  font-weight: 800;
  color: #8b5cf6;
  margin-bottom: 4px;
}

.purchasing-desc {
  font-size: 0.82rem;
  color: var(--text-main);
  line-height: 1.5;
}

.purchasing-desc strong {
  color: #7c3aed;
}

.spinning {
  display: inline-block;
  animation: spin 1s linear infinite;
}

@keyframes spin {
  100% {
    transform: rotate(360deg);
  }
}
</style>

