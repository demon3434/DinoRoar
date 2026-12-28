<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import {
  cloneAdminTemplate,
  deleteAdminTemplate,
  resetAdminTemplate,
  updateAdminTemplate,
  type AiPromptTemplateDto
} from '@/api/aiPrompts'
import { showConfirm } from '@/composables/useConfirm'
import { showToast } from '@/utils/toast'
import AiTemplateEditModal from './AiTemplateEditModal.vue'

const props = defineProps<{
  templates: AiPromptTemplateDto[]
}>()

const emit = defineEmits<{
  (e: 'changed'): void
}>()

const modalOpen = ref(false)
const editingTemplate = ref<AiPromptTemplateDto | null>(null)
const busyId = ref<number | null>(null)
const selectedCategory = ref<string>('全部')

const categoryMetaList = computed(() => {
  const map = new Map<string, { value: string; icon: string; desc: string; count: number }>()
  for (const t of props.templates) {
    const c = (t.category || '未分类').trim() || '未分类'
    const icon = (t.category_icon || '').trim() || '🏷️'
    const desc = (t.category_desc || '').trim()
    const existing = map.get(c)
    if (existing) {
      existing.count += 1
      if (existing.icon === '🏷️' && icon !== '🏷️') existing.icon = icon
      if (!existing.desc && desc) existing.desc = desc
    } else {
      map.set(c, { value: c, icon, desc, count: 1 })
    }
  }
  return Array.from(map.values())
})

const categoryOptions = computed(() => [
  { key: '全部', label: `全部（${props.templates.length}）` },
  ...categoryMetaList.value.map((c) => ({ key: c.value, label: `${c.icon} ${c.value}（${c.count}）` }))
])

watch(categoryOptions, (opts) => {
  if (selectedCategory.value !== '全部' && !opts.some((o) => o.key === selectedCategory.value)) {
    selectedCategory.value = '全部'
  }
})

const otherUsedEmojis = computed(() => {
  const editingId = editingTemplate.value?.id
  return props.templates
    .filter((t) => t.id !== editingId && (t.badge_emoji || '').trim())
    .map((t) => (t.badge_emoji || '').trim())
})

const filteredTemplates = computed(() => {
  if (selectedCategory.value === '全部') return props.templates
  return props.templates.filter((t) => ((t.category || '未分类').trim() || '未分类') === selectedCategory.value)
})

function openCreate() {
  editingTemplate.value = null
  modalOpen.value = true
}

function openEdit(tpl: AiPromptTemplateDto) {
  editingTemplate.value = tpl
  modalOpen.value = true
}

async function handleToggleEnabled(tpl: AiPromptTemplateDto) {
  busyId.value = tpl.id
  try {
    await updateAdminTemplate(tpl.id, { is_enabled: !tpl.is_enabled })
    showToast(tpl.is_enabled ? `已停用「${tpl.name}」` : `已启用「${tpl.name}」`, 'success')
    emit('changed')
  } catch {
    // 错误已由 apiClient 统一单次提示
  } finally {
    busyId.value = null
  }
}

async function handleClone(tpl: AiPromptTemplateDto) {
  busyId.value = tpl.id
  try {
    const cloned = await cloneAdminTemplate(tpl.id)
    showToast(`已克隆生成「${cloned.name}」，可继续编辑`, 'success')
    emit('changed')
    editingTemplate.value = cloned
    modalOpen.value = true
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    busyId.value = null
  }
}

async function handleReset(tpl: AiPromptTemplateDto) {
  const ok = await showConfirm({
    title: '恢复内置出厂默认',
    message: `确定将「${tpl.name}」恢复为出厂默认文案与采样温度吗？当前自定义修改会被覆盖。`,
    confirmText: '确认恢复',
    type: 'warning'
  })
  if (!ok) return
  busyId.value = tpl.id
  try {
    await resetAdminTemplate(tpl.id)
    showToast(`已恢复「${tpl.name}」出厂默认`, 'success')
    emit('changed')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    busyId.value = null
  }
}

async function handleDelete(tpl: AiPromptTemplateDto) {
  const ok = await showConfirm({
    title: '删除自定义模板',
    message: `确定永久删除「${tpl.name}」吗？\n\n若该模板正被设为默认、家长覆盖或孩子记忆，系统会自动回退到上级默认模板。`,
    confirmText: '确认删除',
    type: 'danger'
  })
  if (!ok) return
  busyId.value = tpl.id
  try {
    await deleteAdminTemplate(tpl.id)
    showToast(`已删除「${tpl.name}」`, 'success')
    emit('changed')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    busyId.value = null
  }
}
</script>

<template>
  <section class="card tpl-mgr-card">
    <div class="mgr-head">
      <div>
        <div class="card-title" style="margin-bottom: 4px;">📚 文学风格模板库</div>
        <p class="card-sub">
          与 L1~L4 成长阶段档位搭配生效；每套模板均配备情绪安抚规则，遇到低落委屈日记时会自动收起玩笑与反语，切换为暖心陪伴。
        </p>
      </div>
      <button type="button" class="btn btn-primary-purple" @click="openCreate">
        ➕ 新建自定义模板
      </button>
    </div>

    <div class="cat-filter-row">
      <button
        v-for="cat in categoryOptions"
        :key="cat.key"
        type="button"
        class="cat-pill"
        :class="{ active: selectedCategory === cat.key }"
        @click="selectedCategory = cat.key"
      >
        {{ cat.label }}
      </button>
    </div>

    <div class="tpl-grid">
      <article
        v-for="tpl in filteredTemplates"
        :key="tpl.id"
        class="tpl-card"
        :class="{ disabled: !tpl.is_enabled }"
      >
        <div class="tpl-top">
          <div class="tpl-title-wrap">
            <span class="tpl-badge">{{ tpl.badge_display }}</span>
            <span class="tpl-cat">{{ tpl.category }}</span>
            <span v-if="tpl.is_builtin" class="tpl-tag builtin">内置</span>
            <span v-else class="tpl-tag custom">自定义</span>
          </div>
          <label class="tpl-switch" :title="tpl.is_enabled ? '点击停用' : '点击启用'">
            <input
              type="checkbox"
              :checked="tpl.is_enabled"
              :disabled="busyId === tpl.id"
              @change="handleToggleEnabled(tpl)"
            />
            <span>{{ tpl.is_enabled ? '已启用' : '已停用' }}</span>
          </label>
        </div>

        <div class="tpl-name">{{ tpl.name }} <small>#{{ tpl.id }}</small></div>
        <p class="tpl-intro">{{ tpl.author_intro || '暂无一句话文学特色说明' }}</p>
        <blockquote v-if="tpl.sample_preview" class="tpl-preview">“{{ tpl.sample_preview }}”</blockquote>
        <div class="tpl-guardrail">
          <strong>💛 情绪护栏：</strong>{{ tpl.comfort_guardrail }}
        </div>
        <div class="tpl-temps">
          温度：日记 {{ tpl.temp_diary }} / 看图 {{ tpl.temp_photo }} / 换一句 {{ tpl.temp_photo_refresh }}
        </div>

        <div class="tpl-actions">
          <button type="button" class="mini-btn primary" :disabled="busyId === tpl.id" @click="openEdit(tpl)">
            ✏️ 编辑
          </button>
          <button type="button" class="mini-btn" :disabled="busyId === tpl.id" @click="handleClone(tpl)">
            🧬 克隆
          </button>
          <button
            v-if="tpl.is_builtin"
            type="button"
            class="mini-btn"
            :disabled="busyId === tpl.id"
            @click="handleReset(tpl)"
          >
            ↺ 恢复默认
          </button>
          <button
            v-else
            type="button"
            class="mini-btn danger"
            :disabled="busyId === tpl.id"
            @click="handleDelete(tpl)"
          >
            🗑️ 删除
          </button>
        </div>
      </article>
    </div>

    <AiTemplateEditModal
      :open="modalOpen"
      :template="editingTemplate"
      :category-options="categoryMetaList"
      :default-category="selectedCategory !== '全部' ? selectedCategory : undefined"
      :used-emojis="otherUsedEmojis"
      @close="modalOpen = false"
      @saved="() => { modalOpen = false; emit('changed') }"
    />
  </section>
</template>

<style scoped>
.tpl-mgr-card { border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 16px; }
.mgr-head { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; flex-wrap: wrap; }
.card-sub { margin: 0; font-size: 0.8rem; color: var(--text-muted); line-height: 1.5; }
.cat-filter-row { display: flex; flex-wrap: wrap; gap: 7px; }
.cat-pill { border: 1px solid var(--card-border); background: var(--surface-subtle); color: var(--text-muted); padding: 4px 11px; border-radius: 999px; font-size: 0.76rem; font-weight: 700; cursor: pointer; }
.cat-pill:hover { border-color: var(--primary); color: var(--text-main); }
.cat-pill.active { background: var(--accent-soft, rgba(99, 102, 241, 0.14)); border-color: var(--primary); color: var(--primary); }
.tpl-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(310px, 1fr)); gap: 12px; }
.tpl-card { border: 1px solid var(--card-border); background: var(--surface-subtle); border-radius: 12px; padding: 13px; display: flex; flex-direction: column; gap: 8px; }
.tpl-card.disabled { opacity: 0.62; }
.tpl-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.tpl-title-wrap { display: flex; align-items: center; gap: 6px; flex-wrap: wrap; }
.tpl-badge { padding: 2px 9px; border-radius: 999px; font-size: 0.76rem; font-weight: 800; background: var(--accent-soft, rgba(99, 102, 241, 0.14)); color: var(--primary); }
.tpl-cat { font-size: 0.72rem; color: var(--text-muted); font-weight: 600; }
.tpl-tag { font-size: 0.68rem; padding: 1px 6px; border-radius: 999px; font-weight: 700; }
.tpl-tag.builtin { background: rgba(16, 185, 129, 0.12); color: #10b981; }
.tpl-tag.custom { background: rgba(245, 158, 11, 0.14); color: #f59e0b; }
.tpl-switch { display: inline-flex; align-items: center; gap: 4px; font-size: 0.74rem; color: var(--text-muted); cursor: pointer; }
.tpl-switch input { accent-color: var(--primary); cursor: pointer; }
.tpl-name { font-size: 0.92rem; font-weight: 800; color: var(--text-main); }
.tpl-name small { font-size: 0.7rem; color: var(--text-muted); font-weight: 600; margin-left: 4px; }
.tpl-intro { margin: 0; font-size: 0.78rem; color: var(--text-muted); line-height: 1.45; }
.tpl-preview { margin: 0; padding: 6px 9px; border-left: 3px solid var(--primary); border-radius: 0 7px 7px 0; background: var(--surface-elevated); font-size: 0.74rem; color: var(--text-main); line-height: 1.45; }
.tpl-guardrail { font-size: 0.73rem; color: var(--text-main); background: rgba(245, 158, 11, 0.08); border: 1px solid rgba(245, 158, 11, 0.25); padding: 6px 8px; border-radius: 8px; line-height: 1.45; }
.tpl-temps { font-size: 0.7rem; color: var(--text-muted); }
.tpl-actions { display: flex; flex-wrap: wrap; gap: 6px; margin-top: auto; padding-top: 4px; }
.mini-btn { padding: 4px 9px; border-radius: 7px; border: 1px solid var(--card-border); background: var(--surface-elevated); color: var(--text-main); font-size: 0.74rem; font-weight: 700; cursor: pointer; }
.mini-btn:hover { border-color: var(--primary); }
.mini-btn.primary { border-color: var(--primary); color: var(--primary); }
.mini-btn.danger { border-color: rgba(239, 68, 68, 0.4); color: #ef4444; }
.mini-btn:disabled { opacity: 0.5; cursor: not-allowed; }
</style>

