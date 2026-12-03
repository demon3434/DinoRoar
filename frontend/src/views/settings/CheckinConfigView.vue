<script setup lang="ts">
import { ref, onMounted } from 'vue'
import {
  fetchCheckinConfig,
  saveCheckinConfig,
  type CheckinConfigForm,
  type StreakRuleItem
} from '@/api/checkin'
import {
  DEFAULT_STREAK_LIST,
  parseStreakJson,
  runCheckinMonteCarloSimulation,
  serializeStreakList,
  validateCheckinConfig,
  type CheckinSimulationResult
} from '@/utils/checkinSimulator'
import { showToast } from '@/utils/toast'
import CheckinParamsFormCard from './components/CheckinParamsFormCard.vue'
import CheckinGuideCard from './components/CheckinGuideCard.vue'
import CheckinSimulationCard from './components/CheckinSimulationCard.vue'

const loading = ref(false)
const saving = ref(false)
const simulating = ref(false)
const simulationResult = ref<CheckinSimulationResult | null>(null)

const config = ref<CheckinConfigForm>({
  base_min: 1,
  base_max: 3,
  crit_rate: 0.2,
  crit_min: 35,
  crit_max: 77,
  streak_enabled: true
})

const streakList = ref<StreakRuleItem[]>(DEFAULT_STREAK_LIST.map((item) => ({ ...item })))

async function loadConfig() {
  loading.value = true
  try {
    const data = await fetchCheckinConfig()
    config.value = {
      base_min: data.base_min,
      base_max: data.base_max,
      crit_rate: data.crit_rate,
      crit_min: data.crit_min,
      crit_max: data.crit_max,
      streak_enabled: data.streak_enabled
    }
    streakList.value = parseStreakJson(data.streak_rules_json)
  } catch {
    // 错误已由 apiClient 全局拦截器统一提示
  } finally {
    loading.value = false
  }
}

function handleRunSimulation() {
  const err = validateCheckinConfig({ ...config.value, crit_rate: config.value.crit_rate })
  if (err && !err.includes('暴击触发率')) {
    showToast(err, 'error')
    return
  }
  simulating.value = true
  simulationResult.value = runCheckinMonteCarloSimulation(config.value, streakList.value)
  simulating.value = false
  showToast('🎲 1000 次蒙特卡洛抽样测算完成！', 'success')
}

async function handleSave() {
  const err = validateCheckinConfig(config.value)
  if (err) {
    showToast(err, 'error')
    return
  }

  saving.value = true
  try {
    await saveCheckinConfig({
      base_min: Number(config.value.base_min),
      base_max: Number(config.value.base_max),
      crit_rate: Number(config.value.crit_rate),
      crit_min: Number(config.value.crit_min),
      crit_max: Number(config.value.crit_max),
      streak_enabled: config.value.streak_enabled,
      streak_rules_json: serializeStreakList(streakList.value)
    })
    showToast('🎉 签到参数配置保存成功并已即时生效！', 'success')
    void loadConfig()
  } catch {
    // 错误已由 apiClient 全局拦截器统一提示
  } finally {
    saving.value = false
  }
}

onMounted(() => {
  void loadConfig()
})
</script>

<template>
  <div class="checkin-container">
    <header class="page-header">
      <div>
        <h2 class="page-title">
          <span>🥚</span> 每日签到与蛋能量调控中心
        </h2>
      </div>
      <button class="btn btn-outline-purple" :disabled="loading" @click="loadConfig">
        <span :class="{ spinning: loading }">🔄</span> 刷新参数
      </button>
    </header>

    <div class="checkin-grid">
      <CheckinParamsFormCard
        :config="config"
        :streak-list="streakList"
        :saving="saving"
        @save="handleSave"
      />

      <CheckinGuideCard icon="📖" title="规则指南与配置建议" tag="经济模型参照">
        <div class="guide-block">
          <div class="guide-item-title text-base">
            <span>1️⃣</span> 基础日常奖励（平时的零花钱）
          </div>
          <p class="guide-desc">
            孩子每天打卡的底线收益。系统在【保底值】与【最高值】之间均匀随机给出一个数值，确保孩子每天都有稳定的打卡成就感。
          </p>
        </div>

        <div class="guide-block">
          <div class="guide-item-title text-crit">
            <span>2️⃣</span> 随机暴击（抽大奖的小惊喜）
          </div>
          <p class="guide-desc">
            天天拿基础分容易平淡。设置 10%~20%（填 0.1~0.2）的小概率触发暴击，中奖时手机跳出“触发破壳暴击! 💥”并奖励大量能量，极具期待感。
          </p>
        </div>

        <div class="guide-block">
          <div class="guide-item-title text-streak">
            <span>3️⃣</span> 连续签到阶梯（培养坚持好习惯）
          </div>
          <p class="guide-desc">
            鼓励孩子天天坚持不间断。比如第 3 天送 10 能量，满 7 天送 30 能量。让孩子在坚持周期节点获得丰厚全勤大奖。
          </p>
        </div>

        <div class="guide-reference-box">
          <div class="ref-title">🛒 商城兑换定价标杆参考：</div>
          <div class="ref-items">
            <span class="ref-item">🎨 恐龙贴纸：<strong>20 蛋能量 / 张</strong></span>
            <span class="ref-item">🖼️ 背景画布：<strong>50 蛋能量 / 套</strong></span>
          </div>
          <div class="ref-summary">
            📌 <strong>推荐平衡配置</strong>：日常 1~3 分，暴击 0.2 (35~77 分)，连签 3天送10、7天送30。孩子每周全勤约攒 120 能量，够换 6 张贴纸，节奏最适中！
          </div>
        </div>
      </CheckinGuideCard>

      <CheckinSimulationCard
        :simulating="simulating"
        :simulation-result="simulationResult"
        @run="handleRunSimulation"
      />

      <CheckinGuideCard icon="💡" title="测算功能介绍与使用方法" tag="调参辅助工具">
        <div class="guide-block">
          <div class="guide-item-title text-base">
            <span>❓</span> 为什么要提供模拟测算？
          </div>
          <p class="guide-desc">
            签到算法融合了“随机波动”、“暴击概率”和“连续签到阶梯奖励”。仅靠心算难以准确预估出孩子一个星期到底能攒下多少能量。模拟沙盘利用大数据抽样快速得出精准期望。
          </p>
        </div>

        <div class="guide-block">
          <div class="guide-item-title text-crit">
            <span>🎯</span> 如何根据测算结果调整参数？
          </div>
          <p class="guide-desc">
            重点观察<strong>【每周全勤预估总获】</strong>：
            <br />• 若每周全勤 <strong>&gt; 200 能量</strong>：能量产出过快，商城贴纸很容易被快速兑换完；
            <br />• 若每周全勤 <strong>&lt; 50 能量</strong>：能量偏少，孩子需要两周才能攒一张贴纸，容易失去积极性；
            <br />• <strong>黄金节奏</strong>：每周全勤 <strong>100 ~ 130 能量</strong>，大约可换 5~6 张贴纸。
          </p>
        </div>

        <div class="workflow-box">
          <div class="workflow-title">🔄 推荐的 3 步调优流程：</div>
          <div class="workflow-steps">
            <span class="step-chip">① 在左上方调整数值</span>
            <span class="step-arrow">➔</span>
            <span class="step-chip">② 点左下方立即模拟</span>
            <span class="step-arrow">➔</span>
            <span class="step-chip">③ 满意后点保存生效</span>
          </div>
        </div>
      </CheckinGuideCard>
    </div>
  </div>
</template>

<style scoped>
.checkin-container {
  display: flex;
  flex-direction: column;
  width: 100%;
  gap: 16px;
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
  width: 100%;
}

.page-title {
  font-size: 1.4rem;
  font-weight: 800;
  margin: 0;
  color: var(--text-main);
  display: flex;
  align-items: center;
  gap: 8px;
}

.checkin-grid {
  display: grid;
  grid-template-columns: 1.18fr 1fr;
  gap: 20px;
  align-items: stretch;
}

@media (max-width: 1120px) {
  .checkin-grid {
    grid-template-columns: 1fr;
  }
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
