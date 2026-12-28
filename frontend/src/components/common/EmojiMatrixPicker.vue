<script setup lang="ts">
import { computed, nextTick, onUnmounted, ref, watch } from 'vue'
import { useModalStack } from '@/composables/useModalStack'

/**
 * 10 × 10（100 个）精选文风徽标 Emoji 方阵：
 * 覆盖全部内置文学模板徽标及文房、自然、山水、草木、生灵、烟火、艺韵与探险符号。
 */
const EMOJI_MATRIX: string[] = [
  '🦕', '🌿', '🍵', '🖋️', '🎨', '🪲', '🌤️', '🏮', '🎭', '🎩',
  '🪷', '⭐', '⛵', '🚀', '🦉', '🌾', '🌳', '🥟', '🍂', '🌙',
  '🦅', '🌅', '🌲', '🧭', '🌱', '🌸', '✍️', '📚', '📜', '✒️',
  '📖', '🔖', '🪶', '🕯️', '💡', '🔎', '🧪', '🎓', '🏆', '💎',
  '☀️', '🌈', '🌊', '⛰️', '🏔️', '🍁', '❄️', '☁️', '🍃', '🌻',
  '🌺', '🌼', '🌹', '🍀', '🎋', '🌵', '🍄', '🌰', '🍊', '🍉',
  '🦋', '🐝', '🐞', '🐢', '🦊', '🐒', '🐴', '🐬', '🦩', '🦢',
  '🍜', '🍚', '⚓', '☕', '🍡', '🏛️', '🍯', '🧺', '🏡', '🕊️',
  '🎵', '🎸', '🎹', '🎻', '🖌️', '📷', '🪁', '🧣', '🗡️', '🧩',
  '🪐', '🌠', '☄️', '🔭', '🗺️', '🏞️', '🚲', '🚂', '🎲', '✨'
]

const props = withDefaults(
  defineProps<{
    modelValue: string
    usedEmojis?: string[]
    placeholder?: string
    disabled?: boolean
  }>(),
  {
    usedEmojis: () => [],
    placeholder: '点击选择徽标',
    disabled: false
  }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
}>()

const open = ref(false)
const triggerRef = ref<HTMLElement | null>(null)
const panelRef = ref<HTMLElement | null>(null)
const panelStyle = ref<Record<string, string>>({})

const usedSet = computed(() => new Set((props.usedEmojis || []).map((e) => (e || '').trim()).filter(Boolean)))

function close() {
  open.value = false
}

// 接入全局 LIFO 弹窗栈，按 Escape 时优先收起 Emoji 方阵而不误关父级编辑弹窗
useModalStack(() => open.value, close)

function updatePosition() {
  const el = triggerRef.value
  if (!el) return
  const rect = el.getBoundingClientRect()
  const panelWidth = Math.min(392, window.innerWidth - 20)
  const estHeight = 420
  let left = rect.left
  if (left + panelWidth > window.innerWidth - 10) {
    left = Math.max(10, window.innerWidth - panelWidth - 10)
  }
  const spaceBelow = window.innerHeight - rect.bottom - 10
  let top = rect.bottom + 6
  if (spaceBelow < estHeight && rect.top > estHeight) {
    top = Math.max(10, rect.top - estHeight - 6)
  } else if (top + estHeight > window.innerHeight - 10) {
    top = Math.max(10, window.innerHeight - estHeight - 10)
  }
  panelStyle.value = {
    top: `${Math.round(top)}px`,
    left: `${Math.round(left)}px`,
    width: `${Math.round(panelWidth)}px`
  }
}

async function toggleOpen() {
  if (props.disabled) return
  open.value = !open.value
  if (open.value) {
    await nextTick()
    updatePosition()
  }
}

function selectEmoji(emoji: string) {
  emit('update:modelValue', emoji)
  close()
}

function handleCustomInput(e: Event) {
  const val = (e.target as HTMLInputElement).value
  emit('update:modelValue', val)
}

function handleOutsideMouseDown(e: MouseEvent) {
  if (!open.value) return
  const target = e.target as Node | null
  if (!target) return
  if (triggerRef.value?.contains(target) || panelRef.value?.contains(target)) return
  close()
}

function handleViewportChange() {
  if (open.value) updatePosition()
}

watch(open, (isOpen) => {
  if (isOpen) {
    window.addEventListener('mousedown', handleOutsideMouseDown, true)
    window.addEventListener('resize', handleViewportChange)
    window.addEventListener('scroll', handleViewportChange, true)
  } else {
    window.removeEventListener('mousedown', handleOutsideMouseDown, true)
    window.removeEventListener('resize', handleViewportChange)
    window.removeEventListener('scroll', handleViewportChange, true)
  }
})

onUnmounted(() => {
  window.removeEventListener('mousedown', handleOutsideMouseDown, true)
  window.removeEventListener('resize', handleViewportChange)
  window.removeEventListener('scroll', handleViewportChange, true)
})
</script>

<template>
  <div ref="triggerRef" class="emoji-picker-wrap">
    <button
      type="button"
      class="form-control emoji-trigger"
      :class="{ 'is-open': open }"
      :disabled="disabled"
      @click="toggleOpen"
    >
      <span class="emoji-current">{{ modelValue || '✍️' }}</span>
      <span class="emoji-hint">{{ modelValue ? '点击更换（10×10）' : placeholder }}</span>
      <span class="emoji-caret">▾</span>
    </button>

    <Teleport to="body">
      <div
        v-if="open"
        ref="panelRef"
        class="emoji-popover"
        :style="panelStyle"
        role="dialog"
        aria-label="选择徽标 Emoji"
        @mousedown.stop
      >
        <div class="emoji-pop-head">
          <strong>选择徽标 Emoji（10 × 10）</strong>
          <span class="used-legend"><i class="dot"></i>其它模板已用</span>
        </div>

        <div class="emoji-grid">
          <button
            v-for="emoji in EMOJI_MATRIX"
            :key="emoji"
            type="button"
            class="emoji-cell"
            :class="{ active: modelValue === emoji, used: usedSet.has(emoji) && modelValue !== emoji }"
            :title="usedSet.has(emoji) && modelValue !== emoji ? `${emoji}（其它模板已使用）` : emoji"
            @click="selectEmoji(emoji)"
          >
            <span>{{ emoji }}</span>
            <i v-if="usedSet.has(emoji) && modelValue !== emoji" class="cell-dot"></i>
          </button>
        </div>

        <div class="emoji-custom-row">
          <span>自定义：</span>
          <input
            :value="modelValue"
            type="text"
            class="form-control emoji-custom-input"
            maxlength="16"
            placeholder="或直接粘贴 Emoji"
            @input="handleCustomInput"
          />
          <button type="button" class="emoji-done-btn" @click="close">确定</button>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.emoji-picker-wrap { position: relative; width: 100%; }
.emoji-trigger {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  cursor: pointer;
  text-align: left;
  padding: 0 10px;
  height: 38px;
}
.emoji-trigger.is-open { border-color: var(--primary); box-shadow: 0 0 0 2px var(--accent-soft, rgba(99, 102, 241, 0.16)); }
.emoji-current { font-size: 1.18rem; line-height: 1; flex-shrink: 0; }
.emoji-hint { font-size: 0.78rem; color: var(--text-muted); flex: 1; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.emoji-caret { font-size: 0.76rem; color: var(--text-muted); transition: transform 0.15s ease; }
.emoji-trigger.is-open .emoji-caret { transform: rotate(180deg); color: var(--primary); }

.emoji-popover {
  position: fixed;
  z-index: 1200;
  background: var(--card-bg, #fff);
  border: 1px solid var(--card-border, #e2e8f0);
  border-radius: 14px;
  box-shadow: 0 16px 40px rgba(15, 23, 42, 0.22);
  padding: 12px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  color: var(--text-main);
}
.emoji-pop-head { display: flex; justify-content: space-between; align-items: center; font-size: 0.78rem; }
.emoji-pop-head strong { font-weight: 800; }
.used-legend { display: inline-flex; align-items: center; gap: 4px; color: var(--text-muted); font-size: 0.7rem; }
.used-legend .dot { width: 6px; height: 6px; border-radius: 50%; background: #f59e0b; display: inline-block; }

.emoji-grid {
  display: grid;
  grid-template-columns: repeat(10, minmax(0, 1fr));
  gap: 4px;
}
.emoji-cell {
  position: relative;
  height: 32px;
  border: 1px solid transparent;
  border-radius: 7px;
  background: var(--surface-subtle, rgba(148, 163, 184, 0.08));
  font-size: 1.06rem;
  line-height: 1;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0;
  transition: transform 0.1s ease, border-color 0.1s ease, background 0.1s ease;
}
.emoji-cell:hover { transform: scale(1.12); border-color: var(--primary); background: var(--accent-soft, rgba(99, 102, 241, 0.12)); z-index: 1; }
.emoji-cell.active { border-color: var(--primary); background: var(--accent-soft, rgba(99, 102, 241, 0.18)); box-shadow: 0 0 0 1px var(--primary); }
.emoji-cell.used { opacity: 0.8; }
.cell-dot { position: absolute; top: 2px; right: 2px; width: 5px; height: 5px; border-radius: 50%; background: #f59e0b; }

.emoji-custom-row { display: flex; align-items: center; gap: 8px; padding-top: 8px; border-top: 1px solid var(--card-border); font-size: 0.76rem; color: var(--text-muted); }
.emoji-custom-input { flex: 1; height: 32px; padding: 0 9px; font-size: 0.82rem; }
.emoji-done-btn {
  height: 32px;
  padding: 0 12px;
  border-radius: 8px;
  border: 1px solid var(--primary);
  background: var(--primary);
  color: #fff;
  font-size: 0.76rem;
  font-weight: 700;
  cursor: pointer;
}
</style>

