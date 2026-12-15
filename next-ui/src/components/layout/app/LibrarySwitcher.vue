<template>
  <v-menu location="bottom start">
    <template #activator="{ props }">
      <v-icon-btn
        v-bind="props"
        v-ktooltip:bottom="$formatMessage(fork.ui.switchLibrary)"
        icon="i-mdi:bookshelf"
        :aria-label="$formatMessage(fork.ui.switchLibrary)"
      />
    </template>
    <v-list density="compact">
      <v-list-item
        to="/libraries/all/series"
        prepend-icon="i-mdi:view-grid-outline"
        title="全部"
      />
      <v-list-item
        to="/libraries/pinned/series"
        prepend-icon="i-mdi:pin"
        title="固定"
      />
      <v-list-item
        to="/libraries/unpinned/series"
        prepend-icon="i-mdi:pin-off"
        title="未固定"
      />
      <v-divider v-if="libs.length" />
      <v-list-item
        v-for="lib in libs"
        :key="lib.id"
        :to="`/libraries/${lib.id}/series`"
        :title="lib.name"
        prepend-icon="i-mdi:bookshelf"
      />
    </v-list>
  </v-menu>
</template>

<script setup lang="ts">
import { computed } from 'vue'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import { useUserLibraries } from '@/composables/libraries'

const { librariesRaw } = useUserLibraries()
const libs = computed(() => librariesRaw.value ?? [])
</script>
