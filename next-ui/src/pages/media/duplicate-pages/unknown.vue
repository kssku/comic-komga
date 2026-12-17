<template>
  <v-container class="pa-3 pa-sm-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.media.duplicatePagesUnknown)"
      :subtitle="$formatMessage(fork.media.duplicateUnknownSubtitle)"
      icon="i-mdi:content-duplicate"
    />
    <PageHashUnknownTable />
  </v-container>
</template>

<script lang="ts" setup>
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import PageHeader from '@/components/common/PageHeader.vue'
</script>

<route lang="yaml">
meta:
  requiresRole: ADMIN
</route>
