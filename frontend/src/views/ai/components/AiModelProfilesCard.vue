<script setup lang="ts">
import { computed, onUnmounted, reactive, ref, watch } from 'vue'
import type { AiConnectionTestResponse } from '@/api/aiAdmin'
import {
  setAdminAiModelProfilePin,
  testAdminAiModelProfile,
  type AiModelProfileDto,
  type AiModelProfileListResponse
} from '@/api/aiModelProfiles'
import { useModalStack } from '@/composables/useModalStack'
import {
  exportProfileSanitizedJson,
  extractProfileHost,
  JSON_OUTPUT_SHORT,
  matchesProfileQuery,
  resolveJsonOutputMode,
  THINKING_SHORT
} from '@/utils/aiModelProfileForm'
import { formatDateTime } from '@/utils/format'
import { showToast } from '@/utils/toast'
import AiModelProfilesToolbar, {
  type ProfileQuickFilter,
  type ProfileViewMode
} from './AiModelProfilesToolbar.vue'

const props = defineProps<{
  profiles: AiModelProfileListResponse | null
  loading: boolean
  busyKey?: string
  pendingSwitchKey?: string
}>()

const emit = defineEmits<{
  (e: 'refresh'): void
  (e: 'create'): void
  (e: 'open-import'): void
  (e: 'edit', item: AiModelProfileDto): void
  (e: 'clone', item: AiModelProfileDto): void
  (e: 'request-activate', item: AiModelProfileDto): void
  (e: 'request-delete', item: AiModelProfileDto): void
  (e: 'pinned-changed'): void
}>()

const search = ref('')
const quickFilter = ref<ProfileQuickFilter>('all')
const hostFilter = ref('')
const viewMode = ref<ProfileViewMode>('list')
const testingKey = ref('')
const pinningKey = ref('')
const testResults = reactive<Record<string, AiConnectionTestResponse | null>>({})

const menuItem = ref<AiModelProfileDto | null>(null)
const menuPos = reactive({ top: 0, left: 0 })

function closeMenu() {
  menuItem.value = null
}

useModalStack(() => menuItem.value !== null, closeMenu)

function onDocClick() {
  closeMenu()
}

watch(menuItem, (val) => {
  if (val) {
    setTimeout(() => document.addEventListener('click', onDocClick), 0)
  } else {
    document.removeEventListener('click', onDocClick)
  }
})

onUnmounted(() => {
  document.removeEventListener('click', onDocClick)
})

function toggleMoreMenu(item: AiModelProfileDto, e: MouseEvent) {
  e.stopPropagation()
  if (menuItem.value?.profile_key === item.profile_key) {
    closeMenu()
    return
  }
  const rect = (e.currentTarget as HTMLElement).getBoundingClientRect()
  const menuW = 160
  const menuH = 168
  const left = Math.max(8, Math.min(window.innerWidth - menuW - 8, rect.right - menuW))
  const openUp = rect.bottom + menuH > window.innerHeight - 10
  menuPos.left = left
  menuPos.top = openUp ? Math.max(8, rect.top - menuH - 4) : rect.bottom + 4
  menuItem.value = item
}

const allItems = computed(() => props.profiles?.items || [])

const counts = computed(() => ({
  all: allItems.value.length,
  pinned: allItems.value.filter((i) => !i.corrupted && i.pinned).length,
  vision: allItems.value.filter((i) => !i.corrupted && i.image_analysis_enabled).length,
  text: allItems.value.filter((i) => !i.corrupted && !i.image_analysis_enabled).length
}))

const hosts = computed(() => {
  const s = new Set<string>()
  for (const item of allItems.value) {
    if (item.corrupted) continue
    const h = extractProfileHost(item.base_url).host
    if (h) s.add(h)
  }
  return Array.from(s).sort()
})

const filteredItems = computed(() =>
  allItems.value.filter((item) => {
    if (quickFilter.value === 'pinned' && (item.corrupted || !item.pinned)) return false
    if (quickFilter.value === 'vision' && (item.corrupted || !item.image_analysis_enabled)) return false
    if (quickFilter.value === 'text' && (item.corrupted || item.image_analysis_enabled)) return false
    if (hostFilter.value && (item.corrupted || extractProfileHost(item.base_url).host !== hostFilter.value)) return false
    if (search.value.trim() && !matchesProfileQuery(item, search.value)) return false
    return true
  })
)

function resetFilters() {
  search.value = ''
  quickFilter.value = 'all'
  hostFilter.value = ''
}

async function handleTogglePin(item: AiModelProfileDto) {
  if (item.corrupted) return
  pinningKey.value = item.profile_key
  try {
    await setAdminAiModelProfilePin(item.profile_key, !item.pinned)
    showToast(!item.pinned ? `已置顶「${item.profile_name}」` : `已取消置顶「${item.profile_name}」`, 'success')
    emit('pinned-changed')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    pinningKey.value = ''
  }
}

async function handleTest(item: AiModelProfileDto) {
  testingKey.value = item.profile_key
  testResults[item.profile_key] = null
  try {
    const res = await testAdminAiModelProfile(item.profile_key, 30)
    testResults[item.profile_key] = res
    showToast(
      res.chat_ok ? `「${item.profile_name}」试连通过（${res.latency_ms} ms）` : `「${item.profile_name}」：${res.message}`,
      res.chat_ok ? 'success' : 'warning'
    )
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    testingKey.value = ''
  }
}

function handleExport(item: AiModelProfileDto) {
  exportProfileSanitizedJson(item)
  showToast(`已导出脱敏模板「${item.filename}」（API Key 已置空）`, 'success')
  closeMenu()
}

function onMenuAction(action: 'reload' | 'clone' | 'export' | 'delete') {
  const target = menuItem.value
  if (!target) return
  closeMenu()
  if (action === 'reload') emit('request-activate', target)
  else if (action === 'clone') emit('clone', target)
  else if (action === 'export') handleExport(target)
  else if (action === 'delete') emit('request-delete', target)
}
</script>

<template>
  <section class="card profiles-card">
    <div class="card-head">
      <div>
        <div class="card-title" style="margin-bottom: 3px;">🗂️ 服务器模型模板库</div>
        <p class="card-sub">
          独立 <code>.json</code> 存放于服务器 <code>{{ profiles?.storage_hint || 'data/ai_model_profiles' }}</code>，支持直接编辑任意模板；排序固定为「生效中 → ⭐ 常用 → 最近更新」。
        </p>
      </div>
      <div class="head-actions">
        <button type="button" class="btn btn-outline-purple btn-sm" :disabled="loading" @click="emit('refresh')">
          <span :class="{ spinning: loading }">🔄</span> 刷新
        </button>
        <button type="button" class="btn btn-outline-purple btn-sm" @click="emit('open-import')">
          📥 导入 JSON
        </button>
        <button type="button" class="btn btn-primary-purple btn-sm" @click="emit('create')">
          ➕ 新建模板
        </button>
      </div>
    </div>

    <AiModelProfilesToolbar
      v-if="allItems.length > 0"
      v-model:search="search"
      v-model:quick-filter="quickFilter"
      v-model:host-filter="hostFilter"
      v-model:view-mode="viewMode"
      :hosts="hosts"
      :counts="counts"
      :matched-count="filteredItems.length"
      @reset="resetFilters"
    />

    <div v-if="!profiles && loading" class="empty-box">正在读取服务器模型模板列表...</div>
    <div v-else-if="allItems.length === 0" class="empty-box">
      <p>当前服务器目录还没有保存任何模型模板文件。</p>
      <p class="empty-sub">点击右上角「➕ 新建模板」或上方「📥 归档为模板」，即可开始维护多模型配置。</p>
    </div>
    <div v-else-if="filteredItems.length === 0" class="empty-box">
      <p>没有符合当前搜索或筛选条件的模型模板。</p>
      <button type="button" class="btn btn-outline-purple btn-xs" style="margin-top: 8px;" @click="resetFilters">清空筛选</button>
    </div>

    <!-- 紧凑清单视图（默认） -->
    <div v-else-if="viewMode === 'list'" class="list-wrap">
      <div class="list-head">
        <div>模型标识</div>
        <div>连接与密钥</div>
        <div>核心能力</div>
        <div class="col-act">操作</div>
      </div>
      <div
        v-for="item in filteredItems"
        :key="item.profile_key"
        class="list-item-wrap"
        :class="{ 'is-active': item.is_active, 'is-corrupted': item.corrupted }"
      >
        <div class="list-row">
          <div class="col-id">
            <button
              v-if="!item.corrupted"
              type="button"
              class="pin-btn"
              :class="{ pinned: item.pinned }"
              :disabled="pinningKey === item.profile_key"
              :title="item.pinned ? '取消常用置顶' : '设为常用置顶'"
              @click="handleTogglePin(item)"
            >
              {{ item.pinned ? '⭐' : '☆' }}
            </button>
            <div class="id-text">
              <div class="name-line">
                <strong>{{ item.profile_name }}</strong>
                <span v-if="item.corrupted" class="badge badge-danger">损坏</span>
                <span v-if="item.is_active" class="badge badge-active">生效中</span>
                <span v-if="item.profile_key === pendingSwitchKey || item.pending_switch_queued" class="badge badge-warn">⏳ 待切换</span>
                <span v-if="item.is_active && profiles?.active_profile_modified" class="badge badge-warn">有差异</span>
                <span v-for="t in item.tags.slice(0, 3)" :key="t" class="tag-chip">{{ t }}</span>
              </div>
              <div class="sub-line">
                <span class="file-txt">{{ item.filename }}</span>
                <span v-if="item.corrupted" class="err-txt">解析失败：{{ item.parse_error || '格式异常' }}</span>
                <span v-else-if="item.description" class="desc-txt">{{ item.description }}</span>
              </div>
            </div>
          </div>

          <div v-if="!item.corrupted" class="col-conn">
            <div class="conn-main"><code>{{ item.model_name || '（未填）' }}</code></div>
            <div class="conn-sub">
              <span class="host-txt">{{ extractProfileHost(item.base_url).hostPort || item.base_url || '（未填地址）' }}</span>
              <span class="sep">·</span>
              <span v-if="item.has_api_key" class="key-ok">🔑 {{ item.api_key_masked }}</span>
              <span v-else class="muted-txt">无密钥</span>
            </div>
          </div>
          <div v-else class="col-conn muted-txt">—</div>

          <div v-if="!item.corrupted" class="col-caps">
            <span class="cap-chip">{{ item.image_analysis_enabled ? `📷≤${item.max_vision_images}` : '📝纯文' }}</span>
            <span class="cap-chip">tok {{ item.max_tokens }}</span>
            <span class="cap-chip">{{ THINKING_SHORT[item.thinking_mode] || item.thinking_mode }}</span>
            <span v-if="JSON_OUTPUT_SHORT[resolveJsonOutputMode(item.json_output_mode, item.use_json_format)]" class="cap-chip cap-accent">
              {{ JSON_OUTPUT_SHORT[resolveJsonOutputMode(item.json_output_mode, item.use_json_format)] }}
            </span>
          </div>
          <div v-else class="col-caps muted-txt">—</div>

          <div class="col-act">
            <template v-if="!item.corrupted">
              <button
                v-if="!item.is_active"
                type="button"
                class="btn btn-primary-purple btn-xs"
                :disabled="busyKey === item.profile_key || testingKey === item.profile_key || item.profile_key === pendingSwitchKey || Boolean(item.pending_switch_queued)"
                @click="emit('request-activate', item)"
              >
                {{
                  busyKey === item.profile_key
                    ? '切换中'
                    : item.profile_key === pendingSwitchKey || item.pending_switch_queued
                      ? '⏳ 待切换'
                      : '⚡ 启用'
                }}
              </button>
              <span v-else class="active-ok-txt">✓ 生效中</span>
              <button type="button" class="btn btn-outline-purple btn-xs" @click="emit('edit', item)">✏️ 编辑</button>
              <button
                type="button"
                class="btn btn-outline-purple btn-xs"
                :disabled="testingKey === item.profile_key"
                @click="handleTest(item)"
              >
                {{ testingKey === item.profile_key ? '...' : '🔌 试连' }}
              </button>
              <button type="button" class="btn-more" title="更多操作" @click="toggleMoreMenu(item, $event)">⋯</button>
            </template>
            <button v-else type="button" class="btn btn-outline-danger btn-xs" @click="emit('request-delete', item)">🗑️ 删除</button>
          </div>
        </div>

        <div v-if="testResults[item.profile_key]" class="inline-test" :class="testResults[item.profile_key]?.chat_ok ? 'test-ok' : 'test-warn'">
          <span>
            <strong>{{ testResults[item.profile_key]?.chat_ok ? '✅' : '⚠️' }} {{ testResults[item.profile_key]?.message }}</strong>
            <template v-if="testResults[item.profile_key]?.latency_ms"> · {{ testResults[item.profile_key]?.latency_ms }} ms</template>
            <template v-if="testResults[item.profile_key]?.detected_model"> · 模型 {{ testResults[item.profile_key]?.detected_model }}</template>
          </span>
          <button type="button" class="close-x" @click="testResults[item.profile_key] = null">✕</button>
        </div>
      </div>
    </div>

    <!-- 卡片网格视图（可选） -->
    <div v-else class="profile-grid">
      <article
        v-for="item in filteredItems"
        :key="item.profile_key"
        class="profile-item"
        :class="{ 'is-active': item.is_active, 'is-corrupted': item.corrupted }"
      >
        <div class="item-top">
          <div class="item-titles">
            <button
              v-if="!item.corrupted"
              type="button"
              class="pin-btn"
              :class="{ pinned: item.pinned }"
              :disabled="pinningKey === item.profile_key"
              @click="handleTogglePin(item)"
            >
              {{ item.pinned ? '⭐' : '☆' }}
            </button>
            <strong>{{ item.profile_name }}</strong>
            <span v-if="item.corrupted" class="badge badge-danger">损坏</span>
            <span v-if="item.is_active" class="badge badge-active">生效中</span>
            <span v-if="item.profile_key === pendingSwitchKey || item.pending_switch_queued" class="badge badge-warn">⏳ 待切换</span>
            <span v-if="item.is_active && profiles?.active_profile_modified" class="badge badge-warn">有差异</span>
          </div>
          <button v-if="!item.corrupted" type="button" class="btn-more" title="更多操作" @click="toggleMoreMenu(item, $event)">⋯</button>
        </div>

        <p v-if="item.description" class="desc-txt">{{ item.description }}</p>
        <div v-if="item.corrupted" class="err-txt">解析失败：{{ item.parse_error || '格式异常' }}</div>
        <template v-else>
          <div class="card-meta">
            <div>Model：<code>{{ item.model_name || '（未填）' }}</code></div>
            <div>节点：<code>{{ extractProfileHost(item.base_url).hostPort || item.base_url || '（未填）' }}</code></div>
            <div>密钥：<code v-if="item.has_api_key">{{ item.api_key_masked }}</code><span v-else class="muted-txt">无密钥</span></div>
          </div>
          <div class="cap-row">
            <span class="cap-chip">{{ item.image_analysis_enabled ? `📷≤${item.max_vision_images}` : '📝纯文' }}</span>
            <span class="cap-chip">tok {{ item.max_tokens }}</span>
            <span class="cap-chip">{{ THINKING_SHORT[item.thinking_mode] || item.thinking_mode }}</span>
            <span v-if="JSON_OUTPUT_SHORT[resolveJsonOutputMode(item.json_output_mode, item.use_json_format)]" class="cap-chip cap-accent">
              {{ JSON_OUTPUT_SHORT[resolveJsonOutputMode(item.json_output_mode, item.use_json_format)] }}
            </span>
            <span v-for="t in item.tags.slice(0, 3)" :key="t" class="tag-chip">{{ t }}</span>
          </div>
        </template>

        <div v-if="testResults[item.profile_key]" class="inline-test" :class="testResults[item.profile_key]?.chat_ok ? 'test-ok' : 'test-warn'">
          <span>{{ testResults[item.profile_key]?.chat_ok ? '✅' : '⚠️' }} {{ testResults[item.profile_key]?.message }}</span>
          <button type="button" class="close-x" @click="testResults[item.profile_key] = null">✕</button>
        </div>

        <div class="card-foot">
          <span class="file-txt">{{ item.updated_at ? formatDateTime(item.updated_at) : item.filename }}</span>
          <div class="foot-btns">
            <template v-if="!item.corrupted">
              <button
                v-if="!item.is_active"
                type="button"
                class="btn btn-primary-purple btn-xs"
                :disabled="busyKey === item.profile_key || item.profile_key === pendingSwitchKey || Boolean(item.pending_switch_queued)"
                @click="emit('request-activate', item)"
              >
                {{ item.profile_key === pendingSwitchKey || item.pending_switch_queued ? '⏳ 待切换' : '⚡ 启用' }}
              </button>
              <button type="button" class="btn btn-outline-purple btn-xs" @click="emit('edit', item)">✏️ 编辑</button>
              <button type="button" class="btn btn-outline-purple btn-xs" :disabled="testingKey === item.profile_key" @click="handleTest(item)">
                {{ testingKey === item.profile_key ? '...' : '🔌 试连' }}
              </button>
            </template>
            <button v-else type="button" class="btn btn-outline-danger btn-xs" @click="emit('request-delete', item)">🗑️ 删除</button>
          </div>
        </div>
      </article>
    </div>

    <!-- ⋯ 更多操作 Teleport 浮层（防 overflow 裁切，ESC/外点关闭） -->
    <Teleport to="body">
      <div
        v-if="menuItem"
        class="more-menu"
        :style="{ top: `${menuPos.top}px`, left: `${menuPos.left}px` }"
        @click.stop
      >
        <button v-if="menuItem.is_active" type="button" class="menu-item" @click="onMenuAction('reload')">↻ 重新加载</button>
        <button type="button" class="menu-item" @click="onMenuAction('clone')">📋 复制为新模板</button>
        <button type="button" class="menu-item" @click="onMenuAction('export')">📤 导出脱敏 JSON</button>
        <div class="menu-sep"></div>
        <button type="button" class="menu-item is-danger" @click="onMenuAction('delete')">🗑️ 删除模板</button>
      </div>
    </Teleport>
  </section>
</template>

<style scoped>
.profiles-card { width: 100%; border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 12px; }
.card-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.card-sub { margin: 0; font-size: 0.78rem; color: var(--text-muted); line-height: 1.45; }
.head-actions { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.empty-box { border: 1px dashed var(--card-border); border-radius: 12px; padding: 22px; text-align: center; color: var(--text-muted); font-size: 0.84rem; background: var(--surface-subtle); }
.empty-box p { margin: 4px 0; }
.empty-sub { font-size: 0.75rem; }
.list-wrap { border: 1px solid var(--card-border); border-radius: 12px; overflow: hidden; }
.list-head { display: grid; grid-template-columns: minmax(220px, 1.55fr) minmax(190px, 1.15fr) minmax(170px, 0.85fr) auto; gap: 12px; padding: 8px 12px; background: var(--surface-subtle); font-size: 0.72rem; font-weight: 800; color: var(--text-muted); border-bottom: 1px solid var(--card-border); }
.list-item-wrap { border-top: 1px solid var(--card-border); background: var(--surface-elevated); }
.list-item-wrap:first-of-type { border-top: none; }
.list-item-wrap.is-active { background: var(--accent-soft, rgba(99, 102, 241, 0.06)); }
.list-item-wrap.is-corrupted { background: rgba(239, 68, 68, 0.05); }
.list-row { display: grid; grid-template-columns: minmax(220px, 1.55fr) minmax(190px, 1.15fr) minmax(170px, 0.85fr) auto; gap: 12px; align-items: center; padding: 9px 12px; }
.col-id { display: flex; align-items: flex-start; gap: 6px; min-width: 0; }
.id-text { min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.name-line { display: flex; align-items: center; gap: 5px; flex-wrap: wrap; font-size: 0.86rem; color: var(--text-main); }
.sub-line { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; font-size: 0.71rem; }
.file-txt { font-family: monospace; color: var(--text-muted); font-size: 0.7rem; }
.desc-txt { color: var(--text-muted); font-size: 0.72rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 320px; margin: 0; }
.err-txt { color: #ef4444; font-size: 0.73rem; }
.col-conn { min-width: 0; font-size: 0.75rem; display: flex; flex-direction: column; gap: 2px; }
.conn-main { color: var(--text-main); word-break: break-all; }
.conn-sub { display: flex; align-items: center; gap: 5px; flex-wrap: wrap; font-size: 0.71rem; color: var(--text-muted); }
.host-txt { font-family: monospace; }
.key-ok { color: var(--text-muted); }
.sep { opacity: 0.5; }
.col-caps, .cap-row { display: flex; flex-wrap: wrap; gap: 4px; align-items: center; }
.cap-chip { font-size: 0.69rem; padding: 1px 7px; border-radius: 999px; background: var(--surface-subtle); border: 1px solid var(--card-border); color: var(--text-muted); white-space: nowrap; }
.cap-chip.cap-accent { color: var(--primary); border-color: var(--accent-border, rgba(99, 102, 241, 0.35)); }
.tag-chip { font-size: 0.67rem; padding: 0 6px; border-radius: 6px; color: var(--primary); border: 1px solid var(--accent-border, rgba(99, 102, 241, 0.35)); background: var(--surface-elevated); white-space: nowrap; }
.col-act { display: flex; align-items: center; justify-content: flex-end; gap: 5px; white-space: nowrap; }
.active-ok-txt { font-size: 0.72rem; font-weight: 700; color: #10b981; padding: 0 4px; }
.pin-btn { border: none; background: transparent; cursor: pointer; font-size: 0.92rem; line-height: 1; padding: 2px; color: var(--text-muted); flex-shrink: 0; }
.pin-btn:hover, .pin-btn.pinned { color: #f59e0b; }
.btn-more { border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-main); border-radius: 7px; width: 26px; height: 26px; font-size: 0.95rem; font-weight: 800; line-height: 1; cursor: pointer; display: inline-flex; align-items: center; justify-content: center; }
.btn-more:hover { border-color: var(--primary); color: var(--primary); }
.badge { font-size: 0.67rem; font-weight: 700; padding: 1px 6px; border-radius: 999px; white-space: nowrap; }
.badge-active { color: #10b981; background: rgba(16, 185, 129, 0.14); border: 1px solid rgba(16, 185, 129, 0.35); }
.badge-warn { color: #f59e0b; background: rgba(245, 158, 11, 0.14); border: 1px solid rgba(245, 158, 11, 0.35); }
.badge-danger { color: #ef4444; background: rgba(239, 68, 68, 0.14); border: 1px solid rgba(239, 68, 68, 0.35); }
.inline-test { margin: 0 12px 9px; border-radius: 8px; padding: 6px 10px; font-size: 0.74rem; border: 1px solid var(--card-border); display: flex; justify-content: space-between; align-items: center; gap: 8px; }
.test-ok { background: rgba(16, 185, 129, 0.1); border-color: rgba(16, 185, 129, 0.35); }
.test-warn { background: rgba(245, 158, 11, 0.1); border-color: rgba(245, 158, 11, 0.35); }
.close-x { border: none; background: transparent; color: var(--text-muted); cursor: pointer; font-size: 0.76rem; }
.profile-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 11px; }
.profile-item { border: 1px solid var(--card-border); border-radius: 12px; padding: 12px 13px; background: var(--surface-subtle); display: flex; flex-direction: column; gap: 8px; min-width: 0; }
.profile-item.is-active { border-color: var(--primary); background: var(--accent-soft, rgba(99, 102, 241, 0.06)); }
.profile-item.is-corrupted { border-color: rgba(239, 68, 68, 0.45); background: rgba(239, 68, 68, 0.05); }
.item-top { display: flex; justify-content: space-between; align-items: flex-start; gap: 8px; }
.item-titles { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; font-size: 0.88rem; color: var(--text-main); }
.card-meta { font-size: 0.74rem; color: var(--text-main); display: flex; flex-direction: column; gap: 2px; word-break: break-all; }
.card-foot { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; padding-top: 6px; border-top: 1px solid var(--card-border); margin-top: auto; }
.foot-btns { display: flex; gap: 5px; flex-wrap: wrap; }
.muted-txt { color: var(--text-muted); }
.btn-sm { padding: 6px 12px; font-size: 0.78rem; }
.btn-xs { padding: 4px 8px; font-size: 0.72rem; }
.spinning { display: inline-block; animation: spin 1s linear infinite; }
@keyframes spin { 100% { transform: rotate(360deg); } }
:global(.more-menu) { position: fixed; z-index: 1200; min-width: 158px; background: var(--surface-elevated); border: 1px solid var(--card-border); border-radius: 10px; box-shadow: 0 10px 28px rgba(0, 0, 0, 0.22); padding: 5px; display: flex; flex-direction: column; gap: 2px; }
:global(.more-menu .menu-item) { width: 100%; text-align: left; border: none; background: transparent; color: var(--text-main); font-size: 0.78rem; font-weight: 600; padding: 7px 10px; border-radius: 7px; cursor: pointer; }
:global(.more-menu .menu-item:hover) { background: var(--surface-hover); }
:global(.more-menu .menu-item.is-danger) { color: #ef4444; }
:global(.more-menu .menu-item.is-danger:hover) { background: rgba(239, 68, 68, 0.1); }
:global(.more-menu .menu-sep) { height: 1px; background: var(--card-border); margin: 3px 4px; }
@media (max-width: 960px) {
  .list-head { display: none; }
  .list-row { grid-template-columns: 1fr; gap: 7px; }
  .col-act { justify-content: flex-start; flex-wrap: wrap; }
  .profile-grid { grid-template-columns: 1fr; }
}
</style>
