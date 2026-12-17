<template>
  <v-container class="pa-3 pa-sm-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.media.duplicatePagesKnown)"
      :subtitle="$formatMessage(fork.media.duplicateKnownSubtitle)"
      icon="i-mdi:content-duplicate"
    />
    <PageHashKnownTable />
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
