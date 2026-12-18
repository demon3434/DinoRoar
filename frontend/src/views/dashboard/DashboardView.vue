<script setup lang="ts">
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import {
  fetchAdminDashboardOverview,
  fetchAdminDashboardTrend,
  type AdminDashboardOverview,
  type DashboardPeriodTrend,
  type DashboardTrendPeriod
} from '@/api/dashboard'
import type { TransactionItem } from '@/api/energy'
import { useAuthStore } from '@/stores/auth'
import { showToast } from '@/utils/toast'
import ReceiptDrawer from '@/views/energy/components/ReceiptDrawer.vue'
import DashboardThemePicker from './components/DashboardThemePicker.vue'
import DashboardKpiGrid from './components/DashboardKpiGrid.vue'
import DashboardTrendChart from './components/DashboardTrendChart.vue'
import DashboardChildrenCard from './components/DashboardChildrenCard.vue'
import DashboardOpsPanel from './components/DashboardOpsPanel.vue'
import DashboardRecentLedger from './components/DashboardRecentLedger.vue'

const router = useRouter()
const authStore = useAuthStore()

const loading = ref(true)
const refreshing = ref(false)
const loadError = ref(false)
const overview = ref<AdminDashboardOverview | null>(null)

const selectedPeriod = ref<DashboardTrendPeriod>('week')
const selectedUserId = ref<number | null>(null)
const trendData = ref<DashboardPeriodTrend | null>(null)
const trendLoading = ref(false)
let trendRequestSeq = 0

const isReceiptOpen = ref(false)
const selectedTx = ref<TransactionItem | null>(null)

const greetingText = computed(() => {
  const hour = new Date().getHours()
  const adminName = authStore.user?.nickname || authStore.user?.username || '管理员'
  if (hour < 6) return `夜深了，${adminName}`
  if (hour < 12) return `早安，${adminName}`
  if (hour < 18) return `午安，${adminName}`
  return `晚上好，${adminName}`
})

const todayDateText = computed(() => {
  const d = new Date()
  const weekDays = ['日', '一', '二', '三', '四', '五', '六']
  return `${d.getFullYear()} 年 ${d.getMonth() + 1} 月 ${d.getDate()} 日 · 星期${weekDays[d.getDay()]}`
})

const firstPendingLockUserId = computed(() => {
  const list = overview.value?.children_overview || []
  const hit = list.find((c) => c.lock_reset_flag === 'default_requested')
  return hit ? hit.id : null
})

async function loadTrend() {
  const seq = ++trendRequestSeq
  trendLoading.value = true
  try {
    const res = await fetchAdminDashboardTrend(selectedPeriod.value, selectedUserId.value)
    if (seq === trendRequestSeq) {
      trendData.value = res
    }
  } catch {
    // 错误已由 apiClient 全局拦截器统一提示
  } finally {
    if (seq === trendRequestSeq) {
      trendLoading.value = false
    }
  }
}

async function loadOverview(isManualRefresh = false) {
  if (isManualRefresh) {
    refreshing.value = true
  } else if (!overview.value) {
    loading.value = true
  }
  loadError.value = false
  try {
    const res = await fetchAdminDashboardOverview(isManualRefresh)
    overview.value = res
    if (selectedPeriod.value === 'week' && selectedUserId.value === null) {
      trendData.value = res.period_trend
    } else {
      await loadTrend()
    }
    if (isManualRefresh) {
      showToast('首页看板数据已刷新', 'success')
    }
  } catch {
    if (!overview.value) {
      loadError.value = true
    }
  } finally {
    loading.value = false
    refreshing.value = false
  }
}

function handleChangePeriod(period: DashboardTrendPeriod) {
  if (selectedPeriod.value === period) return
  selectedPeriod.value = period
  void loadTrend()
}

function handleChangeUser(userId: number | null) {
  if (selectedUserId.value === userId) return
  selectedUserId.value = userId
  void loadTrend()
}

function handleNavigate(path: string) {
  void router.push(path)
}

function handleOpenReceipt(tx: TransactionItem) {
  selectedTx.value = tx
  isReceiptOpen.value = true
}

onMounted(() => {
  void loadOverview(false)
})
</script>

<template>
  <div class="admin-dashboard-view">
    <!-- 顶部欢迎与控制条 -->
    <header class="hero-bar">
      <div class="hero-left">
        <div class="hero-title-row">
          <h2 class="hero-title">🦖 {{ greetingText }}</h2>
          <span class="hero-date-pill">{{ todayDateText }}</span>
        </div>
        <p class="hero-sub">
          <template v-if="overview">
            家庭树洞平稳运行 · 活跃账号 {{ overview.summary.active_children }}/{{ overview.summary.total_children }} · 数据更新于 {{ overview.generated_at }}
          </template>
          <template v-else-if="loadError">
            看板数据拉取遇到网络或服务端波动
          </template>
          <template v-else>
            正在汇总家庭树洞成长趋势、商城资产与系统健康状态...
          </template>
        </p>
      </div>

      <div class="hero-actions">
        <DashboardThemePicker :disabled-esc="isReceiptOpen" />

        <button
          type="button"
          class="hero-btn primary"
          :disabled="refreshing"
          @click="loadOverview(true)"
        >
          {{ refreshing ? '⏳ 刷新中...' : '🔄 刷新数据' }}
        </button>
      </div>
    </header>

    <!-- 加载骨架态 -->
    <div v-if="loading && !overview" class="skeleton-wrap">
      <div class="skeleton-kpi-row">
        <div v-for="i in 3" :key="i" class="skeleton-box h-130" />
      </div>
      <div class="skeleton-main-row">
        <div class="skeleton-box h-300" />
        <div class="skeleton-box h-300" />
      </div>
    </div>

    <!-- 主内容区 -->
    <template v-else-if="overview && trendData">
      <DashboardKpiGrid
        :summary="overview.summary"
        :first-pending-lock-user-id="firstPendingLockUserId"
        @navigate="handleNavigate"
      />

      <div class="dashboard-columns">
        <div class="col-main">
          <DashboardTrendChart
            :trend="trendData"
            :children-list="overview.children_overview"
            :selected-period="selectedPeriod"
            :selected-user-id="selectedUserId"
            :loading="trendLoading"
            @change-period="handleChangePeriod"
            @change-user="handleChangeUser"
          />
          <DashboardChildrenCard :children-list="overview.children_overview" @navigate="handleNavigate" />
          <DashboardRecentLedger
            :transactions="overview.recent_transactions"
            @select-tx="handleOpenReceipt"
            @navigate="handleNavigate"
          />
        </div>

        <div class="col-side">
          <DashboardOpsPanel
            :summary="overview.summary"
            :promotions="overview.promotions_overview"
            :health="overview.system_health"
            @navigate="handleNavigate"
          />
        </div>
      </div>
    </template>

    <!-- 首次加载失败兜底重试态 -->
    <div v-else class="error-fallback-card">
      <div class="error-emoji">🦕</div>
      <h3 class="error-title">首页看板数据加载失败</h3>
      <p class="error-desc">请确认后端服务正常运行或稍后重试。</p>
      <button type="button" class="hero-btn primary" @click="loadOverview(false)">
        🔄 重新加载看板
      </button>
    </div>

    <!-- 复用蛋能量流水电子凭证回执抽屉 -->
    <ReceiptDrawer v-model="isReceiptOpen" :tx="selectedTx" />
  </div>
</template>

<style scoped>
.admin-dashboard-view {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.hero-bar {
  background: var(--card-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-lg);
  padding: 20px 24px;
  box-shadow: var(--card-shadow);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
}

.hero-title-row {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.hero-title {
  font-size: 1.38rem;
  font-weight: 800;
  color: var(--text-main);
  margin: 0;
}

.hero-date-pill {
  font-size: 0.75rem;
  font-weight: 700;
  color: var(--primary);
  background: var(--accent-soft);
  border: 1px solid var(--accent-border);
  padding: 3px 10px;
  border-radius: 999px;
}

.hero-sub {
  font-size: 0.8rem;
  color: var(--text-muted);
  margin-top: 6px;
}

.hero-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.hero-btn {
  height: 38px;
  padding: 0 14px;
  border-radius: 10px;
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  color: var(--text-main);
  font-size: 0.82rem;
  font-weight: 700;
  cursor: pointer;
  transition: all 0.2s;
}

.hero-btn.primary {
  background: var(--primary);
  border-color: var(--primary);
  color: #ffffff;
}

.hero-btn.primary:hover:not(:disabled) {
  background: var(--primary-hover);
  border-color: var(--primary-hover);
}

.dashboard-columns {
  display: grid;
  grid-template-columns: minmax(0, 1.85fr) minmax(300px, 1fr);
  gap: 18px;
  align-items: start;
}

.col-main,
.col-side {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
}

.skeleton-wrap {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.skeleton-kpi-row {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 16px;
}

.skeleton-main-row {
  display: grid;
  grid-template-columns: 1.85fr 1fr;
  gap: 18px;
}

@media (max-width: 1180px) {
  .skeleton-kpi-row {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 1100px) {
  .dashboard-columns,
  .skeleton-main-row {
    grid-template-columns: 1fr;
  }
}

.skeleton-box {
  background: var(--card-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-lg);
  animation: dash-skeleton-pulse 1.5s ease-in-out infinite;
}

@keyframes dash-skeleton-pulse {
  0%, 100% {
    opacity: 0.48;
  }
  50% {
    opacity: 0.82;
  }
}

.h-130 {
  height: 130px;
}

.h-300 {
  height: 300px;
}

.error-fallback-card {
  background: var(--card-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-lg);
  padding: 48px 24px;
  text-align: center;
  box-shadow: var(--card-shadow);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}

.error-emoji {
  font-size: 2.5rem;
}

.error-title {
  margin: 0;
  font-size: 1.08rem;
  font-weight: 800;
  color: var(--text-main);
}

.error-desc {
  margin: 0 0 8px;
  font-size: 0.84rem;
  color: var(--text-muted);
}
</style>
