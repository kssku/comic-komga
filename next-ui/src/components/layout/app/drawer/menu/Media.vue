<template>
  <v-list-group value="Media">
    <template #activator="{ props }">
      <v-list-item
        v-bind="props"
        :title="$formatMessage(fork.nav.media)"
        prepend-icon="i-mdi:book-cog"
      />
    </template>

    <v-list-item
      to="/media/analysis"
      :title="$formatMessage(fork.nav.mediaAnalysis)"
    />
    <v-list-item
      to="/media/missing-posters"
      :title="$formatMessage(fork.nav.missingPosters)"
    />
    <v-list-item
      to="/media/duplicate-files"
      :title="$formatMessage(fork.nav.duplicateFiles)"
    />
    <v-list-item
      to="/media/duplicate-pages/known"
      :title="$formatMessage(fork.nav.duplicatePagesKnown)"
    />
    <v-list-item
      to="/media/duplicate-pages/unknown"
      :title="$formatMessage(fork.nav.duplicatePagesUnknown)"
    />
  </v-list-group>
</template>

<script setup lang="ts">
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
</script>
