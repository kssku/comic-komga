<template>
  <div class="history-page d-flex flex-column ga-4">
    <PageHeader
      :title="$formatMessage(fork.history.title)"
      :subtitle="$formatMessage(fork.history.subtitle)"
      icon="i-mdi:history"
    >
      <v-chip variant="tonal" size="small">
        {{ $formatMessage(fork.history.total, { n: data?.totalElements ?? 0 }) }}
      </v-chip>
      <AppButton
        variant="secondary"
        prepend-icon="i-mdi:refresh"
        :loading="isLoading"
        @click="refresh"
      >
        {{ $formatMessage(fork.history.refresh) }}
      </AppButton>
    </PageHeader>

    <InfoStrip>
      {{ $formatMessage(fork.history.scopeHint) }}
      <template #extra>
        <StatusChip
          v-for="category in HISTORY_CATEGORIES"
          :key="category.key"
          size="x-small"
          :tone="category.tone"
          :icon="category.icon"
          :label="category.label"
        />
      </template>
    </InfoStrip>

    <v-data-table-server
      v-model:sort-by="sortBy"
      :loading="isLoading"
      :items="data?.content"
      :items-length="data?.totalElements || 0"
      :items-per-page-options="[10, 25, 50, 100]"
      :headers="headers"
      :hide-default-footer="!(data?.totalElements)"
      fixed-header
      fixed-footer
      multi-sort
      mobile-breakpoint="md"
      show-expand
      @update:options="updateOptions"
    >
      <template #no-data>
        <EmptyStateNetworkError v-if="error" />
        <EmptyState
          v-else
          icon="i-mdi:history"
          :title="$formatMessage(fork.history.emptyTitle)"
          :text="$formatMessage(fork.history.emptyHint)"
        >
          <AppButton
            variant="secondary"
            prepend-icon="i-mdi:refresh"
            @click="refresh"
          >
            {{ $formatMessage(fork.history.refresh) }}
          </AppButton>
          <AppButton variant="text" prepend-icon="i-mdi:pipe" to="/pipeline">
            {{ $formatMessage(fork.history.viewPipeline) }}
          </AppButton>
          <AppButton variant="text" prepend-icon="i-mdi:download" to="/download/queue">
            {{ $formatMessage(fork.history.viewQueue) }}
          </AppButton>
        </EmptyState>
      </template>

      <template #[`item.type`]="{ value }">
        <div class="d-flex align-center ga-2 flex-wrap">
          <StatusChip
            size="x-small"
            :tone="historyCategory(value).tone"
            :icon="historyCategory(value).icon"
            :label="historyCategory(value).label"
          />
          <span class="text-body-2">{{ $formatMessage(getEventMessage(value)) }}</span>
        </div>
      </template>

      <template #[`item.seriesId`]="{ value: seriesId }">
        <SeriesFetchDetails :series-id="seriesId">
          <template #default="{ data: seriesData }">
            <RouterLink
              v-if="seriesId && seriesData"
              :to="{ name: '/series/[id]', params: { id: seriesId } }"
              class="link-underline"
              >{{ seriesData?.metadata.title }}</RouterLink
            >
            <span v-else>{{ seriesId || '—' }}</span>
          </template>
        </SeriesFetchDetails>
      </template>

      <template #[`item.bookId`]="{ value: bookId }">
        <BookFetchDetails :book-id="bookId">
          <template #default="{ data: bookData }">
            <RouterLink
              v-if="bookId && bookData"
              :to="{ name: '/book/[id]', params: { id: bookId } }"
              class="link-underline"
              >{{ bookData?.metadata.title }}</RouterLink
            >
            <span v-else>{{ bookId || '—' }}</span>
          </template>
        </BookFetchDetails>
      </template>

      <template #[`item.timestamp`]="{ value }">
        {{ $formatDate(value, { dateStyle: 'medium', timeStyle: 'short' }) }}
      </template>

      <template #expanded-row="{ columns, item }">
        <tr>
          <td
            :colspan="columns.length"
            class="py-3 px-2 px-md-4"
          >
            <component
              :is="getExpandedComponent(item.type)"
              :event="item"
            />
          </td>
        </tr>
      </template>
    </v-data-table-server>
  </div>
</template>

<script setup lang="ts">
import { type MessageDescriptor, useIntl } from 'vue-intl'
import { PageRequest, type VSortItem } from '@/types/PageRequest'
import { useQuery } from '@pinia/colada'
import { historyQuery } from '@/colada/history'
import HistoryExpandBookFileDeleted from '@/components/history/expand/BookFileDeleted.vue'
import HistoryExpandBookImported from '@/components/history/expand/BookImported.vue'
import HistoryExpandBookConverted from '@/components/history/expand/BookConverted.vue'
import HistoryExpandDuplicatePageDeleted from '@/components/history/expand/DuplicatePageDeleted.vue'
import HistoryExpandSeriesDirectoryDeleted from '@/components/history/expand/SeriesDirectoryDeleted.vue'
import { historicalEventMessages } from '@/utils/i18n/enum/historical-event'
import { HISTORY_CATEGORIES, historyCategory } from '@/functions/history'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import PageHeader from '@/components/common/PageHeader.vue'
import InfoStrip from '@/components/common/InfoStrip.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import StatusChip from '@/components/common/StatusChip.vue'
import AppButton from '@/components/common/AppButton.vue'

const intl = useIntl()

const sortBy = ref<VSortItem[]>([{ key: 'timestamp', order: 'desc' }])

const headers = [
  {
    title: intl.formatMessage(fork.history.columnType),
    key: 'type',
    width: 280,
  },
  {
    title: intl.formatMessage(fork.history.columnSeries),
    key: 'seriesId',
  },
  {
    title: intl.formatMessage(fork.history.columnBook),
    key: 'bookId',
  },
  {
    title: intl.formatMessage(fork.history.columnTime),
    key: 'timestamp',
    width: 200,
  },
]

const pageRequest = ref<PageRequest>(new PageRequest())

const { data, isLoading, error, refresh } = useQuery(() => historyQuery({ ...pageRequest.value }))

function updateOptions({
  page,
  itemsPerPage,
  sortBy,
}: {
  page: number
  itemsPerPage: number
  sortBy: VSortItem[]
}) {
  pageRequest.value = PageRequest.FromVuetify(page - 1, itemsPerPage, sortBy)
}

function getEventMessage(eventType: string): MessageDescriptor {
  return (
    historicalEventMessages[eventType] || {
      id: eventType,
      defaultMessage: eventType,
    }
  )
}

function getExpandedComponent(eventType: string): Component | null {
  switch (eventType) {
    case 'BookFileDeleted':
      return markRaw(HistoryExpandBookFileDeleted)
    case 'SeriesFolderDeleted':
      return markRaw(HistoryExpandSeriesDirectoryDeleted)
    case 'DuplicatePageDeleted':
      return markRaw(HistoryExpandDuplicatePageDeleted)
    case 'BookConverted':
      return markRaw(HistoryExpandBookConverted)
    case 'BookImported':
      return markRaw(HistoryExpandBookImported)
    default:
      return null
  }
}
</script>
