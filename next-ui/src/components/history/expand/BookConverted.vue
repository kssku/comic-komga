<template>
  <HistoryExpandTable :rows="rows" />
</template>

<script setup lang="ts">
import type { HistoricalEventDto } from '@/generated/openapi'
import { useIntl } from 'vue-intl'
import { forkMessages as fork } from '@/utils/i18n/forkMessages'

const { event } = defineProps<{
  event: HistoricalEventDto
}>()

const intl = useIntl()
const rows = computed(() => [
  { header: intl.formatMessage(fork.history.fieldFormerFile), value: event.properties['former file'] },
  { header: intl.formatMessage(fork.history.fieldNewFile), value: event.properties.name },
])
</script>
