<template>
  <v-app>
    <v-defaults-provider :defaults="defaults">
      <RouterView />

      <SnackQueue />
      <DialogConfirmEditInstance />
      <DialogConfirmInstance />
      <DialogSimpleInstance />
    </v-defaults-provider>
  </v-app>
</template>

<script lang="ts" setup>
import { useThemeWatcher } from '@/composables/themeWatcher'
import { useSSE } from '@/composables/sse'
import { useAuthWatcher } from '@/composables/auth'
import { useAppStore } from '@/stores/app'

const appStore = useAppStore()
// P4：界面密度偏好（标准/紧凑），紧凑时给常用表单/按钮/列表项统一加 density=compact
const defaults = computed(() =>
  appStore.density === 'compact'
    ? {
        VTextField: { density: 'compact' },
        VSelect: { density: 'compact' },
        VAutocomplete: { density: 'compact' },
        VBtn: { density: 'compact' },
        VListItem: { density: 'compact' },
      }
    : {},
)

// global composables
useThemeWatcher()
useSSE()
useAuthWatcher()
</script>

<style>
@import 'styles/global.scss';
@import 'styles/redesign.scss';
</style>
