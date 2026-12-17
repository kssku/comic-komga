<template>
  <v-list-group value="Server">
    <template #activator="{ props, isOpen }">
      <v-list-item
        v-bind="props"
        :title="$formatMessage(fork.nav.server)"
      >
        <template #prepend>
          <v-badge
            :model-value="unreadCount > 0 && !isOpen"
            dot
            floating
            color="info"
          >
            <v-icon icon="i-mdi:cog"></v-icon>
          </v-badge>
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

    <v-list-item
      to="/server/announcements"
      :title="$formatMessage(fork.nav.announcements)"
    >
      <template #append>
        <v-badge
          :model-value="unreadCount > 0"
          :content="unreadCount"
          inline
          color="info"
        />
      </template>
    </v-list-item>

    <v-list-item
      to="/server/updates"
      :title="$formatMessage(fork.nav.updates)"
      ><template #append>
        <v-badge
          :model-value="!isLatestVersion"
          inline
          content="!"
          color="warning"
        />
      </template>
    </v-list-item>
  </v-list-group>
</template>

<script setup lang="ts">
import { useAnnouncements } from '@/colada/announcements'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import { useAppReleasesEnriched } from '@/composables/app-releases'

const { unreadCount } = useAnnouncements()
const { isLatestVersion } = useAppReleasesEnriched()
</script>
