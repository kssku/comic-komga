<template>
  <v-container class="pa-3 pa-sm-4 k-page">
    <PageHeader
      title="界面"
      :subtitle="$formatMessage(fork.account.uiSubtitle)"
      icon="i-mdi:palette-outline"
    />
    <v-card variant="outlined" class="k-card">
      <EmptyState
        icon="i-mdi:palette-outline"
        color="primary"
        :title="$formatMessage(fork.account.uiTitle)"
        :text="$formatMessage(fork.account.uiText)"
      >
        <AppButton to="/account/details" variant="secondary">账号详情</AppButton>
        <AppButton to="/" variant="text" prepend-icon="i-mdi:home-outline">返回首页</AppButton>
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
