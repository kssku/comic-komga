<template>
  <v-data-table
    :loading="loading"
    :items="apiKeys"
    :headers="headers"
    :hide-default-footer="hideFooter"
    fixed-header
    fixed-footer
    mobile-breakpoint="md"
  >
    <template #top>
      <v-toolbar flat>
        <v-spacer />
        <AppButton
          variant="primary"
          prepend-icon="i-mdi:plus"
          :disabled="loading"
          @click="emit('addApiKey')"
          @mouseenter="emit('enterAddApiKey', $event.currentTarget)"
        >
          {{
            $formatMessage({
              description: 'API Key table global header: generate API key button',
              defaultMessage: 'Generate',
              id: 'ROFRn4',
            })
          }}
        </AppButton>
      </v-toolbar>
    </template>

    <template #no-data>
      <EmptyState
        icon="i-mdi:key-chain-variant"
        :title="$formatMessage(fork.account.apiKeysEmptyTitle)"
        :text="$formatMessage(fork.account.apiKeysEmptyText)"
      />
    </template>

    <template #[`item.createdDate`]="{ value }">
      {{ $formatDate(value, { dateStyle: 'medium', timeStyle: 'short' }) }}
    </template>

    <template #[`item.activity`]="{ value }">
      <template v-if="value"
        >{{ $formatDate(value, { dateStyle: 'medium', timeStyle: 'short' }) }}
      </template>
      <template v-else
        >{{
          $formatMessage({
            description:
              'Shown in API key table when there is no recent authentication activity for the key',
            defaultMessage: 'No recent activity',
            id: 'OW1/zn',
          })
        }}
      </template>
    </template>

    <template #[`item.actions`]="{ item: apiKey }">
      <div class="d-flex ga-1 justify-end">
        <v-icon-btn
          v-ktooltip:bottom="$formatMessage(messages.forceKoboSync)"
          icon="i-mdi:sync-alert"
          :aria-label="$formatMessage(messages.forceKoboSync)"
          @click="emit('forceSyncApiKey', apiKey)"
          @mouseenter="emit('enterForceSyncApiKey', $event.currentTarget)"
        />
        <v-icon-btn
          v-ktooltip:bottom="$formatMessage(messages.deleteApiKey)"
          icon="i-mdi:delete"
          :aria-label="$formatMessage(messages.deleteApiKey)"
          @click="emit('deleteApiKey', apiKey)"
          @mouseenter="emit('enterDeleteApiKey', $event.currentTarget)"
        />
      </div>
    </template>
  </v-data-table>
</template>

<script setup lang="ts">
import { defineMessage, useIntl } from 'vue-intl'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'
import AppButton from '@/components/common/AppButton.vue'
import EmptyState from '@/components/common/EmptyState.vue'
import { watchImmediate } from '@vueuse/core'
import { type ApiKeyDto, komgaGetLatestAuthenticationActivityByUserId } from '@/generated/openapi'

const intl = useIntl()

const { apiKeys = [], loading = false } = defineProps<{
  apiKeys?: ApiKeyDto[]
  loading?: boolean
}>()

const emit = defineEmits<{
  addApiKey: []
  enterAddApiKey: [target: Element]
  enterForceSyncApiKey: [target: Element]
  enterDeleteApiKey: [target: Element]
  forceSyncApiKey: [apiKey: ApiKeyDto]
  deleteApiKey: [apiKey: ApiKeyDto]
}>()

const hideFooter = computed(() => apiKeys.length < 11)
const headers = [
  {
    title: intl.formatMessage({
      description: 'API Key table header: key comment',
      defaultMessage: 'Comment',
      id: 'gNiEAF',
    }),
    key: 'comment',
  },
  {
    title: intl.formatMessage({
      description: 'API Key table header: key creation date',
      defaultMessage: 'Creation date',
      id: 'mP9Ldq',
    }),
    key: 'createdDate',
  },
  {
    title: intl.formatMessage({
      description: 'API Key table header: key latest activity',
      defaultMessage: 'Latest activity',
      id: 'hgiBeR',
    }),
    key: 'activity',
    value: (item: ApiKeyDto) => latestActivity[item.id],
  },
  {
    title: intl.formatMessage({
      description: 'API Key table header: key actions',
      defaultMessage: 'Actions',
      id: 'rKyTwd',
    }),
    key: 'actions',
    align: 'end',
    sortable: false,
  },
] as const // workaround for https://github.com/vuetifyjs/vuetify/issues/18901

// store each key's latest activity in a map
// when the 'apiKeys' change, we call the API for each key
const latestActivity: Record<string, Date | undefined> = reactive({})

function getLatestActivity(key: ApiKeyDto) {
  komgaGetLatestAuthenticationActivityByUserId({
    path: { id: key.userId },
    query: { apikey_id: key.id },
  })
    .then((data) => (latestActivity[key.id] = data?.dateTime))
    .catch(() => {})
}

watchImmediate(
  () => apiKeys,
  (apiKeys) => {
    if (apiKeys)
      for (const key of apiKeys) {
        getLatestActivity(key)
      }
  },
)

const messages = {
  deleteApiKey: defineMessage({
    description: 'Tooltip for the delete API key button in the API Key table',
    defaultMessage: 'Delete API Key',
    id: 'hude41',
  }),
  forceKoboSync: defineMessage({
    description: 'Tooltip for the force Kobo sync button in the API Key table',
    defaultMessage: 'Force Kobo sync',
    id: 't0Tkmy',
  }),
}
</script>
