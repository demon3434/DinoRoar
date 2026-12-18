<script setup lang="ts">
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import {
  fetchChildUsers,
  fetchEnergyTransactions,
  type FetchTransactionsParams,
  type TransactionItem,
  type UserOption
} from '@/api/energy'
import { usePagination } from '@/composables/usePagination'
import { getCurrentMonthRange } from '@/utils/format'
import EnergyFilterBar from './components/EnergyFilterBar.vue'
import EnergyLedgerTable from './components/EnergyLedgerTable.vue'
import ReceiptDrawer from './components/ReceiptDrawer.vue'

const route = useRoute()
const defaultRange = getCurrentMonthRange()

function parseQueryUserId(raw: unknown): number | '' {
  const val = Array.isArray(raw) ? raw[0] : raw
  if (typeof val !== 'string' || !val.trim()) return ''
  const parsed = Number(val)
  return Number.isInteger(parsed) && parsed > 0 ? parsed : ''
}

const loading = ref(false)
const transactions = ref<TransactionItem[]>([])
const users = ref<UserOption[]>([])

const { page, pageSize, total, totalPages, resetPage } = usePagination(20)

const selectedUserId = ref<number | ''>(parseQueryUserId(route.query.user_id))
const selectedEventType = ref<number | ''>('')
const startDate = ref(defaultRange.firstDay)
const endDate = ref(defaultRange.lastDay)

const selectedTx = ref<TransactionItem | null>(null)
const isDrawerOpen = ref(false)

const currentSelectedUser = computed(() => {
  if (selectedUserId.value === '') return null
  return users.value.find((u) => u.id === selectedUserId.value) || null
})

async function loadUsers() {
  try {
    users.value = await fetchChildUsers()
  } catch (e) {
    console.error('加载用户列表失败', e)
  }
}

async function loadTransactions() {
  loading.value = true
  try {
    const params: FetchTransactionsParams = {
      page: page.value,
      page_size: pageSize.value
    }
    if (selectedUserId.value !== '') params.user_id = selectedUserId.value
    if (selectedEventType.value !== '') params.event_type_id = selectedEventType.value
    if (startDate.value) params.start_date = startDate.value
    if (endDate.value) params.end_date = endDate.value

    const res = await fetchEnergyTransactions(params)
    transactions.value = res.items || []
    total.value = res.total || 0
  } catch {
    // 错误已由 apiClient 全局拦截器统一提示
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  resetPage()
  void loadTransactions()
}

function handleReset() {
  selectedUserId.value = ''
  selectedEventType.value = ''
  const range = getCurrentMonthRange()
  startDate.value = range.firstDay
  endDate.value = range.lastDay
  resetPage()
  void loadTransactions()
}

function handlePageChange(nextPage: number) {
  if (nextPage < 1 || nextPage > totalPages.value) return
  page.value = nextPage
  void loadTransactions()
}

function handlePageSizeChange(newSize: number) {
  pageSize.value = newSize
  resetPage()
  void loadTransactions()
}

function openReceipt(tx: TransactionItem) {
  selectedTx.value = tx
  isDrawerOpen.value = true
}

watch(
  () => route.query.user_id,
  (newVal) => {
    const nextUid = parseQueryUserId(newVal)
    if (nextUid !== selectedUserId.value) {
      selectedUserId.value = nextUid
      resetPage()
      void loadTransactions()
    }
  }
)

onMounted(() => {
  void loadUsers()
  void loadTransactions()
})
</script>

<template>
  <div style="display: flex; flex-direction: column; width: 100%; gap: 16px;">
    <header class="page-header">
      <div>
        <h2 class="page-title">
          <span>🥚</span> 蛋能量流水账本
        </h2>
      </div>
      <button class="btn btn-outline-purple" :disabled="loading" @click="loadTransactions">
        <span :class="{ spinning: loading }">🔄</span> 刷新对账
      </button>
    </header>

    <EnergyFilterBar
      v-model:selected-user-id="selectedUserId"
      v-model:selected-event-type="selectedEventType"
      v-model:start-date="startDate"
      v-model:end-date="endDate"
      :users="users"
      :current-selected-user="currentSelectedUser"
      @search="handleSearch"
      @reset="handleReset"
    />

    <EnergyLedgerTable
      :transactions="transactions"
      :loading="loading"
      :total="total"
      :page="page"
      :total-pages="totalPages"
      :page-size="pageSize"
      @open-receipt="openReceipt"
      @change-page="handlePageChange"
      @change-page-size="handlePageSizeChange"
    />

    <ReceiptDrawer v-model="isDrawerOpen" :tx="selectedTx" />
  </div>
</template>

<style scoped>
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
