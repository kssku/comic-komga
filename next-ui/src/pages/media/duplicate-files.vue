<template>
  <v-container class="pa-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.media.duplicateFiles)"
      :subtitle="$formatMessage(fork.media.duplicateFilesSubtitle)"
      icon="i-mdi:file-compare"
    />
    <v-card variant="outlined" class="k-card">
      <EmptyState
        icon="i-mdi:file-compare"
        color="primary"
        :title="$formatMessage(fork.media.duplicateFilesPlanTitle)"
        :text="$formatMessage(fork.media.duplicateFilesPlanText)"
      >
        <AppButton to="/media/duplicate-pages/known" variant="secondary">
          {{ $formatMessage(fork.media.duplicatePagesKnown) }}
        </AppButton>
        <AppButton to="/media/duplicate-pages/unknown" variant="text">
          {{ $formatMessage(fork.media.duplicatePagesUnknown) }}
        </AppButton>
        <AppButton to="/pipeline" variant="text" prepend-icon="i-mdi:pipe">
          流水线总览
        </AppButton>
      </EmptyState>
    </v-card>
  </v-container>
</template>

<script lang="ts" setup>
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import PageHeader from '@/components/common/PageHeader.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import AppButton from '@/components/common/AppButton.vue'
</script>

<route lang="yaml">
meta:
  requiresRole: ADMIN
</route>
