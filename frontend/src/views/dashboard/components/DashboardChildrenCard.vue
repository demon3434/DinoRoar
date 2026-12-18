<script setup lang="ts">
import type { DashboardChildCard } from '@/api/dashboard'

defineProps<{
  childrenList: DashboardChildCard[]
}>()

const emit = defineEmits<{
  (e: 'navigate', path: string): void
}>()

function displayInitial(child: DashboardChildCard): string {
  const name = (child.nickname || child.username || '?').trim()
  return name.slice(0, 1).toUpperCase()
}
</script>

<template>
  <section class="dash-card">
    <div class="dash-card-header">
      <div>
        <h3 class="dash-card-title">🦖 小朋友守护概览</h3>
        <p class="dash-card-sub">各孩子账号成长足迹、今日敲蛋签到与安全锁申请提醒</p>
      </div>
      <button type="button" class="link-btn" @click="emit('navigate', '/admin/users')">
        管理账号 →
      </button>
    </div>

    <div v-if="childrenList.length === 0" class="empty-box">
      暂未创建孩子账号，点击右上角前往「账户管理」新建账号
    </div>

    <div v-else class="children-list">
      <div
        v-for="child in childrenList"
        :key="child.id"
        class="child-row"
        :class="{ inactive: !child.is_active }"
        title="点击查看该孩子的蛋能量流水账本"
        @click="emit('navigate', `/admin/energy/ledger?user_id=${child.id}`)"
      >
        <div class="child-main">
          <div class="child-avatar">{{ displayInitial(child) }}</div>
          <div class="child-info">
            <div class="child-name-line">
              <span class="child-name">{{ child.nickname || child.username }}</span>
              <span class="child-username">@{{ child.username }}</span>
              <span v-if="!child.is_active" class="badge-muted">已停用</span>
              <button
                v-if="child.lock_reset_flag === 'default_requested'"
                type="button"
                class="badge-lock-alert"
                title="孩子申请重置九宫格恐龙锁，点击前往定位处理"
                @click.stop="emit('navigate', `/admin/users?highlight_user_id=${child.id}`)"
              >
                🔑 待重置手势锁
              </button>
            </div>
            <div class="child-meta-line">
              <span>📝 {{ child.diary_count }} 篇 (近7日 {{ child.week_diary_count }})</span>
              <span>· 🦄 {{ child.sticker_owned_count }} 贴纸</span>
              <span>· 🖼️ {{ child.canvas_owned_count }} 画布</span>
              <span v-if="child.last_active_date">· 最近记录 {{ child.last_active_date }}</span>
            </div>
          </div>
        </div>

        <div class="child-right">
          <span
            class="checkin-pill"
            :class="{ done: child.checked_in_today }"
          >
            {{ child.checked_in_today ? `✅ 今日已签 · 连签${child.streak_days}天` : '⏳ 今日未签' }}
          </span>
          <span class="energy-badge" title="当前可用蛋能量">
            🥚 {{ child.egg_energy }}
          </span>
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
  transition: all 0.2s;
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

.children-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.child-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  padding: 12px 14px;
  border-radius: 13px;
  background: var(--surface-subtle);
  border: 1px solid var(--card-border);
  cursor: pointer;
  transition: border-color 0.2s, background 0.2s, transform 0.16s;
}

.child-row:hover {
  background: var(--surface-hover);
  border-color: var(--accent-border);
  transform: translateY(-1px);
}

.child-row.inactive {
  opacity: 0.65;
}

.child-main {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.child-avatar {
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: var(--accent-soft);
  border: 1px solid var(--accent-border);
  color: var(--primary);
  font-weight: 800;
  font-size: 1rem;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.child-info {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
}

.child-name-line {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.child-name {
  font-size: 0.92rem;
  font-weight: 800;
  color: var(--text-main);
}

.child-username {
  font-size: 0.76rem;
  color: var(--text-muted);
}

.badge-muted {
  font-size: 0.7rem;
  padding: 2px 7px;
  border-radius: 6px;
  background: var(--surface-hover);
  color: var(--text-muted);
  font-weight: 700;
}

.badge-lock-alert {
  font-size: 0.7rem;
  font-weight: 800;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(239, 68, 68, 0.14);
  border: 1px solid rgba(239, 68, 68, 0.35);
  color: var(--dino-red);
  cursor: pointer;
}

.child-meta-line {
  font-size: 0.75rem;
  color: var(--text-muted);
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.child-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.checkin-pill {
  font-size: 0.73rem;
  font-weight: 700;
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--surface-hover);
  color: var(--text-muted);
  border: 1px solid var(--card-border);
}

.checkin-pill.done {
  color: var(--dino-green);
  background: rgba(34, 197, 94, 0.12);
  border-color: rgba(34, 197, 94, 0.28);
}

.energy-badge {
  font-size: 0.85rem;
  font-weight: 800;
  font-family: monospace;
  color: var(--accent-sunny);
  background: rgba(245, 158, 11, 0.12);
  border: 1px solid rgba(245, 158, 11, 0.28);
  padding: 4px 10px;
  border-radius: 10px;
}
</style>

