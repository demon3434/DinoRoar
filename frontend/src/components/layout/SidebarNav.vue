<script setup lang="ts">
import { ref, computed, watch } from 'vue'
import { useRouter, useRoute } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import { showConfirm } from '@/composables/useConfirm'
import {
  ADMIN_TOP_LINKS,
  ADMIN_NAV_GROUPS,
  DEFAULT_OPEN_GROUPS,
  getGroupFromPath,
  isGroupActive,
  type GroupKey
} from '@/constants/navMenu'

const router = useRouter()
const route = useRoute()
const authStore = useAuthStore()

const isCollapsed = ref(localStorage.getItem('sidebarCollapsed') === 'true')

function createOnlyOpenGroups(activeKey: GroupKey | null): Record<GroupKey, boolean> {
  return activeKey
    ? { ...DEFAULT_OPEN_GROUPS, [activeKey]: true }
    : { ...DEFAULT_OPEN_GROUPS }
}

// 清除旧版遗留的多分组展开缓存，统一为默认全折叠 + 手风琴互斥模式
localStorage.removeItem('sidebarOpenGroups')

const openGroups = ref<Record<GroupKey, boolean>>(
  createOnlyOpenGroups(getGroupFromPath(route.path))
)

function toggleGroup(key: GroupKey) {
  const willOpen = !openGroups.value[key]
  openGroups.value = createOnlyOpenGroups(willOpen ? key : null)
}

watch(
  () => route.path,
  (newPath) => {
    openGroups.value = createOnlyOpenGroups(getGroupFromPath(newPath))
  }
)

function toggleSidebar() {
  isCollapsed.value = !isCollapsed.value
  localStorage.setItem('sidebarCollapsed', String(isCollapsed.value))
}

async function handleLogout() {
  const confirmed = await showConfirm({
    title: '退出控制台',
    message: '确定要退出当前管理员账号并返回登录页吗？',
    confirmText: '确认退出',
    cancelText: '取消',
    type: 'warning'
  })
  if (!confirmed) return
  authStore.logout()
  router.push('/login')
}

const currentPath = computed(() => route.path)
</script>

<template>
  <aside id="appSidebar" class="sidebar" :class="{ collapsed: isCollapsed }">
    <div class="sidebar-brand" style="cursor: pointer;" title="返回首页看板" @click="router.push('/admin/dashboard')">
      <div id="sidebarDinoAvatar" class="dino-avatar">
        <img src="/static/images/ic_launcher.png" alt="Dino Avatar" />
      </div>
      <div class="sidebar-title-container">
        <span id="sidebarAdminName" class="sidebar-title">
          {{ authStore.user?.nickname || authStore.user?.username || '管理员' }}
        </span>
        <span class="sidebar-subtitle">控制面板</span>
      </div>
    </div>

    <div class="sidebar-menu">
      <router-link
        v-for="link in ADMIN_TOP_LINKS"
        :key="link.key"
        :to="link.to"
        class="menu-item top-direct-link"
        :class="{ active: currentPath === link.to }"
        :title="link.label"
      >
        <div class="menu-label-wrap">
          <span class="menu-emoji">{{ link.emoji }}</span>
          <span class="sidebar-text">{{ link.label }}</span>
        </div>
      </router-link>

      <div
        v-for="group in ADMIN_NAV_GROUPS"
        :key="group.key"
        class="menu-group"
        :class="{ open: openGroups[group.key] }"
      >
        <div
          class="menu-item"
          :class="{ active: isGroupActive(group, currentPath) }"
          :title="group.label"
          @click="toggleGroup(group.key)"
        >
          <div class="menu-label-wrap">
            <span class="menu-emoji">{{ group.emoji }}</span>
            <span class="sidebar-text">{{ group.label }}</span>
          </div>
          <span class="menu-arrow" :class="{ rotated: openGroups[group.key] }">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.5" stroke-linecap="round" stroke-linejoin="round">
              <path d="M6 9l6 6 6-6" />
            </svg>
          </span>
        </div>

        <div class="submenu" :class="{ open: openGroups[group.key] }">
          <router-link
            v-for="child in group.children"
            :key="child.to"
            :to="child.to"
            class="submenu-item"
            :class="{ active: currentPath === child.to }"
          >
            {{ child.label }}
          </router-link>
        </div>
      </div>
    </div>

    <div class="sidebar-footer">
      <button type="button" class="logout-btn" @click="handleLogout">
        <span>🚪</span>
        <span class="sidebar-text">退出控制台</span>
      </button>
    </div>

    <div class="sidebar-collapse-btn" @click="toggleSidebar">
      <span id="collapseIcon">{{ isCollapsed ? '▶' : '◀' }}</span>
    </div>
  </aside>
</template>

<style scoped>
.sidebar {
  width: 260px;
  background: var(--card-bg);
  backdrop-filter: blur(20px);
  -webkit-backdrop-filter: blur(20px);
  border-right: 1px solid var(--card-border);
  display: flex;
  flex-direction: column;
  transition: width 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  overflow: hidden;
  position: sticky;
  top: 0;
  height: 100vh;
  flex-shrink: 0;
  z-index: 100;
}

.sidebar.collapsed {
  width: 78px;
}

.sidebar-brand {
  padding: 20px 15px;
  display: flex;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid var(--card-border);
  overflow: hidden;
  white-space: nowrap;
}

.dino-avatar {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  overflow: hidden;
  background: var(--accent-soft);
  border: 1px solid var(--accent-border);
}

.dino-avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.sidebar-title-container {
  display: flex;
  flex-direction: column;
  overflow: hidden;
  transition: opacity 0.2s ease;
}

.sidebar-title {
  font-size: 0.95rem;
  font-weight: 800;
  color: var(--text-main);
  margin: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sidebar-subtitle {
  font-size: 0.75rem;
  color: var(--text-muted);
  font-weight: 600;
}

.sidebar-menu {
  flex: 1;
  padding: 16px 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  overflow-y: auto;
}

.menu-group {
  display: flex;
  flex-direction: column;
}

.menu-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 11px 14px;
  border-radius: 12px;
  color: var(--text-muted);
  text-decoration: none;
  cursor: pointer;
  font-weight: 600;
  font-size: 0.92rem;
  transition: all 0.2s ease;
  white-space: nowrap;
  border: 1px solid transparent;
}

.menu-item:hover {
  background: var(--surface-hover);
  color: var(--text-main);
}

.menu-item.active {
  background: var(--accent-soft);
  border-color: var(--accent-border);
  color: var(--primary);
  font-weight: 700;
}

.sidebar.collapsed .menu-item {
  justify-content: center;
  padding: 11px 0;
}

.menu-label-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
}

.menu-arrow {
  width: 14px;
  height: 14px;
  transition: transform 0.3s ease;
}

.menu-arrow.rotated {
  transform: rotate(180deg);
}

.submenu {
  padding-left: 28px;
  display: flex;
  flex-direction: column;
  gap: 3px;
  max-height: 0;
  opacity: 0;
  overflow: hidden;
  transition: max-height 0.3s ease, opacity 0.3s ease;
}

.submenu.open {
  max-height: 200px;
  opacity: 1;
  margin-top: 4px;
  margin-bottom: 6px;
}

.submenu-item {
  font-size: 0.86rem;
  padding: 8px 12px;
  border-radius: 8px;
  color: var(--text-muted);
  text-decoration: none;
  cursor: pointer;
  font-weight: 500;
  transition: all 0.2s ease;
  display: block;
}

.submenu-item:hover {
  color: var(--text-main);
  background: var(--surface-hover);
}

.submenu-item.active {
  color: var(--primary);
  font-weight: 700;
  background: var(--accent-soft);
}

.sidebar-footer {
  padding: 15px;
  border-top: 1px solid var(--card-border);
  overflow: hidden;
}

.logout-btn {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  height: 38px;
  border-radius: 10px;
  padding: 0 10px;
  font-size: 0.85rem;
  font-weight: 600;
  background: rgba(239, 68, 68, 0.12);
  border: 1px solid rgba(239, 68, 68, 0.28);
  color: var(--dino-red);
  cursor: pointer;
  transition: all 0.2s ease;
  white-space: nowrap;
}

.logout-btn:hover {
  background: var(--dino-red);
  border-color: var(--dino-red);
  color: white;
}

.sidebar-collapse-btn {
  padding: 12px;
  display: flex;
  justify-content: center;
  align-items: center;
  border-top: 1px solid var(--card-border);
  cursor: pointer;
  color: var(--text-muted);
  transition: color 0.2s ease;
}

.sidebar-collapse-btn:hover {
  color: var(--text-main);
}

.sidebar.collapsed .sidebar-title-container,
.sidebar.collapsed .sidebar-text,
.sidebar.collapsed .menu-arrow,
.sidebar.collapsed .submenu {
  display: none !important;
}
</style>
