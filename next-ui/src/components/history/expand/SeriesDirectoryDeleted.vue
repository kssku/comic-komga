<template>
  <HistoryExpandTable :rows="rows" />
</template>

<script setup lang="ts">
import type { HistoricalEventDto } from '@/generated/openapi'
import { useIntl } from 'vue-intl'
import { historyReasonText } from '@/functions/history'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'

const { event } = defineProps<{
  event: HistoricalEventDto
}>()

const intl = useIntl()
const rows = computed(() => [
  { header: intl.formatMessage(fork.history.fieldDirectory), value: event.properties.name },
  { header: intl.formatMessage(fork.history.fieldReason), value: historyReasonText(event.properties.reason) },
])
</script>
