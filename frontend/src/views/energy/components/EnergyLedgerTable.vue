<script setup lang="ts">
import type { TransactionItem } from '@/api/energy'
import { getEventMeta } from '@/constants/energyEvents'
import PaginationBar from '@/components/common/PaginationBar.vue'

defineProps<{
  transactions: TransactionItem[]
  loading: boolean
  total: number
  page: number
  totalPages: number
  pageSize: number
}>()

const emit = defineEmits<{
  (e: 'open-receipt', tx: TransactionItem): void
  (e: 'change-page', page: number): void
  (e: 'change-page-size', size: number): void
}>()
</script>

<template>
  <div class="ledger-table-card">
    <table class="ledger-table">
      <thead>
        <tr>
          <th style="width: 170px;">交易时间</th>
          <th style="width: 140px;">孩子账户</th>
          <th style="width: 120px; text-align: center;">事件类型</th>
          <th>关联合同实体 / 详情说明</th>
          <th style="width: 120px; text-align: center;">变动能量</th>
          <th style="width: 110px; text-align: center;">变动后余额</th>
          <th style="width: 90px; text-align: center;">电子回单</th>
        </tr>
      </thead>
      <tbody>
        <tr v-if="loading && transactions.length === 0">
          <td colspan="7" class="empty-cell">数据加载中...</td>
        </tr>
        <tr v-else-if="transactions.length === 0">
          <td colspan="7" class="empty-cell">暂无符合条件的交易对账记录</td>
        </tr>
        <tr
          v-for="tx in transactions"
          :key="tx.id"
          class="tx-row"
          @click="emit('open-receipt', tx)"
        >
          <td class="col-time font-mono">{{ tx.created_at }}</td>

          <td>
            <div class="user-chip">
              <span class="chip-avatar">🦖</span>
              <span class="chip-name">{{ tx.nickname || tx.username }}</span>
            </div>
          </td>

          <td style="text-align: center;">
            <span
              class="event-badge"
              :style="{
                color: getEventMeta(tx.event_type_id).color,
                backgroundColor: getEventMeta(tx.event_type_id).bg,
                borderColor: getEventMeta(tx.event_type_id).color
              }"
            >
              {{ getEventMeta(tx.event_type_id).icon }} {{ getEventMeta(tx.event_type_id).label }}
            </span>
          </td>

          <td>
            <div class="asset-cell">
              <div v-if="tx.asset_display.image_url" class="thumb-wrap">
                <img
                  :src="tx.asset_display.image_url"
                  class="asset-thumb"
                  @error="(e) => ((e.target as HTMLElement).style.display = 'none')"
                />
              </div>
              <div class="asset-info">
                <div class="asset-title">{{ tx.asset_display.title }}</div>
                <div v-if="tx.asset_display.subtitle" class="asset-subtitle">
                  {{ tx.asset_display.subtitle }}
                </div>
                <div v-if="tx.request_uuid" class="asset-uuid font-mono">
                  单号: {{ tx.request_uuid.slice(0, 10) }}...
                </div>
              </div>
            </div>
          </td>

          <td style="text-align: center;">
            <div style="display: inline-flex; align-items: center; gap: 4px; flex-wrap: wrap; justify-content: center;">
              <span
                class="amount-pill font-mono"
                :class="tx.change_amount > 0 ? 'text-emerald' : 'text-amber'"
              >
                {{ tx.change_amount > 0 ? '+' : '' }}{{ tx.change_amount }} 🥚
              </span>
              <span
                v-if="tx.boost_multiplier && tx.boost_multiplier > 1"
                class="boost-pill"
                :title="tx.boost_campaign_name || '蛋能量加倍活动'"
              >
                🔥 {{ tx.boost_multiplier }}×
              </span>
            </div>
          </td>

          <td style="text-align: center;">
            <span class="balance-text font-mono">{{ tx.balance_after }}</span>
          </td>

          <td style="text-align: center;" @click.stop="emit('open-receipt', tx)">
            <button type="button" class="btn-sm btn-sm-primary btn-receipt">🧾 回单</button>
          </td>
        </tr>
      </tbody>
    </table>

    <PaginationBar
      :total="total"
      :page="page"
      :total-pages="totalPages"
      :page-size="pageSize"
      total-noun="笔交易明细"
      unit-label="笔"
      :page-size-options="[10, 20, 50, 100]"
      @change-page="emit('change-page', $event)"
      @change-page-size="emit('change-page-size', $event)"
    />
  </div>
</template>

<style scoped>
.ledger-table-card {
  background: var(--card-bg, rgba(255, 255, 255, 0.85));
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  border-radius: 16px;
  overflow: hidden;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.04);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
}

.ledger-table {
  width: 100%;
  border-collapse: collapse;
  margin: 0;
}

.ledger-table th {
  background: rgba(0, 0, 0, 0.03);
  padding: 14px 18px;
  font-size: 0.82rem;
  font-weight: 700;
  color: var(--text-muted, #64748b);
  border-bottom: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  text-align: left;
  letter-spacing: 0.5px;
}

.ledger-table td {
  padding: 14px 18px;
  border-bottom: 1px solid var(--card-border, rgba(0, 0, 0, 0.05));
  font-size: 0.86rem;
  color: var(--text-main);
  vertical-align: middle;
}

.tx-row {
  cursor: pointer;
  transition: background 0.15s ease;
}

.tx-row:hover td {
  background: rgba(139, 92, 246, 0.03);
}

.col-time {
  color: var(--text-muted, #64748b);
  font-size: 0.82rem;
  white-space: nowrap;
}

.user-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  padding: 3px 8px;
  border-radius: 6px;
}

.chip-avatar {
  font-size: 0.95rem;
}

.chip-name {
  font-weight: 600;
  color: var(--text-main);
  font-size: 0.82rem;
}

.event-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 0.76rem;
  font-weight: 700;
  padding: 3px 8px;
  border-radius: 6px;
  border: 1px solid;
  white-space: nowrap;
}

.asset-cell {
  display: flex;
  align-items: center;
  gap: 10px;
}

.thumb-wrap {
  width: 38px;
  height: 38px;
  border-radius: 8px;
  background: rgba(0, 0, 0, 0.05);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  flex-shrink: 0;
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
}

.asset-thumb {
  max-width: 100%;
  max-height: 100%;
  object-fit: contain;
}

.asset-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.asset-title {
  font-weight: 700;
  color: var(--text-main);
  font-size: 0.84rem;
}

.asset-subtitle {
  font-size: 0.76rem;
  color: var(--text-muted, #64748b);
}

.asset-uuid {
  font-size: 0.72rem;
  color: var(--text-muted, #94a3b8);
}

.amount-pill {
  font-weight: 800;
  font-size: 0.88rem;
  white-space: nowrap;
}

.boost-pill {
  display: inline-flex;
  align-items: center;
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 0.7rem;
  font-weight: 800;
  background: linear-gradient(135deg, #f59e0b, #ea580c);
  color: #ffffff;
  white-space: nowrap;
}

.balance-text {
  font-weight: 700;
  color: var(--text-main);
  font-size: 0.88rem;
}

.btn-receipt {
  padding: 3px 10px;
  font-size: 0.76rem;
  white-space: nowrap;
}

.font-mono {
  font-family: monospace;
}

.text-emerald {
  color: #10b981;
}

.text-amber {
  color: #f59e0b;
}

.empty-cell {
  text-align: center;
  padding: 40px;
  color: var(--text-muted, #64748b);
}
</style>

