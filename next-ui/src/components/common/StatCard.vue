<template>
  <v-card
    class="stat-card pa-4 h-100 d-flex flex-column ga-1"
    :variant="variant"
    :to="to"
    :ripple="Boolean(to)"
  >
    <div class="d-flex align-center ga-2">
      <v-icon
        v-if="icon"
        :icon="icon"
      />
      <div class="text-title-small">{{ label }}</div>
      <v-spacer />
      <StatusChip
        v-if="badge"
        :tone="badgeTone"
        :label="badge"
      />
    </div>
    <div class="text-headline-small">{{ value }}</div>
    <div
      v-if="detail || $slots.detail"
      class="text-body-small text-medium-emphasis"
    >
      <slot name="detail">{{ detail }}</slot>
    </div>
    <div
      v-if="$slots.default"
      class="d-flex flex-wrap align-center ga-2 mt-1"
    >
      <slot />
    </div>
  </v-card>
</template>

<script setup lang="ts">
import type { RouteLocationRaw } from 'vue-router'
import type { StatusTone } from '@/functions/status'
import StatusChip from '@/components/common/StatusChip.vue'

withDefaults(
  defineProps<{
    label: string
    value: string | number
    detail?: string
    icon?: string
    badge?: string
    badgeTone?: StatusTone
    to?: RouteLocationRaw
    variant?: 'tonal' | 'outlined' | 'text' | 'flat'
  }>(),
  {
    badgeTone: 'neutral',
    variant: 'tonal',
  },
)
</script>
