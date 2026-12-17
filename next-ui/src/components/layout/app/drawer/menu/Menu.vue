<template>
  <v-list nav>
    <v-list-subheader class="nav-section text-caption font-weight-bold text-medium-emphasis">
      {{ $formatMessage(fork.nav.sectionContent) }}
    </v-list-subheader>
    <LayoutAppDrawerMenuLibraries />
    <LayoutAppDrawerMenuHistory v-if="isAdmin" />

    <v-list-subheader class="nav-section text-caption font-weight-bold text-medium-emphasis">
      {{ $formatMessage(fork.nav.sectionTasks) }}
    </v-list-subheader>
    <LayoutAppDrawerMenuPipeline v-if="isAdmin" />
    <LayoutAppDrawerMenuImport v-if="isAdmin" />
    <LayoutAppDrawerMenuDownload />

    <template v-if="isAdmin">
      <v-list-subheader class="nav-section text-caption font-weight-bold text-medium-emphasis">
        {{ $formatMessage(fork.nav.sectionMaintenance) }}
      </v-list-subheader>
      <LayoutAppDrawerMenuMedia />
    </template>

    <v-list-subheader class="nav-section text-caption font-weight-bold text-medium-emphasis">
      {{ $formatMessage(fork.nav.sectionSystem) }}
    </v-list-subheader>
    <LayoutAppDrawerMenuServer v-if="isAdmin" />
    <LayoutAppDrawerMenuClassicUi />
  </v-list>
</template>

<script setup lang="ts">
import { useCurrentUser } from '@/colada/users'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'

const { isAdmin } = useCurrentUser()
</script>

<style scoped>
.nav-section {
  min-height: 28px;
  height: 28px;
  padding-top: 8px;
  padding-bottom: 2px;
  letter-spacing: 0.04em;
}
</style>
