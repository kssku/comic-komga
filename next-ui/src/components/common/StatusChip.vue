<template>
  <v-chip
    :color="resolvedColor"
    :size="size"
    variant="tonal"
  >
    <v-icon
      v-if="icon"
      :icon="icon"
      start
      size="14"
    />
    {{ label }}
  </v-chip>
</template>

<script setup lang="ts">
import type { StatusTone } from '@/functions/status'

const props = withDefaults(
  defineProps<{
    tone: StatusTone
    label: string
    icon?: string
    size?: 'x-small' | 'small'
  }>(),
  { size: 'small' },
)

const resolvedColor = computed(() => (props.tone === 'neutral' ? 'secondary' : props.tone))
</script>
