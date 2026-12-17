<template>
  <v-list-item
    to="/pipeline"
    :title="$formatMessage(fork.nav.pipeline)"
    prepend-icon="i-mdi:pipe"
  />
</template>

<script setup lang="ts">
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
</script>
