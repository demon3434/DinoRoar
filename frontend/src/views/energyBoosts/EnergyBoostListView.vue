<script setup lang="ts">
import { ref, onMounted } from 'vue'
import type { EnergyBoostItem, EnergyBoostPayload } from '@/types/energyBoost'
import {
  fetchEnergyBoosts,
  createEnergyBoost,
  updateEnergyBoost,
  toggleEnergyBoostActive,
  deleteEnergyBoost
} from '@/api/energyBoosts'
import { fetchChildUsers, type UserOption } from '@/api/energy'
import { showConfirm } from '@/composables/useConfirm'
import { usePagination } from '@/composables/usePagination'
import { showToast } from '@/utils/toast'
import EnergyBoostTable from './components/EnergyBoostTable.vue'
import EnergyBoostFormModal from './components/EnergyBoostFormModal.vue'

const campaigns = ref<EnergyBoostItem[]>([])
const childUsers = ref<UserOption[]>([])
const loading = ref(false)

const filterKeyword = ref('')
const filterStatus = ref('')
const filterStartDate = ref('')
const filterEndDate = ref('')

const { page: currentPage, pageSize, total: totalCount, totalPages } = usePagination(10)

const isFormOpen = ref(false)
const selectedCampaign = ref<EnergyBoostItem | null>(null)

async function loadData(page = 1) {
  currentPage.value = page
  loading.value = true
  try {
    const res = await fetchEnergyBoosts({
      page: currentPage.value,
      page_size: pageSize.value,
      keyword: filterKeyword.value.trim() || undefined,
      status: filterStatus.value || undefined,
      start_date: filterStartDate.value || undefined,
      end_date: filterEndDate.value || undefined
    })
    campaigns.value = res.items || []
    totalCount.value = res.total || 0
  } catch {
    // 统一由 apiClient 报错
  } finally {
    loading.value = false
  }
}

async function loadChildren() {
  try {
    childUsers.value = await fetchChildUsers()
  } catch {
    childUsers.value = []
  }
}

function handleOpenCreate() {
  selectedCampaign.value = null
  isFormOpen.value = true
}

function handleOpenEdit(item: EnergyBoostItem) {
  selectedCampaign.value = item
  isFormOpen.value = true
}

async function handleSave(payload: EnergyBoostPayload) {
  try {
    if (selectedCampaign.value) {
      const wasActive = selectedCampaign.value.is_active
      const updated = await updateEnergyBoost(selectedCampaign.value.id, payload)
      if (!wasActive && updated.is_active) {
        showToast('活动已更新，并随新时间段自动恢复启用！', 'success')
      } else if (wasActive && !updated.is_active) {
        showToast('活动已更新，因结束时间已过期已自动停用', 'info')
      } else {
        showToast('蛋能量加倍活动更新成功！', 'success')
      }
    } else {
      const created = await createEnergyBoost(payload)
      if (!created.is_active) {
        showToast('活动已创建，因结束时间已过自动保存为停用状态', 'info')
      } else {
        showToast('蛋能量加倍活动创建成功！', 'success')
      }
    }
    isFormOpen.value = false
    loadData(currentPage.value)
  } catch {
    // apiClient 统一处理错误弹窗
  }
}

async function handleToggleStatus(item: EnergyBoostItem, isEnded: boolean) {
  if (isEnded) {
    showToast('该活动已过结束时间，请先点击「编辑」延长有效时间段', 'warning')
    return
  }
  try {
    const res = await toggleEnergyBoostActive(item.id, !item.is_active)
    item.is_active = res.is_active
    item.auto_expired = res.auto_expired
    showToast(item.is_active ? '加倍活动已启用' : '加倍活动已停用', 'success')
  } catch {
    // apiClient 统一处理
  }
}

async function handleDelete(item: EnergyBoostItem) {
  const ok = await showConfirm({
    title: '删除蛋能量加倍活动确认',
    message: `确定要删除「${item.name}」吗？删除后不再触发该倍率，历史流水账本记录仍完整保留。`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!ok) return
  try {
    await deleteEnergyBoost(item.id)
    showToast('蛋能量加倍活动已删除', 'success')
    loadData(currentPage.value)
  } catch {}
}

function handleResetFilter() {
  filterKeyword.value = ''
  filterStatus.value = ''
  filterStartDate.value = ''
  filterEndDate.value = ''
  loadData(1)
}

onMounted(() => {
  loadChildren()
  loadData()
})
</script>

<template>
  <div style="display: flex; flex-direction: column; gap: 6px;">
    <div class="boost-page-header">
      <div>
        <h2 style="font-size: 1.4rem; font-weight: 800; color: var(--text-main); margin: 0 0 4px 0; display: flex; align-items: center; gap: 8px;">
          ⚡ 蛋能量加倍活动
        </h2>
        <p style="color: var(--text-muted); font-size: 0.85rem; margin: 0;">
          配置限时写日记蛋能量倍率活动（1.5×、2×、3× 等），配合防刷护栏刺激孩子多写优质日记
        </p>
      </div>
      <button type="button" class="btn btn-primary-purple" style="height: 38px; padding: 0 16px; font-weight: 700; white-space: nowrap;" @click="handleOpenCreate">
        <span>➕</span> 创建加倍活动
      </button>
    </div>

    <div class="boost-filter-card">
      <div class="filter-item" style="min-width: 180px; max-width: 240px; flex: 1;">
        <input
          v-model="filterKeyword"
          type="text"
          class="form-control"
          placeholder="🔍 搜索活动名称或说明..."
          style="height: 32px; font-size: 0.82rem; padding: 4px 10px;"
          @keydown.enter="loadData(1)"
        />
      </div>

      <div class="filter-item">
        <span class="filter-label">状态:</span>
        <select v-model="filterStatus" class="form-control" style="width: 122px; height: 32px; font-size: 0.82rem; padding: 0 28px 0 10px;" @change="loadData(1)">
          <option value="">全部状态</option>
          <option value="active">🟢 进行中</option>
          <option value="upcoming">🟡 未开始</option>
          <option value="ended">⚪ 已结束</option>
          <option value="disabled">🔴 已停用</option>
        </select>
      </div>

      <div class="filter-item">
        <span class="filter-label">日期:</span>
        <div class="filter-date-group">
          <input v-model="filterStartDate" type="date" title="开始日期" @change="loadData(1)" />
          <span style="color: var(--text-muted); font-size: 0.78rem; padding: 0 2px;">至</span>
          <input v-model="filterEndDate" type="date" title="截止日期" @change="loadData(1)" />
        </div>
      </div>

      <div class="filter-btn-group">
        <button type="button" class="btn btn-primary-purple" style="height: 32px; padding: 0 14px; font-size: 0.82rem; font-weight: 700;" @click="loadData(1)">
          🔍 查询
        </button>
        <button type="button" class="btn-outline-purple" style="height: 32px; padding: 0 12px; font-size: 0.82rem;" @click="handleResetFilter">
          ↺ 重置
        </button>
      </div>
    </div>

    <EnergyBoostTable
      :campaigns="campaigns"
      :loading="loading"
      :total-count="totalCount"
      :current-page="currentPage"
      :total-pages="totalPages"
      :page-size="pageSize"
      @edit="handleOpenEdit"
      @delete="handleDelete"
      @toggle-status="handleToggleStatus"
      @create="handleOpenCreate"
      @change-page="(p) => loadData(p)"
      @change-page-size="(s) => { pageSize = s; loadData(1) }"
    />

    <EnergyBoostFormModal
      v-model="isFormOpen"
      :campaign-data="selectedCampaign"
      :child-users="childUsers"
      @save="handleSave"
    />
  </div>
</template>

<style scoped>
.boost-page-header { display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; flex-wrap: wrap; gap: 16px; }
.boost-filter-card { background: var(--card-bg, rgba(255, 255, 255, 0.8)); border: 1px solid var(--card-border); border-radius: 14px; padding: 8px 14px; margin-bottom: 14px; display: flex; align-items: center; gap: 12px; overflow-x: auto; flex-wrap: nowrap; }
.filter-item { display: flex; align-items: center; gap: 6px; flex-shrink: 0; }
.filter-label { font-size: 0.82rem; font-weight: 700; color: var(--text-muted); white-space: nowrap; }
.filter-date-group { display: inline-flex; align-items: center; background: var(--input-bg, rgba(0, 0, 0, 0.03)); border: 1px solid var(--input-border, rgba(0, 0, 0, 0.12)); border-radius: 8px; padding: 0 6px; height: 32px; }
.filter-date-group input[type="date"] { border: none; background: transparent; font-size: 0.8rem; color: var(--text-main); outline: none; height: 100%; }
.filter-btn-group { display: flex; align-items: center; gap: 8px; flex-shrink: 0; margin-left: auto; }
</style>

