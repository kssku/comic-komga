<template>
  <div class="k-page-frame" :class="`k-page-frame--${width}`">
    <slot />
  </div>
</template>

<script setup lang="ts">
withDefaults(
  defineProps<{
    width?: 'wide' | 'standard' | 'narrow' | 'reading'
  }>(),
  { width: 'wide' },
)
</script>
