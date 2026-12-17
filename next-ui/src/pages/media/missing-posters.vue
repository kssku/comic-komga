<template>
  <v-container class="pa-4 k-page">
    <PageHeader
      :title="$formatMessage(fork.media.missingPosters)"
      :subtitle="$formatMessage(fork.media.missingPostersSubtitle)"
      icon="i-mdi:image-off"
    />
    <div class="d-flex justify-center pa-8">
      <v-progress-circular indeterminate color="primary" />
    </div>
  </v-container>
</template>

<script lang="ts" setup>
import { useRouter } from 'vue-router'
import { filterToQuery } from '@/functions/filter'
import { enrichRouteQuery } from '@/functions/router'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import PageHeader from '@/components/common/PageHeader.vue'

const router = useRouter()
const route = {
  name: '/libraries/[viewId]/books',
  params: { viewId: 'all' },
  replace: true,
} as const
const link = enrichRouteQuery(
  route,
  filterToQuery('poster', { v: [{ v: ['ANYTYPE', true], i: 'e' }] }),
  filterToQuery('mediaStatus', { v: ['READY'] }),
)!

void router.replace(link)
</script>

<route lang="yaml">
meta:
  requiresRole: ADMIN
</route>
