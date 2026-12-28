<script setup lang="ts">
import type { UserOption } from '@/api/energy'
import { ENERGY_EVENT_OPTIONS } from '@/constants/energyEvents'

defineProps<{
  users: UserOption[]
  selectedUserId: number | ''
  selectedEventType: number | ''
  startDate: string
  endDate: string
  currentSelectedUser: UserOption | null
}>()

const emit = defineEmits<{
  (e: 'update:selectedUserId', val: number | ''): void
  (e: 'update:selectedEventType', val: number | ''): void
  (e: 'update:startDate', val: string): void
  (e: 'update:endDate', val: string): void
  (e: 'search'): void
  (e: 'reset'): void
}>()

function onUserChange(e: Event) {
  const raw = (e.target as HTMLSelectElement).value
  emit('update:selectedUserId', raw === '' ? '' : Number(raw))
  emit('search')
}

function onEventTypeChange(e: Event) {
  const raw = (e.target as HTMLSelectElement).value
  emit('update:selectedEventType', raw === '' ? '' : Number(raw))
  emit('search')
}
</script>

<template>
  <div class="filter-card">
    <div class="filter-controls">
      <div class="filter-item">
        <span class="filter-label">孩子账户:</span>
        <select :value="selectedUserId" class="filter-select" @change="onUserChange">
          <option value="">全部孩子</option>
          <option v-for="u in users" :key="u.id" :value="u.id">
            {{ u.nickname ? `${u.nickname} (@${u.username})` : u.username }}
          </option>
        </select>
      </div>

      <div class="filter-item">
        <span class="filter-label">事件分类:</span>
        <select :value="selectedEventType" class="filter-select" @change="onEventTypeChange">
          <option value="">全部分类</option>
          <option v-for="opt in ENERGY_EVENT_OPTIONS" :key="opt.value" :value="opt.value">
            {{ opt.label }}
          </option>
        </select>
      </div>

      <div class="filter-item">
        <span class="filter-label">日期区间:</span>
        <div class="filter-date-group">
          <input
            :value="startDate"
            type="date"
            title="开始日期"
            @input="emit('update:startDate', ($event.target as HTMLInputElement).value)"
            @change="emit('search')"
          />
          <span class="date-sep">至</span>
          <input
            :value="endDate"
            type="date"
            title="截止日期"
            @input="emit('update:endDate', ($event.target as HTMLInputElement).value)"
            @change="emit('search')"
          />
        </div>
      </div>

      <div class="filter-btn-group">
        <button type="button" class="btn btn-primary-purple btn-action" @click="emit('search')">
          🔍 筛选
        </button>
        <button type="button" class="btn-outline-purple btn-action" @click="emit('reset')">
          ↺ 重置
        </button>
      </div>
    </div>

    <div v-if="currentSelectedUser" class="child-energy-badge">
      <span class="badge-icon">🥚</span>
      <span class="badge-text">
        「{{ currentSelectedUser.nickname || currentSelectedUser.username }}」当前持有蛋能量：
        <strong>{{ (currentSelectedUser.egg_energy ?? 0).toLocaleString() }}</strong>
      </span>
    </div>
  </div>
</template>

<style scoped>
.filter-card {
  background: var(--card-bg, rgba(255, 255, 255, 0.85));
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  border-radius: 14px;
  padding: 10px 16px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.02);
}

.filter-controls {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.filter-item {
  display: flex;
  align-items: center;
  gap: 6px;
}

.filter-label {
  font-size: 0.82rem;
  font-weight: 700;
  color: var(--text-muted, #64748b);
  white-space: nowrap;
}

.filter-select {
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  border: 1px solid var(--input-border, rgba(0, 0, 0, 0.12));
  color: var(--text-main);
  border-radius: 8px;
  padding: 0 10px;
  height: 32px;
  line-height: 1.3;
  font-size: 0.82rem;
  outline: none;
  cursor: pointer;
}

.filter-date-group {
  display: inline-flex;
  align-items: center;
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  border: 1px solid var(--input-border, rgba(0, 0, 0, 0.12));
  border-radius: 8px;
  padding: 0 6px;
  height: 32px;
}

.filter-date-group input[type='date'] {
  border: none;
  background: transparent;
  font-size: 0.8rem;
  color: var(--text-main);
  padding: 0 2px;
  outline: none;
  height: 100%;
}

.date-sep {
  color: var(--text-muted, #94a3b8);
  font-size: 0.78rem;
  padding: 0 2px;
}

.filter-btn-group {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-left: auto;
}

.btn-action {
  height: 32px;
  padding: 0 14px;
  font-size: 0.82rem;
  font-weight: 700;
  white-space: nowrap;
}

.child-energy-badge {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  background: rgba(245, 158, 11, 0.12);
  border: 1px solid rgba(245, 158, 11, 0.3);
  color: #d97706;
  border-radius: 8px;
  padding: 5px 12px;
  font-size: 0.82rem;
  font-weight: 600;
  align-self: flex-start;
  animation: fadeIn 0.2s ease-out;
}

.child-energy-badge strong {
  font-size: 0.92rem;
  color: #b45309;
}

@keyframes fadeIn {
  from {
    opacity: 0;
    transform: translateY(-4px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}
</style>

