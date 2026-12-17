<template>
  <div class="history-page d-flex flex-column ga-4">
    <div class="d-flex flex-wrap align-center ga-3">
      <v-icon color="primary" icon="i-mdi:history" size="28" />
      <div>
        <div class="text-title-large">{{ $formatMessage(fork.history.title) }}</div>
        <div class="text-caption text-medium-emphasis">{{ $formatMessage(fork.history.subtitle) }}</div>
      </div>
      <v-spacer />
      <v-chip variant="tonal" size="small">
        {{ $formatMessage(fork.history.total, { n: data?.totalElements ?? 0 }) }}
      </v-chip>
      <v-btn
        variant="tonal"
        size="small"
        prepend-icon="i-mdi:refresh"
        :loading="isLoading"
        @click="refresh"
      >
        {{ $formatMessage(fork.history.refresh) }}
      </v-btn>
    </div>

    <div class="history-legend d-flex flex-wrap align-center ga-2 text-body-small text-medium-emphasis">
      <v-icon icon="i-mdi:information-outline" size="small" />
      <span>{{ $formatMessage(fork.history.scopeHint) }}</span>
      <v-spacer />
      <div class="d-flex flex-wrap align-center ga-1">
        <v-chip
          v-for="category in HISTORY_CATEGORIES"
          :key="category.key"
          size="x-small"
          variant="tonal"
          :color="category.color"
        >
          <v-icon :icon="category.icon" start size="14" />
          {{ category.label }}
        </v-chip>
      </div>
    </div>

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
        <div v-else class="history-empty d-flex flex-column align-center text-center pa-6 pa-sm-10">
          <v-icon color="medium-emphasis" icon="i-mdi:history" size="56" class="mb-3" />
          <div class="text-title-medium mb-1">{{ $formatMessage(fork.history.emptyTitle) }}</div>
          <div class="text-body-small text-medium-emphasis" style="max-width: 560px">
            {{ $formatMessage(fork.history.emptyHint) }}
          </div>
          <div class="text-caption text-medium-emphasis mt-2">
            {{ $formatMessage(fork.history.emptyNote) }}
          </div>
          <div class="d-flex flex-wrap justify-center ga-2 mt-4">
            <v-btn
              variant="tonal"
              size="small"
              prepend-icon="i-mdi:refresh"
              @click="refresh"
            >
              {{ $formatMessage(fork.history.refresh) }}
            </v-btn>
            <v-btn variant="text" size="small" prepend-icon="i-mdi:pipe" to="/pipeline">
              {{ $formatMessage(fork.history.viewPipeline) }}
            </v-btn>
            <v-btn variant="text" size="small" prepend-icon="i-mdi:download" to="/download/queue">
              {{ $formatMessage(fork.history.viewQueue) }}
            </v-btn>
          </div>
        </div>
      </template>

      <template #[`item.type`]="{ value }">
        <div class="d-flex align-center ga-2 flex-wrap">
          <v-chip size="x-small" variant="tonal" :color="historyCategory(value).color">
            <v-icon :icon="historyCategory(value).icon" start size="14" />
            {{ historyCategory(value).label }}
          </v-chip>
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
