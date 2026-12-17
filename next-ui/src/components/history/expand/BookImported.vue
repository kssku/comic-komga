<template>
  <HistoryExpandTable :rows="rows" />
</template>

<script setup lang="ts">
import type { HistoricalEventDto } from '@/generated/openapi'
import { useIntl } from 'vue-intl'
import { historyUpgradeText } from '@/functions/history'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'

const { event } = defineProps<{
  event: HistoricalEventDto
}>()

const intl = useIntl()
const rows = computed(() => [
  { header: intl.formatMessage(fork.history.fieldFile), value: event.properties.name },
  { header: intl.formatMessage(fork.history.fieldSourceFile), value: event.properties.source },
  { header: intl.formatMessage(fork.history.fieldUpgrade), value: historyUpgradeText(event.properties.upgrade) },
])
</script>
