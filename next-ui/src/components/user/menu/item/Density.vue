<template>
  <v-list-subheader title="界面密度" />

  <v-btn-toggle
    v-model="appStore.density"
    mandatory
    density="compact"
    variant="plain"
    :rounded="0"
    class="d-flex mb-1"
  >
    <v-btn
      v-for="d in densities"
      :key="d.value"
      :value="d.value"
      :text="d.label"
      class="flex-grow-1"
      size="small"
      @click.stop
    />
  </v-btn-toggle>
</template>

<script setup lang="ts">
import { useAppStore } from '@/stores/app'

const appStore = useAppStore()
const densities = [
  { value: 'default', label: '标准' },
  { value: 'compact', label: '紧凑' },
] as const
</script>
