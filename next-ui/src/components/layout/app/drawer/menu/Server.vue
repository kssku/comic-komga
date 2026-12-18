<template>
  <v-list-group value="Server">
    <template #activator="{ props }">
      <v-list-item
        v-bind="props"
        :title="$formatMessage(fork.nav.server)"
      >
        <template #prepend>
          <v-icon icon="i-mdi:cog"></v-icon>
        </template>
      </v-list-item>
    </template>

    <v-list-item
      to="/server/users"
      :title="$formatMessage(fork.nav.users)"
    />

    <v-list-item
      to="/server/activity"
      :title="$formatMessage(fork.nav.loginActivity)"
    />

    <v-list-item
      to="/server/settings"
      :title="$formatMessage(fork.nav.serverSettings)"
    />
    <v-list-item
      to="/server/metrics"
      :title="$formatMessage(fork.nav.metrics)"
    />

  </v-list-group>
</template>

<script setup lang="ts">
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
</script>
