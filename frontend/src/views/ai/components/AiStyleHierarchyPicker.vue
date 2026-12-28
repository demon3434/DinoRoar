<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import type { BackfillTemplateMode } from '@/api/aiAdmin'
import type { AiPromptTemplateDto } from '@/api/aiPrompts'

const props = withDefaults(
  defineProps<{
    templates: AiPromptTemplateDto[]
    mode: BackfillTemplateMode
    templateId: number | null
    disabled?: boolean
  }>(),
  {
    disabled: false
  }
)

const emit = defineEmits<{
  (e: 'update:mode', value: BackfillTemplateMode): void
  (e: 'update:templateId', value: number | null): void
}>()

const modalOpen = ref(false)
const activeCategory = ref('全部')
const searchKw = ref('')
const draftMode = ref<BackfillTemplateMode>(props.mode)
const draftTemplateId = ref<number | null>(props.templateId)

const enabledTemplates = computed(() => (props.templates || []).filter((t) => t.is_enabled))

const selectedTemplate = computed(() => {
  if (props.mode !== 'fixed' || !props.templateId) return null
  return enabledTemplates.value.find((t) => t.id === props.templateId) || null
})

const draftSelectedTemplate = computed(() => {
  if (draftMode.value !== 'fixed' || !draftTemplateId.value) return null
  return enabledTemplates.value.find((t) => t.id === draftTemplateId.value) || null
})

const triggerDisplay = computed(() => {
  if (props.mode === 'preserve') return '🔄 沿用上次（首次随机）'
  if (props.mode === 'random') return '🎲 全部重新随机'
  const tpl = selectedTemplate.value
  return tpl ? `${tpl.badge_display} · ${tpl.category}` : '🔄 沿用上次（首次随机）'
})

const categoryItems = computed(() => {
  const map = new Map<string, { key: string; label: string; icon: string; count: number }>()
  for (const t of enabledTemplates.value) {
    const cat = (t.category || '未分类').trim() || '未分类'
    const icon = (t.category_icon || '').trim() || '🏷️'
    const existing = map.get(cat)
    if (existing) {
      existing.count += 1
      if (existing.icon === '🏷️' && icon !== '🏷️') existing.icon = icon
    } else {
      map.set(cat, { key: cat, label: cat, icon, count: 1 })
    }
  }
  return [
    { key: '全部', label: '全部分类', icon: '📚', count: enabledTemplates.value.length },
    ...Array.from(map.values())
  ]
})

const filteredTemplates = computed(() => {
  const kw = searchKw.value.trim().toLowerCase()
  return enabledTemplates.value.filter((t) => {
    const cat = (t.category || '未分类').trim() || '未分类'
    if (activeCategory.value !== '全部' && cat !== activeCategory.value) return false
    if (!kw) return true
    const hay = `${t.name} ${t.badge_label} ${t.category} ${t.author_intro || ''}`.toLowerCase()
    return hay.includes(kw)
  })
})

watch(modalOpen, (isOpen) => {
  if (!isOpen) return
  searchKw.value = ''
  draftMode.value = props.mode
  draftTemplateId.value = props.mode === 'fixed' ? props.templateId : null
  if (selectedTemplate.value?.category) {
    activeCategory.value = selectedTemplate.value.category
  } else {
    activeCategory.value = '全部'
  }
})

function openPicker() {
  if (props.disabled) return
  modalOpen.value = true
}

function selectDraftPreserve() {
  draftMode.value = 'preserve'
  draftTemplateId.value = null
}

function selectDraftRandom() {
  draftMode.value = 'random'
  draftTemplateId.value = null
}

function selectDraftTemplate(tpl: AiPromptTemplateDto) {
  draftMode.value = 'fixed'
  draftTemplateId.value = tpl.id
}

function confirmSelection() {
  emit('update:mode', draftMode.value)
  emit('update:templateId', draftMode.value === 'fixed' ? draftTemplateId.value : null)
  modalOpen.value = false
}
</script>

<template>
  <div class="style-hier-wrap">
    <button
      type="button"
      class="form-control style-hier-trigger"
      :disabled="disabled"
      @click="openPicker"
    >
      <span class="trigger-prefix">🎨 补跑风格：</span>
      <span class="trigger-value">{{ triggerDisplay }}</span>
      <span class="trigger-caret">▾</span>
    </button>

    <BaseModal
      :open="modalOpen"
      :z-index="2200"
      dialog-style="width: 820px; max-width: 94vw; height: 82vh; max-height: 740px; display: flex; flex-direction: column; overflow: hidden; padding: 0; border-radius: 18px;"
      @close="modalOpen = false"
    >
      <div class="sh-inner">
        <header class="sh-head">
          <div>
            <h3>🎨 选择全量重跑文学风格</h3>
            <p>默认沿用每篇日记/图片最近一次分析风格，首次分析自动随机；也可切为全部重新随机或指定某一位作家。</p>
          </div>
          <button type="button" class="sh-close" @click="modalOpen = false">✕</button>
        </header>

        <div class="sh-top-bar">
          <div class="sh-current-pill" :title="draftSelectedTemplate?.name || '沿用上次或随机轮换不同名家'">
            <span class="current-label">当前已选：</span>
            <strong v-if="draftMode === 'preserve'">
              🔄 沿用各篇上次风格（首次随机）
            </strong>
            <strong v-else-if="draftMode === 'random' || !draftSelectedTemplate">
              🎲 全部重新随机（{{ enabledTemplates.length }}套防连抽）
            </strong>
            <strong v-else>
              {{ draftSelectedTemplate.badge_display }} · {{ draftSelectedTemplate.category }}
            </strong>
          </div>

          <input
            v-model="searchKw"
            type="text"
            class="form-control sh-search"
            placeholder="搜索作家姓名、分类或特色…"
          />
        </div>

        <div class="sh-body">
          <aside class="sh-cat-nav" aria-label="文学分类导航">
            <button
              v-for="cat in categoryItems"
              :key="cat.key"
              type="button"
              class="sh-cat-btn"
              :class="{ active: activeCategory === cat.key }"
              @click="activeCategory = cat.key"
            >
              <span>{{ cat.icon }} {{ cat.label }}</span>
              <span class="sh-cat-count">{{ cat.count }}</span>
            </button>
          </aside>

          <section class="sh-grid-area">
            <div v-if="filteredTemplates.length === 0" class="sh-empty">
              未找到匹配的文学风格，试试清空搜索词或切换左侧分类。
            </div>
            <div v-else class="sh-grid">
              <button
                v-for="tpl in filteredTemplates"
                :key="tpl.id"
                type="button"
                class="sh-card"
                :class="{ active: draftMode === 'fixed' && draftTemplateId === tpl.id }"
                @click="selectDraftTemplate(tpl)"
              >
                <div class="sh-card-top">
                  <span class="sh-badge">{{ tpl.badge_display }}</span>
                  <span v-if="draftMode === 'fixed' && draftTemplateId === tpl.id" class="sh-check">✓</span>
                  <span v-else class="sh-card-cat">{{ tpl.category }}</span>
                </div>
                <div class="sh-card-name">{{ tpl.name }}</div>
                <p class="sh-card-intro">{{ tpl.author_intro || '暂无一句话文学特色说明' }}</p>
              </button>
            </div>
          </section>
        </div>

        <footer class="sh-foot">
          <div class="sh-foot-modes">
            <button
              type="button"
              class="sh-rand-btn"
              :class="{ active: draftMode === 'preserve' }"
              title="按每篇日记/图片最近一次分析使用的风格模板重跑；首次分析则随机抽取"
              @click="selectDraftPreserve"
            >
              <span>🔄 沿用上次风格</span>
              <small>（首次随机）</small>
              <span v-if="draftMode === 'preserve'" class="sh-rand-check">✓</span>
            </button>
            <button
              type="button"
              class="sh-rand-btn"
              :class="{ active: draftMode === 'random' }"
              :title="`忽略上次风格，从 ${enabledTemplates.length} 套已启用模板中智能防连抽轮换`"
              @click="selectDraftRandom"
            >
              <span>🎲 全部重新随机</span>
              <small>（{{ enabledTemplates.length }}套防连抽）</small>
              <span v-if="draftMode === 'random'" class="sh-rand-check">✓</span>
            </button>
          </div>

          <div class="sh-foot-actions">
            <button type="button" class="btn btn-outline-purple" @click="modalOpen = false">取消</button>
            <button type="button" class="btn btn-primary-purple" @click="confirmSelection">✓ 确定</button>
          </div>
        </footer>
      </div>
    </BaseModal>
  </div>
</template>

<style scoped>
.style-hier-wrap { display: inline-flex; }
.style-hier-trigger {
  height: 38px;
  min-width: 220px;
  width: auto;
  max-width: 100%;
  padding: 0 12px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 0.84rem;
  cursor: pointer;
  white-space: nowrap;
}
.style-hier-trigger:hover:not(:disabled) { border-color: var(--primary); }
.trigger-prefix { color: var(--text-muted); font-size: 0.78rem; font-weight: 700; }
.trigger-value { color: var(--text-main); font-weight: 800; }
.trigger-caret { color: var(--text-muted); font-size: 0.76rem; margin-left: 4px; }

.sh-inner { display: flex; flex-direction: column; flex: 1; height: 100%; min-height: 0; background: transparent; color: var(--text-main); }
.sh-head { flex-shrink: 0; display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; padding: 14px 18px; border-bottom: 1px solid var(--card-border); }
.sh-head h3 { margin: 0; font-size: 1rem; font-weight: 800; }
.sh-head p { margin: 4px 0 0; font-size: 0.76rem; color: var(--text-muted); }
.sh-close { border: none; background: transparent; color: var(--text-muted); font-size: 1.1rem; cursor: pointer; padding: 4px 8px; }

.sh-top-bar {
  flex-shrink: 0;
  padding: 10px 18px;
  display: flex;
  flex-direction: row;
  align-items: center;
  gap: 10px;
  border-bottom: 1px solid var(--card-border);
}
.sh-current-pill {
  flex: 1;
  min-width: 0;
  height: 38px;
  padding: 0 12px;
  border-radius: 10px;
  border: 1.5px solid var(--primary);
  background: var(--accent-soft, rgba(99, 102, 241, 0.1));
  color: var(--primary);
  font-size: 0.82rem;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  white-space: nowrap;
  overflow: hidden;
  box-sizing: border-box;
}
.current-label { font-size: 0.76rem; color: var(--text-muted); font-weight: 700; flex-shrink: 0; }
.sh-current-pill strong { font-weight: 800; overflow: hidden; text-overflow: ellipsis; }
.sh-search {
  flex: 0 0 248px;
  width: 248px;
  height: 38px;
  font-size: 0.82rem;
  padding: 0 12px;
  box-sizing: border-box;
}

.sh-body {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: 176px minmax(0, 1fr);
  grid-template-rows: minmax(0, 1fr);
  overflow: hidden;
}
.sh-cat-nav {
  border-right: 1px solid var(--card-border);
  padding: 10px 8px;
  display: flex;
  flex-direction: column;
  gap: 5px;
  min-height: 0;
  height: 100%;
  box-sizing: border-box;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  scrollbar-gutter: stable;
  background: var(--surface-subtle);
}
.sh-cat-btn {
  display: flex;
  justify-content: space-between;
  align-items: center;
  border: 1px solid transparent;
  background: transparent;
  color: var(--text-muted);
  border-radius: 9px;
  padding: 8px 10px;
  font-size: 0.8rem;
  font-weight: 700;
  cursor: pointer;
  text-align: left;
}
.sh-cat-btn:hover { background: var(--surface-hover, rgba(148, 163, 184, 0.12)); color: var(--text-main); }
.sh-cat-btn.active { background: var(--accent-soft, rgba(99, 102, 241, 0.14)); border-color: var(--primary); color: var(--primary); }
.sh-cat-count { font-size: 0.72rem; opacity: 0.8; }

.sh-grid-area {
  padding: 12px 14px;
  min-height: 0;
  height: 100%;
  box-sizing: border-box;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-width: thin;
  scrollbar-gutter: stable;
}
.sh-cat-nav::-webkit-scrollbar,
.sh-grid-area::-webkit-scrollbar { width: 6px; height: 6px; }
.sh-cat-nav::-webkit-scrollbar-track,
.sh-grid-area::-webkit-scrollbar-track { background: transparent; }
.sh-cat-nav::-webkit-scrollbar-thumb,
.sh-grid-area::-webkit-scrollbar-thumb {
  background: rgba(148, 163, 184, 0.45);
  border-radius: 999px;
}
.sh-cat-nav::-webkit-scrollbar-thumb:hover,
.sh-grid-area::-webkit-scrollbar-thumb:hover {
  background: rgba(148, 163, 184, 0.72);
}
.sh-empty { padding: 36px 16px; text-align: center; color: var(--text-muted); font-size: 0.84rem; }
.sh-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.sh-card {
  border: 1px solid var(--card-border);
  background: var(--surface-subtle);
  border-radius: 11px;
  padding: 10px 12px;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 5px;
  cursor: pointer;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.sh-card:hover { border-color: var(--primary); }
.sh-card.active {
  border-color: var(--primary);
  background: var(--accent-soft, rgba(99, 102, 241, 0.1));
  box-shadow: 0 0 0 1px var(--primary);
}
.sh-card-top { display: flex; justify-content: space-between; align-items: center; gap: 6px; }
.sh-badge { padding: 2px 8px; border-radius: 999px; font-size: 0.74rem; font-weight: 800; background: var(--surface-elevated); color: var(--primary); }
.sh-card-cat { font-size: 0.69rem; color: var(--text-muted); font-weight: 600; }
.sh-check { font-size: 0.84rem; font-weight: 900; color: var(--primary); }
.sh-card-name { font-size: 0.84rem; font-weight: 800; color: var(--text-main); }
.sh-card-intro { margin: 0; font-size: 0.73rem; color: var(--text-muted); line-height: 1.45; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; }

.sh-foot {
  flex-shrink: 0;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 12px 18px;
  border-top: 1px solid var(--card-border);
  background: var(--surface-subtle);
}
.sh-rand-btn {
  height: 36px;
  padding: 0 12px;
  border-radius: 9px;
  border: 1.5px solid var(--card-border);
  background: var(--surface-elevated);
  color: var(--text-main);
  font-size: 0.82rem;
  font-weight: 800;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  cursor: pointer;
  white-space: nowrap;
  transition: border-color 0.15s ease, background 0.15s ease;
}
.sh-rand-btn small { font-size: 0.72rem; font-weight: 600; color: var(--text-muted); }
.sh-rand-btn:hover { border-color: var(--primary); }
.sh-rand-btn.active {
  border-color: var(--primary);
  background: var(--accent-soft, rgba(99, 102, 241, 0.14));
  color: var(--primary);
}
.sh-rand-check { font-size: 0.84rem; font-weight: 900; margin-left: 2px; }
.sh-foot-modes { display: inline-flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.sh-foot-actions { display: inline-flex; align-items: center; gap: 10px; }

@media (max-width: 680px) {
  .sh-top-bar { flex-direction: column; align-items: stretch; }
  .sh-search { flex: none; width: 100%; }
  .sh-foot { flex-wrap: wrap; justify-content: flex-end; }
  .sh-rand-btn { width: 100%; justify-content: center; }
  .sh-body { display: flex; flex-direction: column; }
  .sh-cat-nav {
    flex-direction: row;
    flex-shrink: 0;
    height: auto;
    overflow-x: auto;
    overflow-y: hidden;
    border-right: none;
    border-bottom: 1px solid var(--card-border);
  }
  .sh-cat-btn { white-space: nowrap; flex-shrink: 0; }
  .sh-grid-area { flex: 1; min-height: 0; }
  .sh-grid { grid-template-columns: 1fr; }
}
</style>

