<template>
  <v-container class="pa-3 pa-sm-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.nav.loginActivity)"
      :subtitle="$formatMessage(fork.account.activitySubtitle)"
      icon="i-mdi:shield-account"
    />
    <UserAuthenticationActivityTable for-me />
  </v-container>
</template>

<script lang="ts" setup>
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import PageHeader from '@/components/common/PageHeader.vue'
</script>
