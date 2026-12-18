<template>
  <div class="k-section-head">
    <div class="k-section-head__main">
      <span v-if="index" class="k-section-head__index">{{ index }}</span>
      <span class="k-section-head__title">{{ title }}</span>
      <span v-if="subtitle" class="k-section-head__sub">{{ subtitle }}</span>
    </div>
    <div v-if="$slots.default" class="k-section-head__actions">
      <slot />
    </div>
  </div>
</template>

<script setup lang="ts">
defineProps<{
  title: string
  index?: string
  subtitle?: string
}>()
</script>
