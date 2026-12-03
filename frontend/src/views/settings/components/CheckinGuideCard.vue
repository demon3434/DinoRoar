<script setup lang="ts">
defineProps<{
  icon: string
  title: string
  tag: string
}>()
</script>

<template>
  <div class="card guide-card">
    <div class="card-header">
      <div class="card-title-group">
        <span class="card-icon">{{ icon }}</span>
        <h3 class="card-title">{{ title }}</h3>
      </div>
      <span class="card-tag">{{ tag }}</span>
    </div>

    <div class="guide-content">
      <slot />
    </div>
  </div>
</template>

<style scoped>
.card {
  background: var(--card-bg, rgba(255, 255, 255, 0.85));
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  border-radius: 16px;
  padding: 20px;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.04);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  display: flex;
  flex-direction: column;
  height: 100%;
  box-sizing: border-box;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--card-border, rgba(0, 0, 0, 0.06));
}

.card-title-group {
  display: flex;
  align-items: center;
  gap: 8px;
}

.card-icon {
  font-size: 1.2rem;
}

.card-title {
  margin: 0;
  font-size: 1.05rem;
  font-weight: 800;
  color: var(--text-main);
}

.card-tag {
  font-size: 0.75rem;
  color: var(--text-muted, #64748b);
  background: var(--input-bg, rgba(0, 0, 0, 0.04));
  padding: 3px 8px;
  border-radius: 6px;
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.06));
}

.guide-content {
  display: flex;
  flex-direction: column;
  gap: 14px;
  flex: 1;
}

:deep(.guide-block) {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

:deep(.guide-item-title) {
  font-size: 0.88rem;
  font-weight: 800;
  display: flex;
  align-items: center;
  gap: 6px;
}

:deep(.text-base) { color: #3b82f6; }
:deep(.text-crit) { color: #ef4444; }
:deep(.text-streak) { color: #10b981; }

:deep(.guide-desc) {
  margin: 0;
  font-size: 0.82rem;
  color: var(--text-muted, #64748b);
  line-height: 1.55;
}

:deep(.guide-reference-box) {
  background: var(--input-bg, rgba(0, 0, 0, 0.03));
  border: 1px dashed var(--card-border, rgba(0, 0, 0, 0.15));
  border-radius: 10px;
  padding: 12px 14px;
  margin-top: auto;
}

:deep(.ref-title) {
  font-size: 0.82rem;
  font-weight: 800;
  color: var(--text-main);
  margin-bottom: 6px;
}

:deep(.ref-items) {
  display: flex;
  gap: 16px;
  font-size: 0.8rem;
  color: var(--text-muted, #64748b);
  margin-bottom: 8px;
}

:deep(.ref-item strong) {
  color: var(--text-main);
}

:deep(.ref-summary) {
  font-size: 0.78rem;
  color: var(--text-main);
  line-height: 1.5;
  border-top: 1px solid var(--card-border, rgba(0, 0, 0, 0.06));
  padding-top: 6px;
}

:deep(.workflow-box) {
  background: var(--input-bg, rgba(0, 0, 0, 0.03));
  border-radius: 10px;
  padding: 12px 14px;
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.08));
  margin-top: auto;
}

:deep(.workflow-title) {
  font-size: 0.82rem;
  font-weight: 800;
  color: var(--text-main);
  margin-bottom: 8px;
}

:deep(.workflow-steps) {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

:deep(.step-chip) {
  background: var(--card-bg, rgba(255, 255, 255, 0.8));
  border: 1px solid var(--card-border, rgba(0, 0, 0, 0.1));
  padding: 3px 8px;
  border-radius: 6px;
  font-size: 0.76rem;
  font-weight: 700;
  color: var(--text-main);
}

:deep(.step-arrow) {
  color: var(--text-muted, #94a3b8);
  font-size: 0.8rem;
}
</style>

