<template>
  <v-empty-state
    :icon="icon"
    :title="title"
    :text="text"
  >
    <template
      v-if="$slots.default"
      #actions
    >
      <slot />
    </template>
  </v-empty-state>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    title: string
    text?: string
    icon?: string
  }>(),
  { icon: 'i-mdi:inbox-outline' },
)
</script>
