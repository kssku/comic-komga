<template>
  <v-list-item
    :title="$formatMessage(fork.nav.classic)"
    prepend-icon="i-mdi:ab-testing"
    :href="`${ApiBaseUrl.noSlash}/classic`"
  />
</template>

<script setup lang="ts">
import { ApiBaseUrl } from '@/api/base'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
</script>
