<template>
  <v-data-table-server
    v-model:sort-by="sortBy"
    :loading="isLoading"
    :items="data?.content"
    :items-length="data?.totalElements || 0"
    :headers="headers"
    fixed-header
    fixed-footer
    multi-sort
    mobile-breakpoint="md"
    @update:options="updateOptions"
  >
    <template #no-data>
      <EmptyStateNetworkError v-if="error" />
      <EmptyState
        v-else
        icon="i-mdi:account-key"
        :title="$formatMessage(fork.server.noActivityTitle)"
        :text="$formatMessage(fork.server.noActivityText)"
      />
    </template>

    <template #[`item.success`]="{ value }">
      <v-icon
        v-if="value"
        icon="i-mdi:check-circle-outline"
        color="success"
      />
      <v-icon
        v-else
        icon="i-mdi:error-outline"
        color="error"
      />
    </template>

    <template #[`item.dateTime`]="{ value }">
      {{ $formatDate(value, { dateStyle: 'medium', timeStyle: 'short' }) }}
    </template>
  </v-data-table-server>
</template>

<script setup lang="ts">
import { useIntl } from 'vue-intl'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import EmptyState from '@/components/common/EmptyState.vue'
import { PageRequest, type VSortItem } from '@/types/PageRequest'
import { useQuery } from '@pinia/colada'
import { authenticationActivityQuery, myAuthenticationActivityQuery } from '@/colada/users'

const intl = useIntl()

const { forMe = false } = defineProps<{ forMe?: boolean }>()

const sortBy = ref<VSortItem[]>([{ key: 'dateTime', order: 'desc' }])

const headers = computed(() => {
  const h = []
  if (!forMe)
    h.push({
      title: intl.formatMessage({
        description: 'Authentication Activity table header: email',
        defaultMessage: 'Email',
        id: 'HHvDPs',
      }),
      key: 'email',
    })
  h.push(
    {
      title: intl.formatMessage({
        description: 'Authentication Activity table header: IP address',
        defaultMessage: 'IP',
        id: 'YbkrN9',
      }),
      key: 'ip',
    },
    {
      title: intl.formatMessage({
        description: 'Authentication Activity table header: User Agent',
        defaultMessage: 'User Agent',
        id: 'cWVIRm',
      }),
      key: 'userAgent',
    },
    {
      title: intl.formatMessage({
        description: 'Authentication Activity table header: Successful authentication or not',
        defaultMessage: 'Success',
        id: 'XZ5lw4',
      }),
      key: 'success',
    },
    {
      title: intl.formatMessage({
        description: 'Authentication Activity table header: Source',
        defaultMessage: 'Source',
        id: 'Zozcfh',
      }),
      key: 'source',
    },
    {
      title: intl.formatMessage({
        description: 'Authentication Activity table header: API Key',
        defaultMessage: 'API Key',
        id: 'o1XnPU',
      }),
      key: 'apiKeyComment',
      sortable: false,
    },
    {
      title: intl.formatMessage({
        description: 'Authentication Activity table header: Error',
        defaultMessage: 'Error',
        id: 'CVk1J6',
      }),
      key: 'error',
    },
    {
      title: intl.formatMessage({
        description: 'Authentication Activity table header: Date Time',
        defaultMessage: 'Date Time',
        id: 'CpNtjm',
      }),
      key: 'dateTime',
    },
  )
  return h
})

const pageRequest = ref<PageRequest>(new PageRequest())

const { data, isLoading, error } = useQuery(() =>
  forMe
    ? myAuthenticationActivityQuery({ ...pageRequest.value })
    : authenticationActivityQuery({ ...pageRequest.value }),
)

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
</script>
