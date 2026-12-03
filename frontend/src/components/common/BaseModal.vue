<script setup lang="ts">
import { computed, type StyleValue } from 'vue'
import { useBackdropClose, useModalStack } from '@/composables/useModalStack'

const props = withDefaults(
  defineProps<{
    open: boolean
    zIndex?: number
    overlayClass?: string
    overlayStyle?: StyleValue
    dialogClass?: string
    dialogStyle?: StyleValue
    closeOnBackdrop?: boolean
    closeOnEsc?: boolean
    onEscape?: () => void
  }>(),
  {
    zIndex: 1000,
    overlayClass: 'modal',
    overlayStyle: undefined,
    dialogClass: 'modal-dialog-custom',
    dialogStyle: undefined,
    closeOnBackdrop: true,
    closeOnEsc: true,
    onEscape: undefined
  }
)

const emit = defineEmits<{
  (e: 'close'): void
}>()

useModalStack(
  () => props.open && props.closeOnEsc,
  () => {
    if (props.onEscape) {
      props.onEscape()
    } else {
      emit('close')
    }
  }
)

const { onBackdropMouseDown, onBackdropClick } = useBackdropClose(() => {
  if (props.closeOnBackdrop) {
    emit('close')
  }
})

const mergedOverlayStyle = computed<StyleValue>(() => [
  { display: 'flex', zIndex: props.zIndex },
  props.overlayStyle
])
</script>

<template>
  <Teleport to="body">
    <div
      v-if="open"
      :class="overlayClass"
      :style="mergedOverlayStyle"
      @mousedown="onBackdropMouseDown"
      @click="onBackdropClick"
    >
      <div :class="dialogClass" :style="dialogStyle" @click.stop>
        <slot />
      </div>
    </div>
  </Teleport>
</template>

