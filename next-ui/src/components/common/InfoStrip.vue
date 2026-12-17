<template>
  <div class="info-strip d-flex flex-wrap align-center ga-2 text-body-small text-medium-emphasis">
    <v-icon :icon="icon" size="small" />
    <span class="min-w-0 flex-grow-1"><slot /></span>
    <div
      v-if="$slots.extra"
      class="d-flex flex-wrap align-center ga-1"
    >
      <slot name="extra" />
    </div>
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    icon?: string
  }>(),
  { icon: 'i-mdi:information-outline' },
)
</script>

<style scoped>
.info-strip {
  padding: 8px 12px;
  border-radius: var(--k-radius-md);
  background: rgba(var(--v-theme-on-surface), 0.04);
}
</style>
