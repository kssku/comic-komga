<template>
  <v-list-group value="Import">
    <template #activator="{ props }">
      <v-list-item
        v-bind="props"
        :title="$formatMessage(fork.nav.import)"
        prepend-icon="i-mdi:import"
      />
    </template>

    <v-list-item
      to="/import/books"
      :title="$formatMessage(fork.nav.importBooks)"
    />

    <v-list-item
      to="/import/readlist"
      :title="$formatMessage(fork.nav.importReadList)"
    />
  </v-list-group>
</template>

<script setup lang="ts">
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
</script>
