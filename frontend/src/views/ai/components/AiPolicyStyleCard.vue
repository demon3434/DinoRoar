<script setup lang="ts">
import { computed, reactive, ref, watch } from 'vue'
import {
  updateAdminAiConfig,
  updateAdminAiPolicies,
  type AiServiceConfigResponse,
  type AiUserPolicyUpdateItem,
  type StyleLevel,
  type TemplateMode
} from '@/api/aiAdmin'
import type { AiPromptTemplateDto } from '@/api/aiPrompts'
import { showToast } from '@/utils/toast'

const props = defineProps<{
  config: AiServiceConfigResponse
  templates: AiPromptTemplateDto[]
}>()

const emit = defineEmits<{
  (e: 'updated', cfg: AiServiceConfigResponse): void
}>()

const savingReward = ref(false)
const savingPolicies = ref(false)
const enabledTemplates = computed(() => (props.templates || []).filter((t) => t.is_enabled))

const rewardForm = reactive({
  default_style_level: 'L2_GUIDED' as StyleLevel,
  default_template_choice: 'random', // 'random' | String(templateId)
  allow_child_template_switch: true,
  read_reward_energy: 5,
  read_min_seconds: 15,
  read_daily_limit: 3
})

const policyRows = ref<
  Array<{
    user_id: number
    username: string
    nickname: string | null
    is_enabled: boolean
    style_level_override: StyleLevel | ''
    template_choice_override: string // '' | 'random' | String(templateId)
    child_last_template_badge: string
  }>
>([])

function syncFromConfig(cfg: AiServiceConfigResponse) {
  rewardForm.default_style_level = cfg.default_style_level
  rewardForm.allow_child_template_switch = cfg.allow_child_template_switch !== false
  if (cfg.default_template_mode === 'fixed' && cfg.default_template_id) {
    rewardForm.default_template_choice = String(cfg.default_template_id)
  } else {
    rewardForm.default_template_choice = 'random'
  }
  rewardForm.read_reward_energy = cfg.read_reward_energy
  rewardForm.read_min_seconds = cfg.read_min_seconds
  rewardForm.read_daily_limit = cfg.read_daily_limit
  policyRows.value = (cfg.user_policies || []).map((p) => {
    let tplChoice = ''
    if (p.template_mode_override === 'random') tplChoice = 'random'
    else if (p.template_mode_override === 'fixed' && p.template_id_override) tplChoice = String(p.template_id_override)
    return {
      user_id: p.user_id,
      username: p.username,
      nickname: p.nickname,
      is_enabled: p.is_enabled,
      style_level_override: p.style_level_override || '',
      template_choice_override: tplChoice,
      child_last_template_badge: p.child_last_template_badge || ''
    }
  })
}

watch(() => props.config, syncFromConfig, { immediate: true })

async function handleSaveStyleAndReward() {
  if (rewardForm.read_reward_energy < 0 || rewardForm.read_reward_energy > 500) {
    showToast('单篇阅读奖励须在 0 ~ 500 蛋能量之间', 'warning')
    return
  }
  if (rewardForm.read_min_seconds < 0 || rewardForm.read_min_seconds > 600) {
    showToast('最低有效阅读秒数须在 0 ~ 600 之间', 'warning')
    return
  }
  if (rewardForm.read_daily_limit < 0 || rewardForm.read_daily_limit > 50) {
    showToast('每日领奖篇数上限须在 0 ~ 50 之间', 'warning')
    return
  }
  const isRandom = rewardForm.default_template_choice === 'random' || !rewardForm.default_template_choice
  const tplId = !isRandom && rewardForm.default_template_choice ? Number(rewardForm.default_template_choice) : null
  savingReward.value = true
  try {
    const updated = await updateAdminAiConfig({
      default_style_level: rewardForm.default_style_level,
      default_template_mode: (isRandom ? 'random' : 'fixed') as TemplateMode,
      default_template_id: isRandom ? null : tplId,
      allow_child_template_switch: rewardForm.allow_child_template_switch,
      read_reward_energy: Number(rewardForm.read_reward_energy),
      read_min_seconds: Number(rewardForm.read_min_seconds),
      read_daily_limit: Number(rewardForm.read_daily_limit)
    })
    emit('updated', updated)
    showToast('风格档位、默认作家模板与阅读奖励规则已保存', 'success')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    savingReward.value = false
  }
}

async function handleSavePolicies() {
  savingPolicies.value = true
  try {
    const payload: AiUserPolicyUpdateItem[] = policyRows.value.map((r) => {
      let tMode: TemplateMode | null = null
      let tId: number | null = null
      if (r.template_choice_override === 'random') {
        tMode = 'random'
      } else if (r.template_choice_override) {
        tMode = 'fixed'
        tId = Number(r.template_choice_override)
      }
      return {
        user_id: r.user_id,
        is_enabled: r.is_enabled,
        style_level_override: r.style_level_override ? r.style_level_override : null,
        template_mode_override: tMode,
        template_id_override: tId
      }
    })
    const updatedPolicies = await updateAdminAiPolicies(payload)
    emit('updated', { ...props.config, user_policies: updatedPolicies })
    showToast('适用孩子账号白名单与风格覆盖已保存', 'success')
  } catch {
    // 错误已由 apiClient 统一提示
  } finally {
    savingPolicies.value = false
  }
}
</script>

<template>
  <section class="card policy-card">
    <div class="card-head">
      <div>
        <div class="card-title" style="margin-bottom: 4px;">🎯 成长式批改风格、阅读激励与适用账号</div>
        <p class="card-sub">
          根据孩子成长阶段选择合适的表达口吻；仅勾选启用白名单中的孩子账号才会入队分析并展示伙伴入口。
        </p>
      </div>
    </div>

    <!-- 1. 4 档成长式批改风格 -->
    <div>
      <div class="sub-heading">全局默认风格档位（点击卡片选择）</div>
      <div class="style-grid">
        <button
          v-for="preset in config.style_presets"
          :key="preset.code"
          type="button"
          class="style-option"
          :class="{ active: rewardForm.default_style_level === preset.code }"
          @click="rewardForm.default_style_level = preset.code"
        >
          <div class="style-top">
            <strong>{{ preset.name }}</strong>
            <span class="grade-tag">{{ preset.target_grade }}</span>
          </div>
          <p class="style-desc">{{ preset.tone_summary }}</p>
          <blockquote class="style-preview">“{{ preset.sample_preview }}”</blockquote>
        </button>
      </div>
    </div>

    <!-- 1.5 全局默认文学风格模板与孩子端自选开关 -->
    <div class="reward-block">
      <div class="sub-heading">全局默认文学风格模板</div>
      <div class="literary-global-grid">
        <div class="field-item">
          <label>全局默认文学模式 / 作家模板</label>
          <select v-model="rewardForm.default_template_choice" class="form-control row-select">
            <option value="random">🎲 随机风格（推荐，每次自动避开上一位作家）</option>
            <option v-for="t in enabledTemplates" :key="t.id" :value="String(t.id)">
              {{ t.badge_display }} · {{ t.category }}
            </option>
          </select>
          <small>设为随机时，每次生成会自动避开上一位作家，并记录实际采用的作家风格</small>
        </div>
        <div class="field-item switch-wrap">
          <label class="switch-label">
            <input v-model="rewardForm.allow_child_template_switch" type="checkbox" class="row-checkbox" />
            <span>允许孩子端自行切换作家风格与随机风格</span>
          </label>
          <small>关闭后孩子端将隐藏风格切换入口，统一按家长配置生效</small>
        </div>
      </div>
    </div>

    <!-- 2. 仔细阅读蛋能量奖励规则 -->
    <div class="reward-block">
      <div class="sub-heading">仔细阅读蛋能量奖励（每篇日记终身限领 1 次）</div>
      <div class="reward-grid">
        <div class="field-item">
          <label>单篇奖励蛋能量</label>
          <input v-model.number="rewardForm.read_reward_energy" type="number" min="0" max="500" class="form-control" />
          <small>填 <code>0</code> 表示关闭阅读奖励</small>
        </div>
        <div class="field-item">
          <label>最低有效停留秒数</label>
          <input v-model.number="rewardForm.read_min_seconds" type="number" min="0" max="600" class="form-control" />
          <small>需同时滑到建议卡底部才发放</small>
        </div>
        <div class="field-item">
          <label>每日最多领奖篇数</label>
          <input v-model.number="rewardForm.read_daily_limit" type="number" min="0" max="50" class="form-control" />
          <small>防止为刷能量匆忙提交空洞内容</small>
        </div>
      </div>
      <div class="card-actions">
        <button type="button" class="btn btn-primary-purple" :disabled="savingReward" @click="handleSaveStyleAndReward">
          {{ savingReward ? '保存中...' : '💾 保存风格与阅读激励' }}
        </button>
      </div>
    </div>

    <!-- 3. 适用孩子账号白名单 -->
    <div class="whitelist-block">
      <div class="sub-heading">适用孩子账号白名单与单账号风格覆盖</div>
      <div v-if="policyRows.length === 0" class="empty-tip">
        暂无普通孩子账号，请先前往「账号列表」创建孩子账号后再启用。
      </div>
      <div v-else class="policy-table">
        <div class="policy-row policy-header">
          <div>启用</div>
          <div>孩子账号</div>
          <div>成长档位覆盖</div>
          <div>家长作家模板覆盖</div>
        </div>
        <div v-for="row in policyRows" :key="row.user_id" class="policy-row">
          <div>
            <input v-model="row.is_enabled" type="checkbox" class="row-checkbox" />
          </div>
          <div class="child-meta">
            <strong>{{ row.nickname || row.username }}</strong>
            <span>@{{ row.username }} · ID #{{ row.user_id }}</span>
            <span v-if="row.child_last_template_badge" class="child-memory-tip">
              孩子上次自选：{{ row.child_last_template_badge }}
              <template v-if="!rewardForm.allow_child_template_switch">（总开关已关，暂停生效）</template>
            </span>
          </div>
          <div>
            <select v-model="row.style_level_override" class="form-control row-select">
              <option value="">跟随全局默认</option>
              <option v-for="p in config.style_presets" :key="p.code" :value="p.code">
                {{ p.name }}（{{ p.target_grade }}）
              </option>
            </select>
          </div>
          <div>
            <select v-model="row.template_choice_override" class="form-control row-select">
              <option value="">跟随全局默认</option>
              <option value="random">🎲 随机风格</option>
              <option v-for="t in enabledTemplates" :key="t.id" :value="String(t.id)">
                {{ t.badge_display }} · {{ t.category }}
              </option>
            </select>
          </div>
        </div>
      </div>
      <div v-if="policyRows.length > 0" class="card-actions" style="margin-top: 12px;">
        <button type="button" class="btn btn-primary-purple" :disabled="savingPolicies" @click="handleSavePolicies">
          {{ savingPolicies ? '保存中...' : '💾 保存账号白名单' }}
        </button>
      </div>
    </div>
  </section>
</template>

<style scoped>
.policy-card { width: 100%; border: 1px solid var(--card-border); display: flex; flex-direction: column; gap: 18px; }
.card-sub { margin: 0; font-size: 0.82rem; color: var(--text-muted); line-height: 1.5; }
.sub-heading { font-size: 0.86rem; font-weight: 800; color: var(--text-main); margin-bottom: 10px; }
.style-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.style-option { text-align: left; border: 1px solid var(--card-border); background: var(--surface-subtle); border-radius: 12px; padding: 13px 14px; cursor: pointer; display: flex; flex-direction: column; gap: 8px; transition: border-color 0.15s ease, box-shadow 0.15s ease; }
.style-option:hover { border-color: var(--primary); }
.style-option.active { border-color: var(--primary); background: var(--accent-soft, rgba(99, 102, 241, 0.08)); box-shadow: 0 0 0 2px var(--accent-border, rgba(99, 102, 241, 0.25)); }
.style-top { display: flex; justify-content: space-between; align-items: center; gap: 8px; flex-wrap: wrap; }
.style-top strong { font-size: 0.9rem; color: var(--text-main); }
.grade-tag { font-size: 0.72rem; font-weight: 700; color: var(--primary); padding: 2px 8px; border-radius: 999px; background: var(--surface-elevated); border: 1px solid var(--card-border); }
.style-desc { margin: 0; font-size: 0.78rem; color: var(--text-muted); line-height: 1.45; }
.style-preview { margin: 0; padding: 8px 10px; border-left: 3px solid var(--primary); border-radius: 0 8px 8px 0; background: var(--surface-elevated); font-size: 0.76rem; color: var(--text-main); line-height: 1.5; }
.reward-block, .whitelist-block { border-top: 1px solid var(--card-border); padding-top: 16px; }
.reward-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 12px; margin-bottom: 12px; }
.field-item { display: flex; flex-direction: column; gap: 4px; }
.field-item label { font-size: 0.8rem; font-weight: 700; color: var(--text-main); }
.field-item small { font-size: 0.72rem; color: var(--text-muted); }
.literary-global-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 14px; align-items: start; }
.switch-wrap { padding-top: 22px; }
.switch-label { display: inline-flex; align-items: center; gap: 8px; font-size: 0.84rem; font-weight: 700; color: var(--text-main); cursor: pointer; }
.child-memory-tip { color: var(--primary); font-weight: 700; }
.policy-table { border: 1px solid var(--card-border); border-radius: 12px; overflow: hidden; }
.policy-row { display: grid; grid-template-columns: 56px minmax(160px, 1.2fr) minmax(190px, 1fr) minmax(190px, 1fr); gap: 10px; align-items: center; padding: 11px 14px; border-top: 1px solid var(--card-border); }
.policy-header { border-top: none; background: var(--surface-subtle); font-size: 0.76rem; font-weight: 800; color: var(--text-muted); padding: 9px 14px; }
.row-checkbox { width: 17px; height: 17px; accent-color: var(--primary); cursor: pointer; }
.child-meta { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.child-meta strong { font-size: 0.88rem; color: var(--text-main); }
.child-meta span { font-size: 0.73rem; color: var(--text-muted); }
.row-select { height: 38px; padding: 0 34px 0 12px; font-size: 0.82rem; }
.empty-tip { padding: 14px; border-radius: 10px; border: 1px dashed var(--card-border); color: var(--text-muted); font-size: 0.82rem; }
.card-actions { display: flex; justify-content: flex-end; gap: 10px; }
@media (max-width: 820px) {
  .style-grid, .reward-grid { grid-template-columns: 1fr; }
  .policy-row { grid-template-columns: 44px 1fr; }
  .policy-header { display: none; }
  .policy-row > div:last-child { grid-column: span 2; }
}
</style>

