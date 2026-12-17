<template>
  <v-container class="pa-3 pa-sm-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.nav.loginActivity)"
      :subtitle="$formatMessage(fork.server.activitySubtitle)"
      icon="i-mdi:shield-account"
    />
    <UserAuthenticationActivityTable />
  </v-container>
</template>

<script lang="ts" setup>
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import PageHeader from '@/components/common/PageHeader.vue'
</script>
