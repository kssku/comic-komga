<template>
  <div class="page-header d-flex flex-wrap align-center ga-3">
    <v-btn
      v-if="back"
      :to="back"
      icon="i-mdi:chevron-left"
      variant="text"
      density="compact"
    />
    <v-icon
      v-if="icon"
      :icon="icon"
      color="primary"
      size="28"
    />
    <div class="min-w-0 flex-grow-1">
      <div class="text-title-large text-truncate">{{ title }}</div>
      <div
        v-if="subtitle"
        class="text-caption text-medium-emphasis text-truncate"
      >
        {{ subtitle }}
      </div>
    </div>
    <div
      v-if="$slots.default"
      class="k-toolbar-actions"
    >
      <slot />
    </div>
  </div>
</template>

<script setup lang="ts">
import type { RouteLocationRaw } from 'vue-router'

defineProps<{
  title: string
  subtitle?: string
  icon?: string
  back?: RouteLocationRaw
}>()
</script>
