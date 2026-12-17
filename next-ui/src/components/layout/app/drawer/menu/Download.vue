<template>
  <v-list-group value="Download">
    <template #activator="{ props }">
      <v-list-item
        v-bind="props"
        :title="$formatMessage(fork.nav.download)"
        prepend-icon="i-mdi:download"
      />
    </template>

    <v-list-item
      to="/download/search"
      :title="$formatMessage(fork.nav.search)"
    />
    <v-list-item
      to="/download/queue"
      :title="$formatMessage(fork.nav.queue)"
    />
    <v-list-item
      to="/download/settings"
      :title="$formatMessage(fork.nav.downloadSettings)"
    />
  </v-list-group>
</template>

<script setup lang="ts">
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
</script>
