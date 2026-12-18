<template>
  <div class="page-header k-page-header">
    <v-btn
      v-if="back"
      :to="back"
      icon="i-mdi:chevron-left"
      variant="text"
      density="compact"
      class="k-page-header__back"
    />
    <v-icon
      v-if="icon"
      :icon="icon"
      color="primary"
      size="28"
      class="k-page-header__icon"
    />
    <div class="k-page-header__main">
      <div v-if="eyebrow" class="k-eyebrow">{{ eyebrow }}</div>
      <div class="k-page-title k-display">{{ title }}</div>
      <div v-if="subtitle" class="k-page-subtitle">{{ subtitle }}</div>
    </div>
    <div v-if="$slots.default" class="k-page-header__actions">
      <slot />
    </div>
  </div>
</template>

<script setup lang="ts">
import type { RouteLocationRaw } from 'vue-router'

defineProps<{
  title: string
  subtitle?: string
  eyebrow?: string
  icon?: string
  back?: RouteLocationRaw
}>()
</script>

<style scoped>
.k-page-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--k-line);
}
.k-page-header__main { min-width: 0; flex: 1 1 auto; }
.k-page-title {
  font-size: clamp(24px, 2.2vw, 32px);
  line-height: 1.15;
  color: var(--k-ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.k-page-subtitle {
  margin-top: 3px;
  color: var(--k-ink-soft);
  font-size: 12.5px;
  line-height: 1.5;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.k-page-header__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
}
.k-page-header__icon { color: var(--k-primary) !important; }
@media (max-width: 599px) {
  .k-page-header__main { flex-basis: calc(100% - 48px); }
  .k-page-header__actions { width: 100%; justify-content: flex-start; }
}
</style>
