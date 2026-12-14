<template>
  <div class="page-header d-flex flex-wrap align-center ga-2">
    <v-btn
      v-if="back"
      :to="back"
      icon="i-mdi:chevron-left"
      variant="text"
      density="compact"
    />
    <div class="min-w-0 flex-grow-1">
      <div class="text-title-large text-truncate">{{ title }}</div>
      <div
        v-if="subtitle"
        class="text-body-small text-medium-emphasis text-truncate"
      >
        {{ subtitle }}
      </div>
    </div>
    <div
      v-if="$slots.default"
      class="d-flex flex-wrap ga-2 justify-end"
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
  back?: RouteLocationRaw
}>()
</script>
