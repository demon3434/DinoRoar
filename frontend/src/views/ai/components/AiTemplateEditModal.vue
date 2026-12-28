<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import BaseModal from '@/components/common/BaseModal.vue'
import EmojiMatrixPicker from '@/components/common/EmojiMatrixPicker.vue'
import {
  createAdminTemplate,
  updateAdminTemplate,
  type AiPromptTemplateDto,
  type AiPromptTemplatePayload
} from '@/api/aiPrompts'
import { showToast } from '@/utils/toast'

const CUSTOM_CATEGORY_SENTINEL = '__custom__'

export interface TemplateCategoryOption {
  value: string
  icon?: string
  desc?: string
}

const props = defineProps<{
  open: boolean
  template: AiPromptTemplateDto | null
  categoryOptions?: TemplateCategoryOption[]
  defaultCategory?: string
  usedEmojis?: string[]
}>()

const emit = defineEmits<{
  (e: 'close'): void
  (e: 'saved'): void
}>()

const saving = ref(false)
const categorySelect = ref(CUSTOM_CATEGORY_SENTINEL)
const customCategory = ref('')

const availableCategories = computed<TemplateCategoryOption[]>(() => {
  const out: TemplateCategoryOption[] = []
  const seen = new Set<string>()
  for (const item of props.categoryOptions || []) {
    const val = (item.value || '').trim()
    if (!val || seen.has(val)) continue
    seen.add(val)
    out.push({
      value: val,
      icon: (item.icon || '').trim() || '🏷️',
      desc: (item.desc || '').trim()
    })
  }
  return out
})

function syncCategoryField(rawCategory?: string) {
  const cleaned = (rawCategory || '').trim()
  if (!cleaned) {
    const first = availableCategories.value[0]?.value || ''
    categorySelect.value = first || CUSTOM_CATEGORY_SENTINEL
    customCategory.value = ''
    return
  }
  if (availableCategories.value.some((o) => o.value === cleaned)) {
    categorySelect.value = cleaned
    customCategory.value = ''
  } else {
    categorySelect.value = CUSTOM_CATEGORY_SENTINEL
    customCategory.value = cleaned
  }
}

const form = reactive<AiPromptTemplatePayload>({
  name: '',
  badge_emoji: '✍️',
  badge_label: '',
  category: '',
  author_intro: '',
  core_persona: '',
  diary_style_rule: '',
  photo_style_rule: '',
  comfort_guardrail: '当日记显露低落、委屈或受挫情绪时，立刻收起玩笑与夸张，切换为真诚温暖的伙伴安慰与倾听。',
  sample_preview: '',
  avoid_words: '',
  temp_diary: 0.35,
  temp_photo: 0.35,
  temp_photo_refresh: 0.50,
  is_enabled: true,
  sort_order: 200
})

watch(
  () => [props.open, props.template] as const,
  ([isOpen, tpl]) => {
    if (!isOpen) return
    if (tpl) {
      form.name = tpl.name
      form.badge_emoji = tpl.badge_emoji
      form.badge_label = tpl.badge_label
      form.category = tpl.category
      syncCategoryField(tpl.category)
      form.author_intro = tpl.author_intro
      form.core_persona = tpl.core_persona
      form.diary_style_rule = tpl.diary_style_rule
      form.photo_style_rule = tpl.photo_style_rule
      form.comfort_guardrail = tpl.comfort_guardrail
      form.sample_preview = tpl.sample_preview
      form.avoid_words = tpl.avoid_words
      form.temp_diary = tpl.temp_diary
      form.temp_photo = tpl.temp_photo
      form.temp_photo_refresh = tpl.temp_photo_refresh
      form.is_enabled = tpl.is_enabled
      form.sort_order = tpl.sort_order
    } else {
      const initialCat = (props.defaultCategory || '').trim() || availableCategories.value[0]?.value || ''
      form.name = ''
      form.badge_emoji = '✍️'
      form.badge_label = ''
      form.category = initialCat
      syncCategoryField(initialCat)
      form.author_intro = ''
      form.core_persona = ''
      form.diary_style_rule = ''
      form.photo_style_rule = ''
      form.comfort_guardrail = '当日记显露低落、委屈或受挫情绪时，立刻收起玩笑与夸张，切换为真诚温暖的伙伴安慰与倾听。'
      form.sample_preview = ''
      form.avoid_words = ''
      form.temp_diary = 0.35
      form.temp_photo = 0.35
      form.temp_photo_refresh = 0.50
      form.is_enabled = true
      form.sort_order = 200
    }
  },
  { immediate: true }
)

async function handleSubmit() {
  if (!form.name.trim() || !form.badge_label.trim()) {
    showToast('请填写模板名称与孩子端印章短名', 'warning')
    return
  }
  const resolvedCategory = categorySelect.value === CUSTOM_CATEGORY_SENTINEL
    ? customCategory.value.trim()
    : categorySelect.value.trim()
  if (!resolvedCategory) {
    showToast('请选择文学类别或输入自定义分类名称', 'warning')
    return
  }
  form.category = resolvedCategory
  if (!form.core_persona.trim() || !form.comfort_guardrail.trim()) {
    showToast('核心技法与情绪熔断温柔护栏不能为空', 'warning')
    return
  }
  saving.value = true
  try {
    if (props.template) {
      await updateAdminTemplate(props.template.id, { ...form })
      showToast(`已保存「${form.name}」`, 'success')
    } else {
      await createAdminTemplate({ ...form })
      showToast(`已创建「${form.name}」`, 'success')
    }
    emit('saved')
  } catch {
    // 错误已由 apiClient 统一单次提示
  } finally {
    saving.value = false
  }
}
</script>

<template>
  <BaseModal
    :open="props.open"
    dialog-class="tpl-edit-dialog"
    @close="emit('close')"
  >
    <div class="modal-inner">
      <header class="modal-head">
        <h3>{{ props.template ? `✏️ 编辑风格模板 · ${props.template.name}` : '➕ 新建自定义文学风格模板' }}</h3>
        <button type="button" class="close-btn" @click="emit('close')">✕</button>
      </header>

      <div class="modal-body">
        <div class="row-grid-3">
          <div class="f-item">
            <label>模板全名</label>
            <input v-model="form.name" class="form-control" placeholder="如：作家名 · 核心文风" maxlength="48" />
          </div>
          <div class="f-item">
            <label>徽标 Emoji</label>
            <EmojiMatrixPicker v-model="form.badge_emoji" :used-emojis="props.usedEmojis" />
          </div>
          <div class="f-item">
            <label>印章短名</label>
            <input v-model="form.badge_label" class="form-control" placeholder="如：作家名" maxlength="24" />
          </div>
        </div>

        <div class="row-grid-3">
          <div class="f-item">
            <label>文学类别 *</label>
            <select v-model="categorySelect" class="form-control">
              <optgroup v-if="availableCategories.length" label="当前文学分类（孩子端按服务端顺序展示）">
                <option
                  v-for="opt in availableCategories"
                  :key="opt.value"
                  :value="opt.value"
                >
                  {{ opt.icon }} {{ opt.value }}{{ opt.desc ? `（${opt.desc}）` : '' }}
                </option>
              </optgroup>
              <option :value="CUSTOM_CATEGORY_SENTINEL">➕ 新建自定义分类…</option>
            </select>
            <input
              v-if="categorySelect === CUSTOM_CATEGORY_SENTINEL"
              v-model="customCategory"
              class="form-control custom-cat-input"
              placeholder="输入新分类名称（如：古风寓言）"
              maxlength="24"
            />
          </div>
          <div class="f-item">
            <label>排序权重（小者靠前）</label>
            <input v-model.number="form.sort_order" type="number" min="0" max="9999" class="form-control" />
          </div>
          <div class="f-item checkbox-item">
            <label><input v-model="form.is_enabled" type="checkbox" /> 启用至孩子端可选池</label>
          </div>
        </div>

        <div class="f-item">
          <label>一句话文学特色（孩子点击印章「📖 作家小档案」时可见）</label>
          <input v-model="form.author_intro" class="form-control" maxlength="160" placeholder="简短描述这位作家的写法特色，帮助孩子建立感性认识" />
        </div>

        <div class="f-item">
          <label>核心文学技法与人设（内部提示词） *</label>
          <textarea v-model="form.core_persona" rows="3" class="form-control" placeholder="描述语言质感、观察视角与修辞重点"></textarea>
        </div>

        <div class="row-grid-2">
          <div class="f-item">
            <label>日记引导侧重点</label>
            <textarea v-model="form.diary_style_rule" rows="2" class="form-control"></textarea>
          </div>
          <div class="f-item">
            <label>看图互动切入侧重点</label>
            <textarea v-model="form.photo_style_rule" rows="2" class="form-control"></textarea>
          </div>
        </div>

        <div class="f-item">
          <label>💛 低落情绪安抚规则（暖心回信时优先遵循） *</label>
          <textarea v-model="form.comfort_guardrail" rows="2" class="form-control"></textarea>
        </div>

        <div class="f-item">
          <label>代表预览短句（管理端展示）</label>
          <input v-model="form.sample_preview" class="form-control" maxlength="500" />
        </div>

        <div class="f-item">
          <label>本风格禁用词 / 忌讳（逗号分隔）</label>
          <input v-model="form.avoid_words" class="form-control" maxlength="255" placeholder="例如：讽刺挖苦,贬低自尊" />
        </div>

        <div class="row-grid-3">
          <div class="f-item">
            <label>日记温度（0~1.2）</label>
            <input v-model.number="form.temp_diary" type="number" step="0.02" min="0" max="1.2" class="form-control" />
          </div>
          <div class="f-item">
            <label>看图首抽温度</label>
            <input v-model.number="form.temp_photo" type="number" step="0.02" min="0" max="1.2" class="form-control" />
          </div>
          <div class="f-item">
            <label>看图换一句温度</label>
            <input v-model.number="form.temp_photo_refresh" type="number" step="0.02" min="0" max="1.2" class="form-control" />
          </div>
        </div>
      </div>

      <footer class="modal-foot">
        <button type="button" class="btn btn-outline-purple" @click="emit('close')">取消</button>
        <button type="button" class="btn btn-primary-purple" :disabled="saving" @click="handleSubmit">
          {{ saving ? '保存中...' : '💾 保存模板' }}
        </button>
      </footer>
    </div>
  </BaseModal>
</template>

<style scoped>
:deep(.tpl-edit-dialog) { width: 760px; max-width: 96vw; max-height: 90vh; padding: 0; overflow: hidden; }
.modal-inner { display: flex; flex-direction: column; max-height: 90vh; background: var(--card-bg); color: var(--text-main); }
.modal-head { display: flex; justify-content: space-between; align-items: center; padding: 14px 18px; border-bottom: 1px solid var(--card-border); }
.modal-head h3 { margin: 0; font-size: 1rem; font-weight: 800; }
.close-btn { border: none; background: transparent; color: var(--text-muted); font-size: 1.1rem; cursor: pointer; padding: 4px 8px; }
.modal-body { padding: 16px 18px; overflow-y: auto; display: flex; flex-direction: column; gap: 11px; }
.modal-foot { display: flex; justify-content: flex-end; gap: 10px; padding: 12px 18px; border-top: 1px solid var(--card-border); }
.row-grid-3 { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.row-grid-2 { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 10px; }
.f-item { display: flex; flex-direction: column; gap: 4px; }
.f-item label { font-size: 0.76rem; font-weight: 700; color: var(--text-main); }
.checkbox-item { justify-content: center; padding-top: 16px; }
.checkbox-item label { display: inline-flex; align-items: center; gap: 6px; cursor: pointer; }
.checkbox-item input { accent-color: var(--primary); }
.custom-cat-input { margin-top: 4px; }
textarea.form-control { min-height: 60px; padding: 8px 10px; line-height: 1.5; resize: vertical; }
@media (max-width: 680px) { .row-grid-3, .row-grid-2 { grid-template-columns: 1fr; } }
</style>

