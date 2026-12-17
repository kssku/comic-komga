<template>
  <v-list-item
    to="/history"
    :title="$formatMessage(fork.nav.history)"
    prepend-icon="i-mdi:clock-time-four-outline"
  />
</template>

<script setup lang="ts">
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
</script>
