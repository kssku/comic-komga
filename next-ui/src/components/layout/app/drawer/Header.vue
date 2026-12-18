<template>
  <template v-if="display.xs.value">
    <div class="d-flex align-center text-body-medium pa-2">
      <RouterLink to="/" class="k-drawer-brand" aria-label="Komga">
        <ThemeBrandMark size="sm" />
        <span>Komga</span>
      </RouterLink>
    </div>
    <v-divider />
  </template>
</template>

<script setup lang="ts">
import { useDisplay } from 'vuetify'
import ThemeBrandMark from '@/components/common/ThemeBrandMark.vue'

const display = useDisplay()
</script>


<style scoped>
.k-drawer-brand {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: inherit;
  text-decoration: none;
  font-family: var(--k-font-display);
  font-weight: 800;
}
</style>
