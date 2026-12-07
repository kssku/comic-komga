<template>
  <v-container class="pa-4">
    <v-empty-state
      icon="i-mdi:book-cog"
      color="primary"
      :title="
        $formatMessage({
          description: 'Media analysis: title',
          defaultMessage: 'Media analysis is on-demand',
          id: 'fork.media_analysis_on_demand.title',
        })
      "
      :text="
        $formatMessage({
          description: 'Media analysis: text',
          defaultMessage:
            'Books are analyzed the first time they are opened, not during scans. Until then they stay UNKNOWN; the first open reads the archive once (a few seconds) and later requests are served from the database.',
          id: 'fork.media_analysis_on_demand.text',
        })
      "
    />

    <v-row class="mt-4">
      <v-col
        v-for="row in rows"
        :key="row.status"
        cols="12"
        sm="6"
        md="3"
      >
        <v-card
          :to="row.link"
          variant="tonal"
        >
          <v-card-item>
            <v-card-title class="text-body-1">
              {{ row.label }}
            </v-card-title>
            <v-card-subtitle class="text-h5 mt-2">
              {{ counts[row.status] ?? '…' }}
            </v-card-subtitle>
          </v-card-item>
        </v-card>
      </v-col>
    </v-row>
  </v-container>
</template>

<script lang="ts" setup>
import { ref } from 'vue'
import { useQuery } from '@pinia/colada'
import { komgaGetBooks } from '@/generated/openapi'
import { filterToQuery } from '@/functions/filter'
import { enrichRouteQuery } from '@/functions/router'

const statuses = ['UNKNOWN', 'READY', 'ERROR', 'UNSUPPORTED'] as const
const counts = ref<Record<string, number | undefined>>({})

const rows = statuses.map((status) => ({
  status,
  label: {
    UNKNOWN: '待分析',
    READY: '已分析',
    ERROR: '分析失败',
    UNSUPPORTED: '格式不支持',
  }[status],
  link: enrichRouteQuery(
    { name: '/libraries/[viewId]/books', params: { viewId: 'all' }, replace: true } as const,
    filterToQuery('mediaStatus', { v: [status], i: 'e' }),
  ),
}))

for (const status of statuses) {
  // 每类只取 1 条，只要 totalElements
  useQuery(() => ({
    key: ['fork-media-count', status],
    query: async () => {
      const data = await komgaGetBooks({
        body: { condition: { allOf: [{ mediaStatus: { operator: 'is', value: status } }] } },
        query: { page: 0, size: 1 },
      })
      counts.value[status] = data?.totalElements ?? 0
      return data
    },
  }))
}
</script>

<route lang="yaml">
meta:
  requiresRole: ADMIN
</route>
