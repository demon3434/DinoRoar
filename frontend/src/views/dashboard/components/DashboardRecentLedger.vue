<script setup lang="ts">
import type { TransactionItem } from '@/api/energy'
import { getEventMeta } from '@/constants/energyEvents'

defineProps<{
  transactions: TransactionItem[]
}>()

const emit = defineEmits<{
  (e: 'select-tx', tx: TransactionItem): void
  (e: 'navigate', path: string): void
}>()
</script>

<template>
  <section class="dash-card">
    <div class="dash-card-header">
      <div>
        <h3 class="dash-card-title">📜 最近蛋能量动态</h3>
        <p class="dash-card-sub">全站最近 8 笔获取与商城兑换明细，点击行可查看电子回执凭证</p>
      </div>
      <button type="button" class="link-btn" @click="emit('navigate', '/admin/energy/ledger')">
        完整账本 →
      </button>
    </div>

    <div v-if="transactions.length === 0" class="empty-box">
      暂无蛋能量流水记录
    </div>

    <div v-else class="tx-list">
      <div
        v-for="tx in transactions"
        :key="tx.id"
        class="tx-row"
        @click="emit('select-tx', tx)"
      >
        <div class="tx-left">
          <div
            class="tx-icon"
            :style="{
              color: getEventMeta(tx.event_type_id).color,
              background: getEventMeta(tx.event_type_id).bg
            }"
          >
            {{ getEventMeta(tx.event_type_id).icon }}
          </div>
          <div class="tx-texts">
            <div class="tx-title-line">
              <span class="tx-user">{{ tx.nickname || tx.username }}</span>
              <span class="tx-sep">·</span>
              <span class="tx-title">{{ tx.asset_display?.title || tx.event_name }}</span>
            </div>
            <div class="tx-sub">{{ tx.asset_display?.subtitle || tx.created_at }}</div>
          </div>
        </div>

        <div class="tx-right">
          <div
            class="tx-amount"
            :class="tx.change_amount >= 0 ? 'earn' : 'spend'"
          >
            {{ tx.change_amount >= 0 ? `+${tx.change_amount}` : tx.change_amount }} ⚡
          </div>
          <div class="tx-time">余额 {{ tx.balance_after }} · {{ tx.created_at.slice(5, 16) }}</div>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.dash-card {
  background: var(--card-bg);
  border: 1px solid var(--card-border);
  border-radius: var(--radius-lg);
  padding: 20px 22px;
  box-shadow: var(--card-shadow);
  backdrop-filter: blur(16px);
  -webkit-backdrop-filter: blur(16px);
}

.dash-card-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 14px;
}

.dash-card-title {
  font-size: 1.02rem;
  font-weight: 800;
  color: var(--text-main);
  margin: 0;
}

.dash-card-sub {
  font-size: 0.76rem;
  color: var(--text-muted);
  margin-top: 3px;
}

.link-btn {
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  color: var(--primary);
  font-size: 0.76rem;
  font-weight: 700;
  padding: 5px 11px;
  border-radius: 9px;
  cursor: pointer;
  white-space: nowrap;
}

.link-btn:hover {
  background: var(--accent-soft);
  border-color: var(--accent-border);
}

.empty-box {
  padding: 28px 16px;
  text-align: center;
  color: var(--text-muted);
  font-size: 0.85rem;
  background: var(--surface-subtle);
  border-radius: 12px;
}

.tx-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.tx-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 10px 13px;
  border-radius: 12px;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  cursor: pointer;
  transition: all 0.2s;
}

.tx-row:hover {
  background: var(--surface-hover);
  border-color: var(--accent-border);
}

.tx-left {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
  flex: 1;
}

.tx-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 1rem;
  flex-shrink: 0;
}

.tx-texts {
  min-width: 0;
  flex: 1;
}

.tx-title-line {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 0.85rem;
  color: var(--text-main);
  font-weight: 700;
}

.tx-user {
  color: var(--primary);
  flex-shrink: 0;
}

.tx-sep {
  color: var(--text-muted);
}

.tx-title {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.tx-sub {
  font-size: 0.74rem;
  color: var(--text-muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  margin-top: 2px;
}

.tx-right {
  text-align: right;
  flex-shrink: 0;
}

.tx-amount {
  font-family: monospace;
  font-size: 0.92rem;
  font-weight: 800;
}

.tx-amount.earn {
  color: var(--dino-green);
}

.tx-amount.spend {
  color: var(--dino-orange);
}

.tx-time {
  font-size: 0.7rem;
  color: var(--text-muted);
  margin-top: 2px;
}
</style>

